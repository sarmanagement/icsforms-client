/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms;

import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.IapPhase;
import org.sarmanagement.icsforms.model.IncidentMode;
import org.sarmanagement.icsforms.persistence.FileIncidentStore;
import org.sarmanagement.icsforms.persistence.IncidentId;
import org.sarmanagement.icsforms.persistence.IncidentStore;
import org.sarmanagement.icsforms.persistence.StoreConflictException;
import org.sarmanagement.icsforms.persistence.StoredIncident;
import org.sarmanagement.icsforms.persistence.StoreLockConflictException;
import org.sarmanagement.icsforms.pdf.ClueLogPdfRenderer;
import org.sarmanagement.icsforms.pdf.ClueLogIcs233PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics233CgPdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics201PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics202PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics203PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics205PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics205aPdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics206PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics206CaninePdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics204PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics207PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics214PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics208PdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics215aPdfRenderer;
import org.sarmanagement.icsforms.pdf.Ics215PdfRenderer;
import org.sarmanagement.icsforms.pdf.PdfExportService;
import org.sarmanagement.icsforms.pdf.SarTaskAssignmentPdfRenderer;
import org.sarmanagement.icsforms.ui.MainFrame;
import org.sarmanagement.icsforms.ui.Ics215PromotionDialog;
import org.sarmanagement.icsforms.ui.StartupDialog;
import org.sarmanagement.icsforms.ui.PersistenceWorker;
import org.sarmanagement.icsforms.validation.IncidentValidator;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.JOptionPane;
import java.nio.file.Path;

/**
 * Application entry point for the first-cut ICS desktop editor.
 */
public final class App {
	/** Prevents instantiation of the application entry point. */
	private App() {
	}

	/**
	 * Launches the Swing desktop application with worker-backed startup persistence.
	 *
	 * @param args
	 *            command line arguments; currently unused.
	 */
	public static void main(String[] args) {
		DiagnosticLog.install(Path.of(System.getProperty("user.home")).resolve(".icsforms").resolve("logs"));
		SwingUtilities.invokeLater(() -> {
			org.sarmanagement.icsforms.ui.ScreenFit.install();
			try {
				UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
			} catch (Exception ignored) {
				// Fall back to the default Swing look and feel if the system theme is
				// unavailable.
			}

			Path homeDir = Path.of(System.getProperty("user.home"));
			Path defaultDir = homeDir.resolve(".icsforms");

			IncidentStore store = PersistenceWorker.call(null, () -> new FileIncidentStore(defaultDir));
			StartupDialog startup = new StartupDialog(null, store, true);
			startup.setVisible(true);

			// The dialog is modal; execution continues here after it is dismissed.
			StartupDialog.StartupAction action = startup.getChosenAction();
			if (action == null) {
				// Window was closed without a selection; release store resources.
				closeStore(store);
				return;
			}

			if (action == StartupDialog.StartupAction.CONNECT_TO_HOST) {
				closeStore(store);
				connectToHost(startup, homeDir);
				return;
			}

			AppData data;
			IncidentId id;
			try {
				switch (action) {
					case OPEN_EXISTING, OPEN_NEW_PERIOD -> {
						id = startup.getChosenIncidentId();
						IncidentId selectedId = id;
						StoredIncident loaded = PersistenceWorker.call(null, () -> {
							claimEditLock(store, selectedId);
							return store.loadSnapshot(selectedId);
						});
						data = loaded.data();
						if (action == StartupDialog.StartupAction.OPEN_NEW_PERIOD) {
							boolean promote = startup.isPromotePlannedIcs215();
							if (promote && !Ics215PromotionDialog.confirm(null, data)) {
								closeStore(store);
								return;
							}
							boolean carry = startup.isBringForwardCommunicationsPlan();
							PersistenceWorker.call(null, () -> {
								loaded.data().advanceToNewOperationalPeriod(carry, promote);
								return store.save(selectedId, loaded.data(), loaded.revision());
							});
						}
					}
					default -> {
						IapPhase phase = switch (action) {
							case NEW_INITIAL_RESPONSE -> IapPhase.INITIAL_RESPONSE;
							case NEW_OPERATIONAL_PERIOD -> IapPhase.DURING_OP;
							default -> IapPhase.PRE_OP;
						};
						var created = createNewIncident(store, phase, startup.getChosenMode());
						data = created.getValue();
						id = created.getKey();
					}
				}
			} catch (RuntimeException exception) {
				JOptionPane.showMessageDialog(null, exception.getMessage(),
						exception instanceof StoreConflictException ? "Incident already open" : "Unable to open incident",
						JOptionPane.ERROR_MESSAGE);
				closeStore(store);
				return;
			}

			PdfExportService exportService = createExportService();
			try {
				MainFrame frame = new MainFrame(data, store, id, exportService, new IncidentValidator(), homeDir);
				frame.setVisible(true);
			} catch (RuntimeException exception) {
				JOptionPane.showMessageDialog(null, exception.getMessage(), "Unable to start editor",
						JOptionPane.ERROR_MESSAGE);
				closeStore(store);
			}
		});
	}

