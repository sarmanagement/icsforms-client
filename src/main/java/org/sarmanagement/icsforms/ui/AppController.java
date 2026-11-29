/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.sarmanagement.icsforms.pdf.PdfOrientation;
import org.sarmanagement.icsforms.persistence.FullDocumentSnapshot;
import org.sarmanagement.icsforms.persistence.SaveCoordinator;
import org.sarmanagement.icsforms.persistence.SaveRequest;
import org.sarmanagement.icsforms.persistence.PersistenceStatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.sarmanagement.icsforms.model.ActivityEventType;
import org.sarmanagement.icsforms.model.ActivityEventTypeCatalog;
import org.sarmanagement.icsforms.model.ActivityLogEntry;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.ClueLogEntry;
import org.sarmanagement.icsforms.model.Ics201Form;
import org.sarmanagement.icsforms.model.Ics204Form;
import org.sarmanagement.icsforms.model.Ics214Form;
import org.sarmanagement.icsforms.model.IncidentContext;
import org.sarmanagement.icsforms.model.IdentityMigration;
import org.sarmanagement.icsforms.model.OperatorContext;
import org.sarmanagement.icsforms.model.OrganizationalChart;
import org.sarmanagement.icsforms.model.OrgChartEntry;
import org.sarmanagement.icsforms.model.ActivityLogScope;
import org.sarmanagement.icsforms.model.Provenance;
import org.sarmanagement.icsforms.model.ResourceAssignment;
import org.sarmanagement.icsforms.model.SarTaskAssignment;
import org.sarmanagement.icsforms.model.SarTaskResource;
import org.sarmanagement.icsforms.model.SarTaskSupport;
import org.sarmanagement.icsforms.model.TCard;
import org.sarmanagement.icsforms.model.TCardType;
import org.sarmanagement.icsforms.model.UtcTimestamp;
import org.sarmanagement.icsforms.model.PlanReuseService;
import org.sarmanagement.icsforms.model.PlanReviewArea;
import org.sarmanagement.icsforms.persistence.LocalRepository;
import org.sarmanagement.icsforms.persistence.LocalRepositorySaveAdapter;
import org.sarmanagement.icsforms.persistence.IncidentId;
import org.sarmanagement.icsforms.persistence.IncidentStore;
import org.sarmanagement.icsforms.persistence.StoreConflictException;
import org.sarmanagement.icsforms.persistence.FileIncidentStore;
import org.sarmanagement.icsforms.persistence.RevisionToken;
import org.sarmanagement.icsforms.persistence.StoredIncident;
import org.sarmanagement.icsforms.persistence.StoreLockConflictException;
import org.sarmanagement.icsforms.persistence.ImportValidationException;
import org.sarmanagement.icsforms.pdf.PdfExportService;
import org.sarmanagement.icsforms.validation.IncidentValidator;
import org.sarmanagement.icsforms.validation.ValidationMessage;

import javax.swing.Timer;
import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Coordinates UI edits, autosave, validation, and linked SAR task
 * synchronization.
 */
public class AppController implements AutoCloseable {
	private static final int AUTOSAVE_DELAY_MS = 750;
	private static final Logger LOGGER = Logger.getLogger(AppController.class.getName());
	private static final ObjectMapper INCIDENT_COPIER = new ObjectMapper().registerModule(new JavaTimeModule())
			.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