	/**
	 * Pairs with a host from the startup invitation and opens the shared incident, reporting failure without
	 * leaving the application running with no window.
	 *
	 * @param startup startup dialog holding the invitation and device name.
	 * @param homeDir directory holding the application's private state.
	 */
	private static void connectToHost(StartupDialog startup, Path homeDir) {
		try {
			Object[] connection = startup.getChosenConnection();
			MainFrame.openConnected(connection, createExportService(), new IncidentValidator(), homeDir);
		} catch (RuntimeException exception) {
			JOptionPane.showMessageDialog(null, exception.getMessage(), "Could not connect to the host",
					JOptionPane.ERROR_MESSAGE);
		}
	}

	/**
	 * Creates and locks a detached startup document on the persistence worker.
	 *
	 * @param store selected backend.
	 * @param phase initial incident phase.
	 * @param mode selected incident mode.
	 * @return created identity and detached initial document.
	 */
	static java.util.Map.Entry<IncidentId, AppData> createNewIncident(IncidentStore store, IapPhase phase,
			IncidentMode mode) {
		return PersistenceWorker.call(null, () -> {
			AppData data = new AppData();
			data.setIapPhase(phase);
			data.setIncidentMode(mode);
			IncidentId id = store.create(data);
			claimEditLock(store, id);
			return java.util.Map.entry(id, data);
		});
	}

	/**
	 * Releases store resources outside Swing dispatch after startup cancellation.
	 *
	 * @param store store to close.
	 */
	private static void closeStore(IncidentStore store) {
		PersistenceWorker.call(null, () -> {
			store.close();
			return null;
		});
	}

	/**
	 * Acquires an optional advisory edit lock without restricting lock-less stores.
	 *
	 * @param store selected backend.
	 * @param id incident to edit.
	 * @throws StoreConflictException when an advisory lock is owned elsewhere.
	 */
	private static void claimEditLock(IncidentStore store, IncidentId id) {
		store.editLocks().ifPresent(locks -> {
			if (locks.isLockedElsewhere(id) || !locks.lock(id)) {
				throw new StoreLockConflictException("Incident is open in another window: " + id.value());
			}
		});
	}

	/**
	 * Loads an existing incident and persists a new period only when explicitly requested.
	 *
	 * @param store selected incident store.
	 * @param id selected incident identity, already locked by the caller when required.
	 * @param newPeriod whether to advance the existing incident.
	 * @param bringForwardCommunicationsPlan explicit ICS 205 carry-forward choice.
	 * @return loaded incident with the requested period transition applied.
	 */
	static AppData loadExistingIncident(IncidentStore store, IncidentId id, boolean newPeriod,
			boolean bringForwardCommunicationsPlan) {
		return loadExistingIncident(store, id, newPeriod, bringForwardCommunicationsPlan, false);
	}

	/**
	 * Loads a detached incident on the worker and optionally promotes its planned ICS 215 worksheet.
	 *
	 * @param store selected incident store.
	 * @param id selected incident identity.
	 * @param newPeriod whether to advance the existing incident.
	 * @param bringForwardCommunicationsPlan explicit ICS 205 carry-forward choice.
	 * @param promotePlannedIcs215 true to apply the worksheet's target dates after validation.
	 * @return loaded incident with the requested period transition applied.
	 */
	static AppData loadExistingIncident(IncidentStore store, IncidentId id, boolean newPeriod,
			boolean bringForwardCommunicationsPlan, boolean promotePlannedIcs215) {
		return PersistenceWorker.call(null, () -> {
			StoredIncident loaded = store.loadSnapshot(id);
			AppData data = loaded.data();
			if (newPeriod) {
				data.advanceToNewOperationalPeriod(bringForwardCommunicationsPlan, promotePlannedIcs215);
				store.save(id, data, loaded.revision());
			}
			return data;
		});
	}

	/**
	 * Creates the production PDF registry shared by standalone exports and IAP bundles.
	 *
	 * @return export service with the radio plan and legacy communications list registered independently.
	 */
	static PdfExportService createExportService() {
		return new PdfExportService(new Ics201PdfRenderer(), new Ics202PdfRenderer(),
				new Ics203PdfRenderer(), new Ics205PdfRenderer(), new Ics205aPdfRenderer(),
				new Ics207PdfRenderer(), new Ics204PdfRenderer(),
				new Ics206PdfRenderer(), new Ics206CaninePdfRenderer(), new Ics215PdfRenderer(),
				new Ics215aPdfRenderer(),
				new Ics208PdfRenderer(), new Ics214PdfRenderer(),
				new SarTaskAssignmentPdfRenderer(), new ClueLogPdfRenderer(),
				new Ics233CgPdfRenderer(), new ClueLogIcs233PdfRenderer());
	}
}