	private final LocalRepository repository;
	private volatile IncidentStore store;
	private volatile IncidentStore saveStore;
	private List<ImportValidationException.Problem> lastImportProblems = List.of();
	private IncidentId activeIncidentId;
	private RevisionToken storedRevision = new RevisionToken("legacy");
	private final PdfExportService exportService;
	private final IncidentValidator validator;
	private final Timer autosaveTimer;
	private final java.util.concurrent.ExecutorService persistenceWorker =
			java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
				Thread thread = new Thread(task, "incident-persistence");
				thread.setDaemon(true);
				return thread;
			});
	private final SaveCoordinator saves;
	private final IncidentId legacyIncidentId = IncidentId.newId();
	private long editVersion;
	private boolean flushingEditors;
	private boolean atomicSave;
	private int synchronousWaitDepth;
	private java.util.function.Consumer<Boolean> persistenceWaitHandler = waiting -> { };
	private java.util.function.Consumer<PersistenceStatus> persistenceStatusHandler = status -> { };
	private AppData data;
	private OperatorContext operatorContext = OperatorContext.empty();
	private boolean dirty;
	private volatile boolean closed;
	private LinkSource activeLinkSource = LinkSource.NONE;
	private PersonnelCardCreator personnelCardCreator;
	private Boolean otherIncidentsCache;
	private IncidentId otherIncidentsCacheActive;
	private final List<IncidentChangeListener> incidentChangeListeners = new CopyOnWriteArrayList<>();
	private long incidentGeneration = 1;
	private long modelRevision;
	private long saveCompletionVersion;
	private long changeSequence;
	private boolean suppressChangeNotifications;
	private final Object incidentChangeDeliveryLock = new Object();
	private IncidentChange pendingIncidentChange;
	private boolean incidentChangeDeliveryScheduled;
	private java.util.function.BooleanSupplier editorDraftProbe = () -> false;
	private java.util.function.Supplier<String> editorDraftReason = () -> "";
	private volatile RefreshReport lastRefresh;
	private Runnable beforePlanReuse = () -> { };
	private Runnable afterPlanReuse = () -> { };
	private final Set<EditorCommitGuard> editorCommitGuards =
			Collections.newSetFromMap(new java.util.WeakHashMap<>());
	private final Set<EditorCommitGuard> transactionEditorCommitGuards =
			Collections.newSetFromMap(new java.util.IdentityHashMap<>());
	private int editorCommitDepth;
	private java.util.function.BooleanSupplier autosaveDeferral = () -> false;
	private java.util.function.Consumer<RuntimeException> autosaveErrorHandler = exception -> {
		throw exception;
	};

	@FunctionalInterface
	public interface PersonnelCardCreator {
		TCard create(String proposedName, String radioChannel, String phoneNumber);
	}

	/**
	 * Identifies which tab last edited a shared linked role field.
	 */
	public enum LinkSource {
		NONE, SHARED, ORG_CHART, ICS202, ICS204, ICS205, ICS214
	}

	/**
	 * Describes why live incident views should update.
	 */
	public enum IncidentChangeKind {
		MODEL_COMMITTED, INCIDENT_REPLACED, REMOTE_REFRESHED, OPERATIONAL_PERIOD_CHANGED
	}

	/**
	 * Immutable identity token used by detached editors and asynchronous work.
	 *
	 * @param dataIdentity incident model identity.
	 * @param generation controller incident generation.
	 */
	public record IncidentBinding(AppData dataIdentity, long generation) {
	}

	/**
	 * Immutable token for a full-editor commit based on one model revision.
	 *
	 * @param incidentBinding identity of the incident and operational period.
	 * @param revision controller revision observed by the editor.
	 */
	public record EditorCommitBinding(IncidentBinding incidentBinding, long revision) {
	}

	/**
	 * Captures the owner-thread state against which a remote read was started.
	 *
	 * @param source store used for the read.
	 * @param id active incident identifier.
	 * @param generation active incident generation.
	 * @param revision persisted revision held at the start of the read.
	 * @param editVersion local edit generation.
	 * @param saveCompletionVersion completed save generation.
	 * @param saveInFlight whether a save was already in progress.
	 */
	private record RemoteRefreshBinding(IncidentStore source, IncidentId id, long generation, RevisionToken revision,
			long editVersion, long saveCompletionVersion, boolean saveInFlight) {
	}

	/**
	 * Immutable notification delivered after a shared-model commit.
	 *
	 * @param binding identity of the incident to which the change belongs.
	 * @param sequence monotonically increasing controller-local change sequence.
	 * @param kind change category.
	 */
	public record IncidentChange(IncidentBinding binding, long sequence, IncidentChangeKind kind) {
	}

	/**
	 * Receives shared incident changes on the Swing event dispatch thread. Clean remote replacements are
	 * delivered before returning to the event queue; other changes are deferred and coalesced.
	 */
	@FunctionalInterface
	public interface IncidentChangeListener {
		/**
		 * Handles one committed shared-model change.
		 *
		 * @param change immutable change notification.
		 */
		void incidentChanged(IncidentChange change);
	}

	/**
	 * Idempotent listener registration returned to live views.
	 */
	public interface IncidentChangeSubscription extends AutoCloseable {
		/**
		 * Removes the registered listener.
		 */
		@Override
		void close();
	}

	/**
	 * Outcome of applying a SAR task lifecycle change.
	 *
	 * @param changed
	 *            {@code true} when the lifecycle value actually changed.
	 * @param warningMessage
	 *            non-blank warning to surface to the operator when the transition
	 *            was unusual or could not be fully applied.
	 */
	public record TaskLifecycleChangeResult(boolean changed, String warningMessage) {
		/**
		 * Returns whether the result contains a warning that should be shown to the
		 * operator.
		 *
		 * @return {@code true} when {@link #warningMessage()} is non-blank.
		 */
		public boolean hasWarning() {
			return warningMessage != null && !warningMessage.isBlank();
		}
	}

	/**
	 * Creates a controller for the desktop application.
	 *
	 * @param data
	 *            initial incident document.
	 * @param repository
	 *            local repository.
	 * @param exportService
	 *            PDF export service.
	 * @param validator
	 *            validation service.
	 * @deprecated use the incident-store constructor for new application code.
	 */
	@Deprecated
	public AppController(AppData data, LocalRepository repository, PdfExportService exportService,
			IncidentValidator validator) {
		this(data, null, null, repository, exportService, validator);
	}

	/**
	 * Creates a controller for a store-backed incident.
	 *
	 * @param data initial incident document.
	 * @param store incident store.
	 * @param incidentId identifier of the active incident.
	 * @param exportService PDF export service.
	 * @param validator validation service.
	 */
	public AppController(AppData data, IncidentStore store, IncidentId incidentId, PdfExportService exportService,
			IncidentValidator validator) {
		this(data, store, incidentId, null, exportService, validator);
		storedRevision = store.revisionToken(this.data);
		claimEditLock(incidentId);
		bindPersistence();
	}

	/**
	 * Creates a store-backed controller with an injected operator context.
	 *
	 * @param data initial incident document.
	 * @param store incident store.
	 * @param incidentId identifier of the active incident.
	 * @param exportService PDF export service.
	 * @param validator validation service.
	 * @param operatorContext self-asserted operator and optional station identity.
	 */
	public AppController(AppData data, IncidentStore store, IncidentId incidentId, PdfExportService exportService,
			IncidentValidator validator, OperatorContext operatorContext) {
		this(data, store, incidentId, exportService, validator);
		setOperatorContext(operatorContext);
	}

	/**
	 * Initializes either a store-backed or legacy test controller.
	 *
	 * @param data initial incident document.
	 * @param store incident store, if present.
	 * @param incidentId active incident identifier, if present.
	 * @param repository legacy repository, if present.
	 * @param exportService PDF export service.
	 * @param validator validation service.
	 */
	private AppController(AppData data, IncidentStore store, IncidentId incidentId, LocalRepository repository,
			PdfExportService exportService, IncidentValidator validator) {
		this.data = data == null ? createDefaultData() : data;
		ensureDefaults(this.data);
		activeLinkSource = initialLinkSource(this.data);
		synchronizeLinkedFields(activeLinkSource);
		this.data.reconcileMedicalUnitLeaderAssignment();
		this.repository = repository;
		this.store = store;
		this.saveStore = store == null ? new LocalRepositorySaveAdapter(repository) : store;
		this.activeIncidentId = incidentId;
		this.exportService = exportService;
		this.validator = validator;
		this.saves = new SaveCoordinator(persistenceWorker, SwingUtilities::invokeLater,
				this::saveCompleted, this::persistenceStatusChanged, saveStore.saveRetryPolicy());
		bindPersistence();
		this.autosaveTimer = new Timer(AUTOSAVE_DELAY_MS, event -> {
			if (autosaveDeferral.getAsBoolean()) {
				((Timer) event.getSource()).restart();
				return;
			}
			try {
				saveAsync(activeLinkSource, failure -> {
					if (failure != null) {
						autosaveErrorHandler.accept(failure);
					}
				});
			} catch (RuntimeException exception) {
				autosaveErrorHandler.accept(exception);
			}
		});
		this.autosaveTimer.setRepeats(false);
		syncSarTasks();
	}

	/** Binds persistence to the currently active document without retaining old callbacks. */
	private void bindPersistence() {
		saves.bind(activeIncidentId == null ? legacyIncidentId : activeIncidentId,
				incidentGeneration, editVersion, storedRevision);
	}

	/**
	 * Installs a presentation listener for durability and synchronization changes.
	 *
	 * @param handler owner-thread status listener.
	 */
	public void setPersistenceStatusHandler(java.util.function.Consumer<PersistenceStatus> handler) {
		persistenceStatusHandler = Objects.requireNonNull(handler);
		handler.accept(saves.status());
	}

	/**
	 * Returns the persistence state independently of validation.
	 *
	 * @return active incident durability and synchronization state.
	 */
	public PersistenceStatus getPersistenceStatus() {
		return saves.status();
	}

	/**
	 * Reports whether an atomic editor candidate is waiting for durability.
	 *
	 * @return true while incident input must not start another transaction.
	 */
	public boolean isAtomicSavePending() {
		return atomicSave;
	}

	/**
	 * Reports synchronous persistence waits that must not admit another user edit.
	 *
	 * @return true while a synchronous operation dispatches Swing events awaiting IO.
	 */
	public boolean isPersistenceWaitPending() {
		return synchronousWaitDepth > 0;
	}

	/**
	 * Installs a UI input guard for synchronous worker waits, excluding asynchronous autosave.
	 *
	 * @param handler receives true when input must pause and false when it can resume.
	 */
	public void setPersistenceWaitHandler(java.util.function.Consumer<Boolean> handler) {
		persistenceWaitHandler = Objects.requireNonNull(handler);
	}

	/**
	 * Delivers a persistence status without refreshing or flushing editors.
	 *
	 * @param status new active status.
	 */
	private void persistenceStatusChanged(PersistenceStatus status) {
		persistenceStatusHandler.accept(status);
	}

	/**
	 * Applies committed metadata only to the matching incident and edit generation.
	 *
	 * @param completion completed detached save.
	 */
	private void saveCompleted(SaveCoordinator.Completion completion) {
		SaveRequest request = completion.request();
		if (closed || request.generation() != incidentGeneration
				|| !request.incidentId().equals(saves.status().incidentId())) {
			return;
		}
		saveCompletionVersion++;
		if (completion.failure() == null) {
			storedRevision = saves.status().revision();
			if (store != null && !atomicSave && request instanceof FullDocumentSnapshot full) {
				copyPersistenceMetadata(full.snapshot());
			}
			if (request.editVersion() == editVersion && !atomicSave) {
				dirty = false;
			}
		} else {
			dirty = true;
		}
		publishIncidentChange(IncidentChangeKind.MODEL_COMMITTED);
	}

	/**
	 * Copies backend-assigned metadata without replacing any live editor objects.
	 *
	 * @param persisted successfully persisted detached document.
	 */
	private void copyPersistenceMetadata(AppData persisted) {
		data.setIncidentId(persisted.getIncidentId());
		data.setCreatedAt(persisted.getCreatedAt());
		data.setUpdatedAt(persisted.getUpdatedAt());
		data.setOriginNodeId(persisted.getOriginNodeId());
		data.setRevision(persisted.getRevision());
	}

	/**
	 * Flushes every registered editor once before capturing a detached save request. A flush failure is logged
	 * and the already committed model is still captured; closing still warns through the editor draft probe.
	 *
	 * @param source authoritative linked-field source.
	 * @return detached persistence request.
	 */
	private FullDocumentSnapshot captureSave(LinkSource source) {
		if (!flushingEditors && !atomicSave) {
			flushingEditors = true;
			try {
				beforePlanReuse.run();
			} catch (RuntimeException exception) {
				// A rejected or stale editor must never stop the committed model from being saved.
				Logger.getLogger(AppController.class.getName()).log(Level.WARNING,
						"Editor flush failed; saving the committed model without it", exception);
			} finally {
				flushingEditors = false;
			}
		}
		synchronizeLinkedFields(source);
		syncSarTasks();
		data.normalizeIdentity();
		AppData detached = FullDocumentSnapshot.detach(data);
		return new FullDocumentSnapshot(saves.status().incidentId(), incidentGeneration, editVersion,
				saves.status().revision(), detached, saveStore);
	}

	/**
	 * Schedules a detached save and invokes completion later on the owner thread.
	 *
	 * @param source authoritative linked-field source.
	 * @param completed receives null on success or the persistence failure.
	 */
	public void saveAsync(LinkSource source, java.util.function.Consumer<RuntimeException> completed) {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(() -> saveAsync(source, completed));
			return;
		}
		if (closed || atomicSave) {
			return;
		}
		try {
			SaveRequest request = captureSave(source);
			autosaveTimer.stop();
			saves.submit(request);
			if (saves.status().failure() != null) {
				saves.retry();
			}
			saves.whenIdle(() -> {
				if (!closed && request.generation() == incidentGeneration
						&& request.incidentId().equals(saves.status().incidentId())) {
					completed.accept(saves.status().failure());
				}
			});
		} catch (RuntimeException failure) {
			dirty = true;
			completed.accept(failure);
		}
	}

	/** Retries the current detached changes, retaining editor drafts on failure. */
	public void retryPersistence() {
		saveAsync(activeLinkSource, failure -> {
			if (failure != null) {
				autosaveErrorHandler.accept(failure);
			}
		});
	}

	/**
	 * Executes owner-thread work synchronously, preserving the public legacy API.
	 *
	 * @param operation owner-thread operation.
	 * @param <T> result type.
	 * @return operation result.
	 */
	private <T> T onOwner(java.util.concurrent.Callable<T> operation) {
		if (SwingUtilities.isEventDispatchThread()) {
			try {
				return operation.call();
			} catch (RuntimeException failure) {
				throw failure;
			} catch (Exception failure) {
				throw new IllegalStateException(failure);
			}
		}
		java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(operation);
		try {
			SwingUtilities.invokeAndWait(task);
			return task.get();
		} catch (InterruptedException failure) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted waiting for incident operation", failure);
		} catch (java.util.concurrent.ExecutionException | InvocationTargetException failure) {
			if (failure.getCause() instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new IllegalStateException(failure.getCause());
		}
	}

	/**
	 * Waits without blocking Swing dispatch; only detached data may be in flight.
	 *
	 * @param register registers a callback that ends the wait.
	 */
	private void awaitOwner(java.util.function.Consumer<Runnable> register) {
		java.awt.SecondaryLoop loop = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue()
				.createSecondaryLoop();
		java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean();
		register.accept(() -> {
			finished.set(true);
			loop.exit();
		});
		if (!finished.get()) {
			synchronousWaitDepth++;
			boolean interrupted = false;
			try {
				persistenceWaitHandler.accept(true);
				// An interrupted event thread makes the secondary loop return before its work has finished.
				while (!finished.get()) {
					if (!loop.enter()) {
						throw new IllegalStateException("Cannot dispatch while waiting for persistence");
					}
					if (!finished.get() && Thread.interrupted()) {
						interrupted = true;
					}
				}
			} finally {
				if (interrupted) {
					Thread.currentThread().interrupt();
				}
				synchronousWaitDepth--;
				if (synchronousWaitDepth == 0) {
					persistenceWaitHandler.accept(false);
				}
			}
		}
	}

	/** Drains issued saves, including writes started by another drain continuation. */
	private void drainSaves() {
		do {
			awaitOwner(saves::whenIdle);
		} while (saves.isBusy());
	}

	/**
	 * Performs persistence IO on the single worker while Swing continues dispatching.
	 *
	 * @param operation detached IO operation.
	 * @param <T> result type.
	 * @return IO result.
	 */
	private <T> T workerIo(java.util.concurrent.Callable<T> operation) {
		if (!SwingUtilities.isEventDispatchThread()) {
			return onOwner(() -> workerIo(operation));
		}
		otherIncidentsCache = null;
		java.util.concurrent.atomic.AtomicReference<T> result = new java.util.concurrent.atomic.AtomicReference<>();
		java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
		awaitOwner(done -> persistenceWorker.execute(() -> {
			try {
				result.set(operation.call());
			} catch (Throwable problem) {
				failure.set(problem);
			} finally {
				SwingUtilities.invokeLater(done);
			}
		}));
		if (failure.get() instanceof RuntimeException runtime) {
			throw runtime;
		}
		if (failure.get() != null) {
			throw new IllegalStateException("Incident IO failed", failure.get());
		}
		return result.get();
	}

	/**
	 * Returns the file path where the active document is persisted, if the store
	 * exposes one.
	 *
	 * @return workspace file path, or {@code null} when unavailable.
	 */
	public java.nio.file.Path getFilePath() {
		if (store == null) {
			return repository.getFilePath();
		}
		return store.localFile(activeIncidentId).orElse(null);
	}

	/**
	 * What the controller last did with an offered remote snapshot, and why, for diagnostics.
	 *
	 * @param outcome what was done with the snapshot.
	 * @param reason why the snapshot was not applied, or an empty string when it was applied or unchanged.
	 * @param at when the snapshot was last offered.
	 * @param since when this outcome and reason first occurred in the current run of identical results.
	 * @param repeats how many consecutive offers produced this same outcome and reason.
	 */
	public record RefreshReport(RemoteRefreshOutcome outcome, String reason, java.time.Instant at,
			java.time.Instant since, long repeats) {
	}

	/**
	 * Result of offering a remote snapshot to the controller.
	 */
	public enum RemoteRefreshOutcome {
		/** The controller is closed, or the snapshot belongs to a different store or incident. */
		IGNORED,
		/** The active state or an overlapping save makes the read unsafe to acknowledge; retry it. */
		RETRY,
		/** The snapshot is the state the controller already holds. */
		UNCHANGED,
		/** Newer remote data exists, but local drafts or unsaved work were kept and the old token retained. */
		DRAFT_PRESERVED,
		/** The remote state replaced the clean local view. */
		REFRESHED;

		/**
		 * Indicates whether a monitor can acknowledge the offered change cursor.
		 *
		 * @return false when the change must be offered again.
		 */
		public boolean acknowledgesRemoteChange() {
			return this != RETRY && this != DRAFT_PRESERVED;
		}
	}

	/**
	 * Switches the persistence backend of the active incident, for example from the local file to the host's
	 * loopback remote store when sharing starts. Local work must be saved first; the new store's snapshot becomes
	 * the document and the token that goes with it. Store I/O runs on the persistence worker, never on the event
	 * thread. The previous store is neither closed nor unlocked: its owner decides.
	 *
	 * @param newStore store that now holds the incident.
	 * @param incidentId incident identifier within the new store.
	 * @throws RuntimeException when unsaved work prevents the switch or the new store cannot load the incident;
	 *             the controller then keeps its previous store and document.
	 */
	public void switchStore(IncidentStore newStore, IncidentId incidentId) {
		Objects.requireNonNull(newStore, "newStore");
		Objects.requireNonNull(incidentId, "incidentId");
		if (!SwingUtilities.isEventDispatchThread()) {
			onOwner(() -> {
				switchStore(newStore, incidentId);
				return null;
			});
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("An atomic editor commit is pending.");
		}
		drainSaves();
		requireSavedForReplacement();
		StoredIncident loaded = workerIo(() -> newStore.loadSnapshot(incidentId));
		IncidentStore previousStore = store;
		IncidentStore previousSaveStore = saveStore;
		store = newStore;
		saveStore = newStore;
		otherIncidentsCache = null;
		try {
			replaceData(loaded.data(), false);
		} catch (RuntimeException failure) {
			store = previousStore;
			saveStore = previousSaveStore;
			throw failure;
		}
		autosaveTimer.stop();
		activeIncidentId = incidentId;
		storedRevision = loaded.revision();
		bindPersistence();
	}

	/**
	 * Loads the current remote snapshot of the active incident on the calling thread and offers it to the
	 * controller. This performs network I/O, so it must be called from a background thread and never from the
	 * event-dispatch thread. The read is bound to the owner-thread incident, revision, edits and in-flight saves;
	 * if any of them change while reading, the snapshot is deferred until a later poll.
	 *
	 * @return what the controller did with the snapshot.
	 * @throws IllegalStateException when called on the event-dispatch thread.
	 * @throws RuntimeException when the store cannot be read; the controller is unchanged.
	 */
	public RemoteRefreshOutcome refreshFromRemote() {
		return refreshFromStore(null);
	}

	/**
	 * Rebinds the active incident to its durable local snapshot without contacting the host.
	 * This must run off the event-dispatch thread and preserves the same draft and race checks as remote refresh.
	 *
	 * @param remote store whose cached snapshot is to be applied
	 * @return what the controller did with the snapshot
	 * @throws IllegalStateException when called on the event-dispatch thread
	 * @throws RuntimeException when the cached snapshot cannot be read; the controller is unchanged
	 */
	public RemoteRefreshOutcome refreshFromCached(
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote) {
		return refreshFromStore(Objects.requireNonNull(remote, "remote"));
	}

	/**
	 * Loads and conditionally applies a remote or cached snapshot with the same binding checks.
	 *
	 * @param cachedStore specific store to read locally, or null to read the active store normally
	 * @return result of the guarded refresh
	 */
	private RemoteRefreshOutcome refreshFromStore(
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore cachedStore) {
		if (SwingUtilities.isEventDispatchThread()) {
			throw new IllegalStateException("Remote refresh performs network I/O and must not run on the event thread.");
		}
		RemoteRefreshBinding binding = onOwner(() -> {
			if (store == null || activeIncidentId == null || closed || (cachedStore != null && store != cachedStore)) {
				return null;
			}
			return new RemoteRefreshBinding(store, activeIncidentId, incidentGeneration, storedRevision, editVersion,
					saveCompletionVersion, atomicSave || saves.isBusy());
		});
		if (binding == null) {
			return RemoteRefreshOutcome.IGNORED;
		}
		StoredIncident remote = cachedStore == null ? binding.source().loadSnapshot(binding.id())
				: cachedStore.loadCachedSnapshot(binding.id());
		return onOwner(() -> applyRemoteSnapshot(binding, remote));
	}

	/**
	 * Applies a remote snapshot on the owner thread without ever letting it overwrite an operator's draft. A newer
	 * remote revision never advances the token associated with unsaved local work, so a later save of that work is
	 * still checked against the revision the draft was based on and surfaces as a conflict. Editor input that has
	 * not reached the model is detected through the editor draft probe and defers the refresh; the monitor offers
	 * the snapshot again on its next poll.
	 *
	 * @param binding owner-thread state at the start of the read.
	 * @param remote detached remote snapshot.
	 * @return the outcome.
	 */
	private RemoteRefreshOutcome applyRemoteSnapshot(RemoteRefreshBinding binding, StoredIncident remote) {
		if (closed || binding.source() != store || !binding.id().equals(activeIncidentId)) {
			return recordRefresh(RemoteRefreshOutcome.IGNORED, "controller closed or incident changed");
		}
		String race = raceReason(binding);
		if (race != null) {
			return recordRefresh(RemoteRefreshOutcome.RETRY, race);
		}
		if (remote.revision().equals(storedRevision)) {
			return recordRefresh(RemoteRefreshOutcome.UNCHANGED, "");
		}
		String deferral = deferralReason();
		if (deferral != null) {
			return recordRefresh(RemoteRefreshOutcome.DRAFT_PRESERVED, deferral);
		}
		RevisionToken previous = storedRevision;
		storedRevision = remote.revision();
		try {
			replaceData(remote.data(), false, IncidentChangeKind.REMOTE_REFRESHED);
			deliverPendingIncidentChange();
		} catch (RuntimeException failure) {
			storedRevision = previous;
			return recordRefresh(RemoteRefreshOutcome.DRAFT_PRESERVED,
					"applying the snapshot failed: " + failure.getClass().getSimpleName());
		}
		return recordRefresh(RemoteRefreshOutcome.REFRESHED, "");
	}

	/**
	 * Explains why a read must be retried because owner state changed while it was in flight.
	 *
	 * @param binding owner-thread state at the start of the read.
	 * @return the reason, or {@code null} when the read is still current.
	 */
	private String raceReason(RemoteRefreshBinding binding) {
		if (binding.generation() != incidentGeneration) {
			return "another incident was opened during the read";
		}
		if (binding.saveInFlight() || atomicSave || saves.isBusy()) {
			return "a save was in flight";
		}
		if (binding.editVersion() != editVersion) {
			return "the document was edited during the read";
		}
		if (binding.saveCompletionVersion() != saveCompletionVersion) {
			return "a save completed during the read";
		}
		if (!binding.revision().equals(storedRevision)) {
			return "the loaded revision changed during the read";
		}
		return null;
	}

	/**
	 * Explains why newer remote data must not replace the local view right now.
	 *
	 * @return the reason, or {@code null} when the remote snapshot may be applied.
	 */
	private String deferralReason() {
		if (atomicSave) {
			return "an atomic editor commit is pending";
		}
		if (dirty) {
			return "there are unsaved local changes";
		}
		String editor = editorDraftReason.get();
		if (editor != null && !editor.isEmpty()) {
			return editor;
		}
		if (editorDraftProbe.getAsBoolean()) {
			return "an editor holds input that has not reached the model";
		}
		PersistenceStatus status = saves.status();
		if (status.failure() != null) {
			return "the last save failed: " + status.failure().getClass().getSimpleName();
		}
		if (status.durability() != PersistenceStatus.Durability.SAVED) {
			return "local work is not yet durable (" + status.durability() + ")";
		}
		if (!saves.pendingChanges().isEmpty() || saves.isBusy()) {
			return "saves are pending";
		}
		return null;
	}

	/**
	 * Returns the PDF export service, so another window opened for the same workstation exports locally.
	 *
	 * @return export service.
	 */
	PdfExportService exportService() {
		return exportService;
	}

	/**
	 * Returns the validator, so another window opened for the same workstation validates identically.
	 *
	 * @return incident validator.
	 */
	IncidentValidator validator() {
		return validator;
	}

	/**
	 * Returns the identifier of the incident currently being edited.
	 *
	 * @return active incident identifier, or {@code null} for legacy controllers.
	 */
	public IncidentId getActiveIncidentId() {
		return activeIncidentId;
	}

	/**
	 * Returns the configured incident store.
	 *
	 * @return incident store, or {@code null} for legacy controllers.
	 */
	public IncidentStore getStore() {
		return store;
	}

	/**
	 * Lists completed periods containing at least one reusable plan, newest first.
	 *
	 * @return detached period snapshots; absent legacy plan archives are not invented.
	 */
	public List<AppData.OperationalPeriodRecord> getPreviousPlanSources() {
		List<AppData.OperationalPeriodRecord> sources = new ArrayList<>();
		for (AppData.OperationalPeriodRecord period : data.getOperationalPeriodHistory()) {
			if (!PlanReuseService.availablePlans(period).isEmpty() || PlanReuseService.hasIcs215Plan(period)) {
				sources.add(INCIDENT_COPIER.convertValue(period, AppData.OperationalPeriodRecord.class));
			}
		}
		Collections.reverse(sources);
		return sources;
	}

	/**
	 * Determines whether previous-period bring-forward can be offered.
	 *
	 * @return true when at least one completed period has reusable plan content.
	 */
	public boolean hasPreviousPlans() {
		return data.getOperationalPeriodHistory().stream()
				.anyMatch(period -> !PlanReuseService.availablePlans(period).isEmpty()
						|| PlanReuseService.hasIcs215Plan(period));
	}

	/**
	 * Determines whether plan reuse has a previous-period or cross-incident source.
	 *
	 * @return true when previous plans exist or another saved incident can be browsed.
	 */
	public boolean canReusePlans() {
		return hasPreviousPlans() || store != null && otherIncidentsAvailable();
	}

	/**
	 * Reports whether another stored incident exists, listing the store only when a
	 * controller store operation has invalidated the previous answer. The listing
	 * waits on the persistence worker and disables incident windows, so repeating it
	 * on every refresh made open role panels flicker.
	 *
	 * @return true when a different incident is stored.
	 */
	private boolean otherIncidentsAvailable() {
		IncidentId active = activeIncidentId;
		Boolean cached = otherIncidentsCache;
		if (cached != null && Objects.equals(active, otherIncidentsCacheActive)) {
			return cached;
		}
		boolean available = workerIo(store::list).stream()
				.anyMatch(summary -> summary.incidentId() != null && !summary.incidentId().equals(active));
		otherIncidentsCache = available;
		otherIncidentsCacheActive = active;
		return available;
	}

	/**
	 * Connects all editor flush and refresh operations to every plan-reuse launcher.
	 * The callbacks run on the launcher's Swing event dispatch thread.
	 *
	 * @param before flushes all pending editor changes before opening the dialog.
	 * @param after refreshes all editors after import or cancellation.
	 */
	public void setPlanReuseEditorCallbacks(Runnable before, Runnable after) {
		beforePlanReuse = Objects.requireNonNull(before);
		afterPlanReuse = Objects.requireNonNull(after);
	}

	/**
	 * Installs the probe a remote refresh consults, on the event thread, to learn whether an editor holds input
	 * that has not reached the model, such as a half-typed field, a table cell being edited, or an open editor
	 * dialog. While it answers true a remote snapshot is deferred, never applied.
	 *
	 * @param probe answers whether any editor holds uncommitted input; never flushes or alters editors.
	 */
	public void setEditorDraftProbe(java.util.function.BooleanSupplier probe) {
		editorDraftProbe = Objects.requireNonNull(probe);
	}

	/**
	 * Installs the probe a remote refresh consults, on the event thread, to learn why an editor holds input that
	 * has not reached the model. It replaces the boolean probe: any non-empty answer defers a remote snapshot and
	 * is reported in diagnostics.
	 *
	 * @param probe describes the pending editor input, or answers an empty string when there is none; never
	 *            flushes or alters editors.
	 */
	public void setEditorDraftReasonProbe(java.util.function.Supplier<String> probe) {
		Objects.requireNonNull(probe);
		editorDraftReason = probe;
		editorDraftProbe = () -> {
			String reason = probe.get();
			return reason != null && !reason.isEmpty();
		};
	}

	/**
	 * Returns what the controller last did with an offered remote snapshot.
	 *
	 * @return the last refresh report, or {@code null} when no snapshot was offered yet.
	 */
	public RefreshReport lastRefreshReport() {
		return lastRefresh;
	}

	/**
	 * Records and logs the outcome of offering a remote snapshot, logging only when the outcome or reason changes.
	 *
	 * @param outcome what was done.
	 * @param reason why the snapshot was not applied, or empty.
	 * @return the outcome, for chaining.
	 */
	private RemoteRefreshOutcome recordRefresh(RemoteRefreshOutcome outcome, String reason) {
		java.time.Instant now = java.time.Instant.now();
		RefreshReport previous = lastRefresh;
		boolean same = previous != null && previous.outcome() == outcome && previous.reason().equals(reason);
		lastRefresh = new RefreshReport(outcome, reason, now, same ? previous.since() : now,
				same ? previous.repeats() + 1 : 1);
		if (!same && outcome != RemoteRefreshOutcome.UNCHANGED) {
			LOGGER.log(outcome == RemoteRefreshOutcome.REFRESHED ? Level.INFO : Level.WARNING,
					"Remote refresh {0}{1}", new Object[]{outcome, reason.isEmpty() ? "" : ": " + reason});
		}
		return outcome;
	}

	/**
	 * Runs a plan-reuse interaction between the configured editor flush and refresh.
	 * Refresh also runs after cancellation or an unsuccessful interaction.
	 *
	 * @param interaction modal plan selection and import interaction.
	 */
	public void withPlanReuseEditors(Runnable interaction) {
		boolean previousFlushing = flushingEditors;
		flushingEditors = true;
		try {
			if (!previousFlushing) {
				beforePlanReuse.run();
			}
		} finally {
			flushingEditors = previousFlushing;
		}
		try {
			interaction.run();
		} finally {
			afterPlanReuse.run();
		}
	}

	/**
	 * Loads another saved incident's current and completed periods without opening it.
	 *
	 * @param incidentId source incident identifier.
	 * @return detached nonempty plan snapshots, current period first then newest history.
	 * @throws IllegalArgumentException when the source is the active incident or no store exists.
	 */
	public List<AppData.OperationalPeriodRecord> getImportPlanSources(IncidentId incidentId) {
		if (store == null || incidentId == null || incidentId.equals(activeIncidentId)) {
			throw new IllegalArgumentException("Choose another saved incident.");
		}
		AppData source = workerIo(() -> store.load(incidentId));
		List<AppData.OperationalPeriodRecord> sources = new ArrayList<>();
		AppData.OperationalPeriodRecord current = PlanReuseService.snapshot(source);
		if (!PlanReuseService.availablePlans(current).isEmpty() || PlanReuseService.hasIcs215Plan(current)) {
			sources.add(current);
		}
		List<AppData.OperationalPeriodRecord> history = source.getOperationalPeriodHistory();
		for (int index = history.size() - 1; index >= 0; index--) {
			AppData.OperationalPeriodRecord period = history.get(index);
			if (!PlanReuseService.availablePlans(period).isEmpty() || PlanReuseService.hasIcs215Plan(period)) {
				sources.add(INCIDENT_COPIER.convertValue(period, AppData.OperationalPeriodRecord.class));
			}
		}
		return sources;
	}

	/**
	 * Copies selected plan content into this incident and schedules persistence.
	 *
	 * @param source detached source-period snapshot.
	 * @param areas explicitly selected plan areas.
	 * @param crossIncident whether source identities belong to another incident.
	 * @throws IllegalArgumentException when selected content is unavailable.
	 */
	public void bringForwardPlans(AppData.OperationalPeriodRecord source, Set<PlanReviewArea> areas,
			boolean crossIncident) {
		bringForwardPlans(source, areas, crossIncident, false, false);
	}

	/**
	 * Reuses selected plans and may copy ICS 215 structure into the next-period worksheet.
	 *
	 * @param source detached source-period snapshot.
	 * @param areas explicitly selected existing plan areas.
	 * @param crossIncident whether source identities belong to another incident.
	 * @param includeIcs215 whether to reuse the ICS 215 worksheet.
	 * @param retainIcs215Required whether to retain Required values.
	 */
	public void bringForwardPlans(AppData.OperationalPeriodRecord source, Set<PlanReviewArea> areas,
			boolean crossIncident, boolean includeIcs215, boolean retainIcs215Required) {
		PlanReuseService.apply(data, source, areas, crossIncident, includeIcs215, retainIcs215Required);
		markDirty();
	}

	/**
	 * Describes where the active incident is stored without assuming a file path.
	 *
	 * @return store location and incident identifier, or the legacy workspace path.
	 */
	public String getStoreDisplayLabel() {
		if (store == null) {
			return repository.getFilePath().toString();
		}
		var descriptor = store.describe();
		return descriptor.type() + ": " + descriptor.location()
				+ (activeIncidentId == null ? "" : " — " + activeIncidentId.value());
	}

	/**
	 * Lets the presentation layer hold a scheduled autosave while the operator is still typing in a control, so
	 * the save, which flushes every editor, never interrupts entry. The save runs once the supplier reports false,
	 * normally when the control loses focus.
	 *
	 * @param deferral supplies true while an automatic save must wait; evaluated on the event thread.
	 */
	public void setAutosaveDeferral(java.util.function.BooleanSupplier deferral) {
		autosaveDeferral = java.util.Objects.requireNonNull(deferral);
	}

	/**
	 * Configures how automatic save failures are presented to the operator.
	 *
	 * @param handler error handler for autosave exceptions.
	 */
	public void setAutosaveErrorHandler(java.util.function.Consumer<RuntimeException> handler) {
		autosaveErrorHandler = java.util.Objects.requireNonNull(handler);
	}

	/**
	 * Returns the active incident document.
	 *
	 * @return active document.
	 */
	public AppData getData() {
		return data;
	}

	/**
	 * Returns the currently configured operator identity.
	 *
	 * @return operator context, never {@code null}.
	 */
	public OperatorContext getOperatorContext() {
		return operatorContext;
	}

	/**
	 * Replaces the self-asserted operator identity used for future records.
	 *
	 * @param operatorContext operator display name and optional station identifier;
	 *            null selects the empty context.
	 */
	public void setOperatorContext(OperatorContext operatorContext) {
		this.operatorContext = operatorContext == null ? OperatorContext.empty() : operatorContext;
	}

	/**
	 * Creates provenance for the current operator when the context has an identity.
	 *
	 * @return local provenance with a UTC entry instant, or {@code null} for an
	 *         empty operator context.
	 */
	public Provenance createProvenance() {
		if (operatorContext.isEmpty()) {
			return null;
		}
		return Provenance.local(operatorContext.operatorName(), operatorContext.stationId(), UtcTimestamp.nowInstant());
	}

	/**
	 * Prefills an ICS 214 preparer name only when both the form field is blank and
	 * the current operator name is available.
	 *
	 * @param form ICS 214 form to update.
	 * @return {@code true} when the operator name was applied.
	 */
	public boolean prefillPreparedBy(Ics214Form form) {
		if (form == null || !safe(form.getPreparedByName()).isBlank() || operatorContext.operatorName().isBlank()) {
			return false;
		}
		form.setPreparedByName(operatorContext.operatorName());
		markDirty();
		return true;
	}

	/**
	 * Appends a T-card check-in event attributed to the current operator.
	 *
	 * @param card card receiving the event.
	 * @param eventAt UTC instant when the check-in occurred.
	 */
	public void recordTCardCheckIn(TCard card, Instant eventAt) {
		if (card != null) {
			card.recordCheckIn(eventAt, createProvenance());
			markDirty();
		}
	}

	/**
	 * Appends a T-card check-out event attributed to the current operator.
	 *
	 * @param card card receiving the event.
	 * @param eventAt UTC instant when the check-out occurred.
	 */
	public void recordTCardCheckOut(TCard card, Instant eventAt) {
		if (card != null) {
			card.recordCheckOut(eventAt, createProvenance());
			markDirty();
		}
	}

	/**
	 * Captures the active incident identity for a detached editor or asynchronous
	 * operation.
	 *
	 * @return current incident binding.
	 */
	public IncidentBinding captureIncidentBinding() {
		return new IncidentBinding(data, incidentGeneration);
	}

	/**
	 * Tests whether a captured binding still names the active incident and period.
	 *
	 * @param binding binding to test.
	 * @return true only while the exact incident generation remains active.
	 */
	public boolean isCurrent(IncidentBinding binding) {
		return !closed && !atomicSave && binding != null && binding.dataIdentity() == data
				&& binding.generation() == incidentGeneration;
	}

	/**
	 * Tests whether an editor's loaded model revision still permits its write. The revision gate protects an
	 * editor from silently overwriting changes a remote writer merged into the model, so it applies only when the
	 * incident is backed by a remote store. With a local store a single application instance is the only writer,
	 * and a sequence of its own edits is never a conflict, so the gate never blocks a commit.
	 *
	 * @param binding editor's captured commit token.
	 * @return true when the write may proceed.
	 */
	boolean revisionCurrent(EditorCommitBinding binding) {
		return !(store instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore)
				|| binding.revision() == modelRevision;
	}

	/**
	 * Captures the active incident, period, and model revision for a full editor.
	 *
	 * @return token representing the current editable model revision.
	 */
	public EditorCommitBinding captureEditorCommitBinding() {
		return new EditorCommitBinding(captureIncidentBinding(), modelRevision);
	}

	/**
	 * Applies a full-editor change only when its incident, period, and model revision
	 * are unchanged.
	 *
	 * @param binding editor's captured commit token.
	 * @param source editor that owns linked values.
	 * @param edit synchronous editor flush that must not display a modal dialog.
	 * @return true when the flush was applied; false when its token is stale.
	 */
	public boolean commitEditorIfCurrent(EditorCommitBinding binding, LinkSource source, Runnable edit) {
		Objects.requireNonNull(edit, "edit");
		Objects.requireNonNull(source, "source");
		if (binding == null || !isCurrent(binding.incidentBinding()) || !revisionCurrent(binding)) {
			return false;
		}
		EditorModelSnapshot snapshot = new EditorModelSnapshot();
		snapshot.capture(data);
		byte[] beforeEdit = serializedEditorState();
		boolean previousDirty = dirty;
		long previousRevision = modelRevision;
		LinkSource previousSource = activeLinkSource;
		boolean pendingAutosave = autosaveTimer.isRunning();
		boolean previousSuppression = suppressChangeNotifications;
		boolean outermostCommit = editorCommitDepth == 0;
		if (outermostCommit) {
			transactionEditorCommitGuards.clear();
		}
		editorCommitDepth++;
		try {
			suppressChangeNotifications = true;
			edit.run();
			if (previousRevision == modelRevision
					&& java.util.Arrays.equals(beforeEdit, serializedEditorState())) {
				snapshot.restore();
				if (outermostCommit) {
					transactionEditorCommitGuards.forEach(EditorCommitGuard::rebase);
				}
				suppressChangeNotifications = previousSuppression;
				return true;
			}
			if (outermostCommit) {
				recordModelCommit(source);
			} else {
				markDirty(source);
			}
			if (outermostCommit) {
				transactionEditorCommitGuards.forEach(EditorCommitGuard::rebase);
			}
			suppressChangeNotifications = previousSuppression;
		} catch (RuntimeException exception) {
			suppressChangeNotifications = previousSuppression;
			autosaveTimer.stop();
			snapshot.restore();
			dirty = previousDirty;
			modelRevision = previousRevision;
			activeLinkSource = previousSource;
			if (pendingAutosave) {
				autosaveTimer.restart();
			}
			throw exception;
		} finally {
			editorCommitDepth--;
			if (outermostCommit) {
				transactionEditorCommitGuards.clear();
			}
		}
		publishIncidentChange(IncidentChangeKind.MODEL_COMMITTED);
		return true;
	}

	/**
	 * Serializes the persisted editor state for a structural no-op comparison.
	 *
	 * @return serialized incident state.
	 * @throws IllegalStateException if the incident cannot be serialized.
	 */
	private byte[] serializedEditorState() {
		try {
			return UiRefreshState.serialize(data);
		} catch (IOException exception) {
			throw new IllegalStateException("Unable to compare editor state", exception);
		}
	}

	/**
	 * Creates a revision-bound commit helper for one full-form editor.
	 *
	 * @return editor commit helper registered for coordinated MainFrame flushes.
	 */
	EditorCommitGuard createEditorCommitGuard() {
		EditorCommitGuard guard = new EditorCommitGuard(this);
		editorCommitGuards.add(guard);
		return guard;
	}

	/**
	 * Records the guarded editor participating in a MainFrame-owned transaction.
	 *
	 * @param guard editor writing as part of the current transaction.
	 */
	void noteEditorCommit(EditorCommitGuard guard) {
		if (editorCommitDepth > 0) {
			transactionEditorCommitGuards.add(guard);
		}
	}

	/**
	 * Checks whether every registered full-form editor observes the active model revision.
	 *
	 * @return true when no registered editor contains a stale model binding.
	 */
	boolean editorCommitBindingsCurrent() {
		return editorCommitGuards.stream().allMatch(EditorCommitGuard::isCurrent);
	}

	/**
	 * Rebases registered editors after the main frame has refreshed all editor views.
	 */
	void rebaseEditorCommitGuards() {
		for (EditorCommitGuard guard : List.copyOf(editorCommitGuards)) {
			guard.rebase();
		}
	}

	/**
	 * Rebinds registered editors to an explicit shared revision.
	 *
	 * @param binding shared revision to apply.
	 */
	void rebaseEditorCommitGuards(EditorCommitBinding binding) {
		for (EditorCommitGuard guard : List.copyOf(editorCommitGuards)) {
			guard.rebase(binding);
		}
	}

	/**
	 * Returns whether a coordinated full-editor transaction is currently applying.
	 *
	 * @return true while the controller is synchronously flushing full editors.
	 */
	boolean isEditorCommitInProgress() {
		return editorCommitDepth > 0;
	}

	/**
	 * Applies a synchronous shared-model edit only while its originating incident
	 * binding remains current.
	 *
	 * @param binding originating incident binding.
	 * @param edit synchronous edit that must not display a modal dialog.
	 * @return true when the edit was applied; false when the incident or period changed.
	 */
	public boolean commitIfCurrent(IncidentBinding binding, Runnable edit) {
		java.util.Objects.requireNonNull(edit, "edit");
		if (!isCurrent(binding)) {
			return false;
		}
		edit.run();
		markDirty();
		return true;
	}

	/**
	 * Registers a listener for committed local model changes.
	 *
	 * <p>
	 * Registration does not emit an initial event. The owner must close the returned
	 * subscription when its window is disposed.
	 * </p>
	 *
	 * @param listener listener to invoke on the Swing event dispatch thread.
	 * @return idempotent subscription.
	 */
	public IncidentChangeSubscription addIncidentChangeListener(IncidentChangeListener listener) {
		java.util.Objects.requireNonNull(listener, "listener");
		if (closed) {
			return () -> {
			};
		}
		incidentChangeListeners.add(listener);
		AtomicBoolean closed = new AtomicBoolean();
		return () -> {
			if (closed.compareAndSet(false, true)) {
				incidentChangeListeners.remove(listener);
			}
		};
	}

	/**
	 * Returns the ICS 201 incident briefing data.
	 *
	 * @return ICS 201 form data.
	 */
	public Ics201Form getData201() {
		return data.getForm201();
	}

	/**
	 * Replaces the ICS 201 incident briefing data and marks the document dirty.
	 *
	 * @param form
	 *            ICS 201 form data.
	 */
	public void setData201(Ics201Form form) {
		data.setForm201(form);
		markDirty();
	}

	/**
	 * Returns a sorted list of distinct personnel names from all T-cards with a
	 * non-blank name.
	 *
	 * @return sorted list of personnel names.
	 */
	public List<String> getPersonnelNames() {
		return data.getTCards().stream().filter(c -> !c.getPersonName().isBlank()).map(TCard::getPersonName).distinct()
				.sorted().toList();
	}

	/**
	 * Finds the first T-card whose {@code personName} matches {@code name}
	 * (case-insensitive).
	 *
	 * @param name
	 *            person name to look up; {@code null} or blank returns
	 *            {@code null}.
	 * @return matching T-card, or {@code null} if not found.
	 */
	public TCard findPersonCard(String name) {
		if (name == null || name.isBlank()) {
			return null;
		}
		String key = name.trim().toLowerCase();
		return data.getTCards().stream().filter(c -> c.getCardType() == null || c.getCardType() == TCardType.PERSONNEL)
				.filter(c -> key.equals(c.getPersonName().trim().toLowerCase())).findFirst().orElse(null);
	}

	/**
	 * Finds or creates a PERSONNEL T-card and applies provided contact details when
	 * present.
	 *
	 * @param personName
	 *            person name (required).
	 * @param radioChannel
	 *            optional radio channel.
	 * @param phoneNumber
	 *            optional phone number.
	 * @return existing or created PERSONNEL card, or {@code null} when name is
	 *         blank.
	 */
	public TCard ensurePersonnelCard(String personName, String radioChannel, String phoneNumber) {
		String name = personName == null ? "" : personName.trim();
		if (name.isBlank()) {
			return null;
		}
		TCard card = findPersonCard(name);
		if (card == null) {
			card = newPersonnelCard(name);
			data.getTCards().add(card);
		}
		String radio = radioChannel == null ? "" : radioChannel.trim();
		String phone = phoneNumber == null ? "" : phoneNumber.trim();
		if (!radio.isBlank()) {
			card.setRadioChannel(radio);
		}
		if (!phone.isBlank()) {
			card.setPhoneNumber(phone);
		}
		if (safe(card.getLocation()).isBlank()) {
			card.setLocation("ICP");
		}
		return card;
	}

	public void setPersonnelCardCreator(PersonnelCardCreator personnelCardCreator) {
		this.personnelCardCreator = personnelCardCreator;
	}

	public TCard createPersonnelCardViaDialog(String proposedName, String radioChannel, String phoneNumber) {
		if (personnelCardCreator == null) {
			return ensurePersonnelCard(proposedName, radioChannel, phoneNumber);
		}
		return personnelCardCreator.create(proposedName, radioChannel, phoneNumber);
	}

	/**
	 * Replaces the active document and synchronizes linked defaults. A preparation
	 * failure retains the previous active document and editor state. Unsaved work
	 * must be saved or explicitly discarded before replacement.
	 *
	 * @param data
	 *            new active document.
	 * @throws RuntimeException when unsaved work or preparation failure prevents replacement.
	 */
	public void setData(AppData data) {
		replaceData(data, false);
	}

	/**
	 * Replaces the document after the caller explicitly approves discarding local
	 * edits and retained recovery work. Issued writes cannot be undone, so they
	 * must settle before the replacement is installed or persistence is rebound.
	 *
	 * @param data new active document.
	 * @throws IllegalStateException when an atomic editor commit is pending.
	 */
	public void discardUnsavedChangesAndSetData(AppData data) {
		replaceData(data, true);
	}

	/**
	 * Installs a prepared document only after replacement has been authorized.
	 *
	 * @param data candidate document.
	 * @param discardUnsavedChanges whether the caller explicitly approved discard.
	 */
	private void replaceData(AppData data, boolean discardUnsavedChanges) {
		replaceData(data, discardUnsavedChanges, IncidentChangeKind.INCIDENT_REPLACED);
	}

	/**
	 * Installs a document and publishes the specified replacement category.
	 *
	 * @param data candidate document.
	 * @param discardUnsavedChanges whether local changes may be discarded.
	 * @param kind replacement notification category.
	 */
	private void replaceData(AppData data, boolean discardUnsavedChanges, IncidentChangeKind kind) {
		if (!SwingUtilities.isEventDispatchThread()) {
			onOwner(() -> {
				replaceData(data, discardUnsavedChanges, kind);
				return null;
			});
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("An atomic editor commit is being persisted.");
		}
		if (discardUnsavedChanges) {
			drainSaves();
		} else {
			requireSavedForReplacement();
		}
		AppData replacement = data == null ? createDefaultData() : data;
		prepareDocument(replacement);
		autosaveTimer.stop();
		this.data = replacement;
		dirty = false;
		activeLinkSource = LinkSource.NONE;
		incidentGeneration++;
		modelRevision++;
		editVersion++;
		bindPersistence();
		publishIncidentChange(kind);
	}

	/**
	 * Rejects replacement without changing the active binding or retained work.
	 *
	 * @throws RuntimeException when persistence failed or local work is unsaved.
	 */
	private void requireSavedForReplacement() {
		PersistenceStatus status = saves.status();
		if (status.failure() != null) {
			throw status.failure();
		}
		if (dirty || status.durability() != PersistenceStatus.Durability.SAVED
				|| !saves.pendingChanges().isEmpty()) {
			throw new IllegalStateException(
					"Unsaved incident work prevents replacement. Save successfully, export recovery data, "
							+ "or explicitly discard local changes before replacing the document.");
		}
	}

	/**
	 * Prepares defaults and linked fields on a candidate without changing active state.
	 *
	 * @param replacement candidate incident document.
	 */
	private void prepareDocument(AppData replacement) {
		AppData previous = this.data;
		LinkSource previousSource = activeLinkSource;
		try {
			this.data = replacement;
			ensureDefaults(replacement);
			activeLinkSource = initialLinkSource(replacement);
			synchronizeLinkedFields(activeLinkSource);
			syncSarTasks();
		} finally {
			this.data = previous;
			activeLinkSource = previousSource;
		}
	}

	/**
	 * Marks the document dirty and schedules autosave.
	 */
	public void markDirty() {
		markDirty(LinkSource.NONE);
	}

	/**
	 * Accounts for a retained editor draft without pretending its incomplete text is
	 * already a committed model change. Autosave will flush all editors before capture.
	 */
	public void markEditorDraftDirty() {
		if (closed || atomicSave) {
			return;
		}
		dirty = true;
		editVersion++;
		saves.markDirty(editVersion);
		autosaveTimer.restart();
	}

	/**
	 * Marks the document dirty, synchronizes linked fields, and schedules autosave.
	 *
	 * @param source
	 *            source tab for linked role values.
	 * @throws IllegalStateException when an atomic save is in progress.
	 */
	public void markDirty(LinkSource source) {
		if (closed) {
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("Wait for the atomic editor commit before editing.");
		}
		if (editorCommitDepth > 0) {
			return;
		}
		recordModelCommit(source);
	}

	/**
	 * Accounts for a committed model change after an editor transaction has changed content.
	 *
	 * @param source authoritative editor for linked fields.
	 * @throws IllegalStateException when an atomic save is in progress.
	 */
	private void recordModelCommit(LinkSource source) {
		if (closed) {
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("Wait for the atomic editor commit before editing.");
		}
		dirty = true;
		modelRevision++;
		editVersion++;
		saves.markDirty(editVersion);
		if (source != LinkSource.NONE) {
			activeLinkSource = source;
		}
		synchronizeLinkedFields(source);
		syncSarTasks();
		syncTCards();
		autosaveTimer.restart();
		publishIncidentChange(IncidentChangeKind.MODEL_COMMITTED);
	}

	/**
	 * Saves the active document immediately.
	 */
	public void save() {
		if (closed) {
			return;
		}
		save(activeLinkSource);
	}

	/**
	 * Reports whether this controller has changes that have not been persisted.
	 *
	 * <p>Closing a controller does not save or discard its data. Callers must inspect
	 * this value and decide whether to save before closing.</p>
	 *
	 * @return true when the active incident has unsaved changes.
	 */
	public boolean hasUnsavedChanges() {
		return dirty;
	}

	/**
	 * Stops autosave, invalidates pending incident callbacks, releases listeners, and
	 * relinquishes an advisory edit lock only while it is still owned. Closing does not save or discard dirty
	 * data; callers should inspect {@link #hasUnsavedChanges()} before closing.
	 *
	 * <p>If draining issued saves fails, the controller remains open and its prior
	 * autosave-timer state is restored so the caller can retry closing. No listeners,
	 * locks, or pending save work are released on that failure.</p>
	 *
	 * <p>This method is safe to call from any thread and is idempotent.</p>
	 */
	@Override
	public void close() {
		if (!SwingUtilities.isEventDispatchThread()) {
			try {
				SwingUtilities.invokeAndWait(this::close);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Interrupted while closing incident controller", exception);
			} catch (InvocationTargetException exception) {
				Throwable cause = exception.getCause();
				if (cause instanceof RuntimeException runtimeException) {
					throw runtimeException;
				}
				if (cause instanceof Error error) {
					throw error;
				}
				throw new IllegalStateException("Unable to close incident controller", cause);
			}
			return;
		}
		if (closed) {
			return;
		}
		boolean autosaveWasRunning = autosaveTimer.isRunning();
		closed = true;
		autosaveTimer.stop();
		try {
			drainSaves();
		} catch (RuntimeException | Error failure) {
			closed = false;
			if (autosaveWasRunning) {
				autosaveTimer.restart();
			}
			throw failure;
		}
		incidentGeneration++;
		synchronized (incidentChangeDeliveryLock) {
			pendingIncidentChange = null;
			incidentChangeDeliveryScheduled = false;
		}
		incidentChangeListeners.clear();
		if (store != null && activeIncidentId != null) {
			workerIo(() -> {
				store.editLocks().ifPresent(locks -> {
				if (locks.isHeldByCaller(activeIncidentId)) {
					locks.unlock(activeIncidentId);
				}
				});
				return null;
			});
		}
		saves.close();
		persistenceWorker.shutdown();
	}

	/**
	 * Applies and saves editor changes atomically while retaining live model identities.
	 * The edit callback must not open dialogs or yield to another Swing event.
	 *
	 * @param edits synchronous editor changes.
	 * @throws RuntimeException when edits or persistence fail, after restoring the model.
	 */
	public void persistEditorChanges(Runnable edits) {
		if (!SwingUtilities.isEventDispatchThread()) {
			onOwner(() -> {
				persistEditorChanges(edits);
				return null;
			});
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("An atomic editor commit is already pending.");
		}
		drainSaves();
		EditorModelSnapshot snapshot = new EditorModelSnapshot();
		snapshot.capture(data);
		boolean previousDirty = dirty;
		long previousRevision = modelRevision;
		long previousEditVersion = editVersion;
		LinkSource previousSource = activeLinkSource;
		boolean pendingAutosave = autosaveTimer.isRunning();
		boolean previousSuppression = suppressChangeNotifications;
		try {
			suppressChangeNotifications = true;
			edits.run();
			markDirty();
			atomicSave = true;
			SaveRequest request = captureSave(activeLinkSource);
			EditorModelSnapshot committed = new EditorModelSnapshot();
			committed.capture(data);
			snapshot.restore();
			dirty = previousDirty;
			modelRevision = previousRevision;
			autosaveTimer.stop();
			saves.submit(request);
			if (saves.status().failure() != null) {
				saves.retry();
			}
			drainSaves();
			if (saves.status().failure() != null) {
				throw saves.status().failure();
			}
			committed.restore();
			modelRevision = previousRevision + 1;
			if (store != null && request instanceof FullDocumentSnapshot full) {
				copyPersistenceMetadata(full.snapshot());
			}
			dirty = false;
			atomicSave = false;
			persistenceStatusChanged(saves.status());
			suppressChangeNotifications = previousSuppression;
		} catch (RuntimeException exception) {
			atomicSave = false;
			suppressChangeNotifications = previousSuppression;
			autosaveTimer.stop();
			snapshot.restore();
			dirty = previousDirty;
			modelRevision = previousRevision;
			editVersion = previousEditVersion;
			bindPersistence();
			activeLinkSource = previousSource;
			if (pendingAutosave) {
				autosaveTimer.restart();
			}
			throw exception;
		}
		publishIncidentChange(IncidentChangeKind.MODEL_COMMITTED);
	}

	/**
	 * Schedules a coalesced live-view notification without asking full editors to
	 * reload. Delivery never occurs synchronously inside a source Swing document
	 * callback, and one failing presentation listener cannot affect persistence or
	 * prevent other listeners from receiving the change.
	 *
	 * @param kind category of committed model change.
	 */
	private void publishIncidentChange(IncidentChangeKind kind) {
		if (closed || suppressChangeNotifications || incidentChangeListeners.isEmpty()) {
			return;
		}
		synchronized (incidentChangeDeliveryLock) {
			pendingIncidentChange = new IncidentChange(captureIncidentBinding(), ++changeSequence, kind);
			if (incidentChangeDeliveryScheduled) {
				return;
			}
			incidentChangeDeliveryScheduled = true;
		}
		SwingUtilities.invokeLater(this::deliverPendingIncidentChange);
	}

	/**
	 * Delivers the latest pending presentation event and isolates listener failures.
	 */
	private void deliverPendingIncidentChange() {
		IncidentChange change;
		synchronized (incidentChangeDeliveryLock) {
			change = pendingIncidentChange;
			pendingIncidentChange = null;
			incidentChangeDeliveryScheduled = false;
		}
		if (closed || change == null || !isCurrent(change.binding())) {
			return;
		}
		for (IncidentChangeListener listener : incidentChangeListeners) {
			try {
				listener.incidentChanged(change);
			} catch (RuntimeException exception) {
				LOGGER.log(Level.WARNING, "Incident change listener failed; continuing delivery", exception);
			}
		}
	}

	/** Captures a model graph without replacing objects held by detached editors. */
	private static class EditorModelSnapshot {
		private final Map<Object, Map<java.lang.reflect.Field, Object>> objects = new java.util.IdentityHashMap<>();
		private final Map<List<?>, List<?>> lists = new java.util.IdentityHashMap<>();
		private final Map<Map<?, ?>, Map<?, ?>> maps = new java.util.IdentityHashMap<>();

		/**
		 * Captures model fields and mutable collection contents before an edit.
		 *
		 * @param value reachable model value.
		 */
		private void capture(Object value) {
			if (value instanceof List<?> list) {
				if (lists.containsKey(list)) {
					return;
				}
				lists.put(list, new ArrayList<>(list));
				list.forEach(this::capture);
			} else if (value instanceof Map<?, ?> map) {
				if (maps.containsKey(map)) {
					return;
				}
				maps.put(map, new LinkedHashMap<>(map));
				map.values().forEach(this::capture);
			} else if (value != null && !(value instanceof Enum<?>)
					&& value.getClass().getPackageName().equals("org.sarmanagement.icsforms.model")
					&& !objects.containsKey(value)) {
				Map<java.lang.reflect.Field, Object> fields = new LinkedHashMap<>();
				objects.put(value, fields);
				for (Class<?> type = value.getClass(); type != null
						&& type.getPackageName().equals("org.sarmanagement.icsforms.model"); type = type.getSuperclass()) {
					for (java.lang.reflect.Field field : type.getDeclaredFields()) {
						if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
							continue;
						}
						try {
							field.setAccessible(true);
							Object current = field.get(value);
							if (!java.lang.reflect.Modifier.isFinal(field.getModifiers())) {
								fields.put(field, current);
							}
							capture(current);
						} catch (IllegalAccessException exception) {
							throw new IllegalStateException("Unable to capture editor state", exception);
						}
					}
				}
			}
		}

		/**
		 * Restores captured field values and original mutable collection identities.
		 *
		 * @throws IllegalStateException when a captured field cannot be restored.
		 */
		@SuppressWarnings({"rawtypes", "unchecked"})
		private void restore() {
			for (var object : objects.entrySet()) {
				for (var field : object.getValue().entrySet()) {
					try {
						field.getKey().set(object.getKey(), field.getValue());
					} catch (IllegalAccessException exception) {
						throw new IllegalStateException("Unable to restore editor state", exception);
					}
				}
			}
			for (var entry : lists.entrySet()) {
				if (!entry.getKey().equals(entry.getValue())) {
					List original = entry.getKey();
					original.clear();
					original.addAll(entry.getValue());
				}
			}
			for (var entry : maps.entrySet()) {
				if (!entry.getKey().equals(entry.getValue())) {
					Map original = entry.getKey();
					original.clear();
					original.putAll(entry.getValue());
				}
			}
		}
	}

	/**
	 * Saves the active document immediately using the current authoritative
	 * linked-field source and cancels any pending autosave after success.
	 *
	 * @param source
	 *            source tab for linked role values.
	 * @throws RuntimeException when persistence fails, retaining unsaved edits.
	 */
	public void save(LinkSource source) {
		onOwner(() -> {
			if (closed) {
				return null;
			}
			if (atomicSave) {
				throw new IllegalStateException("An atomic editor commit is pending.");
			}
			try {
				SaveRequest request = captureSave(source);
				autosaveTimer.stop();
				saves.submit(request);
				if (saves.status().failure() != null) {
					saves.retry();
				}
				drainSaves();
				if (saves.status().failure() != null) {
					throw saves.status().failure();
				}
			} catch (RuntimeException failure) {
				dirty = true;
				autosaveTimer.stop();
				throw failure;
			}
			return null;
		});
	}

	/**
	 * Exports the active incident to a different location without changing its
	 * identity. Legacy controllers write a separate workspace file.
	 *
	 * @param path
	 *            destination file path.
	 */
	public void saveAs(Path path) {
		saveAs(path, activeLinkSource);
	}

	/**
	 * Exports the active incident using the current authoritative linked-field
	 * source without changing the active incident.
	 *
	 * @param path
	 *            destination file path.
	 * @param source
	 *            source tab for linked role values.
	 */
	public void saveAs(Path path, LinkSource source) {
		if (store == null) {
			exportUnsavedIncident(path, source);
		} else {
			exportIncident(path, source);
		}
	}

	/**
	 * Exports the current incident as a portable JSON file without changing the active incident.
	 *
	 * @param path destination file.
	 * @param source authoritative linked-field source.
	 */
	public void exportIncident(Path path, LinkSource source) {
		save(source);
		IncidentId id = activeIncidentId;
		workerIo(() -> {
			store.exportFile(id, path);
			return null;
		});
	}

	/**
	 * Writes current unsaved editor content independently of backend availability.
	 * Export does not mark that content durable in its incident store.
	 *
	 * @param path recovery destination.
	 * @param source authoritative linked-field source.
	 */
	public void exportUnsavedIncident(Path path, LinkSource source) {
		onOwner(() -> {
			AppData snapshot = captureSave(source).snapshot();
			IdentityMigration.migrate(snapshot);
			workerIo(() -> {
				new LocalRepository(path).save(snapshot);
				return null;
			});
			return null;
		});
	}

	/**
	 * Imports a JSON file and activates the imported incident if it contains one.
	 *
	 * @param path source file.
	 * @return whether an incident was imported.
	 * @throws ImportValidationException
	 *             when the external document is invalid.
	 */
	public boolean importIncident(Path path) {
		lastImportProblems = List.of();
		if (store == null) {
			if (path == null) {
				return false;
			}
			FileIncidentStore.ImportResult result = workerIo(() -> FileIncidentStore.readImport(path));
			setData(result.data());
			lastImportProblems = result.problems();
			return true;
		}
		IncidentId imported = workerIo(() -> store.importFile(path)).orElse(null);
		if (imported == null) {
			return false;
		}
		open(imported);
		return true;
	}

	/**
	 * Returns warnings from the most recent import, including for legacy controllers.
	 *
	 * @return immutable validation problems from a successful import.
	 */
	public List<ImportValidationException.Problem> getLastImportProblems() {
		return store == null ? lastImportProblems : store.getLastImportProblems();
	}

	/**
	 * Creates and activates an independent copy of the in-memory incident,
	 * including unsaved edits. The original is not saved or replaced.
	 *
	 * @return identifier of the duplicate.
	 */
	public IncidentId duplicateIncident() {
		if (!SwingUtilities.isEventDispatchThread()) {
			return onOwner(this::duplicateIncident);
		}
		if (!flushingEditors) {
			flushingEditors = true;
			try {
				beforePlanReuse.run();
			} finally {
				flushingEditors = false;
			}
		}
		AppData copy;
		try {
			copy = INCIDENT_COPIER.readValue(INCIDENT_COPIER.writeValueAsBytes(data), AppData.class);
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot duplicate incident data", exception);
		}
		IdentityMigration.remint(copy);
		copy.setIncidentId(IncidentId.newId().value());
		copy.setCreatedAt(null);
		copy.setUpdatedAt(null);
		copy.setOriginNodeId(null);
		IncidentId duplicate = workerIo(() -> store.create(copy));
		activateCreatedIncident(duplicate, copy, true);
		return duplicate;
	}

	/**
	 * Opens a saved incident only after issued writes drain and the active document
	 * is saved. Failed or incomplete saves and failed loads retain local work.
	 *
	 * @param incidentId identifier to open.
	 * @throws RuntimeException when unsaved work or a load failure prevents opening.
	 */
	public void open(IncidentId incidentId) {
		open(incidentId, false);
	}

	/**
	 * Loads a candidate without discarding local work until replacement succeeds.
	 *
	 * @param incidentId identifier to open.
	 * @param discardUnsavedChanges whether the caller explicitly approved recovery.
	 */
	private void open(IncidentId incidentId, boolean discardUnsavedChanges) {
		if (!SwingUtilities.isEventDispatchThread()) {
			onOwner(() -> {
				open(incidentId, discardUnsavedChanges);
				return null;
			});
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("An atomic editor commit is pending.");
		}
		drainSaves();
		if (!discardUnsavedChanges) {
			requireSavedForReplacement();
		}
		IncidentId previousId = activeIncidentId;
		boolean acquired = claimEditLock(incidentId);
		StoredIncident loaded;
		try {
			loaded = workerIo(() -> store.loadSnapshot(incidentId));
			replaceData(loaded.data(), discardUnsavedChanges);
		} catch (RuntimeException exception) {
			if (acquired) {
				releaseFailedSwitchLock(incidentId, exception);
			}
			throw exception;
		}
		autosaveTimer.stop();
		activeIncidentId = incidentId;
		storedRevision = loaded.revision();
		bindPersistence();
		releasePreviousLock(previousId);
	}

	/**
	 * Explicitly replaces the active document from its store between editor callbacks.
	 * The caller must have explicitly approved discarding local changes. A failed
	 * load refreshes the retained document rather than discarding its drafts.
	 */
	public void replaceActiveDocumentFromStore() {
		replaceActiveDocumentFromStore(activeIncidentId);
	}

	/**
	 * Restores an explicitly chosen stored incident after a failed multi-step switch.
	 * The caller explicitly authorizes discarding the current document's local work.
	 *
	 * @param incidentId stored identity to restore.
	 */
	public void replaceActiveDocumentFromStore(IncidentId incidentId) {
		onOwner(() -> {
			withPlanReuseEditors(() -> open(incidentId, true));
			return null;
		});
	}

	/** Releases the configured store on a worker after this controller has drained saves. */
	public void closeStore() {
		if (store == null) {
			return;
		}
		java.util.concurrent.CompletableFuture<Void> release =
				java.util.concurrent.CompletableFuture.runAsync(store::close);
		onOwner(() -> {
			awaitOwner(done -> release.whenComplete((ignored, failure) -> SwingUtilities.invokeLater(done)));
			if (release.isCompletedExceptionally()) {
				release.join();
			}
			return null;
		});
	}

	/**
	 * Releases the prior advisory lock only after an incident switch succeeds.
	 *
	 * @param previousId formerly active incident identifier.
	 */
	private void releasePreviousLock(IncidentId previousId) {
		if (previousId != null && !previousId.equals(activeIncidentId)) {
			workerIo(() -> {
				store.editLocks().ifPresent(locks -> locks.unlock(previousId));
				return null;
			});
		}
	}

	/**
	 * Acquires an advisory lock when offered; lock-less stores remain editable.
	 *
	 * @param incidentId identifier to edit.
	 * @return whether this call acquired a new advisory lock.
	 * @throws StoreConflictException when another editor already owns an advisory lock.
	 */
	private boolean claimEditLock(IncidentId incidentId) {
		if (store != null && incidentId != null) {
			return workerIo(() -> store.editLocks().map(locks -> {
				boolean alreadyOwned = locks.isHeldByCaller(incidentId);
				if (locks.isLockedElsewhere(incidentId) || !locks.lock(incidentId)) {
					throw new StoreLockConflictException("Incident is open in another window: " + incidentId.value());
				}
				return !alreadyOwned;
			}).orElse(false));
		}
		return false;
	}

	/**
	 * Releases only the candidate incident's resource after a failed switch.
	 *
	 * @param incidentId candidate incident.
	 * @param failure original failure, retaining any cleanup failure as suppressed.
	 */
	private void releaseFailedSwitchLock(IncidentId incidentId, RuntimeException failure) {
		try {
			workerIo(() -> {
				store.editLocks().ifPresent(locks -> locks.unlock(incidentId));
				return null;
			});
		} catch (RuntimeException cleanupFailure) {
			failure.addSuppressed(cleanupFailure);
		}
	}

	/**
	 * Activates caller-owned newly created content only after acquiring its resources.
	 *
	 * @param incidentId created identity.
	 * @param created newly persisted document.
	 * @param discardUnsavedChanges whether the original work is preserved in a duplicate.
	 */
	private void activateCreatedIncident(IncidentId incidentId, AppData created, boolean discardUnsavedChanges) {
		RevisionToken revision;
		boolean acquired = claimEditLock(incidentId);
		try {
			revision = store.revisionToken(created);
			replaceData(created, discardUnsavedChanges);
		} catch (RuntimeException failure) {
			if (acquired) {
				releaseFailedSwitchLock(incidentId, failure);
			}
			throw failure;
		}
		IncidentId previousId = activeIncidentId;
		autosaveTimer.stop();
		activeIncidentId = incidentId;
		storedRevision = revision;
		bindPersistence();
		releasePreviousLock(previousId);
	}

	/**
	 * Imports an external document with strict validation before replacing the active
	 * data, including when using a legacy controller.
	 *
	 * @param path
	 *            source file path.
	 * @throws ImportValidationException
	 *             when the external document is invalid.
	 */
	public void open(Path path) {
		importIncident(path);
	}

	/**
	 * Creates a fresh pre-operational SAR incident.
	 */
	public void newDocument() {
		newDocument(org.sarmanagement.icsforms.model.IapPhase.PRE_OP,
				org.sarmanagement.icsforms.model.IncidentMode.SAR);
	}

	/**
	 * Creates a new incident with the chosen phase and mode.
	 *
	 * @param phase initial IAP phase.
	 * @param mode incident mode.
	 */
	public void newDocument(org.sarmanagement.icsforms.model.IapPhase phase,
			org.sarmanagement.icsforms.model.IncidentMode mode) {
		newDocument(phase, mode, created -> {
		});
	}

	/**
	 * Creates an incident with defaults and applies preferences before persisting it.
	 *
	 * @param phase initial IAP phase.
	 * @param mode incident mode.
	 * @param preferences settings to apply only to the new document.
	 */
	public void newDocument(org.sarmanagement.icsforms.model.IapPhase phase,
			org.sarmanagement.icsforms.model.IncidentMode mode,
			java.util.function.Consumer<AppData> preferences) {
		AppData created = createDefaultData();
		created.setIapPhase(phase);
		created.setIncidentMode(mode);
		preferences.accept(created);
		createNewIncident(created);
	}

	/**
	 * Creates and activates an incident after applying its startup preferences.
	 *
	 * @param created new incident with its phase, mode, and preferences configured.
	 * @throws RuntimeException when unsaved work prevents replacement or creation fails.
	 */
	public void createNewIncident(AppData created) {
		if (!SwingUtilities.isEventDispatchThread()) {
			onOwner(() -> {
				createNewIncident(created);
				return null;
			});
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("An atomic editor commit is pending.");
		}
		requireSavedForReplacement();
		prepareDocument(created);
		if (store != null) {
			AppData detached = FullDocumentSnapshot.detach(created);
			IncidentId id = workerIo(() -> store.create(detached));
			activateCreatedIncident(id, detached, false);
		} else {
			setData(created);
			markDirty();
		}
	}

	/**
	 * Advances the current incident workspace to a new subsequent operational
	 * period.
	 *
	 * <p>
	 * The organizational chart and ICS 201 initial-response record are preserved as
	 * historical context. Operational-period forms are cleared so the new period
	 * starts fresh. See
	 * {@link org.sarmanagement.icsforms.model.AppData#advanceToNewOperationalPeriod()}
	 * for the full list of fields that are reset.
	 * </p>
	 *
	 * @throws RuntimeException when unsaved work prevents advancing the period.
	 */
	public void newOperationalPeriod() {
		newOperationalPeriod(false);
	}

	/**
	 * Advances the period with an explicit choice to carry communications data forward.
	 *
	 * @param bringForwardCommunicationsPlan whether to deep-copy ICS 205 channels and instructions.
	 * @throws RuntimeException when unsaved work prevents advancing the period.
	 */
	public void newOperationalPeriod(boolean bringForwardCommunicationsPlan) {
		newOperationalPeriod(bringForwardCommunicationsPlan, false);
	}

	/**
	 * Advances the active incident, optionally promoting a validated planned ICS 215 worksheet.
	 *
	 * @param bringForwardCommunicationsPlan whether to carry forward ICS 205 data.
	 * @param promotePlannedIcs215 true to apply the next worksheet's target dates.
	 * @throws RuntimeException when unsaved work prevents advancing the period.
	 */
	public void newOperationalPeriod(boolean bringForwardCommunicationsPlan, boolean promotePlannedIcs215) {
		if (!SwingUtilities.isEventDispatchThread()) {
			onOwner(() -> {
				newOperationalPeriod(bringForwardCommunicationsPlan, promotePlannedIcs215);
				return null;
			});
			return;
		}
		if (atomicSave) {
			throw new IllegalStateException("An atomic editor commit is pending.");
		}
		drainSaves();
		requireSavedForReplacement();
		data.advanceToNewOperationalPeriod(bringForwardCommunicationsPlan, promotePlannedIcs215);
		ensureDefaults(data);
		activeLinkSource = initialLinkSource(data);
		synchronizeLinkedFields(activeLinkSource);
		syncSarTasks();
		dirty = true;
		activeLinkSource = LinkSource.NONE;
		autosaveTimer.restart();
		incidentGeneration++;
		modelRevision++;
		editVersion++;
		bindPersistence();
		saves.markDirty(editVersion);
		publishIncidentChange(IncidentChangeKind.OPERATIONAL_PERIOD_CHANGED);
	}

	/**
	 * Validates the active document.
	 *
	 * @return validation messages.
	 */
	public List<ValidationMessage> validate() {
		return validate(activeLinkSource);
	}

	/**
	 * Validates the active document using the current authoritative linked-field
	 * source.
	 *
	 * @param source
	 *            source tab for linked role values.
	 * @return validation messages.
	 */
	public List<ValidationMessage> validate(LinkSource source) {
		synchronizeLinkedFields(source);
		syncSarTasks();
		return validator.validate(data);
	}

	/**
	 * Exports one supported form to PDF after validation.
	 *
	 * @param formKey
	 *            form identifier.
	 * @param outputDirectory
	 *            destination directory.
	 * @return created file path.
	 * @throws IOException
	 *             when export fails.
	 */
	public Path exportSelected(String formKey, Path outputDirectory) throws IOException {
		return exportSelected(formKey, outputDirectory, activeLinkSource);
	}

	/**
	 * Exports one supported form to PDF after validation.
	 *
	 * @param formKey
	 *            form identifier.
	 * @param outputDirectory
	 *            destination directory.
	 * @param source
	 *            source tab for linked role values.
	 * @return created file path.
	 * @throws IOException
	 *             when export fails.
	 */
	public Path exportSelected(String formKey, Path outputDirectory, LinkSource source) throws IOException {
		AppData snapshot = exportSnapshot(source);
		return exportIo(() -> exportService.exportSelected(formKey, snapshot, outputDirectory));
	}

	/**
	 * Exports all supported forms to PDF after validation.
	 *
	 * @param outputDirectory
	 *            destination directory.
	 * @return created file paths.
	 * @throws IOException
	 *             when export fails.
	 */
	public java.util.Map<String, Path> exportAll(Path outputDirectory) throws IOException {
		return exportAll(outputDirectory, activeLinkSource);
	}

	/**
	 * Exports all supported forms to PDF after validation.
	 *
	 * @param outputDirectory
	 *            destination directory.
	 * @param source
	 *            source tab for linked role values.
	 * @return created file paths.
	 * @throws IOException
	 *             when export fails.
	 */
	public java.util.Map<String, Path> exportAll(Path outputDirectory, LinkSource source) throws IOException {
		AppData snapshot = exportSnapshot(source);
		return exportIo(() -> exportService.exportAll(snapshot, outputDirectory));
	}

	/**
	 * Exports all supported forms merged into a single IAP bundle PDF.
	 *
	 * @param outputDirectory
	 *            destination directory.
	 * @param source
	 *            source tab for linked role values.
	 * @return path of the merged IAP bundle PDF.
	 * @throws IOException
	 *             when export or merge fails.
	 */
	public Path exportIapBundle(Path outputDirectory, LinkSource source) throws IOException {
		AppData snapshot = exportSnapshot(source);
		return exportIo(() -> exportService.exportIapBundle(snapshot, outputDirectory));
	}

	/**
	 * Lists renderer keys available for explicit PDF export.
	 *
	 * @return registered form keys
	 */
	public List<String> exportableFormKeys() {
		return exportService.formKeys();
	}

	/**
	 * Stages all selected forms before publishing them with legacy layout preferences.
	 *
	 * @param formKeys selected renderer keys, or null for no forms
	 * @param outputDirectory destination directory
	 * @param source authoritative linked-field source
	 * @return created files by renderer key
	 * @throws IOException when rendering fails
	 */
	public java.util.Map<String, Path> exportSelectedForms(List<String> formKeys, Path outputDirectory,
			LinkSource source) throws IOException {
		AppData snapshot = exportSnapshot(source);
		List<String> supported = formKeys == null ? List.of()
				: formKeys.stream().distinct().filter(exportService::supports).toList();
		return supported.isEmpty() ? new LinkedHashMap<>()
				: exportIo(() -> exportService.exportForms(supported, snapshot, outputDirectory));
	}

	/**
	 * Exports a selected bundle using legacy incident layout preferences.
	 *
	 * @param formKeys selected renderer keys, or null/empty for default forms
	 * @param outputDirectory destination directory
	 * @param source authoritative linked-field source
	 * @return merged bundle file
	 * @throws IOException when rendering or merging fails
	 */
	public Path exportSelectedIapBundle(List<String> formKeys, Path outputDirectory, LinkSource source)
			throws IOException {
		AppData snapshot = exportSnapshot(source);
		return exportIo(() -> exportService.exportIapBundle(snapshot, outputDirectory, formKeys));
	}

	/**
	 * Stages all selected individual PDFs with print-time orientation on an isolated snapshot.
	 *
	 * @param formKeys selected renderer keys, or null for no forms
	 * @param outputDirectory destination directory
	 * @param source authoritative linked-field source
	 * @param portrait true for portrait ICS 233 pages, false for landscape
	 * @return created files by renderer key
	 * @throws IOException when copying or rendering fails
	 */
	public java.util.Map<String, Path> exportSelectedForms(List<String> formKeys, Path outputDirectory,
			LinkSource source, boolean portrait) throws IOException {
		AppData exportData = createPrintSnapshot(source, portrait);
		List<String> supported = formKeys == null ? List.of()
				: formKeys.stream().distinct().filter(exportService::supports).toList();
		return supported.isEmpty() ? new LinkedHashMap<>()
				: exportIo(() -> exportService.exportForms(supported, exportData, outputDirectory));
	}

	/**
	 * Exports selected PDFs with independent, non-persistent form orientations.
	 *
	 * @param formKeys selected renderer keys, or null for no forms
	 * @param outputDirectory destination directory
	 * @param source authoritative linked-field source
	 * @param ics205Orientation ICS 205 media and content orientation
	 * @param ics233Orientation ICS 233 and adapted clue-log orientation
	 * @return published PDFs by form key
	 * @throws IOException when copying or exporting fails
	 */
	public java.util.Map<String, Path> exportSelectedForms(List<String> formKeys, Path outputDirectory,
			LinkSource source, PdfOrientation ics205Orientation, PdfOrientation ics233Orientation) throws IOException {
		return exportSelectedForms(formKeys, outputDirectory, source, ics205Orientation, ics233Orientation, false);
	}

	/**
	 * Exports selected forms using the explicitly selected active- or next-period ICS 215 worksheet.
	 *
	 * @param formKeys selected renderer keys.
	 * @param outputDirectory destination directory.
	 * @param source authoritative linked-field source.
	 * @param ics205Orientation ICS 205 media and content orientation.
	 * @param ics233Orientation ICS 233 and adapted clue-log orientation.
	 * @param ics215NextPeriod true to select the planned worksheet.
	 * @return published PDFs by form key.
	 * @throws IOException when copying or exporting fails.
	 */
	public java.util.Map<String, Path> exportSelectedForms(List<String> formKeys, Path outputDirectory,
			LinkSource source, PdfOrientation ics205Orientation, PdfOrientation ics233Orientation,
			boolean ics215NextPeriod) throws IOException {
		java.util.Objects.requireNonNull(ics205Orientation, "ics205Orientation");
		java.util.Objects.requireNonNull(ics233Orientation, "ics233Orientation");
		AppData snapshot = createPrintSnapshot(source, ics233Orientation == PdfOrientation.PORTRAIT);
		snapshot.setIcs215ExportNextPeriod(ics215NextPeriod);
		List<String> supported = formKeys == null ? List.of()
				: formKeys.stream().distinct().filter(exportService::supports).toList();
		return supported.isEmpty() ? new LinkedHashMap<>()
				: exportIo(() -> exportService.exportForms(supported, snapshot, outputDirectory,
						ics205Orientation, ics233Orientation));
	}

	/**
	 * Returns the inclusion or failure summary of the most recent PDF bundle.
	 *
	 * @return user-facing PDF bundle export summary.
	 */
	public String getLastPdfBundleSummary() {
		return exportService.getLastBundleSummary();
	}

	/**
	 * Exports a selected bundle without persisting orientation or assigned PDF page numbers.
	 *
	 * @param formKeys selected renderer keys, or null/empty for standard default forms
	 * @param outputDirectory destination directory
	 * @param source authoritative linked-field source
	 * @param portrait true for portrait ICS 233 pages, false for landscape
	 * @return merged bundle file
	 * @throws IOException when copying, rendering, or merging fails
	 */
	public Path exportSelectedIapBundle(List<String> formKeys, Path outputDirectory, LinkSource source,
			boolean portrait) throws IOException {
		return exportSelectedIapBundle(formKeys, outputDirectory, source, portrait, false);
	}

	/**
	 * Exports a selected bundle with explicit, non-persistent ICS 205 orientation.
	 *
	 * @param formKeys selected renderer keys.
	 * @param outputDirectory destination directory.
	 * @param source authoritative linked-field source.
	 * @param portrait true for portrait ICS 233 pages.
	 * @param ics205NativeLandscape true to retain native landscape radio-plan sheets.
	 * @return merged bundle file.
	 * @throws IOException when copying, rendering or merging fails.
	 */
	public Path exportSelectedIapBundle(List<String> formKeys, Path outputDirectory, LinkSource source,
			boolean portrait, boolean ics205NativeLandscape) throws IOException {
		AppData snapshot = createPrintSnapshot(source, portrait);
		return exportIo(() -> exportService.exportIapBundle(snapshot, outputDirectory, formKeys,
				ics205NativeLandscape));
	}

	/**
	 * Exports a bundle with independent orientations on an isolated incident snapshot.
	 *
	 * @param formKeys selected keys, or null/empty for defaults
	 * @param outputDirectory destination directory
	 * @param source authoritative linked-field source
	 * @param ics205Orientation ICS 205 media and content orientation
	 * @param ics233Orientation ICS 233 and adapted clue-log orientation
	 * @return published bundle PDF
	 * @throws IOException when copying, rendering, or merging fails
	 */
	public Path exportSelectedIapBundle(List<String> formKeys, Path outputDirectory, LinkSource source,
			PdfOrientation ics205Orientation, PdfOrientation ics233Orientation) throws IOException {
		return exportSelectedIapBundle(formKeys, outputDirectory, source, ics205Orientation, ics233Orientation,
				false);
	}

	/**
	 * Exports a bundle with a specific ICS 215 worksheet period.
	 *
	 * @param formKeys selected keys, or null/empty for defaults.
	 * @param outputDirectory destination directory.
	 * @param source authoritative linked-field source.
	 * @param ics205Orientation ICS 205 media and content orientation.
	 * @param ics233Orientation ICS 233 and adapted clue-log orientation.
	 * @param ics215NextPeriod true to select the planned worksheet.
	 * @return published bundle PDF.
	 * @throws IOException when copying, rendering, or merging fails.
	 */
	public Path exportSelectedIapBundle(List<String> formKeys, Path outputDirectory, LinkSource source,
			PdfOrientation ics205Orientation, PdfOrientation ics233Orientation, boolean ics215NextPeriod)
			throws IOException {
		java.util.Objects.requireNonNull(ics205Orientation, "ics205Orientation");
		java.util.Objects.requireNonNull(ics233Orientation, "ics233Orientation");
		AppData snapshot = createPrintSnapshot(source, ics233Orientation == PdfOrientation.PORTRAIT);
		snapshot.setIcs215ExportNextPeriod(ics215NextPeriod);
		return exportIo(() -> exportService.exportIapBundle(snapshot, outputDirectory, formKeys,
				ics205Orientation, ics233Orientation));
	}

	/**
	 * Synchronizes incident content and copies it before applying non-persistent print options.
	 *
	 * @param source authoritative linked-field source
	 * @param portrait print-time ICS 233 orientation
	 * @return independent export document with standard clue defaults
	 * @throws IOException when the incident cannot be copied
	 */
	private AppData createPrintSnapshot(LinkSource source, boolean portrait) throws IOException {
		AppData snapshot = exportSnapshot(source);
		snapshot.setIcs233Portrait(portrait);
		snapshot.setClueLogIcs233Enabled(false);
		return snapshot;
	}

	/**
	 * Captures flushed editor data on Swing before handing it to an export worker.
	 *
	 * @param source authoritative linked-field source.
	 * @return detached export document.
	 */
	private AppData exportSnapshot(LinkSource source) {
		return onOwner(() -> {
			return captureSave(source).snapshot();
		});
	}

	/**
	 * Preserves checked export errors while performing all rendering and file IO off Swing.
	 *
	 * @param operation detached export operation.
	 * @param <T> export result type.
	 * @return export result.
	 * @throws IOException when rendering or publishing fails.
	 */
	private <T> T exportIo(java.util.concurrent.Callable<T> operation) throws IOException {
		try {
			return workerIo(operation);
		} catch (IllegalStateException failure) {
			if (failure.getCause() instanceof IOException io) {
				throw io;
			}
			throw failure;
		}
	}

	/**
	 * Synchronizes shared org-chart-linked fields across the shared tab, org chart,
	 * ICS 202, and ICS 204.
	 *
	 * @param source
	 *            source tab for linked role values.
	 */
	public void synchronizeLinkedFields(LinkSource source) {
		if (source == LinkSource.NONE && activeLinkSource != LinkSource.NONE) {
			source = activeLinkSource;
		}
		IncidentContext context = data.getIncidentContext();
		Ics201Form form201 = data.getForm201();
		org.sarmanagement.icsforms.model.Ics202Form form202 = data.getForm202();
		Ics204Form form204 = data.getForm204();
		OrganizationalChart organizationalChart = data.getOrganizationalChart();
		if (context == null || form201 == null || form202 == null || form204 == null || organizationalChart == null) {
			return;
		}

		String preparerName = safe(context.getCurrentUser());
		String preparerTitle = safe(context.getCurrentUserPositionTitle());
		form201.setIncidentName(safe(context.getIncidentName()));

		List<String> incidentCommanders = linkedIncidentCommanders(source, form202, organizationalChart);
		if (source == LinkSource.SHARED && matchesIncidentCommanderRole(preparerTitle) && !preparerName.isBlank()) {
			incidentCommanders = incidentCommanders.isEmpty()
					? new ArrayList<>(List.of(preparerName))
					: withAddedUnique(incidentCommanders, preparerName);
		}
		organizationalChart.setIncidentCommanders(incidentCommanders);
		form202.setApprovedByIncidentCommanderName(joinNames(incidentCommanders));

		String operationsSectionChiefName = linkedOperationsSectionChief(source, form204, organizationalChart);
		if (source == LinkSource.SHARED && matchesOperationsSectionChiefRole(preparerTitle)
				&& !preparerName.isBlank()) {
			operationsSectionChiefName = preparerName;
		}
		operationsSectionChiefName = safe(operationsSectionChiefName);
		organizationalChart.setOperationsSectionChiefName(operationsSectionChiefName);
		form204.setOperationsSectionChiefName(operationsSectionChiefName);

		// Sync ops section chief contact from org chart → form 204 when org chart is
		// authoritative.
		String opsContact = safe(organizationalChart.getOperationsSectionChiefRadio()).isBlank()
				? safe(organizationalChart.getOperationsSectionChiefPhone())
				: safe(organizationalChart.getOperationsSectionChiefRadio());
		if (!opsContact.isBlank()
				&& (safe(form204.getOperationsSectionChiefContact()).isBlank() || source == LinkSource.ORG_CHART)) {
			form204.setOperationsSectionChiefContact(opsContact);
		}

		if (source == LinkSource.SHARED && matchesPlanningSectionChiefRole(preparerTitle) && !preparerName.isBlank()) {
			organizationalChart.setPlanningSectionChiefName(preparerName);
		}
		if (source == LinkSource.SHARED && matchesLogisticsSectionChiefRole(preparerTitle) && !preparerName.isBlank()) {
			organizationalChart.setLogisticsSectionChiefName(preparerName);
		}
		if (source == LinkSource.SHARED && matchesFinanceAdminSectionChiefRole(preparerTitle)
				&& !preparerName.isBlank()) {
			organizationalChart.setFinanceAdminSectionChiefName(preparerName);
		}
		if (source == LinkSource.SHARED && matchesDocumentationUnitLeaderRole(preparerTitle)
				&& !preparerName.isBlank()) {
			organizationalChart.setDocumentationUnitLeaderName(preparerName);
		}
		if (source == LinkSource.SHARED && matchesSafetyOfficerRole(preparerTitle) && !preparerName.isBlank()) {
			organizationalChart.setSafetyOfficerName(preparerName);
		}

		if (!preparerName.isBlank() || !preparerTitle.isBlank() || source == LinkSource.SHARED) {
			form202.setPreparedByName(preparerName);
			form202.setPreparedByPositionTitle(preparerTitle);
			form204.setPreparedByName(preparerName);
			form204.setPreparedByPositionTitle(preparerTitle);
		}
	}

	/**
	 * Converts an instant to UTC local date/time for storage.
	 *
	 * @param value
	 *            source date.
	 * @return converted local date/time.
	 */
	public static LocalDateTime toLocalDateTime(Date value) {
		return value == null ? null : LocalDateTime.ofInstant(value.toInstant(), ZoneOffset.UTC);
	}

	/**
	 * Converts a UTC local date/time to an instant date for UI display.
	 *
	 * @param value
	 *            source local date/time.
	 * @return converted date.
	 */
	public static Date toDate(LocalDateTime value) {
		return value == null ? Date.from(UtcTimestamp.nowInstant())
				: Date.from(value.atOffset(ZoneOffset.UTC).toInstant());
	}

	/**
	 * Returns whether the document has unsaved edits.
	 *
	 * @return {@code true} when unsaved edits exist.
	 */
	public boolean isDirty() {
		return dirty;
	}

	/**
	 * Returns the current incident mode (SAR or Generic).
	 *
	 * @return incident mode.
	 */
	public org.sarmanagement.icsforms.model.IncidentMode getIncidentMode() {
		return data.getIncidentMode();
	}

	/**
	 * Sets the incident mode and marks the document dirty.
	 *
	 * @param mode
	 *            incident mode.
	 */
	public void setIncidentMode(org.sarmanagement.icsforms.model.IncidentMode mode) {
		data.setIncidentMode(mode);
		markDirty();
	}

	/**
	 * Returns the current IAP preparation phase.
	 *
	 * @return IAP phase.
	 */
	public org.sarmanagement.icsforms.model.IapPhase getIapPhase() {
		return data.getIapPhase();
	}

	/**
	 * Sets the IAP preparation phase and marks the document dirty.
	 *
	 * @param phase
	 *            IAP phase.
	 */
	public void setIapPhase(org.sarmanagement.icsforms.model.IapPhase phase) {
		data.setIapPhase(phase);
		markDirty();
	}

	/**
	 * Sets the operator-selected position in the IAP planning cycle.
	 *
	 * @param stage explicit planning-cycle stage.
	 */
	public void setIapPlanningStage(org.sarmanagement.icsforms.model.IapPlanningStage stage) {
		data.setIapPlanningStage(stage);
		markDirty();
	}

	/**
	 * Records the Incident Commander's approval of the current ordered objectives.
	 *
	 * @param approver approving Incident Commander.
	 * @param signature optional typed signature.
	 * @param approvedAt approval time.
	 */
	public void approveCurrentObjectives(String approver, String signature, LocalDateTime approvedAt) {
		data.getForm202().recordObjectiveApproval(approver, signature, approvedAt);
		markDirty();
	}

	/**
	 * Applies Communications Unit operational guidance and an explicit radio-check
	 * assertion to one stable channel, rejecting stale same-field edits.
	 *
	 * @param channelId stable channel identity.
	 * @param expected detached baseline used to detect concurrent focused edits.
	 * @param coverageGuidance operator-entered coverage guidance.
	 * @param relayGuidance operator-entered relay guidance.
	 * @param checkStatus explicit check result.
	 * @param checkedBy person recording the result.
	 * @param checkedAt result time, or null for not recorded.
	 * @param checkNotes operator-entered check notes.
	 * @throws IllegalStateException when the channel disappeared, is ambiguous, or
	 *             changed since it was loaded.
	 * @throws IllegalArgumentException when a recorded result lacks checker or time.
	 */
	public void updateRadioChannelOperations(String channelId,
			org.sarmanagement.icsforms.model.RadioChannel expected, String coverageGuidance, String relayGuidance,
			org.sarmanagement.icsforms.model.RadioCheckStatus checkStatus, String checkedBy, LocalDateTime checkedAt,
			String checkNotes) {
		List<org.sarmanagement.icsforms.model.RadioChannel> matches = data.getForm205().getChannels().stream()
				.filter(channel -> channelId != null && channelId.equals(channel.getChannelId())).toList();
		if (matches.size() != 1) {
			throw new IllegalStateException("The selected channel is missing or has an ambiguous identity.");
		}
		org.sarmanagement.icsforms.model.RadioChannel current = matches.get(0);
		if (expected == null || !sameRadioOperations(current, expected)) {
			throw new IllegalStateException("This channel changed in another view. Reload it before saving.");
		}
		org.sarmanagement.icsforms.model.RadioCheckStatus status = checkStatus == null
				? org.sarmanagement.icsforms.model.RadioCheckStatus.NOT_RECORDED : checkStatus;
		if (status != org.sarmanagement.icsforms.model.RadioCheckStatus.NOT_RECORDED
				&& (checkedBy == null || checkedBy.isBlank() || checkedAt == null)) {
			throw new IllegalArgumentException("Recorded radio checks require a checker and time.");
		}
		current.setCoverageGuidance(coverageGuidance);
		current.setRelayGuidance(relayGuidance);
		current.setRadioCheckStatus(status);
		current.setRadioCheckedBy(status == org.sarmanagement.icsforms.model.RadioCheckStatus.NOT_RECORDED
				? "" : checkedBy.trim());
		current.setRadioCheckedAt(status == org.sarmanagement.icsforms.model.RadioCheckStatus.NOT_RECORDED
				? null : checkedAt);
		current.setRadioCheckNotes(checkNotes);
		markDirty();
	}

	/**
	 * Persists an explicit channel check and one ordinary ICP activity as a single edit.
	 * All dialogs must finish before calling this method; unrelated live edits are retained.
	 *
	 * @param binding incident and operational-period identity captured before editing
	 * @param channelId stable channel identity
	 * @param expected detached focused channel baseline
	 * @param status explicit recorded check result
	 * @param checkedBy person recording the check
	 * @param checkedAt check time
	 * @param checkNotes check notes
	 * @param log selected ICP destination, possibly a new detached log
	 * @param entry accepted detached activity with its selected stable assignment identity
	 * @throws IllegalStateException when the binding, channel, or assignment is stale
	 * @throws IllegalArgumentException when the entry or recorded check is invalid
	 * @throws RuntimeException when persistence fails, after restoring live identities and dirty state
	 */
	public void commitRadioCheckWithActivity(IncidentBinding binding, String channelId,
			org.sarmanagement.icsforms.model.RadioChannel expected,
			org.sarmanagement.icsforms.model.RadioCheckStatus status, String checkedBy,
			LocalDateTime checkedAt, String checkNotes, Ics214Form log, ActivityLogEntry entry) {
		if (!isCurrent(binding)) {
			throw new IllegalStateException("The incident or operational period changed. Reopen the activity editor.");
		}
		if (expected == null || !Objects.equals(channelId, expected.getChannelId())
				|| status == null || status == org.sarmanagement.icsforms.model.RadioCheckStatus.NOT_RECORDED
				|| log == null || log.getLogScope() != org.sarmanagement.icsforms.model.ActivityLogScope.ICP
				|| entry == null || entry.getTimestamp() == null
				|| !org.sarmanagement.icsforms.model.ActivityEventType.ID_COMMUNICATIONS_CHECK.equals(entry.getEventTypeId())) {
			throw new IllegalArgumentException("A recorded communications check requires an ICP communications-check entry.");
		}
		if (entry.getNotableActivity().isBlank()) {
			throw new IllegalArgumentException("Describe the communications check in the activity entry before recording it.");
		}
		String assignmentId = entry.getAssignmentId();
		if (!assignmentId.isBlank()) {
			long tasks = data.getSarTaskAssignments().stream()
					.filter(task -> assignmentId.equals(task.getAssignmentId())).count();
			long resources = getAssignmentResources().stream()
					.filter(resource -> assignmentId.equals(resource.getAssignmentId())).count();
			if (tasks > 1 || resources > 1 || tasks + resources == 0) {
				throw new IllegalStateException("The selected assignment is missing or ambiguous.");
			}
		}
		if (log.getActivityLog().contains(entry)
				|| data.getActivityLogs().stream().anyMatch(candidate -> candidate.getActivityLog().contains(entry))) {
			throw new IllegalArgumentException("This activity entry has already been committed.");
		}
		boolean attached = data.getActivityLogs().contains(log);
		try {
			persistEditorChanges(() -> {
				updateRadioChannelOperations(channelId, expected, expected.getCoverageGuidance(),
						expected.getRelayGuidance(), status, checkedBy, checkedAt, checkNotes);
				if (!attached) {
					data.getActivityLogs().add(log);
				}
				log.getActivityLog().add(entry);
			});
		} catch (RuntimeException exception) {
			if (!attached) {
				// A detached log was outside the transaction snapshot's reachable model graph.
				log.getActivityLog().remove(entry);
			}
			throw exception;
		}
	}

	/**
	 * Compares the focused Communications Unit fields used for optimistic editing.
	 *
	 * @param first current channel.
	 * @param second detached baseline.
	 * @return true when focused values are unchanged.
	 */
	private static boolean sameRadioOperations(org.sarmanagement.icsforms.model.RadioChannel first,
			org.sarmanagement.icsforms.model.RadioChannel second) {
		return Objects.equals(first.getCoverageGuidance(), second.getCoverageGuidance())
				&& Objects.equals(first.getRelayGuidance(), second.getRelayGuidance())
				&& first.getRadioCheckStatus() == second.getRadioCheckStatus()
				&& Objects.equals(first.getRadioCheckedBy(), second.getRadioCheckedBy())
				&& Objects.equals(first.getRadioCheckedAt(), second.getRadioCheckedAt())
				&& Objects.equals(first.getRadioCheckNotes(), second.getRadioCheckNotes());
	}

	/**
	 * Synchronizes SAR task scaffold records from ICS 204 resources using stable
	 * assignment IDs.
	 */
	public void syncSarTasks() {
		IncidentContext context = data.getIncidentContext();
		Map<String, SarTaskAssignment> existingById = new LinkedHashMap<>();
		for (SarTaskAssignment existing : data.getSarTaskAssignments()) {
			existingById.put(existing.getAssignmentId(), existing);
		}
		List<SarTaskAssignment> synced = new ArrayList<>();
		Set<String> seen = new java.util.HashSet<>();
		for (Ics204Form form : getAssignmentForms()) {
			for (ResourceAssignment resource : form.getResourcesAssigned()) {
				if (!seen.add(resource.getAssignmentId())) {
					continue;
				}
				SarTaskAssignment scaffold = SarTaskAssignment.fromResourceAssignment(resource, context, form);
				scaffold.setPreparedDateTime(form.getPreparedDateTime());
				SarTaskAssignment existing = existingById.get(resource.getAssignmentId());
				synced.add(existing == null ? scaffold : mergeSarTask(existing, scaffold));
			}
		}
		data.setSarTaskAssignments(synced);
	}

	/**
	 * Returns every assignment form, with the primary form first.
	 *
	 * @return primary and additional ICS 204 forms.
	 */
	public List<Ics204Form> getAssignmentForms() {
		List<Ics204Form> forms = new ArrayList<>();
		forms.add(data.getForm204());
		forms.addAll(data.getAdditionalForms204());
		return forms;
	}

	/**
	 * Returns all assignment rows for stable-identity navigation and synchronization.
	 *
	 * @return resources from every ICS 204 form.
	 */
	public List<ResourceAssignment> getAssignmentResources() {
		return getAssignmentForms().stream().flatMap(form -> form.getResourcesAssigned().stream()).toList();
	}

	/**
	 * Synchronizes editable SAR task linkage fields (team, type, resource
	 * identifier, leader, leader role and contact) back into the matching ICS 204
	 * resource rows.
	 */
	public void syncIcs204ResourcesFromSarTasks() {
		Map<String, SarTaskAssignment> tasksById = new LinkedHashMap<>();
		for (SarTaskAssignment task : data.getSarTaskAssignments()) {
			tasksById.put(task.getAssignmentId(), task);
		}
		for (ResourceAssignment resource : getAssignmentResources()) {
			SarTaskAssignment task = tasksById.get(resource.getAssignmentId());
			if (task == null) {
				continue;
			}
			resource.setAssignmentTeamNumber(task.getAssignmentTeamNumber());
			resource.setResourceType(task.getResourceType());
			resource.setTaskType(task.getTaskType());
			// syncSarTasks copies these back from the row, so an edit made on the task must
			// reach the row first or it is silently reverted.
			resource.setResourceIdentifier(task.getResourceIdentifier());
			resource.setLeaderRole(task.getLeaderRole());
			resource.setLeader(task.getLeader());
			resource.setContact(task.getContact());
			// Auto-fill contact from the leader's T-card radio/phone when the field is
			// blank.
			if (safe(resource.getContact()).isBlank() && !safe(resource.getLeader()).isBlank()) {
				TCard leaderCard = findPersonCard(resource.getLeader());
				if (leaderCard != null) {
					String radioPhone = safe(leaderCard.getRadioChannel()).isBlank()
							? safe(leaderCard.getPhoneNumber())
							: safe(leaderCard.getRadioChannel());
					if (!radioPhone.isBlank()) {
						resource.setContact(radioPhone);
					}
				}
			}
		}
		updateClueTaskLabels(tasksById);
	}

	/**
	 * Synchronizes T-card records from org-chart staff positions and SAR task
	 * resources.
	 *
	 * <p>
	 * Each named staff position on the org chart and each named resource on a SAR
	 * task automatically maintains a linked T-card. A card's {@code sourceRef}
	 * field is the stable key; only the name and contact fields are updated here so
	 * that operators may freely edit status, location, and notes without losing
	 * their changes.
	 * </p>
	 *
	 * <p>
	 * Cards whose source task or position is later removed or cleared are unlinked
	 * (their sourceRef is cleared) and kept; this method never deletes a card.
	 * </p>
	 */
	public void syncTCards() {
		List<TCard> cards = data.getTCards();
		if (cards == null) {
			cards = new ArrayList<>();
			data.setTCards(cards);
		}

		// Build a mutable map of sourceRef → card for fast lookup; preserve order.
		Map<String, TCard> byRef = new LinkedHashMap<>();
		for (TCard card : cards) {
			String ref = card.getSourceRef();
			if (!ref.isBlank()) {
				byRef.put(ref, card);
			}
		}

		// Build a name → card map for cross-source deduplication. The same physical
		// person may appear as a leader on one task and as a resource on another; they
		// should share a single T-card record rather than receiving duplicates.
		Map<String, TCard> byName = new LinkedHashMap<>();
		for (TCard card : cards) {
			String n = card.getPersonName().trim().toLowerCase();
			if (!n.isBlank()) {
				byName.putIfAbsent(n, card);
			}
		}

		// Build a resourceIdentifier → card map for equipment/canine cards so that
		// SAR task resources can be matched back to existing EQUIPMENT T-cards.
		// Legacy data: old CSV imports stored the canine name in personName with a
		// blank
		// resourceIdentifier. Migrate those records now so all downstream logic can
		// rely
		// on resourceIdentifier as the authoritative display name for non-personnel
		// cards.
		// This migration is idempotent: if the migrated data is not immediately saved,
		// the
		// same transformation will re-apply on the next sync with the same result.
		Map<String, TCard> byEquipmentId = new LinkedHashMap<>();
		// UUID → card index — the authoritative lookup used when a SarTaskResource
		// carries
		// a resourceId reference, ensuring we find the exact card regardless of name.
		Map<String, TCard> byCardId = new LinkedHashMap<>();
		for (TCard card : cards) {
			if (card.getCardType() != TCardType.PERSONNEL) {
				if (card.getResourceIdentifier().isBlank() && !card.getPersonName().isBlank()) {
					card.setResourceIdentifier(card.getPersonName());
					card.setPersonName("");
				}
			}
			// Migrate legacy PERSONNEL cards that have numberOfPersons == 0 (pre-default
			// era).
			if (card.getCardType() == TCardType.PERSONNEL && card.getNumberOfPersons() == 0) {
				card.setNumberOfPersons(1);
			}
			// Index all non-PERSONNEL, non-HEADER cards by resourceIdentifier so that
			// canines or other resources stored with an unexpected card type (e.g. due to a
			// previous sync bug) are still found by name and not silently recreated.
			if (card.getCardType() != TCardType.PERSONNEL && card.getCardType() != TCardType.HEADER) {
				String rid = card.getResourceIdentifier().trim().toLowerCase();
				if (!rid.isBlank()) {
					byEquipmentId.putIfAbsent(rid, card);
				}
			}
			// Always index every card by its stable UUID.
			byCardId.putIfAbsent(card.getResourceId(), card);
		}

		// Collect the set of sourceRefs that should exist after this sync.
		Map<String, TCard> wanted = new LinkedHashMap<>();

		// --- Org chart positions ---
		OrganizationalChart chart = data.getOrganizationalChart();
		if (chart != null) {
			// Incident commanders (one card per named commander)
			List<String> ics = chart.getIncidentCommanders();
			if (ics != null) {
				for (int i = 0; i < ics.size(); i++) {
					String name = safe(ics.get(i));
					if (!name.isBlank()) {
						String ref = "org:ic:" + i;
						TCard card;
						if (byRef.containsKey(ref)) {
							card = byRef.get(ref);
						} else {
							String nameKey = name.trim().toLowerCase();
							card = byName.containsKey(nameKey) ? byName.get(nameKey) : newOrgCard(name, "", "");
						}
						card.setPersonName(name);
						String icRadio = safe(chart.getIncidentCommanderRadio());
						String icPhone = safe(chart.getIncidentCommanderPhone());
						if (chart.getIncidentCommanderEntries() != null
								&& i < chart.getIncidentCommanderEntries().size()) {
							OrgChartEntry icEntry = chart.getIncidentCommanderEntries().get(i);
							if (icEntry != null) {
								if (!safe(icEntry.getRadio()).isBlank()) {
									icRadio = safe(icEntry.getRadio());
								}
								if (!safe(icEntry.getPhone()).isBlank()) {
									icPhone = safe(icEntry.getPhone());
								}
							}
						}
						if (!icRadio.isBlank())
							card.setRadioChannel(icRadio);
						if (!icPhone.isBlank())
							card.setPhoneNumber(icPhone);
						card.setSourceRef(card.getSourceRef().isBlank() ? ref : card.getSourceRef());
						card.setNotes(notePreserving(card.getNotes(), "Incident Commander"));
						wanted.put(ref, card);
						byName.putIfAbsent(name.trim().toLowerCase(), card);
					}
				}
			}
			addOrgCard(wanted, byRef, byName, "org:safetyOfficer", chart.getSafetyOfficerName(),
					chart.getSafetyOfficerRadio(), chart.getSafetyOfficerPhone(), "Safety Officer");
			addOrgCard(wanted, byRef, byName, "org:pio", chart.getPublicInformationOfficerName(),
					chart.getPublicInformationOfficerRadio(), chart.getPublicInformationOfficerPhone(),
					"Public Information Officer");
			addOrgCard(wanted, byRef, byName, "org:liaisonOfficer", chart.getLiaisonOfficerName(),
					chart.getLiaisonOfficerRadio(), chart.getLiaisonOfficerPhone(), "Liaison Officer");
			addOrgCard(wanted, byRef, byName, "org:operationsChief", chart.getOperationsSectionChiefName(),
					chart.getOperationsSectionChiefRadio(), chart.getOperationsSectionChiefPhone(),
					"Operations Section Chief");
			addOrgCard(wanted, byRef, byName, "org:planningChief", chart.getPlanningSectionChiefName(),
					chart.getPlanningSectionChiefRadio(), chart.getPlanningSectionChiefPhone(),
					"Planning Section Chief");
			addOrgCard(wanted, byRef, byName, "org:logisticsChief", chart.getLogisticsSectionChiefName(),
					chart.getLogisticsSectionChiefRadio(), chart.getLogisticsSectionChiefPhone(),
					"Logistics Section Chief");
			addOrgCard(wanted, byRef, byName, "org:financeAdminChief", chart.getFinanceAdminSectionChiefName(),
					chart.getFinanceAdminSectionChiefRadio(), chart.getFinanceAdminSectionChiefPhone(),
					"Finance/Admin Section Chief");
			addOrgCard(wanted, byRef, byName, "org:documentationUnitLeader", chart.getDocumentationUnitLeaderName(),
					chart.getDocumentationUnitLeaderRadio(), chart.getDocumentationUnitLeaderPhone(),
					"Documentation Unit Leader");
			addOrgCard(wanted, byRef, byName, "org:commUnitLeader", chart.getCommunicationsUnitLeaderName(),
					chart.getCommunicationsUnitLeaderRadio(), chart.getCommunicationsUnitLeaderPhone(),
					"Communications Unit Leader");
			addOrgCard(wanted, byRef, byName, "org:commTechnician", chart.getCommunicationsTechnicianName(),
					chart.getCommunicationsTechnicianRadio(), chart.getCommunicationsTechnicianPhone(),
					"Communications Technician");
		}

		// --- Context preparer ---
		// Always maintain a T-card for the named preparer/current user, regardless of
		// whether
		// their title maps to a specific org chart slot. This is keyed by a fixed
		// sourceRef so
		// it survives sync cycles even when the person's name changes.
		IncidentContext ctx = data.getIncidentContext();
		if (ctx != null && !safe(ctx.getCurrentUser()).isBlank()) {
			String preparerCardName = safe(ctx.getCurrentUser());
			String preparerCardTitle = safe(ctx.getCurrentUserPositionTitle());
			String preparerRef = "context:preparer";
			TCard preparerCard;
			if (byRef.containsKey(preparerRef)) {
				preparerCard = byRef.get(preparerRef);
			} else {
				String nameKey = preparerCardName.trim().toLowerCase();
				preparerCard = byName.containsKey(nameKey) ? byName.get(nameKey) : newPersonnelCard(preparerCardName);
			}
			preparerCard.setPersonName(preparerCardName);
			preparerCard.setLocation(coalesce(preparerCard.getLocation(), "ICP"));
			preparerCard
					.setSourceRef(preparerCard.getSourceRef().isBlank() ? preparerRef : preparerCard.getSourceRef());
			preparerCard.setNotes(notePreserving(preparerCard.getNotes(),
					preparerCardTitle.isBlank() ? "Preparer" : preparerCardTitle));
			wanted.put(preparerRef, preparerCard);
			byName.putIfAbsent(preparerCardName.trim().toLowerCase(), preparerCard);
		}

		// --- SAR task resources ---
		// Track desired T-card status from task lifecycle (identity-keyed for dedup
		// safety).
		Map<TCard, String> taskDrivenStatus = new java.util.IdentityHashMap<>();
		for (SarTaskAssignment task : data.getSarTaskAssignments()) {
			String assignmentId = task.getAssignmentId();
			if (assignmentId == null || assignmentId.isBlank()) {
				continue;
			}
			String lifecycleCardStatus = lifecycleToCardStatus(task.getTaskLifecycleStatus());
			// Task leader
			String leaderName = safe(task.getLeader());
			boolean isCanineTask = SarTaskSupport.usesCanineFactors(task.getResourceType());
			if (!leaderName.isBlank()) {
				String ref = "sar:" + assignmentId + ":leader";
				TCard card = findOrCreatePersonCard(ref, leaderName, byRef, byName, wanted);
				card.setPersonName(leaderName);
				String taskContact = safe(task.getContact());
				if (!taskContact.isBlank()) {
					// Route the contact value to the correct field: phone numbers (≥7 digits
					// after stripping formatting) go to phoneNumber; anything else (radio
					// channel names, talkgroup IDs, VHF/UHF frequencies) goes to radioChannel.
					if (looksLikePhoneNumber(taskContact)) {
						card.setPhoneNumber(coalesce(card.getPhoneNumber(), taskContact));
					} else {
						card.setRadioChannel(coalesce(card.getRadioChannel(), taskContact));
					}
				}
				// A task assignment overrides an org chart slot so the card appears in the
				// correct task group in the rack view. A sar: ref is never overridden by
				// another sar: ref — the first task to claim a person wins.
				setTaskSourceRef(card, ref);
				card.setNotes(notePreserving(card.getNotes(),
						safe(task.getLeaderRole()) + " — " + safe(task.getAssignmentTeamNumber())));
				wanted.put(ref, card);
				byName.putIfAbsent(leaderName.trim().toLowerCase(), card);
				applyHigherPriorityStatus(taskDrivenStatus, card, lifecycleCardStatus);

				// For canine tasks, the canine T-card is added via the resources-assigned
				// list (picked by the operator), not synthesised from the task identifier.
				// Handler linking is performed when iterating resourcesAssigned below.
			}
			// Assigned resources — deduplicate by name first to avoid phantom cards.
			List<SarTaskResource> resources = task.getResourcesAssigned();
			if (resources != null) {
				resources = deduplicateResources(resources);
				for (int i = 0; i < resources.size(); i++) {
					SarTaskResource res = resources.get(i);
					String resName = safe(res.getName());
					if (resName.isBlank()) {
						continue;
					}
					String ref = "sar:" + assignmentId + ":r:" + i;
					String resNameKey = resName.trim().toLowerCase();
					boolean resNameIsLeader = !leaderName.isBlank()
							&& resNameKey.equals(leaderName.trim().toLowerCase());

					// --- UUID-based lookup (preferred) -----------------------------------------
					// When the SarTaskResource carries a resourceId, find the exact TCard by UUID.
					// This is the authoritative path: the TCard's type is never mutated from
					// SarTaskResource.cardType — the stored card type wins unconditionally.
					TCard card;
					String linkedId = res.getResourceId();
					if (!linkedId.isBlank() && byCardId.containsKey(linkedId)) {
						card = byCardId.get(linkedId);
						// Synchronise the SarTaskResource's display-helper fields from the card.
						res.setCardType(card.getCardType());
						res.setName(card.getDisplayLabel());
						setTaskSourceRef(card, ref);
						if (card.getCardType() != TCardType.PERSONNEL && isCanineTask && !leaderName.isBlank()
								&& !resNameIsLeader && card.getHandlerName().isBlank()) {
							card.setHandlerName(leaderName);
						}
						card.setNotes(notePreserving(card.getNotes(),
								safe(res.getFunction()) + " — " + safe(task.getAssignmentTeamNumber())));
						wanted.put(ref, card);
						applyHigherPriorityStatus(taskDrivenStatus, card, lifecycleCardStatus);
						if (isCanineTask && card.getCardType() == TCardType.EQUIPMENT) {
							card.setCanineResource(true);
						}
						continue;
					}

					// --- Legacy name-based lookup (fallback for entries without a resourceId) ---
					// On a canine task the leader is the handler (a person). If a resource
					// entry has the same name as the leader it IS that person — never treat it
					// as a canine/equipment card regardless of the stored cardType.
					TCard equipCard = resNameIsLeader ? null : byEquipmentId.get(resNameKey);
					// Guard against a stale EQUIPMENT card whose resourceIdentifier happens to
					// match a known person name (can arise from old sync logic that incorrectly
					// used the task's resource-identifier field as the canine T-card key).
					// When a proper PERSONNEL card already exists for the same name, prefer it.
					if (equipCard != null) {
						TCard existingPersonCard = byName.get(resNameKey);
						if (existingPersonCard != null && existingPersonCard.getCardType() == TCardType.PERSONNEL) {
							equipCard = null;
						}
					}
					if (equipCard != null) {
						card = equipCard;
						res.setCardType(card.getCardType());
						// Back-fill resourceId so future syncs use the fast UUID path.
						res.setResourceId(card.getResourceId());
						setTaskSourceRef(card, ref);
						if (isCanineTask && !leaderName.isBlank() && !resNameIsLeader
								&& card.getHandlerName().isBlank()) {
							card.setHandlerName(leaderName);
						}
						card.setNotes(notePreserving(card.getNotes(),
								safe(res.getFunction()) + " — " + safe(task.getAssignmentTeamNumber())));
						wanted.put(ref, card);
						applyHigherPriorityStatus(taskDrivenStatus, card, lifecycleCardStatus);
					} else if (!resNameIsLeader && res.getCardType() != null
							&& res.getCardType() != TCardType.PERSONNEL) {
						// Resource was explicitly typed as non-PERSONNEL (e.g. EQUIPMENT for a canine)
						// when it was added to the task. But if the name matches a known person,
						// the stored cardType is a stale artefact — correct it to PERSONNEL.
						TCard existingPersonCard = byName.get(resNameKey);
						if (existingPersonCard != null && existingPersonCard.getCardType() == TCardType.PERSONNEL) {
							res.setCardType(TCardType.PERSONNEL);
							card = findOrCreatePersonCard(ref, resName, byRef, byName, wanted);
							card.setPersonName(resName);
							card.setHomeAgency(coalesce(card.getHomeAgency(), res.getHomeAgency()));
							res.setResourceId(card.getResourceId());
							setTaskSourceRef(card, ref);
							card.setNotes(notePreserving(card.getNotes(),
									safe(res.getFunction()) + " — " + safe(task.getAssignmentTeamNumber())));
							wanted.put(ref, card);
							byName.putIfAbsent(resName.trim().toLowerCase(), card);
							applyHigherPriorityStatus(taskDrivenStatus, card, lifecycleCardStatus);
						} else {
							// Honour the stored non-PERSONNEL type rather than falling through
							// to findOrCreatePersonCard, which would create a PERSONNEL card.
							card = findOrCreateEquipmentCard(ref, resName, byRef, byEquipmentId);
							// Never overwrite the card's existing type: if the card was already
							// created with a specific type, preserve it.
							if (card.getCardType() == TCardType.PERSONNEL) {
								card.setCardType(res.getCardType());
							}
							res.setCardType(card.getCardType());
							card.setResourceIdentifier(coalesce(card.getResourceIdentifier(), resName));
							card.setHomeAgency(coalesce(card.getHomeAgency(), res.getHomeAgency()));
							res.setResourceId(card.getResourceId());
							setTaskSourceRef(card, ref);
							if (isCanineTask && !leaderName.isBlank() && !resNameIsLeader
									&& card.getHandlerName().isBlank()) {
								card.setHandlerName(leaderName);
							}
							card.setNotes(notePreserving(card.getNotes(),
									safe(res.getFunction()) + " — " + safe(task.getAssignmentTeamNumber())));
							wanted.put(ref, card);
							byEquipmentId.putIfAbsent(resName.trim().toLowerCase(), card);
							applyHigherPriorityStatus(taskDrivenStatus, card, lifecycleCardStatus);
						}
					} else {
						card = findOrCreatePersonCard(ref, resName, byRef, byName, wanted);
						res.setCardType(card.getCardType());
						card.setPersonName(resName);
						card.setHomeAgency(coalesce(card.getHomeAgency(), res.getHomeAgency()));
						res.setResourceId(card.getResourceId());
						setTaskSourceRef(card, ref);
						card.setNotes(notePreserving(card.getNotes(),
								safe(res.getFunction()) + " — " + safe(task.getAssignmentTeamNumber())));
						wanted.put(ref, card);
						byName.putIfAbsent(resName.trim().toLowerCase(), card);
						applyHigherPriorityStatus(taskDrivenStatus, card, lifecycleCardStatus);
					}
					if (isCanineTask && card.getCardType() == TCardType.EQUIPMENT) {
						card.setCanineResource(true);
					}
				}
			}
		}

		// Apply lifecycle-driven statuses to task resource cards.
		for (Map.Entry<TCard, String> entry : taskDrivenStatus.entrySet()) {
			entry.getKey().setStatus(entry.getValue());
		}

		// Rebuild the card list: keep unlinked cards first, then linked
		// cards
		// in stable order, dropping any whose source was cleared. Use identity-based
		// deduplication so that a card reused for multiple refs is only emitted once.
		List<TCard> result = new ArrayList<>();
		Set<TCard> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (TCard card : cards) {
			if (card.getSourceRef().isBlank()) {
				result.add(card); // manual card — keep as-is
				seen.add(card);
			}
		}
		Set<TCard> stillWanted = Collections.newSetFromMap(new IdentityHashMap<>());
		stillWanted.addAll(wanted.values());
		for (TCard card : cards) {
			if (!card.getSourceRef().isBlank() && !stillWanted.contains(card)) {
				// A card describes a person or resource, not its task: when the task or position
				// goes away the card is unlinked, never deleted.
				card.setSourceRef("");
				result.add(card);
				seen.add(card);
			}
		}
		for (TCard card : wanted.values()) {
			if (!seen.contains(card)) {
				result.add(card);
				seen.add(card);
			}
		}
		ensureDefaultHeaderCards(result, data.getIapPhase());
		data.setTCards(result);
	}

	/** Default HEADER card labels used when no HEADER cards exist yet. */
	private static final String[] DEFAULT_HEADER_LABELS = {"ICP", "Available", "Assigned", "Out of Service", "Enroute"};
	/** Extra HEADER label added in pre-operational-period mode. */
	private static final String ORDERED_HEADER_LABEL = "Ordered";

	/**
	 * Derives the identity of a default rack column so that independently created defaults, for example on the host
	 * and a client of one shared incident, are the same record rather than duplicates.
	 *
	 * @param label default column label.
	 * @return stable card identifier for that label.
	 */
	static String defaultHeaderId(String label) {
		return java.util.UUID.nameUUIDFromBytes(("icsforms-default-header:" + label)
				.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
	}

	/**
	 * Ensures the default HEADER (219-1) rack columns exist in the card list.
	 *
	 * <p>
	 * If no HEADER cards are present the default labels (ICP, Available, Assigned,
	 * Out of Service, Enroute) are prepended; in
	 * {@link org.sarmanagement.icsforms.model.IapPhase#PRE_OP} mode an additional
	 * "Ordered" column is inserted after "ICP". Once any HEADER card is present no
	 * defaults are added so as not to override operator customisation.
	 * </p>
	 *
	 * @param cards
	 *            mutable card list to modify in-place.
	 * @param phase
	 *            current IAP phase (used to include/exclude the Ordered column).
	 */
	static void ensureDefaultHeaderCards(List<TCard> cards, org.sarmanagement.icsforms.model.IapPhase phase) {
		boolean hasHeader = cards.stream().anyMatch(c -> c.getCardType() == TCardType.HEADER);
		if (hasHeader) {
			return;
		}
		List<TCard> headers = new ArrayList<>();
		for (String label : DEFAULT_HEADER_LABELS) {
			TCard h = new TCard(defaultHeaderId(label));
			h.setCardType(TCardType.HEADER);
			h.setResourceIdentifier(label);
			headers.add(h);
			// Insert "Ordered" after "ICP" in pre-op mode.
			if ("ICP".equals(label) && phase == org.sarmanagement.icsforms.model.IapPhase.PRE_OP) {
				TCard ordered = new TCard(defaultHeaderId(ORDERED_HEADER_LABEL));
				ordered.setCardType(TCardType.HEADER);
				ordered.setResourceIdentifier(ORDERED_HEADER_LABEL);
				headers.add(ordered);
			}
		}
		cards.addAll(0, headers);
	}

	/**
	 * Converts a task lifecycle status string to the equivalent T-card status.
	 *
	 * @param lifecycle
	 *            lifecycle value from SAR task editor.
	 * @return T-card status string ("Assigned", blank, or {@code null} for
	 *         Returned).
	 */
	static String lifecycleToCardStatus(String lifecycle) {
		if (lifecycle == null)
			return "";
		String normalized = lifecycle.trim().toLowerCase(java.util.Locale.ROOT);
		return switch (normalized) {
			case "assigned - enroute to assignment", "assigned - on task", "assigned - returning from assignment",
					"on task" ->
				"Assigned";
			case "returned" -> null; // Returned tasks do not drive resource status —
										// operators manage the card manually after return.
			default -> ""; // Planned/Planning or unknown → blank (available)
		};
	}

	/**
	 * Records a lifecycle-driven status for {@code card}, keeping the
	 * highest-priority value when the same card is referenced from multiple tasks.
	 *
	 * <p>
	 * A {@code null} status means "do not touch this card's status" (used for
	 * Returned tasks so that manually-set statuses such as "At Staging" are
	 * preserved). Blank statuses are recorded as the baseline so resources can move
	 * back to available when a task is reverted to Planned. Higher-priority
	 * non-blank statuses ("Assigned") still win when the same card appears on
	 * multiple tasks.
	 * </p>
	 *
	 * <p>
	 * Priority: "Assigned" &gt; blank (available).
	 * </p>
	 */
	private static void applyHigherPriorityStatus(Map<TCard, String> map, TCard card, String status) {
		if (status == null) {
			return; // Returned-task sentinel: leave the card's current status untouched.
		}
		if (status.isBlank()) {
			map.putIfAbsent(card, "");
			return;
		}
		String current = map.getOrDefault(card, "");
		if (statusPriority(status) > statusPriority(current)) {
			map.put(card, status);
		}
	}

	private static int statusPriority(String status) {
		if (status == null)
			return 0;
		return switch (status) {
			case "Assigned" -> 2;
			case "Out of Service" -> 1;
			default -> 0;
		};
	}

	/**
	 * Finds an existing T-card for {@code personName} or creates a new one.
	 *
	 * <p>
	 * Lookup priority:
	 * <ol>
	 * <li>Card already registered under {@code ref} in {@code byRef} (same
	 * position, update).</li>
	 * <li>Card already emitted into {@code wanted} for the same name (cross-ref
	 * dedup).</li>
	 * <li>Card existing in {@code byName} from a previous sync cycle (persist old
	 * card).</li>
	 * <li>New blank card.</li>
	 * </ol>
	 */
	private TCard findOrCreatePersonCard(String ref, String personName, Map<String, TCard> byRef,
			Map<String, TCard> byName, Map<String, TCard> wanted) {
		if (byRef.containsKey(ref)) {
			TCard candidate = byRef.get(ref);
			// A stale EQUIPMENT card may have been stored under this ref by an older sync
			// cycle. Do not reuse it for a PERSONNEL entry — fall through to name lookup.
			if (candidate.getCardType() == TCardType.PERSONNEL) {
				return candidate;
			}
		}
		String nameKey = personName.trim().toLowerCase();
		// Check if we already placed this person's card into wanted under a different
		// ref.
		for (TCard c : wanted.values()) {
			if (nameKey.equals(c.getPersonName().trim().toLowerCase())) {
				return c;
			}
		}
		if (byName.containsKey(nameKey)) {
			return byName.get(nameKey);
		}
		return newPersonnelCard(personName);
	}

	/**
	 * Finds an existing equipment T-card for {@code resourceId} or creates a new
	 * one.
	 *
	 * <p>
	 * Lookup priority:
	 * <ol>
	 * <li>Card already registered under {@code ref} in {@code byRef}.</li>
	 * <li>Card in {@code byEquipmentId} matched by resource identifier.</li>
	 * <li>New blank EQUIPMENT card.</li>
	 * </ol>
	 */
	private TCard findOrCreateEquipmentCard(String ref, String resourceId, Map<String, TCard> byRef,
			Map<String, TCard> byEquipmentId) {
		if (byRef.containsKey(ref)) {
			return byRef.get(ref);
		}
		String idKey = resourceId.trim().toLowerCase();
		if (byEquipmentId.containsKey(idKey)) {
			return byEquipmentId.get(idKey);
		}
		TCard card = new TCard();
		card.setCardType(TCardType.EQUIPMENT);
		card.setResourceIdentifier(resourceId);
		return card;
	}

	/**
	 * Returns the resource identifiers of all EQUIPMENT T-cards whose
	 * {@code handlerName} matches {@code handlerName} (case-insensitive). Used by
	 * the SAR task editor to suggest the handler's linked canine when creating a
	 * Canine task.
	 *
	 * @param handlerName
	 *            handler name to look up.
	 * @return list of matching resource identifiers, never {@code null}.
	 */
	public List<String> findEquipmentForHandler(String handlerName) {
		if (handlerName == null || handlerName.isBlank()) {
			return List.of();
		}
		String key = handlerName.trim().toLowerCase();
		List<String> result = new ArrayList<>();
		for (TCard card : data.getTCards()) {
			if ((card.getCardType() == TCardType.EQUIPMENT || card.getCardType() == TCardType.MISC_EQUIPMENT)
					&& key.equals(card.getHandlerName().trim().toLowerCase())) {
				String name = effectiveTCardName(card);
				if (!name.isBlank()) {
					result.add(name);
				}
			}
		}
		return result;
	}

	/**
	 * Removes duplicate {@link SarTaskResource} entries from every SAR task
	 * assignment by comparing effective names (case-insensitive). When the same
	 * resource name appears more than once in a task's resources list (which can
	 * happen after T-card deduplication merges two cards that were separately
	 * referenced), all occurrences beyond the first are dropped.
	 *
	 * <p>
	 * Call this after merging duplicate T-cards so that the SAR task display does
	 * not show the same resource twice.
	 * </p>
	 */
	public void deduplicateSarTaskResources() {
		for (SarTaskAssignment task : data.getSarTaskAssignments()) {
			List<SarTaskResource> resources = task.getResourcesAssigned();
			if (resources == null || resources.size() <= 1) {
				continue;
			}
			Set<String> seen = new java.util.HashSet<>();
			List<SarTaskResource> deduped = new ArrayList<>();
			for (SarTaskResource res : resources) {
				String key = res.getName() == null ? "" : res.getName().trim().toLowerCase();
				if (seen.add(key)) {
					deduped.add(res);
				}
			}
			if (deduped.size() < resources.size()) {
				task.setResourcesAssigned(deduped);
			}
		}
	}

	/**
	 * Repoints active links to a merged-away T-card at the card that was kept. Covers SAR task resources
	 * and debriefing supervisors, activity logs, canine veterinary personnel and the current and next-period
	 * ICS 215 worksheets; archived periods are left as recorded. Worksheet and veterinary links that become
	 * duplicates of an existing link to the kept card are dropped.
	 *
	 * @param removedId resource identity of the card that was merged away.
	 * @param keptId resource identity of the card that was retained.
	 */
	public void repointTCardLinks(String removedId, String keptId) {
		if (removedId == null || keptId == null || removedId.isBlank() || keptId.isBlank()
				|| removedId.equals(keptId)) {
			return;
		}
		for (SarTaskAssignment task : data.getSarTaskAssignments()) {
			if (removedId.equals(task.getDebriefingSupervisorResourceId())) {
				task.setDebriefingSupervisorResourceId(keptId);
			}
			for (SarTaskResource res : task.getResourcesAssigned()) {
				if (removedId.equals(res.getResourceId())) {
					res.setResourceId(keptId);
				}
			}
		}
		for (org.sarmanagement.icsforms.model.Ics214Form log : data.getActivityLogs()) {
			if (removedId.equals(log.getLinkedResourceId())) {
				log.setLinkedResourceId(keptId);
			}
		}
		org.sarmanagement.icsforms.model.CanineMedicalPlan plan = data.peekCanineMedicalPlan();
		if (plan != null && plan.getVeterinaryPersonnelResourceIds().contains(removedId)) {
			plan.setVeterinaryPersonnelResourceIds(plan.getVeterinaryPersonnelResourceIds().stream()
					.map(id -> removedId.equals(id) ? keptId : id).toList());
		}
		repointIcs215Links(data.getForm215(), removedId, keptId);
		repointIcs215Links(data.getNextPeriodForm215(), removedId, keptId);
	}

	/**
	 * Repoints the T-card links of one ICS 215 worksheet.
	 *
	 * @param form worksheet to update, possibly null.
	 * @param removedId identity of the removed card.
	 * @param keptId identity of the retained card.
	 */
	private static void repointIcs215Links(org.sarmanagement.icsforms.model.Ics215Form form, String removedId,
			String keptId) {
		if (form == null) {
			return;
		}
		for (org.sarmanagement.icsforms.model.Ics215Form.ResourceHeading heading : form.getResourceHeadings()) {
			repointLinks(heading.linkedResourceIds, heading.linkedResources, removedId, keptId);
		}
		for (org.sarmanagement.icsforms.model.Ics215Form.WorkRow row : form.getWorkRows()) {
			for (org.sarmanagement.icsforms.model.Ics215Form.ResourceAllocation allocation
					: row.resourceAllocations.values()) {
				repointLinks(allocation.linkedResourceIds, allocation.linkedResources, removedId, keptId);
			}
		}
	}

	/**
	 * Replaces one identity in a pair of link collections, keeping a single link per card.
	 *
	 * @param ids linked identities, possibly null.
	 * @param links classified links, possibly null.
	 * @param removedId identity to replace.
	 * @param keptId replacement identity.
	 */
	private static void repointLinks(List<String> ids,
			List<org.sarmanagement.icsforms.model.Ics215Form.ResourceLink> links, String removedId, String keptId) {
		if (ids != null && ids.contains(removedId)) {
			List<String> updated = new ArrayList<>(new java.util.LinkedHashSet<>(
					ids.stream().map(id -> removedId.equals(id) ? keptId : id).toList()));
			ids.clear();
			ids.addAll(updated);
		}
		if (links != null && links.stream().anyMatch(link -> removedId.equals(link.resourceId))) {
			Set<String> seen = new java.util.HashSet<>();
			List<org.sarmanagement.icsforms.model.Ics215Form.ResourceLink> updated = new ArrayList<>();
			for (org.sarmanagement.icsforms.model.Ics215Form.ResourceLink link : links) {
				if (removedId.equals(link.resourceId)) {
					link.resourceId = keptId;
				}
				if (seen.add(link.resourceId)) {
					updated.add(link);
				}
			}
			links.clear();
			links.addAll(updated);
		}
	}

	/**
	 * Returns a sorted list of all known resource names (personnel names and
	 * equipment identifiers) from the current T-card rack. Used to populate pick
	 * lists in the SAR task editor's Resources Assigned table.
	 *
	 * @return sorted list of non-blank resource names/identifiers.
	 */
	public List<String> getAvailableResourceNames() {
		List<String> names = new ArrayList<>();
		for (TCard card : data.getTCards()) {
			String n = effectiveTCardName(card).trim();
			if (!n.isBlank()) {
				names.add(n);
			}
		}
		names.sort(String.CASE_INSENSITIVE_ORDER);
		return names;
	}

	/**
	 * Returns T-cards suitable for picking as SAR task resources (excludes header
	 * cards).
	 *
	 * @return list of non-header T-cards sorted by effective name.
	 */
	public List<TCard> getAvailableTCards() {
		List<TCard> result = new ArrayList<>();
		for (TCard card : data.getTCards()) {
			if (card.getCardType() == TCardType.HEADER) {
				continue;
			}
			String effName = effectiveTCardName(card);
			if (!effName.isBlank()) {
				result.add(card);
			}
		}
		result.sort((a, b) -> {
			String nameA = effectiveTCardName(a);
			String nameB = effectiveTCardName(b);
			return String.CASE_INSENSITIVE_ORDER.compare(nameA, nameB);
		});
		return result;
	}

	/**
	 * Returns the set of T-card resource IDs that are currently on an active ("On
	 * Task") SAR task assignment. Used by the resource picker dialog to determine
	 * which cards to hide by default (cards whose resources are already committed
	 * to a live task).
	 *
	 * @return unmodifiable set of UUID resource IDs; never {@code null}.
	 */
	public Set<String> getOnTaskResourceIds() {
		Set<String> ids = new HashSet<>();
		List<SarTaskAssignment> tasks = data.getSarTaskAssignments();
		if (tasks == null)
			return Collections.unmodifiableSet(ids);
		for (SarTaskAssignment task : tasks) {
			String lifecycle = task.getTaskLifecycleStatus() == null
					? ""
					: task.getTaskLifecycleStatus().trim().toLowerCase(java.util.Locale.ROOT);
			if (!(lifecycle.startsWith("assigned -") || "on task".equals(lifecycle)))
				continue;
			List<SarTaskResource> resources = task.getResourcesAssigned();
			if (resources == null)
				continue;
			for (SarTaskResource res : resources) {
				String rid = res.getResourceId();
				if (rid != null && !rid.isBlank()) {
					ids.add(rid);
				}
			}
		}
		return Collections.unmodifiableSet(ids);
	}

	public void applyReturnedResourceStatuses(SarTaskAssignment task, Map<String, String> statusesByResourceId) {
		if (task == null || statusesByResourceId == null || statusesByResourceId.isEmpty()) {
			return;
		}
		Map<String, TCard> cardsById = new HashMap<>();
		for (TCard card : data.getTCards()) {
			if (card.getResourceId() != null && !card.getResourceId().isBlank()) {
				cardsById.put(card.getResourceId(), card);
			}
		}
		for (SarTaskResource resource : task.getResourcesAssigned()) {
			if (resource.getResourceId() == null || resource.getResourceId().isBlank()) {
				continue;
			}
			String status = statusesByResourceId.get(resource.getResourceId());
			if (status == null) {
				continue;
			}
			TCard card = cardsById.get(resource.getResourceId());
			if (card != null) {
				card.setStatus(status);
			}
		}
	}

	/**
	 * Records a task lifecycle status change and mirrors it into the activity logs.
	 *
	 * <p>
	 * Task-originated changes update the task model, keep copied on-task/off-task
	 * debrief timestamps in sync, and append canonical ICS 214 entries so the edit
	 * dialog and the log remain aligned.
	 * </p>
	 *
	 * @param task
	 *            the task whose lifecycle status changed.
	 * @param newStatus
	 *            the new lifecycle status value.
	 * @return lifecycle change outcome, including any operator warning.
	 */
	public TaskLifecycleChangeResult recordTaskLifecycleTransition(SarTaskAssignment task, String newStatus) {
		return recordTaskLifecycleTransition(task, task == null ? "" : task.getTaskLifecycleStatus(), newStatus,
				UtcTimestamp.now().withSecond(0).withNano(0));
	}

	/**
	 * Records a task lifecycle status change at a specific effective time and
	 * mirrors it into the activity logs.
	 *
	 * @param task
	 *            the task whose lifecycle status changed.
	 * @param newStatus
	 *            the new lifecycle status value.
	 * @param effectiveTime
	 *            authoritative effective time for the transition.
	 * @return lifecycle change outcome, including any operator warning.
	 */
	public TaskLifecycleChangeResult recordTaskLifecycleTransition(SarTaskAssignment task, String newStatus,
			LocalDateTime effectiveTime) {
		return recordTaskLifecycleTransition(task, task == null ? "" : task.getTaskLifecycleStatus(), newStatus,
				effectiveTime);
	}

	/**
	 * Records a task lifecycle status change using an explicit previous value and
	 * mirrors it into the activity logs.
	 *
	 * @param task
	 *            the task whose lifecycle status changed.
	 * @param previousStatus
	 *            lifecycle status before the change.
	 * @param newStatus
	 *            the new lifecycle status value.
	 * @param effectiveTime
	 *            authoritative effective time for the transition.
	 * @return lifecycle change outcome, including any operator warning.
	 */
	public TaskLifecycleChangeResult recordTaskLifecycleTransition(SarTaskAssignment task, String previousStatus,
			String newStatus, LocalDateTime effectiveTime) {
		if (task == null || newStatus == null) {
			return new TaskLifecycleChangeResult(false, "");
		}
		String previous = normalizeLifecycleStatus(previousStatus);
		String normalized = normalizeLifecycleStatus(newStatus);
		if (java.util.Objects.equals(previous, normalized)) {
			task.setTaskLifecycleStatus(normalized);
			return new TaskLifecycleChangeResult(false, "");
		}
		boolean inSequence = isExpectedLifecycleTransition(previous, normalized);
		if (inSequence) {
			task.setTaskLifecycleStatus(normalized);
			applyDebriefLifecycleTimes(task, previous, normalized, effectiveTime);
			TransitionRecord transition = transitionRecordForStatus(task, normalized, effectiveTime);
			task.recordLifecycleStatusChange(previous, normalized, toUtcInstant(transition.timestamp()),
					transition.provenance());
			appendIcpLifecycleEntry(transition);
			appendTaskLifecycleEntry(task, transition);
			return new TaskLifecycleChangeResult(true, "");
		}
		return new TaskLifecycleChangeResult(false, lifecycleTransitionWarning(previous, normalized));
	}

	/**
	 * Applies a status-change ICS 214 activity entry back into the linked SAR task.
	 *
	 * <p>
	 * The log entry timestamp is treated as the authoritative effective time. No
	 * additional log rows are generated; the operator-entered ICS 214 entry is the
	 * canonical record for the transition.
	 * </p>
	 *
	 * @param log
	 *            log receiving the entry.
	 * @param entry
	 *            entry that may describe a lifecycle transition.
	 * @return lifecycle change outcome, including any operator warning.
	 */
	public TaskLifecycleChangeResult applyTaskLifecycleFromLogEntry(Ics214Form log, ActivityLogEntry entry) {
		String requestedStatus = lifecycleStatusFromLogEntry(entry);
		if (requestedStatus.isBlank()) {
			return new TaskLifecycleChangeResult(false, "");
		}
		SarTaskAssignment task = resolveTaskForLogEntry(log, entry);
		if (task == null) {
			return new TaskLifecycleChangeResult(false,
					"Could not determine which SAR task to update from that status-change log entry.");
		}
		String previousStatus = task.getTaskLifecycleStatus();
		String normalized = normalizeLifecycleStatus(requestedStatus);
		if (!isExpectedLifecycleTransition(normalizeLifecycleStatus(previousStatus), normalized)
				&& !java.util.Objects.equals(normalizeLifecycleStatus(previousStatus), normalized)) {
			return new TaskLifecycleChangeResult(false, lifecycleTransitionWarning(previousStatus, normalized));
		}
		task.setTaskLifecycleStatus(normalized);
		LocalDateTime effectiveTime = entry == null ? null : entry.getTimestamp();
		applyDebriefLifecycleTimes(task, previousStatus, normalized, effectiveTime);
		boolean changed = !java.util.Objects.equals(previousStatus, normalized);
		if (changed) {
			task.recordLifecycleStatusChange(previousStatus, normalized,
					effectiveTime == null ? UtcTimestamp.nowInstant() : toUtcInstant(effectiveTime),
					createProvenance());
		}
		return new TaskLifecycleChangeResult(changed, "");
	}

	/**
	 * Records lifecycle attribution for a status edit made in the task editor.
	 *
	 * @param task task whose status was edited.
	 * @param previousStatus status before the edit.
	 * @param newStatus status after the edit.
	 */
	public void recordTaskLifecycleStatusEdit(SarTaskAssignment task, String previousStatus, String newStatus) {
		if (task == null || java.util.Objects.equals(normalizeLifecycleStatus(previousStatus),
				normalizeLifecycleStatus(newStatus))) {
			return;
		}
		task.recordLifecycleStatusChange(normalizeLifecycleStatus(previousStatus), normalizeLifecycleStatus(newStatus),
				UtcTimestamp.nowInstant(), createProvenance());
		markDirty();
	}

	/**
	 * Converts an existing UTC local date/time field to its absolute instant.
	 *
	 * @param timestamp UTC local date/time.
	 * @return matching UTC instant.
	 */
	private Instant toUtcInstant(LocalDateTime timestamp) {
		return timestamp.atOffset(ZoneOffset.UTC).toInstant();
	}

	/**
	 * Returns the lifecycle status implied by a status-change activity entry.
	 *
	 * @param entry
	 *            activity entry to inspect.
	 * @return normalized lifecycle status, or blank when the entry is not a status
	 *         change.
	 */
	private String lifecycleStatusFromLogEntry(ActivityLogEntry entry) {
		if (entry == null) {
			return "";
		}
		String eventTypeId = safe(entry.getEventTypeId()).trim();
		if (ActivityEventType.ID_RESOURCE_DEPARTED_STAGING.equals(eventTypeId)) {
			return "assigned - enroute to assignment";
		}
		if (ActivityEventType.ID_RESOURCE_ON_TASK.equals(eventTypeId)) {
			return "assigned - on task";
		}
		if (ActivityEventType.ID_TASK_COMPLETED.equals(eventTypeId)) {
			return "assigned - returning from assignment";
		}
		if (ActivityEventType.ID_RESOURCE_RETURNED_STAGING.equals(eventTypeId)) {
			return "returned";
		}
		String notableActivity = safe(entry.getNotableActivity()).trim();
		String prefix = "task status changed to ";
		if (notableActivity.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
			return normalizeLifecycleStatus(notableActivity.substring(prefix.length()));
		}
		return "";
	}

	/**
	 * Resolves the SAR task referenced by an ICS 214 activity entry.
	 *
	 * @param log
	 *            log receiving the entry.
	 * @param entry
	 *            entry to resolve.
	 * @return matching task, or {@code null} when none can be found.
	 */
	private SarTaskAssignment resolveTaskForLogEntry(Ics214Form log, ActivityLogEntry entry) {
		if (log != null && !safe(log.getLinkedSarTaskAssignmentId()).isBlank()) {
			String linkedAssignmentId = log.getLinkedSarTaskAssignmentId().trim();
			for (SarTaskAssignment task : data.getSarTaskAssignments()) {
				if (linkedAssignmentId.equals(task.getAssignmentId())) {
					return task;
				}
			}
		}
		String identifier = safe(entry == null ? "" : entry.getResourceIdentifier()).trim();
		if (identifier.isBlank()) {
			return null;
		}
		String matchKey = identifier.toLowerCase(java.util.Locale.ROOT);
		for (SarTaskAssignment task : data.getSarTaskAssignments()) {
			if (matchKey.equals(safe(task.getAssignmentId()).trim().toLowerCase(java.util.Locale.ROOT))
					|| matchKey.equals(safe(task.getAssignmentTeamNumber()).trim().toLowerCase(java.util.Locale.ROOT))
					|| matchKey.equals(safe(task.getResourceIdentifier()).trim().toLowerCase(java.util.Locale.ROOT))
					|| matchKey.equals(SarTaskSupport.taskResourceDisplayLabel(task).trim().toLowerCase(java.util.Locale.ROOT))
					|| matchKey.equals(UiSupport.taskLabel(task).trim().toLowerCase(java.util.Locale.ROOT))) {
				return task;
			}
		}
		return null;
	}

	/**
	 * Copies authoritative on-task/off-task times into the debrief fields without
	 * mutating existing ICS 214 log entries.
	 *
	 * @param task
	 *            task being updated.
	 * @param previousStatus
	 *            lifecycle value before the change.
	 * @param newStatus
	 *            lifecycle value after the change.
	 * @param effectiveTime
	 *            authoritative transition time.
	 */
	private void applyDebriefLifecycleTimes(SarTaskAssignment task, String previousStatus, String newStatus,
			LocalDateTime effectiveTime) {
		if (task == null || effectiveTime == null || java.util.Objects.equals(previousStatus, newStatus)) {
			return;
		}
		if ("assigned - on task".equals(newStatus)) {
			task.setAssignmentStart(effectiveTime);
			return;
		}
		if ("assigned - returning from assignment".equals(newStatus)) {
			task.setAssignmentEnd(effectiveTime);
			return;
		}
		if ("returned".equals(newStatus) && task.getAssignmentEnd() == null) {
			task.setAssignmentEnd(effectiveTime);
		}
	}

	/**
	 * Returns a warning for an out-of-sequence lifecycle transition.
	 *
	 * @param previousStatus
	 *            status before the change.
	 * @param newStatus
	 *            requested status after the change.
	 * @return warning text, or blank when the transition is in sequence.
	 */
	private String lifecycleTransitionWarning(String previousStatus, String newStatus) {
		String previous = normalizeLifecycleStatus(previousStatus);
		String updated = normalizeLifecycleStatus(newStatus);
		if (previous.equals(updated) || isExpectedLifecycleTransition(previous, updated)) {
			return "";
		}
		return "Requested SAR task status transition from '" + previous + "' to '" + updated
				+ "' is out of sequence. Review the task history to confirm the requested status.";
	}

	/**
	 * Returns whether the requested lifecycle change follows the normal task flow.
	 *
	 * @param previousStatus
	 *            status before the change.
	 * @param newStatus
	 *            status after the change.
	 * @return {@code true} when the transition is expected.
	 */
	private boolean isExpectedLifecycleTransition(String previousStatus, String newStatus) {
		return switch (previousStatus) {
			case "planned" -> "assigned - enroute to assignment".equals(newStatus)
					|| "assigned - on task".equals(newStatus);
			case "assigned - enroute to assignment" -> "assigned - on task".equals(newStatus)
					|| "returned".equals(newStatus) || "planned".equals(newStatus);
			case "assigned - on task" -> "assigned - returning from assignment".equals(newStatus)
					|| "returned".equals(newStatus);
			case "assigned - returning from assignment" -> "returned".equals(newStatus);
			case "returned" -> "returned".equals(newStatus);
			default -> true;
		};
	}

	/**
	 * Normalizes lifecycle input using the model's canonical value set.
	 *
	 * @param status
	 *            lifecycle input.
	 * @return normalized lifecycle value.
	 */
	private String normalizeLifecycleStatus(String status) {
		SarTaskAssignment probe = new SarTaskAssignment();
		probe.setTaskLifecycleStatus(status);
		return probe.getTaskLifecycleStatus();
	}

	/**
	 * Builds the canonical lifecycle log record for a task status change.
	 *
	 * @param task
	 *            task being updated.
	 * @param normalizedStatus
	 *            normalized lifecycle status.
	 * @param effectiveTime
	 *            authoritative transition time.
	 * @return canonical lifecycle record.
	 */
	private TransitionRecord transitionRecordForStatus(SarTaskAssignment task, String normalizedStatus,
			LocalDateTime effectiveTime) {
		String eventTypeId = switch (normalizedStatus) {
			case "assigned - enroute to assignment" -> ActivityEventType.ID_RESOURCE_DEPARTED_STAGING;
			case "assigned - on task" -> ActivityEventType.ID_RESOURCE_ON_TASK;
			case "assigned - returning from assignment" -> ActivityEventType.ID_TASK_COMPLETED;
			case "returned" -> ActivityEventType.ID_RESOURCE_RETURNED_STAGING;
			default -> ActivityEventType.ID_FREE_TEXT;
		};
		String taskReference = SarTaskSupport.taskResourceDisplayLabel(task);
		String taskLogReference = taskReference.isBlank() ? safe(task.getLeader()) : taskReference;
		return new TransitionRecord(effectiveTime == null ? UtcTimestamp.now().withSecond(0).withNano(0) : effectiveTime,
				eventTypeId, "Task status changed to " + normalizedStatus, taskReference, taskLogReference,
				createProvenance());
	}

	/**
	 * Appends the ICP-level lifecycle note for a task status change.
	 *
	 * @param transition
	 *            canonical transition record.
	 */
	private void appendIcpLifecycleEntry(TransitionRecord transition) {
		Ics214Form icpLog = data.getActivityLogs().stream().filter(log -> log.getLogScope() == ActivityLogScope.ICP)
				.findFirst().orElseGet(() -> {
					Ics214Form created = new Ics214Form();
					created.setName("ICP Communications Log");
					data.getActivityLogs().add(created);
					return created;
				});
		ActivityLogEntry icpEntry = new ActivityLogEntry();
		icpEntry.setTimestamp(transition.timestamp());
		icpEntry.setEventTypeId(ActivityEventType.ID_FREE_TEXT);
		icpEntry.setResourceIdentifier(transition.icpResourceIdentifier());
		icpEntry.setNotableActivity(transition.description());
		icpEntry.setProvenance(transition.provenance());
		icpLog.getActivityLog().add(icpEntry);
	}

	/**
	 * Appends the task-linked lifecycle entry for a task status change when the task
	 * has a linked ICS 214 log.
	 *
	 * @param task
	 *            task being updated.
	 * @param transition
	 *            canonical transition record.
	 */
	private void appendTaskLifecycleEntry(SarTaskAssignment task, TransitionRecord transition) {
		if (task == null || ActivityEventType.ID_FREE_TEXT.equals(transition.eventTypeId())) {
			return;
		}
		String assignmentId = task.getAssignmentId();
		for (Ics214Form log : data.getActivityLogs()) {
			if (assignmentId.equals(log.getLinkedSarTaskAssignmentId())) {
				ActivityLogEntry entry = new ActivityLogEntry();
				entry.setTimestamp(transition.timestamp());
				entry.setEventTypeId(transition.eventTypeId());
				entry.setResourceIdentifier(transition.taskResourceIdentifier());
				entry.setNotableActivity(transition.description());
				entry.setProvenance(transition.provenance());
				log.getActivityLog().add(entry);
				return;
			}
		}
	}

	/**
	 * Canonical details of a lifecycle transition record.
	 *
	 * @param timestamp
	 *            authoritative transition time.
	 * @param eventTypeId
	 *            event type stored in the task-linked ICS 214 log.
	 * @param description
	 *            human-readable transition note.
	 * @param icpResourceIdentifier
	 *            resource identifier used for the ICP note.
	 * @param taskResourceIdentifier
	 *            resource identifier used for the task-linked note.
	 * @param provenance attribution shared by the transition records.
	 */
	private record TransitionRecord(LocalDateTime timestamp, String eventTypeId, String description,
			String icpResourceIdentifier, String taskResourceIdentifier, Provenance provenance) {
	}

	/**
	 * Validates whether a task debriefing can be marked as completed and marks it
	 * if valid.
	 *
	 * <p>
	 * A debriefing is considered complete when all of the following are satisfied:
	 * </p>
	 * <ul>
	 * <li>The task's lifecycle status is {@code "Returned"}.</li>
	 * <li>A debriefing supervisor name is non-blank.</li>
	 * <li>Debrief notes are non-blank.</li>
	 * <li>Areas not covered is non-blank.</li>
	 * <li>Hazards observed is non-blank.</li>
	 * </ul>
	 *
	 * @param task
	 *            the task assignment to validate and mark.
	 * @return a list of human-readable validation errors, or an empty list when the
	 *         debriefing is complete and the flag has been set.
	 */
	public List<String> markDebriefingComplete(SarTaskAssignment task) {
		List<String> errors = new ArrayList<>();
		if (task == null) {
			errors.add("No task provided.");
			return errors;
		}

		if (!"returned".equalsIgnoreCase(task.getTaskLifecycleStatus())) {
			errors.add("Task must be in 'returned' status before debriefing can be completed.");
		}
		if (safe(task.getDebriefingSupervisor()).isBlank()) {
			errors.add("Debriefing supervisor name is required.");
		}
		if (safe(task.getDebriefNotes()).isBlank()) {
			errors.add("Debrief notes are required.");
		}
		if (safe(task.getAreasNotCovered()).isBlank()) {
			errors.add("Areas not covered is required.");
		}
		if (safe(task.getHazardsObserved()).isBlank()) {
			errors.add("Hazards observed is required.");
		}
		if (errors.isEmpty()) {
			task.setDebriefingCompleted(true);
			markDirty();
		}
		return errors;
	}

	/**
	 * Records one explicitly confirmed medical event in the ICP activity log.
	 * Merely opening or consulting a reference never calls this operation.
	 *
	 * @param canine true for a response-canine event; false for a responder event.
	 * @param note minimal operator-entered event note.
	 * @param assignmentId optional task assignment context.
	 * @throws IllegalArgumentException when the note is blank.
	 */
	public void recordMedicalEvent(boolean canine, String note, String assignmentId) {
		if (note == null || note.isBlank()) {
			throw new IllegalArgumentException("A brief event note is required.");
		}
		String eventTypeId = canine
				? ActivityEventType.ID_CANINE_MEDICAL_EVENT
				: ActivityEventType.ID_RESPONDER_MEDICAL_EVENT;
		Ics214Form log = data.getActivityLogs().stream()
				.filter(candidate -> candidate.getLogScope() == ActivityLogScope.ICP).findFirst().orElseGet(() -> {
					Ics214Form created = new Ics214Form();
					created.setName("ICP Communications Log");
					data.getActivityLogs().add(created);
					return created;
				});
		ActivityLogEntry entry = new ActivityLogEntry();
		entry.setTimestamp(UtcTimestamp.now().withSecond(0).withNano(0));
		entry.setEventTypeId(eventTypeId);
		entry.setNotableActivity(note.trim());
		entry.setProvenance(createProvenance());
		if (assignmentId != null && !assignmentId.isBlank()) {
			entry.setResourceIdentifier(data.getSarTaskAssignments().stream()
					.filter(task -> assignmentId.equals(task.getAssignmentId()))
					.map(SarTaskSupport::taskResourceDisplayLabel).findFirst().orElse(""));
		}
		log.getActivityLog().add(entry);
		markDirty();
	}

	/**
	 * Adds operator-selected recorded resources to a normal linked SAR task.
	 *
	 * @param assignmentId stable assignment identifier.
	 * @param resourceIds stable T-card identifiers selected by the operator.
	 */
	public void assignRecordedResources(String assignmentId, List<String> resourceIds) {
		if (assignmentId == null || assignmentId.isBlank() || resourceIds == null || resourceIds.isEmpty()) {
			return;
		}
		SarTaskAssignment task = data.getSarTaskAssignments().stream()
				.filter(candidate -> assignmentId.equals(candidate.getAssignmentId())).findFirst().orElse(null);
		if (task == null) {
			return;
		}
		Set<String> existing = task.getResourcesAssigned().stream().map(SarTaskResource::getResourceId)
				.filter(id -> id != null && !id.isBlank()).collect(java.util.stream.Collectors.toSet());
		for (String resourceId : resourceIds) {
			TCard card = data.getTCards().stream().filter(candidate -> resourceId != null
					&& resourceId.equals(candidate.peekResourceId())).findFirst().orElse(null);
			if (card == null || !existing.add(resourceId)) {
				continue;
			}
			SarTaskResource resource = new SarTaskResource();
			resource.setResourceId(resourceId);
			resource.setName(card.getDisplayLabel());
			resource.setFunction(card.getCardType() == TCardType.PERSONNEL ? "Team member" : "Resource");
			resource.setHomeAgency(card.getHomeAgency());
			task.getResourcesAssigned().add(resource);
		}
		markDirty();
	}

	private void addOrgCard(Map<String, TCard> wanted, Map<String, TCard> existing, Map<String, TCard> byName,
			String ref, String name, String radio, String phone, String roleLabel) {
		String safeName = safe(name);
		if (safeName.isBlank()) {
			return;
		}
		TCard card;
		if (existing.containsKey(ref)) {
			card = existing.get(ref);
		} else {
			String nameKey = safeName.trim().toLowerCase();
			card = byName.containsKey(nameKey) ? byName.get(nameKey) : newOrgCard(safeName, radio, phone);
		}
		card.setPersonName(safeName);
		card.setLocation(coalesce(card.getLocation(), "ICP"));
		card.setRadioChannel(coalesce(card.getRadioChannel(), radio));
		card.setPhoneNumber(coalesce(card.getPhoneNumber(), phone));
		card.setSourceRef(card.getSourceRef().isBlank() ? ref : card.getSourceRef());
		card.setNotes(notePreserving(card.getNotes(), roleLabel));
		wanted.put(ref, card);
		byName.putIfAbsent(safeName.trim().toLowerCase(), card);
	}

	/**
	 * Sets the {@code sourceRef} of a T-card to {@code ref} for a task assignment.
	 *
	 * <p>
	 * A task assignment ({@code "sar:..."}) always takes priority over an org chart
	 * slot ({@code "org:..."}). Within a sync pass, the last task to claim a card
	 * wins so that a resource reassigned from one task to another moves to the new
	 * task group in the rack view. A person may be on multiple tasks across an
	 * operational period (sequentially, not simultaneously), and the rack should
	 * reflect their current assignment.
	 * </p>
	 */
	private static void setTaskSourceRef(TCard card, String ref) {
		String current = card.getSourceRef();
		if (current.isBlank() || current.startsWith("org:") || current.startsWith("sar:")) {
			card.setSourceRef(ref);
		}
	}

	/**
	 * Returns a deduplicated view of {@code resources} where entries for the same
	 * resource (same UUID or same name case-insensitive) are collapsed to one
	 * entry.
	 *
	 * <p>
	 * UUID-based deduplication (when {@code resourceId} is set) takes priority over
	 * name-based deduplication. Among duplicates the entry with a non-blank
	 * {@code resourceId} is preferred; otherwise the most specific card type wins.
	 * </p>
	 */
	private static List<SarTaskResource> deduplicateResources(List<SarTaskResource> resources) {
		// First pass: index by resourceId for entries that carry one.
		Map<String, SarTaskResource> byId = new LinkedHashMap<>();
		for (SarTaskResource res : resources) {
			String id = res.getResourceId();
			if (!id.isBlank()) {
				byId.putIfAbsent(id, res);
			}
		}
		// Second pass: deduplicate by name, preferring entries already seen by UUID.
		Map<String, SarTaskResource> seen = new LinkedHashMap<>();
		for (SarTaskResource res : resources) {
			String name = res.getName();
			String key = (name == null ? "" : name).trim().toLowerCase();
			if (key.isBlank()) {
				continue;
			}
			// If this entry's UUID matches one already indexed, it is the authoritative
			// entry — place it under the current name key unconditionally (covers rename).
			String id = res.getResourceId();
			if (!id.isBlank() && byId.containsKey(id)) {
				seen.put(key, byId.get(id));
				continue;
			}
			if (!seen.containsKey(key)) {
				seen.put(key, res);
			} else {
				// Prefer the entry with a resourceId; if neither has one, prefer PERSONNEL
				// over non-PERSONNEL so that stale equipment entries do not survive.
				SarTaskResource existing = seen.get(key);
				if (!id.isBlank() && existing.getResourceId().isBlank()) {
					seen.put(key, res);
				} else if (existing.getCardType() != null && existing.getCardType() != TCardType.PERSONNEL
						&& (res.getCardType() == null || res.getCardType() == TCardType.PERSONNEL)) {
					seen.put(key, res);
				}
			}
		}
		return new ArrayList<>(seen.values());
	}

	private TCard newPersonnelCard(String name) {
		TCard card = new TCard();
		card.setCardType(TCardType.PERSONNEL);
		card.setPersonName(name);
		card.setNumberOfPersons(1);
		return card;
	}

	private TCard newOrgCard(String name, String radio, String phone) {
		TCard card = newPersonnelCard(name);
		card.setLocation("ICP");
		if (radio != null && !radio.isBlank()) {
			card.setRadioChannel(radio);
		}
		if (phone != null && !phone.isBlank()) {
			card.setPhoneNumber(phone);
		}
		return card;
	}

	/**
	 * Returns the effective display name for a T-card. Returns the display name to
	 * use when matching or listing a T-card.
	 *
	 * <p>
	 * For PERSONNEL cards the person's name ({@code personName}) is used. For all
	 * other card types (equipment, canines, aircraft, crews, etc.)
	 * {@code resourceIdentifier} is the authoritative display name — the
	 * generalised identifier: dog call sign, apparatus name, tail number, etc.
	 * </p>
	 */
	private static String effectiveTCardName(TCard card) {
		if (card.getCardType() != TCardType.PERSONNEL) {
			return card.getResourceIdentifier().trim();
		}
		return card.getPersonName().trim();
	}

	/** Returns {@code preferred} if non-blank, otherwise {@code fallback}. */
	private String coalesce(String preferred, String fallback) {
		return (preferred != null && !preferred.isBlank()) ? preferred : safe(fallback);
	}

	/**
	 * Returns the existing notes value if non-blank, otherwise the generated label.
	 * This prevents overwriting operator-entered notes with role labels on every
	 * sync.
	 */
	private String notePreserving(String existingNotes, String generatedLabel) {
		return (existingNotes != null && !existingNotes.isBlank()) ? existingNotes : generatedLabel;
	}

	private SarTaskAssignment mergeSarTask(SarTaskAssignment existing, SarTaskAssignment scaffold) {
		existing.setAssignmentId(scaffold.getAssignmentId());
		if (!safe(scaffold.getAssignmentTeamNumber()).isBlank()) {
			existing.setAssignmentTeamNumber(scaffold.getAssignmentTeamNumber());
		}
		if (!safe(scaffold.getResourceType()).isBlank()) {
			existing.setResourceType(scaffold.getResourceType());
		}
		if (!safe(scaffold.getTaskType()).isBlank()) {
			existing.setTaskType(scaffold.getTaskType());
		}
		existing.setIncidentName(scaffold.getIncidentName());
		existing.setResourceIdentifier(scaffold.getResourceIdentifier());
		existing.setLeaderRole(scaffold.getLeaderRole());
		existing.setLeader(scaffold.getLeader());
		if (safe(existing.getAssignment()).isBlank()) {
			existing.setAssignment(scaffold.getAssignment());
		}
		existing.setContact(scaffold.getContact());
		existing.setBranch(scaffold.getBranch());
		existing.setDivision(scaffold.getDivision());
		existing.setGroup(scaffold.getGroup());
		existing.setStagingArea(scaffold.getStagingArea());
		existing.setTaskMap(scaffold.getTaskMap());
		existing.setOperationsSectionChiefName(scaffold.getOperationsSectionChiefName());
		existing.setOperationsSectionChiefContact(scaffold.getOperationsSectionChiefContact());
		existing.setSecondaryManagementRoleLabel(scaffold.getSecondaryManagementRoleLabel());
		existing.setSecondaryManagementName(scaffold.getSecondaryManagementName());
		existing.setSecondaryManagementContact(scaffold.getSecondaryManagementContact());
		if (safe(existing.getTransportationInstructions()).isBlank()) {
			existing.setTransportationInstructions(scaffold.getTransportationInstructions());
		}
		if (safe(existing.getSpecialEquipment()).isBlank()) {
			existing.setSpecialEquipment(scaffold.getSpecialEquipment());
		}
		existing.setCommunications(scaffold.getCommunications());
		if (safe(existing.getPreparedByName()).isBlank()) {
			existing.setPreparedByName(scaffold.getPreparedByName());
		}
		if (safe(existing.getPreparedByPositionTitle()).isBlank()) {
			existing.setPreparedByPositionTitle(scaffold.getPreparedByPositionTitle());
		}
		if (existing.getPreparedDateTime() == null) {
			existing.setPreparedDateTime(scaffold.getPreparedDateTime());
		}
		if (safe(existing.getDebriefPreparedByName()).isBlank()) {
			existing.setDebriefPreparedByName(scaffold.getDebriefPreparedByName());
		}
		if (safe(existing.getDebriefPreparedByPositionTitle()).isBlank()) {
			existing.setDebriefPreparedByPositionTitle(scaffold.getDebriefPreparedByPositionTitle());
		}
		if (existing.getResourcesAssigned().isEmpty()) {
			existing.setResourcesAssigned(scaffold.getResourcesAssigned());
		} else {
			syncLeadResource(existing.getResourcesAssigned(), scaffold.getResourcesAssigned());
		}
		return existing;
	}

	private void syncLeadResource(List<SarTaskResource> existingResources, List<SarTaskResource> scaffoldResources) {
		if (scaffoldResources.isEmpty()) {
			return;
		}
		SarTaskResource lead = scaffoldResources.get(0);
		if (existingResources.isEmpty()) {
			existingResources.add(lead);
			return;
		}
		// Find the existing resource that matches the scaffold leader by UUID or name
		// so that
		// leader-derived fields are only applied to the correct person, not to a canine
		// or
		// equipment resource that happens to be first in the list.
		String leadId = safe(lead.getResourceId());
		String leadName = safe(lead.getName()).trim().toLowerCase();
		SarTaskResource target = null;
		for (SarTaskResource res : existingResources) {
			if (!leadId.isBlank() && leadId.equals(safe(res.getResourceId()))) {
				target = res;
				break;
			}
			if (leadId.isBlank() && !leadName.isBlank() && leadName.equals(safe(res.getName()).trim().toLowerCase())) {
				target = res;
				break;
			}
		}
		if (target == null) {
			// No matching resource found — do not overwrite unrelated resources.
			return;
		}
		target.setFunction(lead.getFunction());
		target.setIcsPosition(lead.getIcsPosition());
		target.setHomeAgency(lead.getHomeAgency());
		// Only overwrite the name from the ICS 204 scaffold when the existing resource
		// does
		// not already carry a UUID link to a canonical TCard.
		if (target.getResourceId().isBlank()) {
			target.setName(lead.getName());
		}
		// Back-fill the UUID from the existing resource so the scaffold carries it
		// forward.
		if (!target.getResourceId().isBlank() && lead.getResourceId().isBlank()) {
			lead.setResourceId(target.getResourceId());
		}
	}

	/**
	 * Ensures required nested models are present after load and before editing.
	 *
	 * @param data
	 *            document to normalize.
	 */
	private void ensureDefaults(AppData data) {
		if (data.getIncidentContext() == null) {
			data.setIncidentContext(new IncidentContext());
		}
		if (data.getOrganizationalChart() == null) {
			data.setOrganizationalChart(new OrganizationalChart());
		}
		if (data.getForm201() == null) {
			data.setForm201(new Ics201Form());
		}
		if (data.getForm202() == null) {
			data.setForm202(new org.sarmanagement.icsforms.model.Ics202Form());
		}
		data.getForm202().normalizeObjectives();
		if (data.getForm204() == null) {
			data.setForm204(new Ics204Form());
		}
		if (data.getAdditionalForms204() == null) {
			data.setAdditionalForms204(new ArrayList<>());
		}
		for (ResourceAssignment assignment : data.getAllAssignmentResources()) {
			assignment.setObjectiveIds(assignment.getObjectiveIds());
		}
		if (data.getActivityLogs() == null) {
			data.setActivityLogs(new ArrayList<>());
		}
		data.setActivityEventTypes(ActivityEventTypeCatalog.forIncident(data.getActivityEventTypes()));
		if (data.getSarTaskAssignments() == null) {
			data.setSarTaskAssignments(new ArrayList<>());
		}
		if (data.getClueLogEntries() == null) {
			data.setClueLogEntries(new ArrayList<>());
		}
		if (data.getTCards() == null) {
			data.setTCards(new ArrayList<>());
		}
		data.getPdfLayoutSettings();
		if (data.getIncidentMode() == null) {
			data.setIncidentMode(org.sarmanagement.icsforms.model.IncidentMode.SAR);
		}
		if (data.getIapPhase() == null) {
			data.setIapPhase(org.sarmanagement.icsforms.model.IapPhase.PRE_OP);
		}
		if (data.getSchemaVersion() < AppData.CURRENT_SCHEMA_VERSION) {
			data.setSchemaVersion(AppData.CURRENT_SCHEMA_VERSION);
		}
	}

	/**
	 * Creates a fresh document with user-friendly defaults for the first launch.
	 *
	 * @return new incident document.
	 */
	private AppData createDefaultData() {
		AppData document = new AppData();
		IncidentContext context = document.getIncidentContext();
		context.setOperationalPeriodStart(UtcTimestamp.now().withSecond(0).withNano(0));
		context.setOperationalPeriodEnd(context.getOperationalPeriodStart().plusHours(12));
		return document;
	}

	private List<String> linkedIncidentCommanders(LinkSource source,
			org.sarmanagement.icsforms.model.Ics202Form form202, OrganizationalChart organizationalChart) {
		List<String> from202 = parseNames(form202.getApprovedByIncidentCommanderName());
		List<String> fromChart = new ArrayList<>(organizationalChart.getIncidentCommanders());
		return switch (source) {
			case ICS202 -> from202;
			case ORG_CHART -> fromChart;
			default -> !from202.isEmpty() ? from202 : fromChart;
		};
	}

	private String linkedOperationsSectionChief(LinkSource source, Ics204Form form204,
			OrganizationalChart organizationalChart) {
		return switch (source) {
			case ICS204 -> form204.getOperationsSectionChiefName();
			case ORG_CHART -> organizationalChart.getOperationsSectionChiefName();
			default -> !safe(form204.getOperationsSectionChiefName()).isBlank()
					? form204.getOperationsSectionChiefName()
					: organizationalChart.getOperationsSectionChiefName();
		};
	}

	private List<String> parseNames(String value) {
		List<String> names = new ArrayList<>();
		if (value == null || value.isBlank()) {
			return names;
		}
		for (String name : value.split("[\\r\\n;]+")) {
			String trimmed = safe(name);
			if (!trimmed.isBlank()) {
				names = withAddedUnique(names, trimmed);
			}
		}
		return names;
	}

	private String joinNames(List<String> names) {
		return String.join("; ", names);
	}

	private LinkSource initialLinkSource(AppData data) {
		OrganizationalChart organizationalChart = data.getOrganizationalChart();
		if (organizationalChart != null && (!organizationalChart.getIncidentCommanders().isEmpty()
				|| !safe(organizationalChart.getOperationsSectionChiefName()).isBlank())) {
			return LinkSource.ORG_CHART;
		}
		return LinkSource.NONE;
	}

	private void updateClueTaskLabels(Map<String, SarTaskAssignment> tasksById) {
		for (ClueLogEntry entry : data.getClueLogEntries()) {
			SarTaskAssignment task = tasksById.get(entry.getAssignmentId());
			if (task != null) {
				entry.setDetectingTask(task.getAssignmentTeamNumber());
			}
		}
	}

	/**
	 * Records a clue log entry as an activity log entry in the linked ICS 214 form.
	 *
	 * <p>
	 * When a clue is added via the shared Clue Log panel and an
	 * {@code assignmentId} is set on the entry, this method appends a
	 * {@link ActivityEventType#ID_CLUE_DETECTED} entry to the matching task-linked
	 * ICS 214 form so both logs stay synchronized.
	 * </p>
	 *
	 * @param clue
	 *            the newly added clue log entry.
	 * @return {@code true} when a new ICS 214 activity entry is appended;
	 *         {@code false} when no linked log exists or the clue was already
	 *         represented.
	 */
	public boolean propagateClueToActivityLog(ClueLogEntry clue) {
		if (clue == null || safe(clue.getAssignmentId()).isBlank()) {
			return false;
		}
		for (Ics214Form log : data.getActivityLogs()) {
			if (clue.getAssignmentId().equals(log.getLinkedSarTaskAssignmentId())) {
				LocalDateTime ts = clue.getDateTimeCollected() != null
						? clue.getDateTimeCollected()
						: UtcTimestamp.now().withSecond(0).withNano(0);
				// Avoid duplicating entries already propagated with the same timestamp and clue
				// type.
				boolean alreadyPresent = log.getActivityLog().stream()
						.anyMatch(e -> ActivityEventType.ID_CLUE_DETECTED.equals(e.getEventTypeId())
								&& ts.equals(e.getTimestamp()));
				if (alreadyPresent) {
					return false;
				}

				ActivityLogEntry entry = new ActivityLogEntry();
				entry.setTimestamp(ts);
				entry.setEventTypeId(ActivityEventType.ID_CLUE_DETECTED);
				entry.setResourceIdentifier(safe(clue.getDetectingTask()));
				String activity = safe(clue.getDescription());
				if (!safe(clue.getLocation()).isBlank()) {
					activity = safe(clue.getLocation()) + (activity.isBlank() ? "" : ": " + activity);
				}
				entry.setNotableActivity(activity);
				entry.setProvenance(clue.getProvenance() == null ? createProvenance() : clue.getProvenance());
				log.getActivityLog().add(entry);
				return true;
			}
		}
		return false;
	}

	/**
	 * Appends an incident-level (ICP) ICS 214 activity entry when a clue is logged.
	 *
	 * @param clue
	 *            the logged clue.
	 */
	public void recordClueInIcpActivityLog(ClueLogEntry clue) {
		if (clue == null) {
			return;
		}
		Ics214Form icpLog = data.getActivityLogs().stream().filter(log -> log.getLogScope() == ActivityLogScope.ICP)
				.findFirst().orElseGet(() -> {
					Ics214Form created = new Ics214Form();
					created.setName("ICP Communications Log");
					data.getActivityLogs().add(created);
					return created;
				});
		LocalDateTime ts = clue.getDateTimeCollected() != null
				? clue.getDateTimeCollected()
				: UtcTimestamp.now().withSecond(0).withNano(0);
		String location = safe(clue.getLocation());
		String description = safe(clue.getDescription());
		String activity = location.isBlank()
				? ("Clue logged" + (description.isBlank() ? "" : ": " + description))
				: ("Clue logged at " + location + (description.isBlank() ? "" : ": " + description));
		boolean alreadyPresent = icpLog.getActivityLog().stream()
				.anyMatch(e -> ActivityEventType.ID_CLUE_DETECTED.equals(e.getEventTypeId())
						&& ts.equals(e.getTimestamp()) && activity.equals(safe(e.getNotableActivity())));
		if (alreadyPresent) {
			return;
		}
		ActivityLogEntry entry = new ActivityLogEntry();
		entry.setTimestamp(ts);
		entry.setEventTypeId(ActivityEventType.ID_CLUE_DETECTED);
		entry.setResourceIdentifier(safe(clue.getDetectingTask()));
		entry.setNotableActivity(activity);
		entry.setProvenance(clue.getProvenance() == null ? createProvenance() : clue.getProvenance());
		icpLog.getActivityLog().add(entry);
	}

	private List<String> withAddedUnique(List<String> values, String value) {
		List<String> updated = new ArrayList<>(values);
		String normalizedValue = normalizeRole(value);
		for (String existing : updated) {
			if (normalizeRole(existing).equals(normalizedValue)) {
				return updated;
			}
		}
		updated.add(value);
		return updated;
	}

	private boolean matchesIncidentCommanderRole(String value) {
		String normalized = normalizeRole(value);
		return normalized.equals("incident commander") || normalized.equals("unified command")
				|| normalized.equals("ic");
	}

	private boolean matchesOperationsSectionChiefRole(String value) {
		return normalizeRole(value).equals("operations section chief");
	}

	private boolean matchesPlanningSectionChiefRole(String value) {
		return normalizeRole(value).equals("planning section chief");
	}

	private boolean matchesLogisticsSectionChiefRole(String value) {
		return normalizeRole(value).equals("logistics section chief");
	}

	private boolean matchesFinanceAdminSectionChiefRole(String value) {
		String normalized = normalizeRole(value);
		return normalized.equals("finance admin section chief")
				|| normalized.equals("finance administration section chief");
	}

	private boolean matchesDocumentationUnitLeaderRole(String value) {
		return normalizeRole(value).equals("documentation unit leader");
	}

	private boolean matchesSafetyOfficerRole(String value) {
		return normalizeRole(value).equals("safety officer");
	}

	private String normalizeRole(String value) {
		return safe(value).toLowerCase().replaceAll("[^a-z0-9]+", " ").trim().replaceAll("\\s+", " ");
	}

	private String safe(String value) {
		return value == null ? "" : value.trim();
	}

	/**
	 * Returns {@code true} when {@code value} looks like a phone number rather than
	 * a radio channel name or frequency.
	 *
	 * <p>
	 * A value is treated as a phone number when — after stripping common
	 * phone-number formatting characters ({@code - . ( ) + space}) — the remaining
	 * string contains at least 7 digit characters and no other non-digit
	 * characters. Values that contain letters, or that have fewer than 7 digits
	 * after stripping (e.g. short radio channel codes like "Ch 5" or "UHF-3"), are
	 * treated as radio channel identifiers. VHF/UHF frequencies with a decimal
	 * point (e.g. "155.340") are also rejected because they contain a decimal
	 * separator that survives stripping and they have fewer than 7 digits total.
	 * </p>
	 *
	 * @param value
	 *            string to classify; {@code null} or blank returns {@code false}.
	 * @return {@code true} if the value looks like a phone number.
	 */
	static boolean looksLikePhoneNumber(String value) {
		if (value == null || value.isBlank()) {
			return false;
		}
		// Strip characters that appear in formatted phone numbers but not channel
		// names.
		String digits = value.replaceAll("[\\-. ()+\\s]", "");
		// Must be all digits after stripping and have at least 7 of them.
		return digits.length() >= 7 && digits.chars().allMatch(Character::isDigit);
	}

	/**
	 * Adds the given T-card as a resource entry to the specified SAR task
	 * assignment.
	 *
	 * <p>
	 * If the task's {@code resourcesAssigned} list already contains an entry with
	 * the same name (case-insensitive) the call is a no-op to avoid creating
	 * duplicates.
	 * </p>
	 *
	 * @param card
	 *            T-card to add.
	 * @param task
	 *            target SAR task assignment.
	 * @param asLeader
	 *            when {@code true}, sets the card as the task's leader instead of
	 *            appending to the resources list.
	 */
	public void addTCardToSarTask(TCard card, SarTaskAssignment task, boolean asLeader) {
		if (card == null || task == null) {
			return;
		}
		String name = effectiveTCardName(card);
		if (name.isBlank()) {
			return;
		}
		if (asLeader) {
			task.setLeader(name);
			if (card.getPhoneNumber() != null && !card.getPhoneNumber().isBlank()) {
				task.setContact(card.getPhoneNumber());
			} else if (card.getRadioChannel() != null && !card.getRadioChannel().isBlank()) {
				task.setContact(card.getRadioChannel());
			}
		} else {
			List<SarTaskResource> resources = task.getResourcesAssigned();
			if (resources == null) {
				resources = new ArrayList<>();
				task.setResourcesAssigned(resources);
			}
			String cardId = card.getResourceId();
			// Prefer UUID-based duplicate check; fall back to name for legacy entries.
			boolean alreadyPresent = resources.stream().anyMatch(r -> {
				if (!cardId.isBlank() && !r.getResourceId().isBlank()) {
					return cardId.equals(r.getResourceId());
				}
				String nameLower = name.trim().toLowerCase();
				return nameLower.equals(r.getName() == null ? "" : r.getName().trim().toLowerCase());
			});
			if (!alreadyPresent) {
				SarTaskResource res = new SarTaskResource();
				res.setName(name);
				res.setCardType(card.getCardType());
				res.setResourceId(cardId);
				if (card.getCardType() == TCardType.PERSONNEL) {
					res.setHomeAgency(card.getHomeAgency() == null ? "" : card.getHomeAgency());
				}
				resources.add(res);
			}
		}
	}

	/**
	 * Sets the name field for an ICS org chart role.
	 *
	 * <p>
	 * The {@code roleLabel} must match one of the values returned by
	 * {@link #getOrgChartRoleLabels()}. If the label is not recognised the call is
	 * a no-op.
	 * </p>
	 *
	 * @param roleLabel
	 *            human-readable role label (e.g. {@code "Safety Officer"}).
	 * @param personName
	 *            name to assign to the role.
	 */
	public void setOrgChartRoleName(String roleLabel, String personName) {
		OrganizationalChart chart = data.getOrganizationalChart();
		if (chart == null || roleLabel == null) {
			return;
		}
		String name = personName == null ? "" : personName;
		switch (roleLabel) {
			case "Incident Commander" -> {
				List<String> ics = chart.getIncidentCommanders();
				if (!ics.contains(name)) {
					ics.add(name);
					chart.setIncidentCommanders(ics);
				}
			}
			case "Safety Officer" -> chart.setSafetyOfficerName(name);
			case "Public Information Officer" -> chart.setPublicInformationOfficerName(name);
			case "Liaison Officer" -> chart.setLiaisonOfficerName(name);
			case "Operations Section Chief" -> chart.setOperationsSectionChiefName(name);
			case "Planning Section Chief" -> chart.setPlanningSectionChiefName(name);
			case "Logistics Section Chief" -> chart.setLogisticsSectionChiefName(name);
			case "Finance/Admin Section Chief" -> chart.setFinanceAdminSectionChiefName(name);
			case "Documentation Unit Leader" -> chart.setDocumentationUnitLeaderName(name);
			case "Communications Unit Leader" -> chart.setCommunicationsUnitLeaderName(name);
			case "Communications Technician" -> chart.setCommunicationsTechnicianName(name);
			case "Staging Area Manager" -> chart.setStagingAreaManagerName(name);
			case "Resources Unit Leader" -> chart.setResourcesUnitLeaderName(name);
			case "Situation Unit Leader" -> chart.setSituationUnitLeaderName(name);
			case "Demobilization Unit Leader" -> chart.setDemobilizationUnitLeaderName(name);
			case "Supply Unit Leader" -> chart.setSupplyUnitLeaderName(name);
			default -> {
				/* unrecognised role — no-op */ }
		}
	}

	/**
	 * Returns the ordered list of ICS org chart role labels supported by
	 * {@link #setOrgChartRoleName}.
	 *
	 * @return unmodifiable list of role label strings.
	 */
	public static List<String> getOrgChartRoleLabels() {
		return List.of("Incident Commander", "Safety Officer", "Public Information Officer", "Liaison Officer",
				"Operations Section Chief", "Planning Section Chief", "Logistics Section Chief",
				"Finance/Admin Section Chief", "Documentation Unit Leader", "Communications Unit Leader",
				"Communications Technician", "Staging Area Manager", "Resources Unit Leader", "Situation Unit Leader",
				"Demobilization Unit Leader", "Supply Unit Leader");
	}
}
