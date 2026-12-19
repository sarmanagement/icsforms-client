/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.sarmanagement.icsforms.model.ActivityEventType;
import org.sarmanagement.icsforms.model.ActivityEventTypeCatalog;
import org.sarmanagement.icsforms.model.ActivityLogScope;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.Ics204Form;
import org.sarmanagement.icsforms.model.Ics201Form;
import org.sarmanagement.icsforms.model.Ics214Form;
import org.sarmanagement.icsforms.model.IapPhase;
import org.sarmanagement.icsforms.model.IncidentMode;
import org.sarmanagement.icsforms.model.PdfLayoutSettings;
import org.sarmanagement.icsforms.model.ResourceAssignment;
import org.sarmanagement.icsforms.model.SarTaskAssignment;
import org.sarmanagement.icsforms.model.UtcTimestamp;
import org.sarmanagement.icsforms.medical.OrsApiKeyStore;
import org.sarmanagement.icsforms.persistence.LocalRepository;
import org.sarmanagement.icsforms.persistence.IncidentId;
import org.sarmanagement.icsforms.persistence.IncidentStore;
import org.sarmanagement.icsforms.persistence.StoreConflictException;
import org.sarmanagement.icsforms.pdf.FormOrder;
import org.sarmanagement.icsforms.pdf.PdfExportService;
import org.sarmanagement.icsforms.validation.IncidentValidator;
import org.sarmanagement.icsforms.validation.ValidationMessage;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRadioButton;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;
import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.awt.event.KeyAdapter;
import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;
import java.util.Set;
import java.util.UUID;

/**
 * Main Swing frame for editing shared incident data, ICS 202, ICS 204, and SAR
 * task scaffolds.
 */
public class MainFrame extends JFrame {
	private static final String CORE_GROUP = "Core";
	private static final String ACTIVITY_LOGS_GROUP = "Activity Logs";
	/** Tab group for SAR-specific features hidden when mode is Generic. */
	private static final String SAR_ONLY_GROUP = "SAR Features";
	/** Independent regular action tracker tab group. */
	private static final String ACTION_TRACKER_GROUP = "Open Action Tracker";
	private static final String COMMUNICATIONS_GROUP = "Communications Plan (ICS 205)";
	private static final String ICS_215_GROUP = "Operational Planning Worksheet (ICS 215)";
	private static final String SAFETY_DASHBOARD_GROUP = "Safety Overview";
	private static final String DESCRIPTIVE_TABS_PREFERENCE = "descriptive-workspace-tabs";
	private static final String SHOW_OBJECTIVE_ASSESSMENTS_PREFERENCE = "show-objective-assessments";
	private static final List<WorkspaceId> WORKSPACE_ORDER = List.of(WorkspaceId.SHARED, WorkspaceId.ORG_CHART,
			WorkspaceId.ICS_201, WorkspaceId.ICS_202, WorkspaceId.ICS_204, WorkspaceId.ICS_215,
			WorkspaceId.ICS_205, WorkspaceId.MEDICAL, WorkspaceId.SAFETY, WorkspaceId.SAFETY_OVERVIEW,
			WorkspaceId.SAR_TASKS, WorkspaceId.OPEN_ACTION_TRACKER, WorkspaceId.ACTIVITY_LOG, WorkspaceId.CLUE_LOG,
			WorkspaceId.TCARDS);
	/** Tab group for T-Card (ICS 219) resource status tabs. */
	private static final String T_CARDS_GROUP = "T-Cards";
	/**
	 * Tab group for ICS 201 – shown by default only in the Initial Response phase.
	 */
	private static final String ICS_201_GROUP = "ICS 201 (Initial Response)";

	private final AppController controller;
	private final JLabel validationLabel = new JLabel("Ready", SwingConstants.LEFT);
	private final JLabel persistenceLabel = new JLabel("Durability: saved | Synchronization: not applicable");
	private final javax.swing.JButton retryPersistenceButton = new javax.swing.JButton("Retry save");
	private final List<java.awt.Window> atomicDisabledWindows = new ArrayList<>();
	private final IncidentContextPanel incidentContextPanel;
	private final OrganizationalChartPanel organizationalChartPanel;
	private final Ics201Panel ics201Panel;
	private final Ics202Panel ics202Panel;
	private final Ics204Panel ics204Panel;
	private final Ics205Panel ics205Panel;
	private final JCheckBoxMenuItem communicationsPlanItem = new JCheckBoxMenuItem(COMMUNICATIONS_GROUP);
	private final JCheckBoxMenuItem ics215Item = new JCheckBoxMenuItem(ICS_215_GROUP);
	private final JMenuItem bringForwardItem = new JMenuItem("Bring Forward…");
	private final Ics215Panel ics215Panel;
	private final Ics206Panel medicalPlanPanel;
	private final CanineMedicalPanel canineMedicalPanel;
	private final MedicalWorkspacePanel medicalWorkspacePanel;
	private final List<Ics214Panel> ics214Panels = new ArrayList<>();
	private final SarTaskPanel sarTaskPanel;
	private final ClueLogPanel clueLogPanel;
	private final OpenActionTrackerPanel openActionTrackerPanel;
	private final TCardPanel tCardPanel;
	private final SafetyPanel safetyPanel;
	private final SafetyDashboardPanel safetyDashboardPanel;
	private final JTabbedPane tabs = new JTabbedPane();
	private HostSharingDialog hostSharingDialog;
	private boolean hostTransitionActive;
	private IncidentStore hostLocalStore;
	private Path homeDirectory;
	private final JLabel connectionLabel = new JLabel("Standalone");
	private String authorityText = "Standalone";
	private transient org.sarmanagement.icsforms.persistence.ConnectionMonitor connectionMonitor;
	private transient org.sarmanagement.icsforms.persistence.ConnectionMonitor.Status connectionStatus;
	private long monitorGeneration;
	private List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation> outbox = List.of();
	private boolean outboxKnown;
	private boolean outboxRefreshInProgress;
	private boolean outboxRefreshAgain;
	private java.time.Instant cachedConfirmation;
	private long acceptedReceipts;
	private boolean unreviewedWorkHeld;
	private org.sarmanagement.icsforms.persistence.RemoteAccessException.Reason promptedCutoff;
	private final Map<WorkspaceId, java.time.Instant> acceptedWorkspaces = new EnumMap<>(WorkspaceId.class);
	private final Map<String, java.time.Instant> acceptedLogs = new LinkedHashMap<>();
	private Map<WorkspaceId, Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus>>
			workspaceQueueStatus = Map.of();
	private Map<String, Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus>>
			logQueueStatus = Map.of();
	private transient java.util.function.BiFunction<String, String,
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore> invitationRedeemer =
					(text, name) -> org.sarmanagement.icsforms.host.HostGateway.pair(text, name,
							code -> this.pairingListener.showCode(code));
	private volatile org.sarmanagement.icsforms.host.PairingListener pairingListener = PairingCodeWindow.listener();
	private JMenuItem newItem;
	private JMenuItem duplicateItem;
	private JMenuItem importIncidentItem;
	private volatile boolean remoteNewer;
	private java.util.function.Predicate<String> closeWhileSharingConfirmation = message -> DialogSupport
			.showWarningConfirm(this, "Stop sharing and close", message);
	private IncidentId hostedIncident;
	private final Preferences userPreferences = Preferences.userNodeForPackage(MainFrame.class);
	private boolean descriptiveTabs = userPreferences.getBoolean(DESCRIPTIVE_TABS_PREFERENCE, false);
	private boolean showObjectiveAssessments = userPreferences.getBoolean(SHOW_OBJECTIVE_ASSESSMENTS_PREFERENCE, false);
	private final Map<WorkspaceId, WorkspaceDefinition> workspaces = new EnumMap<>(WorkspaceId.class);
	private final Map<Component, WorkspaceDefinition> tabWorkspaces = new IdentityHashMap<>();
	private final List<WorkspaceId> registeredWorkspaceIds = new ArrayList<>();
	private final IdentityHashMap<Ics214Form, String> activityLogInstanceIds = new IdentityHashMap<>();
	private final Map<String, Ics214Form> activityLogFormsById = new LinkedHashMap<>();
	private final Map<String, Ics214Panel> activityLogPanelsById = new LinkedHashMap<>();
	private final Map<String, Boolean> groupVisible = new LinkedHashMap<>();
	private int lastSelectedTabIndex = -1;
	private boolean rebuildingTabs;
	private boolean canineMedicalManuallyOpened;
	private boolean safetyDashboardManuallyVisible;
	private IapPhase lastKnownPhase;
	private AppData lastRefreshedIncident;
	private final Map<Component, UiRefreshState> editorRefreshStates = new IdentityHashMap<>();
	private final UiRefreshState tabRefreshState = new UiRefreshState();
	private final Set<Ics214Form> closedLogForms = new HashSet<>();
	private AppData lastData;
	private AppController.EditorCommitBinding editorCommitBinding;
	private AppController.IncidentChangeSubscription editorChangeSubscription;
	private Component lastFocusedEditor;
	private final Map<JTextComponent, String> editorTextBaselines = new IdentityHashMap<>();
	private final List<Component> pendingDraftComponents = new ArrayList<>();
	private final Map<Component, javax.swing.event.DocumentListener> pendingDraftDocumentListeners =
			new IdentityHashMap<>();
	private final KeyAdapter pendingDraftKeyListener = new KeyAdapter() {
		/** Rebinds a preserved draft after the operator edits it against the latest model. */
		@Override
		public void keyTyped(java.awt.event.KeyEvent event) {
			confirmPendingDraft(event.getComponent());
		}
	};
	private final javax.swing.Timer autosaveRetry = createAutosaveRetry();
	private boolean restoringEditorState;
	private final Map<Component, String> pendingDraftSharedText = new IdentityHashMap<>();
	private final Map<Component, DraftMark> pendingDraftMarks = new IdentityHashMap<>();
	private boolean flushingForAutosave;
	private java.util.function.Function<List<DraftConflictDialog.Conflict>, List<String>> draftConflictResolver =
			conflicts -> DraftConflictDialog.show(this, conflicts);
	private boolean restoringTabSelection;
	private boolean pendingEditorConflict;
	private final PropertyChangeListener focusOwnerListener = event -> focusOwnerChanged(event.getOldValue(),
			event.getNewValue());

	private final java.awt.event.AWTEventListener entryListener = this::entryEvent;

	/**
	 * Schedules an autosave as soon as the user finishes a keystroke in an edited text field or table cell, or
	 * toggles a combo box or check box, so entered data is saved without waiting for focus to leave the field.
	 *
	 * @param event AWT event observed application-wide.
	 */
	void entryEvent(java.awt.AWTEvent event) {
		if (restoringEditorState || !(event.getSource() instanceof java.awt.Component component)
				|| !javax.swing.SwingUtilities.isDescendingFrom(component, this)) {
			return;
		}
		if (event instanceof java.awt.event.KeyEvent key && key.getID() == java.awt.event.KeyEvent.KEY_RELEASED
				&& component instanceof JTextComponent text && text.isEditable()) {
			if (isTableEditor(text) || (editorTextBaselines.containsKey(text)
					&& !java.util.Objects.equals(text.getText(), editorTextBaselines.get(text)))) {
				controller.markEditorDraftDirty();
			}
		} else if (event instanceof java.awt.event.ActionEvent
				&& (component instanceof javax.swing.JComboBox<?> || component instanceof javax.swing.JCheckBox)
				&& component.isFocusOwner()) {
			controller.markEditorDraftDirty();
		}
	}

	/**
	 * Tells whether the operator is still typing in a control. Autosave flushes every editor, which can end a
	 * table cell edit or move focus, so it waits until the control is left and is then saved as finished input.
	 *
	 * @return true when the focused control holds edited, uncommitted text.
	 */
	boolean entryInProgress() {
		java.awt.Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		if (!(owner instanceof JTextComponent text) || !text.isEditable()
				|| !javax.swing.SwingUtilities.isDescendingFrom(text, this)) {
			return false;
		}
		return isTableEditor(text) || (editorTextBaselines.containsKey(text)
				&& !java.util.Objects.equals(text.getText(), editorTextBaselines.get(text)));
	}

	/**
	 * Tracks the focused editor and schedules an autosave when an edited field loses focus, because finished
	 * input must be committed and saved without an explicit save action.
	 *
	 * @param previous component that lost focus, or null.
	 * @param owner component that gained focus, or null.
	 */
	void focusOwnerChanged(Object previous, Object owner) {
		if (restoringEditorState) {
			return;
		}
		if (owner instanceof JTextComponent text && javax.swing.SwingUtilities.isDescendingFrom(text, this)) {
			lastFocusedEditor = text;
		}
		if (previous instanceof JTextComponent left && left.isEditable()
				&& javax.swing.SwingUtilities.isDescendingFrom(left, this) && !isTableEditor(left)
				&& editorTextBaselines.containsKey(left)
				&& !java.util.Objects.equals(left.getText(), editorTextBaselines.get(left))) {
			controller.markEditorDraftDirty();
		}
	}

	/**
	 * Creates the main application frame.
	 *
	 * @param data
	 *            initial data.
	 * @param repository
	 *            persistence repository.
	 * @param exportService
	 *            PDF export service.
	 * @param validator
	 *            validation service.
	 * @param defaultDirectory
	 *            default directory for file chooser startup.
	 * @deprecated use the incident-store constructor for new application code.
	 */
	@Deprecated
	public MainFrame(AppData data, LocalRepository repository, PdfExportService exportService,
			IncidentValidator validator, Path defaultDirectory) {
		this(new AppController(data, repository, exportService, validator), defaultDirectory);
	}

	/**
	 * Creates the editor for a store-backed incident.
	 *
	 * @param data loaded incident data.
	 * @param store incident store.
	 * @param incidentId active incident identifier.
	 * @param exportService PDF export service.
	 * @param validator validation service.
	 * @param defaultDirectory default directory for file choosers.
	 */
	public MainFrame(AppData data, IncidentStore store, IncidentId incidentId, PdfExportService exportService,
			IncidentValidator validator, Path defaultDirectory) {
		this(new AppController(data, store, incidentId, exportService, validator), defaultDirectory);
	}

	/**
	 * Initializes the editor with its incident controller.
	 *
	 * @param controller incident controller.
	 * @param defaultDirectory default directory for file choosers.
	 */
	private MainFrame(AppController controller, Path defaultDirectory) {
		super("ICS Forms Desktop");
		ApplicationIcon.install(this);
		this.controller = controller;
		this.homeDirectory = defaultDirectory;
		this.lastData = controller.getData();
		if (Boolean.getBoolean("icsforms.testMode")) {
			this.controller.setAutosaveErrorHandler(exception -> {
				throw new IllegalStateException("Unexpected autosave persistence failure", exception);
			});
		} else {
			this.controller.setAutosaveErrorHandler(this::autosaveFailed);
		}
		this.controller.setAutosaveDeferral(this::entryInProgress);
		this.incidentContextPanel = new IncidentContextPanel(controller);
		this.organizationalChartPanel = new OrganizationalChartPanel(controller);
		this.ics201Panel = new Ics201Panel(controller);
		this.ics202Panel = new Ics202Panel(controller);
		this.ics204Panel = new Ics204Panel(controller);
		this.ics205Panel = new Ics205Panel(controller);
		this.ics215Panel = new Ics215Panel(controller);
		this.medicalPlanPanel = new Ics206Panel(controller);
		this.canineMedicalPanel = new CanineMedicalPanel(controller, defaultDirectory);
		this.medicalWorkspacePanel = new MedicalWorkspacePanel(medicalPlanPanel, canineMedicalPanel);
		medicalWorkspacePanel.setAfterPlanCommit(this::rebaseEditorCommitBinding);
		this.sarTaskPanel = new SarTaskPanel(controller);
		this.clueLogPanel = new ClueLogPanel(controller);
		this.openActionTrackerPanel = new OpenActionTrackerPanel(controller);
		this.tCardPanel = new TCardPanel(controller);
		this.safetyPanel = new SafetyPanel(controller);
		this.safetyDashboardPanel = new SafetyDashboardPanel(this::openWorkspace);
		controller.setPlanReuseEditorCallbacks(
				() -> {
					flushingForAutosave = true;
					try {
						if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
							throw new IllegalStateException("Refresh the active editor before reusing a plan.");
						}
					} finally {
						flushingForAutosave = false;
					}
				}, this::refreshFromModel);
		controller.setEditorDraftReasonProbe(this::pendingEditorInputReason);
		safetyPanel.setExportRequest(formKey -> openFormsExportDialog(defaultDirectory, formKey));
		medicalPlanPanel.setExportRequest(formKey -> openFormsExportDialog(defaultDirectory, formKey));
		canineMedicalPanel.setExportRequest(formKey -> openFormsExportDialog(defaultDirectory, formKey));
		controller.setPersonnelCardCreator(tCardPanel::createPersonnelCardFromPicker);
		ics204Panel.setOn214Request(this::addOrOpenLog214ForResource);
		ics204Panel.setOnEditSarTaskRequest(this::openSarTaskEditorForAssignment);
		ics204Panel.setOnChangeSarTaskStatusRequest(sarTaskPanel::openTaskStatusDialogByAssignmentId);
		sarTaskPanel.setOn214Request(this::openIcs214ForSarTask);
		sarTaskPanel.setOnNewAssignmentRequest(ics204Panel::openNewAssignmentEditor);
		sarTaskPanel.setOnEditIcs204AssignmentRequest(this::openIcs204EditorForAssignment);
		tCardPanel.setOnEditSarAssignmentRequest(assignmentId -> openSarTaskEditorForAssignment(assignmentId, false));
		ics204Panel.setOnAddLogEntryRequest((source, assignment) -> showAddLogEntry(
				new LogEntryContext(source, "", assignment.getAssignmentId(), assignment.getResourceIdentifier())));
		sarTaskPanel.setOnAddLogEntryRequest((source, assignment) -> showAddLogEntry(
				new LogEntryContext(source, assignment.getTaskId(), assignment.getAssignmentId(),
						org.sarmanagement.icsforms.model.SarTaskSupport.taskResourceDisplayLabel(assignment))));
		sarTaskPanel.setOnQuickLogRequest(this::showQuickLogEntry);
		tCardPanel.setTaskGroupActionHandlers(sarTaskPanel::openLogEntryForAssignment,
				sarTaskPanel::quickLogItemsForAssignment, sarTaskPanel::openTaskStatusDialogByAssignmentId,
				sarTaskPanel::addResourcesToPlannedAssignment);
		tCardPanel.setOnAddLogEntryRequest(this::showAddLogEntry);
		groupVisible.put(CORE_GROUP, true);
		groupVisible.put(ACTIVITY_LOGS_GROUP, true);
		groupVisible.put(SAR_ONLY_GROUP, controller.getIncidentMode() == IncidentMode.SAR);
		groupVisible.put(ICS_201_GROUP, controller.getIapPhase() == IapPhase.INITIAL_RESPONSE);
		groupVisible.put(T_CARDS_GROUP, true);
		groupVisible.put(ACTION_TRACKER_GROUP, controller.getData().isOpenActionTrackerEnabled());
		groupVisible.put(COMMUNICATIONS_GROUP, controller.getData().isIcs205Enabled());
		groupVisible.put(ICS_215_GROUP, controller.getData().isIcs215Enabled());
		medicalWorkspacePanel.setCanineVisible(controller.getData().isCanineMedicalWorkspaceEligible());
		groupVisible.put(SAFETY_DASHBOARD_GROUP, safetyDashboardManuallyVisible);
		registerWorkspace(WorkspaceId.SHARED, incidentContextPanel, AppController.LinkSource.SHARED, CORE_GROUP);
		registerWorkspace(WorkspaceId.ORG_CHART, organizationalChartPanel, AppController.LinkSource.ORG_CHART,
				CORE_GROUP);
		registerWorkspace(WorkspaceId.ICS_201, ics201Panel, AppController.LinkSource.NONE, ICS_201_GROUP);
		registerWorkspace(WorkspaceId.ICS_202, ics202Panel, AppController.LinkSource.ICS202, CORE_GROUP);
		registerWorkspace(WorkspaceId.ICS_204, ics204Panel, AppController.LinkSource.ICS204, CORE_GROUP);
		registerWorkspace(WorkspaceId.ICS_215, ics215Panel, AppController.LinkSource.NONE, ICS_215_GROUP);
		registerWorkspace(WorkspaceId.ICS_205, ics205Panel, AppController.LinkSource.NONE, COMMUNICATIONS_GROUP);
		registerWorkspace(WorkspaceId.MEDICAL, medicalWorkspacePanel, AppController.LinkSource.NONE, CORE_GROUP);
		registerNestedWorkspace(WorkspaceId.HUMAN_MEDICAL_PLAN, medicalWorkspacePanel);
		registerNestedWorkspace(WorkspaceId.CANINE_MEDICAL_PLAN, medicalWorkspacePanel);
		registerWorkspace(WorkspaceId.SAFETY, safetyPanel, AppController.LinkSource.NONE, CORE_GROUP);
		registerWorkspace(WorkspaceId.SAFETY_OVERVIEW, safetyDashboardPanel, AppController.LinkSource.NONE,
				SAFETY_DASHBOARD_GROUP);
		registerWorkspace(WorkspaceId.SAR_TASKS, sarTaskPanel, AppController.LinkSource.NONE, SAR_ONLY_GROUP);
		registerWorkspace(WorkspaceId.CLUE_LOG, clueLogPanel, AppController.LinkSource.NONE, SAR_ONLY_GROUP);
		registerWorkspace(WorkspaceId.OPEN_ACTION_TRACKER, openActionTrackerPanel, AppController.LinkSource.NONE,
				ACTION_TRACKER_GROUP);
		registerWorkspace(WorkspaceId.TCARDS, tCardPanel, AppController.LinkSource.NONE, T_CARDS_GROUP);
		setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
		addWindowListener(new java.awt.event.WindowAdapter() {
			/** Saves pending edits before the window closes. */
			/** {@inheritDoc} */
			@Override
			public void windowClosing(java.awt.event.WindowEvent event) {
				closeAfterSave();
			}

			/** {@inheritDoc} */
			@Override
			public void windowClosed(java.awt.event.WindowEvent event) {
				closeOwnedResources();
			}
		});
		KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.addPropertyChangeListener("focusOwner", focusOwnerListener);
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(entryListener,
				java.awt.AWTEvent.KEY_EVENT_MASK | java.awt.AWTEvent.ACTION_EVENT_MASK);
		setPreferredSize(new Dimension(1120, 820));
		setJMenuBar(createMenuBar(defaultDirectory));
		setLayout(new BorderLayout(8, 8));

		JPanel content = new JPanel(new BorderLayout(8, 8));
		content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		tabs.addChangeListener(event -> {
			if (rebuildingTabs || restoringTabSelection) {
				return;
			}

			int selectedIndex = tabs.getSelectedIndex();
			if (selectedIndex == lastSelectedTabIndex) {
				return;
			}
			long previousRevision = controller.captureEditorCommitBinding().revision();
			if (lastSelectedTabIndex >= 0) {
				if (!pushToModel(linkSourceForTab(lastSelectedTabIndex))) {
					restoringTabSelection = true;
					tabs.setSelectedIndex(lastSelectedTabIndex);
					restoringTabSelection = false;
					return;
				}
			}
			if (previousRevision != controller.captureEditorCommitBinding().revision()) {
				refreshFromModel(false);
			}
			lastSelectedTabIndex = tabs.getSelectedIndex();
		});
		content.add(tabs, BorderLayout.CENTER);

		validationLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
		// The connection text is long once sharing; on its own row it is clipped instead of painting over the
		// validation text beside it.
		connectionLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));
		JPanel statusPanel = new JPanel(new BorderLayout());
		JPanel statusRow = new JPanel(new BorderLayout());
		statusRow.add(validationLabel, BorderLayout.CENTER);
		statusPanel.add(connectionLabel, BorderLayout.NORTH);
		statusPanel.add(statusRow, BorderLayout.CENTER);
		JPanel persistencePanel = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT));
		persistencePanel.add(persistenceLabel);
		persistencePanel.add(retryPersistenceButton);
		retryPersistenceButton.addActionListener(event -> controller.retryPersistence());
		statusRow.add(persistencePanel, BorderLayout.EAST);
		controller.setPersistenceStatusHandler(this::refreshPersistenceStatus);
		controller.setPersistenceWaitHandler(waiting -> refreshIncidentInputAvailability());
		add(content, BorderLayout.CENTER);
		add(statusPanel, BorderLayout.SOUTH);
		refreshFromModel();
		windowData = controller.getData();
		editorChangeSubscription = controller.addIncidentChangeListener(this::refreshEditorsAfterCommit);
		lastSelectedTabIndex = tabs.getSelectedIndex();
		pack();
		setLocationRelativeTo(null);
	}

	/** Releases live-editor listeners before disposing the frame. */
	@Override
	public void dispose() {
		detachMonitor();
		if (editorChangeSubscription != null) {
			editorChangeSubscription.close();
			editorChangeSubscription = null;
		}
		KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.removePropertyChangeListener("focusOwner", focusOwnerListener);
		java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(entryListener);
		autosaveRetry.stop();
		clearPendingDraft();
		editorTextBaselines.clear();
		super.dispose();
	}

	/** Action key of the confirmed Ctrl+Q exit shortcut. */
	private static final String EXIT_SHORTCUT_ACTION = "confirmExit";

	/**
	 * Builds a menu accelerator using the platform's menu shortcut key (Ctrl, or Command on macOS).
	 *
	 * @param keyCode {@link KeyEvent} key code.
	 * @param shift whether Shift is also required.
	 * @return the accelerator keystroke.
	 */
	private static javax.swing.KeyStroke shortcut(int keyCode, boolean shift) {
		int modifiers = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		return javax.swing.KeyStroke.getKeyStroke(keyCode, shift ? modifiers | java.awt.event.InputEvent.SHIFT_DOWN_MASK : modifiers);
	}

	/**
	 * Builds the application menu for file, saved-incident management and export workflows.
	 *
	 * @param defaultDirectory
	 *            default chooser directory.
	 * @return configured menu bar.
	 */
	private JMenuBar createMenuBar(Path defaultDirectory) {
		JMenuBar bar = new JMenuBar();
		JMenu fileMenu = new JMenu("File");
		fileMenu.setMnemonic(KeyEvent.VK_F);
		JMenu viewMenu = new JMenu("View");
		viewMenu.setMnemonic(KeyEvent.VK_V);
		JMenu importMenu = new JMenu("Import");
		importMenu.setMnemonic(KeyEvent.VK_I);
		JMenu exportMenu = new JMenu("Export");
		exportMenu.setMnemonic(KeyEvent.VK_X);
		JMenu logsMenu = new JMenu("Logs");
		logsMenu.setMnemonic(KeyEvent.VK_L);
		JMenu configMenu = new JMenu("Configuration");
		configMenu.setMnemonic(KeyEvent.VK_C);
		JCheckBoxMenuItem descriptiveTabsItem = new JCheckBoxMenuItem("Descriptive tab labels", descriptiveTabs);
		descriptiveTabsItem.addActionListener(event -> {
			descriptiveTabs = descriptiveTabsItem.isSelected();
			userPreferences.putBoolean(DESCRIPTIVE_TABS_PREFERENCE, descriptiveTabs);
			rebuildVisibleTabs();
		});
		configMenu.add(descriptiveTabsItem);
		JMenu logsListMenu = new JMenu("Go to Log");
		logsListMenu.setMnemonic(KeyEvent.VK_G);
		JMenu rolePanelsMenu = new JMenu("Role Panels");
		JMenuItem safetyRolePanel = new JMenuItem("Safety Officer");
		safetyRolePanel.addActionListener(
				event -> RolePanelWindows.openSafety(this, controller, this::openWorkspace));
		JMenuItem medicalRolePanel = new JMenuItem("Medical Unit Leader");
		medicalRolePanel.addActionListener(
				event -> RolePanelWindows.openMedicalUnitLeader(this, controller, this::openWorkspace));
		JMenuItem operationsRolePanel = new JMenuItem("Operations");
		operationsRolePanel.addActionListener(event -> openOperationsRolePanel());
		JMenuItem incidentCommandRolePanel = new JMenuItem("Incident Command");
		incidentCommandRolePanel.addActionListener(event -> openIncidentCommandRolePanel());
		JMenuItem communicationsRolePanel = new JMenuItem("Communications Unit");
		communicationsRolePanel.addActionListener(event -> openCommunicationsRolePanel());
		rolePanelsMenu.add(incidentCommandRolePanel);
		rolePanelsMenu.add(safetyRolePanel);
		rolePanelsMenu.add(medicalRolePanel);
		rolePanelsMenu.add(operationsRolePanel);
		rolePanelsMenu.add(communicationsRolePanel);
		viewMenu.add(rolePanelsMenu);
		viewMenu.addSeparator();
		JMenuItem activityTimelineItem = new JMenuItem("ICP Activity Timeline…");
		activityTimelineItem.addActionListener(event -> {
			if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
				return;
			}
			new IcpActivityTimelineDialog(this, controller, this::showAddLogEntry,
					this::openTimelineAssignment, request -> showAddLogEntry(request.context(), request.eventTypeId(),
							request.activity())).setVisible(true);
		});
		viewMenu.add(activityTimelineItem);
		viewMenu.addSeparator();
		JMenuItem humanMedicalReference = new JMenuItem("Human Medical Reference — ICS 206");
		humanMedicalReference.setMnemonic(KeyEvent.VK_H);
		humanMedicalReference.addActionListener(
				event -> HumanMedicalReferenceWindow.open(this, controller, this::openWorkspace));
		JMenuItem canineMedicalReference = new JMenuItem("Canine Medical Reference — adapted ICS 206CANINE");
		canineMedicalReference.setMnemonic(KeyEvent.VK_K);
		canineMedicalReference.addActionListener(
				event -> CanineMedicalReferenceWindow.open(this, controller, this::openWorkspace));
		viewMenu.add(humanMedicalReference);
		viewMenu.add(canineMedicalReference);
		viewMenu.addSeparator();
		JMenu openLogInNewWindowMenu = new JMenu("Open Log in New Window");
		openLogInNewWindowMenu.setMnemonic(KeyEvent.VK_O);

		newItem = new JMenuItem("New…");
		newItem.setMnemonic(KeyEvent.VK_N);
		newItem.setAccelerator(shortcut(KeyEvent.VK_N, false));
		newItem.addActionListener(event -> {
			if (controller.getStore() == null || !saveBeforeSwitch()) {
				return;
			}
			StartupDialog startup = new StartupDialog(MainFrame.this, controller.getStore(), false);
			startup.setVisible(true);
			StartupDialog.StartupAction action = startup.getChosenAction();
			if (action == null) {
				return; // cancelled
			}
			IncidentId previousIncidentId = controller.getActiveIncidentId();
			try {
				switch (action) {
					case OPEN_EXISTING -> controller.open(startup.getChosenIncidentId());
					case OPEN_NEW_PERIOD -> {
						controller.open(startup.getChosenIncidentId());
						boolean promote = startup.isPromotePlannedIcs215();
						if (!promote || Ics215PromotionDialog.confirm(this, controller.getData())) {
							controller.newOperationalPeriod(false, promote);
						}
					}
					case NEW_PRE_OP, NEW_INITIAL_RESPONSE, NEW_OPERATIONAL_PERIOD -> {
						IapPhase phase = switch (action) {
							case NEW_INITIAL_RESPONSE -> IapPhase.INITIAL_RESPONSE;
							case NEW_OPERATIONAL_PERIOD -> IapPhase.DURING_OP;
							default -> IapPhase.PRE_OP;
						};
						controller.newDocument(phase, startup.getChosenMode());
					}
				}
				refreshFromModel();
			} catch (RuntimeException exception) {
				restoreActiveSnapshot(previousIncidentId, exception);
				showSaveError(exception);
			}
		});

		JMenuItem openItem = new JMenuItem("Open…");
		openItem.setMnemonic(KeyEvent.VK_O);
		openItem.setAccelerator(shortcut(KeyEvent.VK_O, false));
		openItem.addActionListener(event -> showIncidentManager());

		JMenuItem manageIncidentsItem = new JMenuItem("Manage Incidents…");
		manageIncidentsItem.addActionListener(event -> showIncidentManager());

		JMenuItem saveItem = new JMenuItem("Save");
		saveItem.setMnemonic(KeyEvent.VK_S);
		saveItem.setAccelerator(shortcut(KeyEvent.VK_S, false));
		saveItem.addActionListener(event -> {
			AppController.LinkSource source = linkSourceForTab(tabs.getSelectedIndex());
			if (!pushToModel(source)) {
				return;
			}
			try {
				controller.saveAsync(source, failure -> {
					if (failure == null) {
						refreshStatus();
					} else {
						showSaveError(failure);
					}
				});
			} catch (RuntimeException exception) {
				showSaveError(exception);
			}
		});

		JMenuItem saveAsItem = new JMenuItem("Export Incident JSON…");
		saveAsItem.setMnemonic(KeyEvent.VK_A);
		saveAsItem.setAccelerator(shortcut(KeyEvent.VK_S, true));
		saveAsItem.addActionListener(event -> chooseFile(defaultDirectory, true, path -> {
			AppController.LinkSource source = linkSourceForTab(tabs.getSelectedIndex());
			if (!pushToModel(source)) {
				return;
			}
			try {
				controller.saveAs(path, source);
				refreshStatus();
			} catch (RuntimeException exception) {
				showSaveError(exception);
			}
		}));

		JMenuItem exitItem = new JMenuItem("Exit");
		exitItem.setMnemonic(KeyEvent.VK_E);
		exitItem.setAccelerator(shortcut(KeyEvent.VK_Q, false));
		exitItem.addActionListener(event -> {
			closeAfterSave();
		});
		// A root-pane binding takes precedence over the menu accelerator, so the shortcut can confirm while
		// choosing Exit from the menu stays immediate.
		getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(shortcut(KeyEvent.VK_Q, false),
				EXIT_SHORTCUT_ACTION);
		getRootPane().getActionMap().put(EXIT_SHORTCUT_ACTION, new javax.swing.AbstractAction() {
			@Override
			public void actionPerformed(java.awt.event.ActionEvent event) {
				if (JOptionPane.showConfirmDialog(MainFrame.this, "Exit the application?", "Confirm exit",
						JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
					closeAfterSave();
				}
			}
		});

		duplicateItem = new JMenuItem("Duplicate Incident");
		duplicateItem.addActionListener(event -> {
			if (!saveBeforeSwitch()) {
				return;
			}
			try {
				controller.duplicateIncident();
				refreshFromModel();
			} catch (RuntimeException exception) {
				showSaveError(exception);
			}
		});
		importIncidentItem = new JMenuItem("Import Incident JSON…");
		importIncidentItem.addActionListener(event -> chooseFile(defaultDirectory, false, path -> {
			if (!saveBeforeSwitch()) {
				return;
			}
			try {
				if (controller.importIncident(path)) {
					refreshFromModel();
					ImportReportDialog.show(this, path, true, controller.getLastImportProblems());
				} else {
					JOptionPane.showMessageDialog(this, "No incident was imported.", "Import Incident",
							JOptionPane.WARNING_MESSAGE);
				}
			} catch (org.sarmanagement.icsforms.persistence.ImportValidationException exception) {
				ImportReportDialog.show(this, exception.getSourceFile(), false, exception.getProblems());
			} catch (RuntimeException exception) {
				showSaveError(exception);
			}
		}));

		for (Map.Entry<String, Boolean> entry : groupVisible.entrySet()) {
			// CORE_GROUP is always visible; SAR_ONLY_GROUP is controlled exclusively by the
			// Incident Mode menu (Configuration > Incident Mode) and must not appear here.
			if (CORE_GROUP.equals(entry.getKey()) || SAR_ONLY_GROUP.equals(entry.getKey())
					|| ACTION_TRACKER_GROUP.equals(entry.getKey()) || COMMUNICATIONS_GROUP.equals(entry.getKey())
					|| ICS_215_GROUP.equals(entry.getKey())) {
				continue;
			}
			JCheckBoxMenuItem item = new JCheckBoxMenuItem(entry.getKey(), entry.getValue());
			item.addActionListener(event -> {
				groupVisible.put(entry.getKey(), item.isSelected());
				if (SAFETY_DASHBOARD_GROUP.equals(entry.getKey())) {
					safetyDashboardManuallyVisible = item.isSelected();
				}
				if (SAFETY_DASHBOARD_GROUP.equals(entry.getKey()) && item.isSelected()) {
					openWorkspace(WorkspaceDestination.of(WorkspaceId.SAFETY_OVERVIEW));
				} else {
					rebuildVisibleTabs();
				}
				refreshStatus();
			});
			viewMenu.add(item);
		}
		JMenuItem openCaninePlanItem = new JMenuItem("Open Canine Medical Plan (saved workspace)");
		openCaninePlanItem.addActionListener(
				event -> openWorkspace(WorkspaceDestination.canineMedicalPlan()));
		viewMenu.add(openCaninePlanItem);
		communicationsPlanItem.setSelected(controller.getData().isIcs205Enabled());
		communicationsPlanItem.addActionListener(event -> {
			if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
				return;
			}
			controller.getData().setIcs205Enabled(communicationsPlanItem.isSelected());
			controller.markDirty();
			refreshFromModel();
			if (communicationsPlanItem.isSelected()) {
				openWorkspace(WorkspaceDestination.of(WorkspaceId.ICS_205));
			}
		});
		viewMenu.add(communicationsPlanItem);
		ics215Item.setSelected(controller.getData().isIcs215Enabled());
		ics215Item.addActionListener(event -> {
			if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
				return;
			}
			controller.getData().setIcs215Enabled(ics215Item.isSelected());
			controller.markDirty();
			refreshFromModel();
			if (ics215Item.isSelected()) {
				openWorkspace(WorkspaceDestination.of(WorkspaceId.ICS_215));
			}
		});
		viewMenu.add(ics215Item);

		JMenuItem exportFormsPdfItem = new JMenuItem("Export forms as PDF…");
		exportFormsPdfItem.setMnemonic(KeyEvent.VK_P);
		exportFormsPdfItem.setAccelerator(shortcut(KeyEvent.VK_P, false));
		exportFormsPdfItem.addActionListener(event -> openFormsExportDialog(defaultDirectory));

		JMenuItem exportResourcesCsvItem = new JMenuItem("Export resources as CSV…");
		exportResourcesCsvItem.setMnemonic(KeyEvent.VK_R);
		exportResourcesCsvItem.addActionListener(event -> tCardPanel.exportToCsv());

		JMenuItem importResourcesCsvItem = new JMenuItem("Import Resources from CSV…");
		importResourcesCsvItem.setMnemonic(KeyEvent.VK_M);
		importResourcesCsvItem.addActionListener(event -> tCardPanel.importFromCsv());

		JMenuItem addLogItem = new JMenuItem("Add Log");
		addLogItem.setMnemonic(KeyEvent.VK_A);
		addLogItem.addActionListener(event -> addLog());

		JMenuItem removeLogItem = new JMenuItem("Remove Log");
		removeLogItem.setMnemonic(KeyEvent.VK_R);
		removeLogItem.addActionListener(event -> removeLog());

		logsMenu.addMenuListener(new MenuListener() {
			@Override
			/** {@inheritDoc} */
			public void menuSelected(MenuEvent event) {
				rebuildLogsListMenu(logsListMenu);
				rebuildOpenLogInNewWindowMenu(openLogInNewWindowMenu);
			}

			@Override
			/** {@inheritDoc} */
			public void menuDeselected(MenuEvent event) {
			}

			@Override
			/** {@inheritDoc} */
			public void menuCanceled(MenuEvent event) {
			}
		});

		fileMenu.add(newItem);
		applyStoreCapabilities();
		fileMenu.add(openItem);
		fileMenu.add(manageIncidentsItem);
		fileMenu.add(saveItem);
		fileMenu.add(saveAsItem);
		fileMenu.add(duplicateItem);
		bringForwardItem.addActionListener(event -> openBringForwardPlans());
		fileMenu.add(bringForwardItem);
		fileMenu.addSeparator();
		fileMenu.add(exitItem);
		exportMenu.add(exportFormsPdfItem);
		exportMenu.add(exportResourcesCsvItem);
		JMenuItem exportChannels = new JMenuItem("Export communications plan CSV…");
		exportChannels.addActionListener(event -> new RadioChannelCsvDialogs(ics205Panel, controller).exportCsv(false));
		exportMenu.add(exportChannels);
		JMenuItem exportChirp = new JMenuItem("Export communications plan CHIRP CSV…");
		exportChirp.addActionListener(event -> new RadioChannelCsvDialogs(ics205Panel, controller).exportCsv(true));
		exportMenu.add(exportChirp);
		importMenu.add(importIncidentItem);
		JMenuItem importChannels = new JMenuItem("Import communications plan CSV…");
		importChannels.addActionListener(event -> new RadioChannelCsvDialogs(ics205Panel, controller).importCsv());
		importMenu.add(importChannels);
		JMenuItem importChirp = new JMenuItem("Import communications plan CHIRP CSV…");
		importChirp.addActionListener(event -> new RadioChannelCsvDialogs(ics205Panel, controller).importCsv(true));
		importMenu.add(importChirp);
		logsMenu.add(logsListMenu);
		logsMenu.add(openLogInNewWindowMenu);
		logsMenu.addSeparator();
		logsMenu.add(addLogItem);
		logsMenu.add(removeLogItem);
		rebuildLogsListMenu(logsListMenu);
		rebuildOpenLogInNewWindowMenu(openLogInNewWindowMenu);
		JMenuItem manageEventTypesItem = new JMenuItem("Manage Event Types…");
		manageEventTypesItem.setMnemonic(KeyEvent.VK_E);
		manageEventTypesItem.addActionListener(event -> manageEventTypes());
		configMenu.add(manageEventTypesItem);
		JMenuItem pdfExportSettingsItem = new JMenuItem("PDF Export…");
		pdfExportSettingsItem.setMnemonic(KeyEvent.VK_P);
		pdfExportSettingsItem.addActionListener(event -> openPdfExportSettingsDialog());
		configMenu.add(pdfExportSettingsItem);
		JMenuItem actionSettingsItem = new JMenuItem("Open Action Tracker…");
		actionSettingsItem.addActionListener(event -> openActionSettingsDialog());
		configMenu.add(actionSettingsItem);
		JMenuItem medicalRoutingSettingsItem = new JMenuItem("Medical Routing (OpenRouteService)…");
		medicalRoutingSettingsItem.addActionListener(event -> openMedicalRoutingSettingsDialog());
		configMenu.add(medicalRoutingSettingsItem);
		JCheckBoxMenuItem showObjectiveAssessmentsItem = new JCheckBoxMenuItem("Show objective assessments",
				showObjectiveAssessments);
		showObjectiveAssessmentsItem.getAccessibleContext().setAccessibleName("Show objective assessments");
		showObjectiveAssessmentsItem.addActionListener(event -> {
			showObjectiveAssessments = showObjectiveAssessmentsItem.isSelected();
			userPreferences.putBoolean(SHOW_OBJECTIVE_ASSESSMENTS_PREFERENCE, showObjectiveAssessments);
			RolePanelWindows.setObjectiveAssessmentsVisible(controller.getData(), showObjectiveAssessments);
		});
		configMenu.add(showObjectiveAssessmentsItem);

		JMenu modeMenu = new JMenu("Incident Mode");
		modeMenu.setMnemonic(KeyEvent.VK_M);
		ButtonGroup modeGroup = new ButtonGroup();
		JRadioButtonMenuItem sarModeItem = new JRadioButtonMenuItem("SAR Mode",
				controller.getIncidentMode() == IncidentMode.SAR);
		sarModeItem.setMnemonic(KeyEvent.VK_S);
		JRadioButtonMenuItem genericModeItem = new JRadioButtonMenuItem("Generic Incident Mode",
				controller.getIncidentMode() == IncidentMode.GENERIC);
		genericModeItem.setMnemonic(KeyEvent.VK_G);
		sarModeItem.addActionListener(e -> setIncidentMode(IncidentMode.SAR));
		genericModeItem.addActionListener(e -> setIncidentMode(IncidentMode.GENERIC));
		modeGroup.add(sarModeItem);
		modeGroup.add(genericModeItem);
		modeMenu.add(sarModeItem);
		modeMenu.add(genericModeItem);
		configMenu.addSeparator();
		configMenu.add(modeMenu);

		JMenu iapPhaseMenu = new JMenu("IAP Phase");
		iapPhaseMenu.setMnemonic(KeyEvent.VK_A);
		ButtonGroup phaseGroup = new ButtonGroup();
		JRadioButtonMenuItem preOpItem = new JRadioButtonMenuItem("Pre-Operational (planning)",
				controller.getIapPhase() == IapPhase.PRE_OP);
		preOpItem.setMnemonic(KeyEvent.VK_P);
		JRadioButtonMenuItem initialResponseItem = new JRadioButtonMenuItem("Initial Incident Response",
				controller.getIapPhase() == IapPhase.INITIAL_RESPONSE);
		initialResponseItem.setMnemonic(KeyEvent.VK_I);
		JRadioButtonMenuItem duringOpItem = new JRadioButtonMenuItem("Subsequent Operational Period",
				controller.getIapPhase() == IapPhase.DURING_OP);
		duringOpItem.setMnemonic(KeyEvent.VK_S);
		preOpItem.addActionListener(e -> {
			controller.setIapPhase(IapPhase.PRE_OP);
			refreshFromModel();
		});
		initialResponseItem.addActionListener(e -> {
			controller.setIapPhase(IapPhase.INITIAL_RESPONSE);
			refreshFromModel();
		});
		duringOpItem.addActionListener(e -> {
			controller.setIapPhase(IapPhase.DURING_OP);
			refreshFromModel();
		});
		phaseGroup.add(preOpItem);
		phaseGroup.add(initialResponseItem);
		phaseGroup.add(duringOpItem);
		iapPhaseMenu.add(preOpItem);
		iapPhaseMenu.add(initialResponseItem);
		iapPhaseMenu.add(duringOpItem);
		configMenu.addSeparator();
		configMenu.add(iapPhaseMenu);

		JMenu timeZoneMenu = new JMenu("Date/Time Zone");
		ButtonGroup timeZoneGroup = new ButtonGroup();
		JRadioButtonMenuItem systemTimeZoneItem = new JRadioButtonMenuItem("Use system local time zone",
				controller.getData().isUseSystemTimeZone());
		JRadioButtonMenuItem specifiedTimeZoneItem = new JRadioButtonMenuItem("Use specified time zone…",
				!controller.getData().isUseSystemTimeZone());
		Runnable refreshTimeZoneLabels = () -> {
			systemTimeZoneItem.setText("Use system local time zone (" + humanReadableTimeZone(ZoneId.systemDefault()) + ")");
			String configured = controller.getData().isUseSystemTimeZone()
					? "currently using system local time zone"
					: humanReadableTimeZone(configuredZoneId(controller.getData()));
			specifiedTimeZoneItem.setText("Use specified time zone… (" + configured + ")");
		};
		systemTimeZoneItem.addActionListener(e -> {
			if (sharingRole() == SharingRole.HOST) {
				pinIncidentTimeZone(controller.getData());
			} else {
				controller.getData().setUseSystemTimeZone(true);
			}
			applyConfiguredTimeZone();
			refreshTimeZoneLabels.run();
			controller.markDirty();
			refreshFromModel();
		});
		specifiedTimeZoneItem.addActionListener(e -> {
			String current = controller.getData().getConfiguredTimeZoneId();
			String chosen = UiSupport.showFilterableSelectionDialog(this, "Date/Time Zone", "Time zone ID",
					supportedTimeZoneIds(), current == null || current.isBlank() ? "UTC" : current);
			if (chosen == null) {
				systemTimeZoneItem.setSelected(controller.getData().isUseSystemTimeZone());
				specifiedTimeZoneItem.setSelected(!controller.getData().isUseSystemTimeZone());
				return;
			}
			try {
				ZoneId.of(chosen.trim());
			} catch (DateTimeException ex) {
				JOptionPane.showMessageDialog(this, "Invalid time zone: " + chosen, "Date/Time Zone",
						JOptionPane.WARNING_MESSAGE);
				systemTimeZoneItem.setSelected(controller.getData().isUseSystemTimeZone());
				specifiedTimeZoneItem.setSelected(!controller.getData().isUseSystemTimeZone());
				return;
			}
			controller.getData().setUseSystemTimeZone(false);
			controller.getData().setConfiguredTimeZoneId(chosen.trim());
			applyConfiguredTimeZone();
			refreshTimeZoneLabels.run();
			controller.markDirty();
			refreshFromModel();
		});
		timeZoneGroup.add(systemTimeZoneItem);
		timeZoneGroup.add(specifiedTimeZoneItem);
		timeZoneMenu.add(systemTimeZoneItem);
		timeZoneMenu.add(specifiedTimeZoneItem);
		timeZoneMenu.addMenuListener(new javax.swing.event.MenuListener() {
			/** {@inheritDoc} */
			@Override
			public void menuSelected(javax.swing.event.MenuEvent event) {
				boolean client = sharingRole() == SharingRole.CLIENT;
				systemTimeZoneItem.setEnabled(!client);
				specifiedTimeZoneItem.setEnabled(!client);
				timeZoneMenu.setToolTipText(client ? "The host sets the time zone for every device in this incident."
						: null);
				refreshTimeZoneLabels.run();
			}

			/** {@inheritDoc} */
			@Override
			public void menuDeselected(javax.swing.event.MenuEvent event) {
				// Nothing to undo.
			}

			/** {@inheritDoc} */
			@Override
			public void menuCanceled(javax.swing.event.MenuEvent event) {
				// Nothing to undo.
			}
		});
		refreshTimeZoneLabels.run();
		configMenu.addSeparator();
		configMenu.add(timeZoneMenu);

		importMenu.add(importResourcesCsvItem);

		bar.add(fileMenu);
		bar.add(viewMenu);
		bar.add(importMenu);
		bar.add(exportMenu);
		bar.add(logsMenu);
		bar.add(configMenu);
		bar.add(createSharingMenu());
		return bar;
	}

	/** Single-character tab suffix shown when a workspace has changes queued for the host. */
	/** Document the open incident windows are registered with, to rebind them when a refresh replaces it. */
	private transient AppData windowData;

	/** Describes this device's remote state for the diagnostics window, or null when not connected to a host. */
	private transient ClientStateReporter clientReporter;

	private static final String QUEUED_MARK = " \u2022";

	/**
	 * Builds the sharing menu offering standalone, host and connect modes.
	 *
	 * @return the sharing menu.
	 */
	private JMenu createSharingMenu() {
		JMenu sharingMenu = new JMenu("Sharing");
		sharingMenu.setMnemonic(KeyEvent.VK_S);
		JMenuItem standaloneItem = new JMenuItem("Standalone (stop sharing)");
		standaloneItem.addActionListener(event -> {
			if (hostSharingDialog != null && hostSharingDialog.isSharing() && hostSharingDialog.confirmStop()) {
				hostSharingDialog.stopAsync(null);
			}
		});
		JMenuItem disconnectItem = new JMenuItem("Disconnect from host...");
		disconnectItem.addActionListener(event -> disconnectFromHost());
		JMenuItem hostItem = new JMenuItem("Host this incident...");
		hostItem.addActionListener(event -> showHostSharing());
		JMenuItem connectItem = new JMenuItem("Connect to a host...");
		connectItem.addActionListener(event -> showConnect());
		JMenuItem offlineItem = new JMenuItem("Open cached incident offline...");
		offlineItem.addActionListener(event -> showOfflineIncidents());
		JMenuItem reconnectItem = new JMenuItem("Re-pair this incident...");
		reconnectItem.addActionListener(event -> showReconnect());
		JMenuItem diagnosticsItem = new JMenuItem("Diagnostics...");
		diagnosticsItem.addActionListener(event -> showDiagnostics());
		JMenuItem outboxItem = new JMenuItem("Review outbox...");
		outboxItem.addActionListener(event -> showOutbox());
		sharingMenu.addMenuListener(new javax.swing.event.MenuListener() {
			/** {@inheritDoc} */
			@Override
			public void menuSelected(javax.swing.event.MenuEvent event) {
				SharingMenuState state = sharingMenuState(sharingRole());
				standaloneItem.setEnabled(state.stopSharing());
				disconnectItem.setEnabled(state.disconnect());
				disconnectItem.setToolTipText(state.disconnect() ? null : "This window is not connected to a host.");
				hostItem.setEnabled(state.host());
				hostItem.setToolTipText(state.host() ? null
						: "This window is connected to a host. Only the device that holds the incident can host it.");
				connectItem.setEnabled(state.connect());
				connectItem.setToolTipText(state.connect() ? null
						: "This window is already connected to a host. Disconnect first to connect elsewhere.");
				offlineItem.setEnabled(state.offline());
				reconnectItem.setEnabled(state.repair());
				reconnectItem.setToolTipText(state.repair() ? null : "Only a connected device can be re-paired.");
				diagnosticsItem.setEnabled(clientReporter != null || sharingRole() == SharingRole.HOST);
				outboxItem.setEnabled(state.outbox());
				outboxItem.setToolTipText(state.outbox() ? null : "Only a shared incident has an outbox.");
			}

			/** {@inheritDoc} */
			@Override
			public void menuDeselected(javax.swing.event.MenuEvent event) {
				// Nothing to restore; the state is recomputed whenever the menu opens.
			}

			/** {@inheritDoc} */
			@Override
			public void menuCanceled(javax.swing.event.MenuEvent event) {
				// Nothing to restore; the state is recomputed whenever the menu opens.
			}
		});
		standaloneItem.setEnabled(false);
		sharingMenu.add(standaloneItem);
		sharingMenu.add(hostItem);
		sharingMenu.add(connectItem);
		sharingMenu.add(offlineItem);
		sharingMenu.add(reconnectItem);
		sharingMenu.add(disconnectItem);
		sharingMenu.add(outboxItem);
		sharingMenu.add(diagnosticsItem);
		return sharingMenu;
	}

	/**
	 * Makes the incident's time zone explicit so every device that joins displays and enters times in the host's
	 * zone instead of its own system zone. An already explicit zone is left alone.
	 *
	 * @param data incident document
	 * @return true when the document changed
	 */
	static boolean pinIncidentTimeZone(AppData data) {
		if (!data.isUseSystemTimeZone()) {
			return false;
		}
		data.setUseSystemTimeZone(false);
		data.setConfiguredTimeZoneId(ZoneId.systemDefault().getId());
		return true;
	}

	/** How this window takes part in sharing. */
	enum SharingRole {
		/** The incident is edited in the local file store and not shared. */
		STANDALONE,
		/** This device hosts the incident for others. */
		HOST,
		/** This window is connected to another device's host. */
		CLIENT
	}

	/**
	 * Which Sharing menu items apply to a role.
	 *
	 * @param stopSharing stop hosting
	 * @param disconnect disconnect this window from its host
	 * @param host open the host window
	 * @param connect connect to a host in a new window
	 * @param offline open a cached incident in a new window
	 * @param repair re-pair this connected incident
	 * @param outbox review queued changes
	 */
	record SharingMenuState(boolean stopSharing, boolean disconnect, boolean host, boolean connect, boolean offline, boolean repair,
			boolean outbox) {
	}

	/**
	 * Decides which Sharing menu items are enabled. Connecting and opening a cached incident each open a new
	 * window, so they are offered except to a connected client, which instead may disconnect or re-pair; hosting is
	 * not offered to a client.
	 *
	 * @param role this window's sharing role
	 * @return item states
	 */
	static SharingMenuState sharingMenuState(SharingRole role) {
		return switch (role) {
			case STANDALONE -> new SharingMenuState(false, false, true, true, true, false, false);
			case HOST -> new SharingMenuState(true, false, true, true, true, false, true);
			case CLIENT -> new SharingMenuState(false, true, false, false, true, true, true);
		};
	}

	/**
	 * Works out how this window takes part in sharing.
	 *
	 * @return host while sharing, client when connected to a host, otherwise standalone
	 */
	private SharingRole sharingRole() {
		if (hostSharingDialog != null && hostSharingDialog.isSharing()) {
			return SharingRole.HOST;
		}
		return controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore
				? SharingRole.CLIENT : SharingRole.STANDALONE;
	}

	/**
	 * Describes the database and the connected devices for the Communications panel footer.
	 *
	 * @return one fact per line
	 */
	private String sharingDetails() {
		StringBuilder text = new StringBuilder();
		SharingRole role = sharingRole();
		HostSharingDialog dialog = hostSharingDialog;
		if (role == SharingRole.HOST && dialog != null && dialog.session() != null) {
			org.sarmanagement.icsforms.host.HostSession host = dialog.session();
			org.sarmanagement.icsforms.host.HostStatus status = host.status();
			text.append("Database: local file store on this device, shared from port ").append(status.port())
					.append(".\nListening on: ")
					.append(org.sarmanagement.icsforms.host.NetworkInfo.addressSummary(
							org.sarmanagement.icsforms.host.NetworkInfo.local()))
					.append('\n');
			text.append(host.pairingState().open()
					? "Accepting new devices now (pairing is open).\n"
					: "Not accepting new devices; open \"Devices can join\" to add one.\n");
			java.util.List<org.sarmanagement.icsforms.host.DeviceInfo> devices = host.devices();
			long revoked = devices.stream()
					.filter(d -> d.state() == org.sarmanagement.icsforms.host.CredentialState.REVOKED).count();
			long connected = devices.stream().filter(org.sarmanagement.icsforms.host.DeviceInfo::connected).count();
			text.append(connected).append(" connected, ").append(devices.size()).append(" paired, ").append(revoked)
					.append(" revoked.");
			devices.stream().filter(d -> d.state() == org.sarmanagement.icsforms.host.CredentialState.ACTIVE)
					.limit(6).forEach(d -> text.append("\n  ").append(d.name()).append(d.connected()
							? " (connected" : " (not connected")
							.append(d.lastAddress() == null ? ")" : ", " + d.lastAddress() + ")"));
			text.append("\nHost fingerprint: ").append(status.hostFingerprint());
		} else if (role == SharingRole.CLIENT
				&& ((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) controller.getStore())
						.gateway() instanceof org.sarmanagement.icsforms.host.HostGateway gateway) {
			text.append("Database: on the host at ").append(gateway.location()).append(".\nHost fingerprint: ")
					.append(gateway.authorityFingerprint().orElse("unknown")).append("\nThis device is on: ")
					.append(org.sarmanagement.icsforms.host.NetworkInfo.addressSummary(
							org.sarmanagement.icsforms.host.NetworkInfo.local()))
					.append("\nTime zone set by the host: ").append(configuredZoneId(controller.getData()).getId());
		} else {
			text.append("Database: local file store on this device only.\nThis device is on: ")
					.append(org.sarmanagement.icsforms.host.NetworkInfo.addressSummary(
							org.sarmanagement.icsforms.host.NetworkInfo.local()));
		}
		return text.toString();
	}

	/**
	 * Builds the sharing view that the Communications panel shows and uses to open the host window.
	 *
	 * @return controls bound to this window
	 */
	private SharingControls communicationsSharing() {
		return new SharingControls() {
			/** {@inheritDoc} */
			@Override
			public String status() {
				return switch (sharingRole()) {
					case HOST -> "This device is hosting this incident for other devices.";
					case CLIENT -> "This device is connected to a host and cannot host this incident.";
					case STANDALONE -> "This incident is not shared. Host it to let other devices join.";
				};
			}

			/** {@inheritDoc} */
			@Override
			public String details() {
				return sharingDetails();
			}

			/** {@inheritDoc} */
			@Override
			public boolean canHost() {
				return sharingMenuState(sharingRole()).host() && (hosting()
						|| controller.getStore() != null && "File".equals(controller.getStore().describe().type()));
			}

			/** {@inheritDoc} */
			@Override
			public boolean hosting() {
				return sharingRole() == SharingRole.HOST;
			}

			/** {@inheritDoc} */
			@Override
			public void showHostDialog() {
				showHostSharing();
			}
		};
	}

	/**
	 * Opens the host-sharing window for the active incident when the store supports hosting.
	 */
	private void showHostSharing() {
		if (hostSharingDialog != null && hostSharingDialog.isSharing()) {
			hostSharingDialog.setVisible(true);
			return;
		}
		String periodClosed = HostSharingDialog.periodClosedMessage(controller.getData(), java.time.Instant.now());
		if (periodClosed != null) {
			JOptionPane.showMessageDialog(this, periodClosed, "Host this incident", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		IncidentStore store = controller.getStore();
		IncidentId incident = controller.getActiveIncidentId();
		if (store == null || incident == null || !"File".equals(store.describe().type())) {
			JOptionPane.showMessageDialog(this, "Hosting needs an incident saved in the local file store.",
					"Host this incident", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		if (hostSharingDialog == null || hostSharingDialog.isSharing() && !incident.equals(hostedIncident)) {
			if (hostSharingDialog != null) {
				JOptionPane.showMessageDialog(this, "Stop sharing the current incident before hosting another.",
						"Host this incident", JOptionPane.INFORMATION_MESSAGE);
				hostSharingDialog.setVisible(true);
				return;
			}
		}
		if (hostSharingDialog == null || !incident.equals(hostedIncident)) {
			if (hostSharingDialog != null) {
				hostSharingDialog.dispose();
			}
			hostedIncident = incident;
			hostLocalStore = store;
			hostSharingDialog = new HostSharingDialog(this, store, incident, () -> {
				if (pinIncidentTimeZone(controller.getData())) {
					controller.markDirty();
				}
				if (!saveBeforeSwitch()) {
					throw new IllegalStateException("Pending edits could not be saved");
				}
			}, () -> HostSharingDialog.periodCloseOf(controller.getData()), () -> {
				controller.replaceActiveDocumentFromStore();
				refreshFromModel();
			});
			hostSharingDialog.setCacheRoots(cacheRoots(homeDirectory));
			hostSharingDialog.setTransitionGuard(active -> {
				hostTransitionActive = active;
				refreshIncidentInputAvailability();
			});
			hostSharingDialog.setStoreSwitch(loopback -> {
				controller.switchStore(loopback, incident);
				applyStoreCapabilities();
				refreshFromModel();
				attachMonitor((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) loopback, "Host");
			}, () -> {
				detachMonitor();
				try {
					controller.switchStore(hostLocalStore, incident);
				} catch (RuntimeException failure) {
					if (controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote) {
						attachMonitor(remote, "Host");
					}
					throw failure;
				}
				authorityText = "Standalone";
				connectionStatus = null;
				cachedConfirmation = null;
				outbox = List.of();
				outboxKnown = false;
				unreviewedWorkHeld = false;
				promptedCutoff = null;
				acceptedReceipts = 0;
				acceptedWorkspaces.clear();
				acceptedLogs.clear();
				showConnectionStatus();
				try {
					applyStoreCapabilities();
					refreshFromModel();
				} catch (RuntimeException failure) {
					showError("The local incident was opened but the view could not be refreshed", failure);
				}
			});
		}
		hostSharingDialog.setVisible(true);
	}

	/**
	 * Asks for the host address and pairing code and opens the shared incident in a new connected window. Pairing and the first load
	 * run on a background worker so the event thread never waits on the network.
	 */
	private void showConnect() {
		Object[] connection;
		try {
			connection = ConnectDialog.show(this, (text, name, listener) -> {
				pairingListener = listener;
				try {
					return pairAndLoad(invitationRedeemer, text, name, homeDirectory);
				} finally {
					pairingListener = PairingCodeWindow.listener();
				}
			});
		} catch (RuntimeException failure) {
			showError("Could not connect to the host", failure);
			return;
		}
		if (connection != null) {
			openConnectedWindow((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) connection[0],
					(org.sarmanagement.icsforms.persistence.StoredIncident) connection[1]);
		}
	}

	/**
	 * Returns the private root for disconnected journals.
	 *
	 * @param homeDirectory directory holding the application's private state
	 * @return cache directory
	 */
	private static Path cacheRoot(Path homeDirectory) {
		return homeDirectory.resolve(".icsforms").resolve("remote-cache");
	}

	/**
	 * Returns candidate private roots for disconnected journals, in order of preference. Later entries are used
	 * only when an earlier file system cannot be restricted to the owner (for example FAT or exFAT).
	 *
	 * @param homeDirectory directory holding the application's private state
	 * @return distinct candidate cache directories
	 */
	private static List<Path> cacheRoots(Path homeDirectory) {
		java.util.LinkedHashSet<Path> roots = new java.util.LinkedHashSet<>();
		roots.add(cacheRoot(homeDirectory));
		roots.add(Path.of(System.getProperty("user.home"), ".icsforms", "remote-cache"));
		String windows = System.getenv("LOCALAPPDATA");
		String state = System.getenv("XDG_STATE_HOME");
		if (windows != null && !windows.isBlank()) {
			roots.add(Path.of(windows, "icsforms", "remote-cache"));
		} else if (state != null && !state.isBlank()) {
			roots.add(Path.of(state, "icsforms", "remote-cache"));
		} else {
			roots.add(Path.of(System.getProperty("user.home"), ".local", "state", "icsforms", "remote-cache"));
		}
		return roots.stream().map(root -> root.toAbsolutePath().normalize()).distinct().toList();
	}

	/** Discovers cached incidents without reading the filesystem on the event thread. */
	private void showOfflineIncidents() {
		new javax.swing.SwingWorker<List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.CachedIncident>, Void>() {
			/** {@inheritDoc} */
			@Override
			protected List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.CachedIncident> doInBackground() {
				return org.sarmanagement.icsforms.persistence.RemoteIncidentStore.discoverCached(cacheRoots(homeDirectory));
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					var cached = get();
					if (cached.isEmpty()) {
						JOptionPane.showMessageDialog(MainFrame.this, "No cached shared incidents were found.");
						return;
					}
					Object selected = JOptionPane.showInputDialog(MainFrame.this,
							"Select the pinned authority and incident to open:", "Open offline",
							JOptionPane.PLAIN_MESSAGE, null, cached.toArray(), cached.get(0));
					if (selected instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore.CachedIncident item) {
						openOffline(item);
					}
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not discover cached incidents", new IllegalStateException(failure.getCause()));
				}
			}
		}.execute();
	}

	/**
	 * Opens a cached incident on a worker and leaves this window unchanged on failure.
	 *
	 * @param item cached incident identity
	 */
	private void openOffline(org.sarmanagement.icsforms.persistence.RemoteIncidentStore.CachedIncident item) {
		new javax.swing.SwingWorker<Object[], Void>() {
			/** {@inheritDoc} */
			@Override
			protected Object[] doInBackground() {
				var remote = org.sarmanagement.icsforms.persistence.RemoteIncidentStore.openOffline(cacheRoots(homeDirectory),
						item.authorityFingerprint(), item.incident());
				try {
					return new Object[] {remote, remote.loadSnapshot(item.incident())};
				} catch (RuntimeException failure) {
					remote.close();
					throw failure;
				}
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					Object[] result = get();
					openConnectedWindow((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) result[0],
							(org.sarmanagement.icsforms.persistence.StoredIncident) result[1]);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not open cached incident", new IllegalStateException(failure.getCause()));
				}
			}
		}.execute();
	}

	/** Requests an invitation for the current cached incident. */
	private void showReconnect() {
		if (!(controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote)) {
			JOptionPane.showMessageDialog(this, "Open a cached shared incident first.");
			return;
		}
		if (remote.gateway() == null && !remote.pendingOperations().isEmpty()) {
			JOptionPane.showMessageDialog(this,
					"The saved outbox is intact, but this offline cache has no device identity to request approval. "
							+ "Reconnect from the original device session or export the outbox for manual recovery; "
							+ "do not discard it.");
			return;
		}
		JTextArea invitation = new JTextArea(4, 48);
		JTextField device = new JTextField(System.getProperty("user.name", "device"), 20);
		Object[] form = {"Invitation from the same host (required only after revocation):",
				new JScrollPane(invitation), "Device name:", device};
		if (JOptionPane.showConfirmDialog(this, form, "Re-pair", JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
			if (remote.gateway() instanceof org.sarmanagement.icsforms.host.HostGateway hostGateway) {
				requestApprovedReconnect(remote, hostGateway, invitation.getText(), device.getText().strip());
			} else {
				reconnect(remote, invitation.getText(), device.getText().strip());
			}
		}
	}

	/**
	 * Requests host approval and waits without modifying the durable outbox.
	 *
	 * @param remote cached remote store
	 * @param hostGateway current device transport
	 * @param invitationText invitation for revoked-device replacement
	 * @param deviceName operator-visible replacement name
	 */
	private void requestApprovedReconnect(
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			org.sarmanagement.icsforms.host.HostGateway hostGateway, String invitationText, String deviceName) {
		detachMonitor();
		new javax.swing.SwingWorker<org.sarmanagement.icsforms.host.ReauthorizationFlow.Outcome, Void>() {
			/** {@inheritDoc} */
			@Override
			protected org.sarmanagement.icsforms.host.ReauthorizationFlow.Outcome doInBackground() throws Exception {
				return org.sarmanagement.icsforms.host.ReauthorizationFlow.run(remote, hostGateway, invitationText,
						deviceName, this::isCancelled, java.time.Duration.ofSeconds(2),
						message -> javax.swing.SwingUtilities.invokeLater(() -> connectionLabel.setText(message)));
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					if (get() == org.sarmanagement.icsforms.host.ReauthorizationFlow.Outcome.DENIED) {
						connectionLabel.setText("Re-authorization denied; outbox retained");
						JOptionPane.showMessageDialog(MainFrame.this,
								"The request was denied. The local outbox remains available for export.");
					} else if (controller.getStore() == remote && remote.gateway() != null) {
						if (remote.hasUnreviewedPending()) {
							JOptionPane.showMessageDialog(MainFrame.this,
									"Edits saved while approval was pending were not reviewed and will not sync. "
											+ "Export the outbox and arrange manual recovery with the administrator. "
											+ "The local work remains retained.",
									"Unreviewed work retained", JOptionPane.WARNING_MESSAGE);
						}
						attachMonitor(remote, "Connected to " + remote.describe().location());
					}
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.CancellationException cancelled) {
					connectionLabel.setText("Re-authorization wait cancelled; outbox retained");
				} catch (java.util.concurrent.ExecutionException failure) {
					if (controller.getStore() == remote && remote.gateway() != null) {
						attachMonitor(remote, "Connected to " + remote.describe().location());
					}
					showError("Could not request administrator approval",
							new IllegalStateException(failure.getCause()));
				}
			}
		}.execute();
	}

	/**
	 * Pairs and verifies both incident and pinned authority before replacing the transport.
	 *
	 * @param remote cached store
	 * @param invitation invitation text
	 * @param device device name
	 */
	private void reconnect(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote, String invitation,
			String device) {
		detachMonitor();
		new javax.swing.SwingWorker<Void, Void>() {
			/** {@inheritDoc} */
			@Override
			protected Void doInBackground() {
				var paired = invitationRedeemer.apply(invitation, device.isBlank() ? "device" : device);
				attachPairedGateway(remote, paired);
				return null;
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					get();
					if (controller.getStore() == remote) {
						attachMonitor(remote, "Connected to " + remote.describe().location());
					}
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					if (controller.getStore() == remote && remote.gateway() != null) {
						attachMonitor(remote, "Connected to " + remote.describe().location());
					}
					showError("Could not re-pair", new IllegalStateException(failure.getCause()));
				}
			}
		}.execute();
	}

	/**
	 * Transfers a newly paired gateway only to the same incident and pinned authority.
	 *
	 * @param remote cached store to reconnect
	 * @param paired newly paired temporary store
	 */
	private static void attachPairedGateway(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore paired) {
		try {
			if (!remote.incident().equals(paired.incident())) {
				throw new IllegalArgumentException("The invitation is for a different incident");
			}
			var gateway = paired.detachGateway();
			try {
				remote.attachGateway(gateway);
			} catch (RuntimeException failure) {
				gateway.close();
				throw failure;
			}
		} finally {
			paired.close();
		}
	}

	/**
	 * Fetches a queue snapshot off the event thread, since replay may hold the store lock during network I/O.
	 *
	 * @param remote store whose queue is requested
	 */
	private void refreshOutbox(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote) {
		if (outboxRefreshInProgress) {
			outboxRefreshAgain = true;
			return;
		}
		outboxRefreshInProgress = true;
		long generation = monitorGeneration;
		new javax.swing.SwingWorker<Void, Void>() {
			/** {@inheritDoc} */
			@Override
			protected Void doInBackground() {
				synchronized (remote) {
					publishOutbox(remote, remote.pendingOperations(), generation);
				}
				return null;
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				outboxRefreshInProgress = false;
				if (outboxRefreshAgain) {
					outboxRefreshAgain = false;
					if (controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore current) {
						refreshOutbox(current);
					}
				}
			}
		}.execute();
	}

	/**
	 * Publishes an immutable snapshot only while its store is still active.
	 *
	 * @param remote source store
	 * @param snapshot pending operations
	 * @param generation active monitor generation when the request started
	 */
	private void publishOutbox(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation> snapshot,
			long generation) {
		java.time.Instant confirmation = remote.lastConfirmedAt().orElse(null);
		long accepted = remote.acceptedReceiptCount();
		boolean unreviewed = remote.hasUnreviewedPending();
		var changes = remote.acceptedChanges();
		WorkspaceQueueSnapshot queueStatus = workspaceQueueSnapshot(snapshot);
		javax.swing.SwingUtilities.invokeLater(() -> {
			if (generation == monitorGeneration && controller.getStore() == remote) {
				acceptedWorkspaces.clear();
				acceptedWorkspaces.putAll(acceptedWorkspaceTimes(changes));
				acceptedLogs.clear();
				changes.logs().forEach((id, receipt) -> acceptedLogs.put(id, receipt.confirmedAt()));
				outbox = snapshot;
				outboxKnown = true;
				cachedConfirmation = confirmation;
				acceptedReceipts = accepted;
				unreviewedWorkHeld = unreviewed;
				workspaceQueueStatus = queueStatus.workspaces();
				logQueueStatus = queueStatus.logs();
				showConnectionStatus();
				updateWorkspaceSyncIndicators();
			}
		});
	}

	/**
	 * Projects durable receipt attribution onto the corresponding workspaces.
	 *
	 * @param changes exact host receipt attribution
	 * @return latest acceptance time for each affected workspace
	 */
	static Map<WorkspaceId, java.time.Instant> acceptedWorkspaceTimes(
			org.sarmanagement.icsforms.persistence.AcceptedChanges changes) {
		Map<WorkspaceId, java.time.Instant> result = new EnumMap<>(WorkspaceId.class);
		Set<String> mapped = new HashSet<>();
		workspaceProperties().forEach((workspace, properties) -> {
			mapped.addAll(properties);
			properties.forEach(property -> addAcceptedTime(result, workspace, changes.properties().get(property)));
		});
		historyProperties().forEach((workspace, properties) -> properties
				.forEach(property -> addAcceptedTime(result, workspace, changes.history().get(property))));
		mapped.addAll(Set.of("schemaVersion", "incidentId", "revision", "createdAt", "updatedAt", "originNodeId"));
		changes.properties().forEach((property, receipt) -> {
			if (!mapped.contains(property)) {
				addAcceptedTime(result, WorkspaceId.SHARED, receipt);
			}
		});
		return result;
	}

	/**
	 * Retains the latest receipt time for a workspace.
	 *
	 * @param result accumulated workspace times
	 * @param workspace affected workspace
	 * @param receipt receipt for a changed property, or null
	 */
	private static void addAcceptedTime(Map<WorkspaceId, java.time.Instant> result, WorkspaceId workspace,
			org.sarmanagement.icsforms.persistence.AcceptedChanges.Receipt receipt) {
		if (receipt != null && receipt.confirmedAt() != null) {
			result.merge(workspace, receipt.confirmedAt(), (first, second) -> first.isAfter(second) ? first : second);
		}
	}

	/**
	 * Computes the former queue-difference estimate for compatibility with callers.
	 * The UI does not use this estimate for acceptance because counts do not identify receipts.
	 *
	 * @param previous earlier durable queue
	 * @param current latest durable queue
	 * @param previousAccepted earlier accepted-receipt count
	 * @param accepted latest accepted-receipt count
	 * @return estimated affected workspaces and logs, or empty when counts disagree
	 */
	static WorkspaceQueueSnapshot acceptedSnapshot(
			List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation> previous,
			List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation> current,
			long previousAccepted, long accepted) {
		Set<String> remaining = new HashSet<>();
		current.forEach(operation -> remaining.add(operation.operationId()));
		var removed = previous.stream().filter(operation -> !remaining.contains(operation.operationId())).toList();
		if (removed.isEmpty() || accepted - previousAccepted != removed.size()) {
			return new WorkspaceQueueSnapshot(Map.of(), Map.of());
		}
		return workspaceQueueSnapshot(removed);
	}

	/**
	 * Queue states for each workspace and each individually identified activity log.
	 *
	 * @param workspaces states affecting top-level workspaces
	 * @param logs states affecting activity logs by persistent ID
	 */
	record WorkspaceQueueSnapshot(
			Map<WorkspaceId, Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus>> workspaces,
			Map<String, Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus>> logs) {
	}

	/**
	 * Identifies edited workspace content from detached before-and-after snapshots, including operations whose
	 * wire batch has not yet been materialized.
	 *
	 * @param operations durable queued operations
	 * @return queue states grouped by affected workspace and log
	 */
	static WorkspaceQueueSnapshot workspaceQueueSnapshot(
			List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation> operations) {
		Map<WorkspaceId, Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus>> workspaces =
				new EnumMap<>(WorkspaceId.class);
		Map<String, Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus>> logs =
				new LinkedHashMap<>();
		com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
				.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
		for (var operation : operations) {
			com.fasterxml.jackson.databind.JsonNode before = mapper.valueToTree(operation.before());
			com.fasterxml.jackson.databind.JsonNode after = mapper.valueToTree(operation.draft());
			for (var entry : workspaceProperties().entrySet()) {
				if (entry.getValue().stream().anyMatch(property -> !before.path(property).equals(after.path(property)))) {
					workspaces.computeIfAbsent(entry.getKey(), ignored -> new HashSet<>()).add(operation.status());
				}
			}
			for (var entry : historyProperties().entrySet()) {
				if (!historySnapshots(before, entry.getValue()).equals(historySnapshots(after, entry.getValue()))) {
					workspaces.computeIfAbsent(entry.getKey(), ignored -> new HashSet<>()).add(operation.status());
				}
			}
			Set<String> mapped = new HashSet<>();
			workspaceProperties().values().forEach(mapped::addAll);
			mapped.addAll(Set.of("activityLogs", "operationalPeriodHistory", "schemaVersion", "incidentId",
					"revision", "createdAt", "updatedAt", "originNodeId"));
			Set<String> properties = new HashSet<>();
			before.fieldNames().forEachRemaining(properties::add);
			after.fieldNames().forEachRemaining(properties::add);
			if (properties.stream().filter(property -> !mapped.contains(property))
					.anyMatch(property -> !before.path(property).equals(after.path(property)))) {
				workspaces.computeIfAbsent(WorkspaceId.SHARED, ignored -> new HashSet<>()).add(operation.status());
			}
			Map<String, com.fasterxml.jackson.databind.JsonNode> oldLogs = activityLogSnapshots(before);
			Map<String, com.fasterxml.jackson.databind.JsonNode> newLogs = activityLogSnapshots(after);
			Set<String> ids = new HashSet<>(oldLogs.keySet());
			ids.addAll(newLogs.keySet());
			for (String id : ids) {
				if (!java.util.Objects.equals(oldLogs.get(id), newLogs.get(id))) {
					logs.computeIfAbsent(id, ignored -> new HashSet<>()).add(operation.status());
				}
			}
		}
		return new WorkspaceQueueSnapshot(workspaces, logs);
	}

	/**
	 * Maps persisted root properties to the editors responsible for them.
	 *
	 * @return workspace properties
	 */
	private static Map<WorkspaceId, List<String>> workspaceProperties() {
		return Map.ofEntries(
				Map.entry(WorkspaceId.SHARED, List.of("incidentContext", "incidentMode", "iapPhase",
						"iapPlanningStage", "useSystemTimeZone", "configuredTimeZoneId", "incidentLocations",
						"canineRoutingBaseLocationId", "pdfLayoutSettings")),
				Map.entry(WorkspaceId.ORG_CHART, List.of("organizationalChart", "form207",
						"medicalUnitLeaderAssignment")),
				Map.entry(WorkspaceId.ICS_201, List.of("form201")),
				Map.entry(WorkspaceId.ICS_202, List.of("form202")),
				Map.entry(WorkspaceId.ICS_204, List.of("form204", "additionalForms204")),
				Map.entry(WorkspaceId.ICS_215, List.of("form215", "nextPeriodForm215", "ics215Enabled")),
				Map.entry(WorkspaceId.ICS_205, List.of("form205", "ics205Enabled", "communicationsReview",
						"form205aIapPage")),
				Map.entry(WorkspaceId.MEDICAL, List.of("medicalPlan", "canineMedicalPlan", "vetDirectory",
						"stagingLocation", "humanMedicalReview", "canineMedicalReview")),
				Map.entry(WorkspaceId.SAFETY, List.of("form215a", "form208", "safetyReview",
						"commonSafetyHazards", "archivedSafetyHazardReports")),
				Map.entry(WorkspaceId.SAR_TASKS, List.of("sarTaskAssignments")),
				Map.entry(WorkspaceId.CLUE_LOG, List.of("clueLogEntries", "clueLogIcs233Enabled", "ics233Portrait")),
				Map.entry(WorkspaceId.OPEN_ACTION_TRACKER, List.of("openActionItems", "openActionTrackerEnabled")),
				Map.entry(WorkspaceId.ACTIVITY_LOG, List.of("activityEventTypes")),
				Map.entry(WorkspaceId.TCARDS, List.of("tcards", "tCards")));
	}

	/**
	 * Maps archived operational-period fields to their respective workspaces.
	 *
	 * @return workspace history properties
	 */
	private static Map<WorkspaceId, List<String>> historyProperties() {
		return Map.ofEntries(
				Map.entry(WorkspaceId.SHARED, List.of("periodStart", "periodEnd", "iapPlanningStage",
						"incidentCommanders")),
				Map.entry(WorkspaceId.ICS_202, List.of("form202")),
				Map.entry(WorkspaceId.ICS_204, List.of("forms204")),
				Map.entry(WorkspaceId.ICS_205, List.of("form205", "communicationsReview")),
				Map.entry(WorkspaceId.ICS_215, List.of("form215", "nextPeriodForm215")),
				Map.entry(WorkspaceId.MEDICAL, List.of("medicalPlan", "canineMedicalPlan",
						"humanMedicalReview", "canineMedicalReview")),
				Map.entry(WorkspaceId.SAFETY, List.of("form215a", "form208", "safetyReview")),
				Map.entry(WorkspaceId.SAR_TASKS, List.of("sarTaskAssignments")));
	}

	/**
	 * Projects archived period data without attributing another workspace's edits to this workspace.
	 *
	 * @param document serialized incident
	 * @param fields archived fields owned by the workspace
	 * @return period identities and their projected fields
	 */
	private static Map<String, List<com.fasterxml.jackson.databind.JsonNode>> historySnapshots(
			com.fasterxml.jackson.databind.JsonNode document, List<String> fields) {
		Map<String, List<com.fasterxml.jackson.databind.JsonNode>> result = new LinkedHashMap<>();
		for (com.fasterxml.jackson.databind.JsonNode period : document.path("operationalPeriodHistory")) {
			result.put(period.path("id").asText(), fields.stream().map(period::path).toList());
		}
		return result;
	}

	/**
	 * Indexes serialized logs by their persistent identities rather than their position in the tab strip.
	 *
	 * @param document serialized incident
	 * @return log snapshots indexed by ID
	 */
	private static Map<String, com.fasterxml.jackson.databind.JsonNode> activityLogSnapshots(
			com.fasterxml.jackson.databind.JsonNode document) {
		Map<String, com.fasterxml.jackson.databind.JsonNode> result = new LinkedHashMap<>();
		for (com.fasterxml.jackson.databind.JsonNode log : document.path("activityLogs")) {
			String id = log.path("id").asText();
			if (!id.isBlank()) {
				result.put(id, log);
			}
		}
		return result;
	}

	/**
	 * Changes tab decorations only; never reloads an editor or flushes an in-progress draft.
	 */
	private void updateWorkspaceSyncIndicators() {
		boolean remote = controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore;
		for (int index = 0; index < tabs.getTabCount(); index++) {
			Component component = tabs.getComponentAt(index);
			WorkspaceDefinition definition = tabWorkspaces.get(component);
			if (definition == null) {
				continue;
			}
			String label = visibleTabLabel(component);
			if (label == null) {
				continue;
			}
			if (!remote) {
				tabs.setTitleAt(index, label);
				tabs.setToolTipTextAt(index, null);
				continue;
			}
			Set<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus> states =
					new HashSet<>(workspaceQueueStatus.getOrDefault(definition.id(), Set.of()));
			if (component instanceof Ics214Panel log) {
				states.addAll(logQueueStatus.getOrDefault(log.getCurrentForm().getId(), Set.of()));
			}
			java.time.Instant acceptedAt = acceptedWorkspaces.get(definition.id());
			if (component instanceof Ics214Panel log) {
				java.time.Instant logAccepted = acceptedLogs.get(log.getCurrentForm().getId());
				if (logAccepted != null && (acceptedAt == null || logAccepted.isAfter(acceptedAt))) {
					acceptedAt = logAccepted;
				}
			}
			java.util.List<String> names = new java.util.ArrayList<>(states.stream()
					.map(value -> value.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ')).sorted().toList());
			if (acceptedAt != null) {
				names.add("accepted");
			}
			String state = !outboxKnown ? "checking" : names.isEmpty() ? "no queued changes"
					: String.join(", ", names);
			tabs.setTitleAt(index, outboxKnown && !states.isEmpty() ? label + QUEUED_MARK : label);
			tabs.setToolTipTextAt(index, "Queue: " + state + ". Last accepted by the host: "
					+ (acceptedAt == null ? "none" : acceptedAt.toString()) + ". Last successful sync: "
					+ (cachedConfirmation == null ? "unknown" : cachedConfirmation.toString())
					+ ". Unsaved editor drafts are not queued.");
		}
	}

	/**
	 * Opens the diagnostics window showing what this device believes about the host and the incident, and, when
	 * hosting, what each connected device reported.
	 */
	private void showDiagnostics() {
		ClientStateReporter reporter = clientReporter;
		boolean hosting = sharingRole() == SharingRole.HOST && hostSharingDialog != null;
		if (reporter == null && !hosting) {
			JOptionPane.showMessageDialog(this, "This window is not sharing an incident.", "Diagnostics",
					JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		new DiagnosticsDialog(this, hosting ? "Host diagnostics" : "Client diagnostics", hosting, includeRevoked -> {
			org.sarmanagement.icsforms.persistence.ClientStateReport own = reporter == null ? null : reporter.build();
			StringBuilder text = new StringBuilder(own == null ? "" : "This device\n" + DiagnosticsText.client(own));
			if (hosting) {
				text.append('\n').append(hostSharingDialog.deviceDiagnostics(includeRevoked));
			}
			return text.toString();
		}).setVisible(true);
	}

	/** Shows durable drafts and explicit recovery actions without reading the journal on the event thread. */
	private void showOutbox() {
		if (!(controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote)) {
			JOptionPane.showMessageDialog(this, "No shared incident is open.");
			return;
		}
		new javax.swing.SwingWorker<List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation>, Void>() {
			/** {@inheritDoc} */
			@Override
			protected List<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingOperation> doInBackground() {
				return remote.pendingOperations();
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					var snapshot = get();
					if (controller.getStore() != remote) {
						return;
					}
					OutboxReviewPanel[] holder = new OutboxReviewPanel[1];
					OutboxReviewPanel panel = new OutboxReviewPanel(new OutboxReviewPanel.Actions() {
						/** {@inheritDoc} */
						@Override
						public void exportDraft(OutboxReviewPanel.Entry entry) {
							chooseFile(homeDirectory, true, path -> new javax.swing.SwingWorker<Void, Void>() {
								/** {@inheritDoc} */
								@Override
								protected Void doInBackground() {
									remote.exportOutbox(path);
									return null;
								}

								/** {@inheritDoc} */
								@Override
								protected void done() {
									try {
										get();
									} catch (InterruptedException interrupted) {
										Thread.currentThread().interrupt();
									} catch (java.util.concurrent.ExecutionException failure) {
										showError("Could not export draft", new IllegalStateException(failure.getCause()));
									}
								}
							}.execute());
						}

						/** {@inheritDoc} */
						@Override
						public void resolve(OutboxReviewPanel.Entry entry, List<OutboxReviewPanel.Decision> decisions) {
							if (!saveBeforeSwitch()) {
								return;
							}
							java.awt.Window dialog = javax.swing.SwingUtilities.getWindowAncestor(holder[0]);
							if (dialog != null) {
								dialog.dispose();
							}
							resolveOutbox(remote, entry, decisions);
						}

						/** {@inheritDoc} */
						@Override
						public void refreshConflict(OutboxReviewPanel.Entry entry) {
							if (!saveBeforeSwitch()) {
								return;
							}
							java.awt.Window dialog = javax.swing.SwingUtilities.getWindowAncestor(holder[0]);
							if (dialog != null) {
								dialog.dispose();
							}
							refreshOutboxConflict(remote, entry);
						}

						/** {@inheritDoc} */
						@Override
						public void replaceRejected(OutboxReviewPanel.Entry entry) {
							if (JOptionPane.showConfirmDialog(MainFrame.this,
									"Replace the rejected edit and everything queued behind it with one edit "
											+ "built from your current saved document? The rejected operations "
											+ "are archived first.",
									"Replace rejected edit", JOptionPane.YES_NO_OPTION,
									JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
								return;
							}
							java.awt.Window dialog = javax.swing.SwingUtilities.getWindowAncestor(holder[0]);
							if (dialog != null) {
								dialog.dispose();
							}
							new javax.swing.SwingWorker<Void, Void>() {
								/** {@inheritDoc} */
								@Override
								protected Void doInBackground() {
									remote.replaceRejected(entry.operationId());
									return null;
								}

								/** {@inheritDoc} */
								@Override
								protected void done() {
									try {
										get();
										if (controller.getStore() == remote) {
											refreshOutbox(remote);
										}
									} catch (InterruptedException interrupted) {
										Thread.currentThread().interrupt();
									} catch (java.util.concurrent.ExecutionException failure) {
										showError("Could not replace the rejected edit",
												new IllegalStateException(failure.getCause()));
									}
								}
							}.execute();
						}

						/** {@inheritDoc} */
						@Override
						public void retryRejected(OutboxReviewPanel.Entry entry) {
							recoverOutboxOperation(remote, entry, holder[0], false);
						}

						/** {@inheritDoc} */
						@Override
						public void discardPending(OutboxReviewPanel.Entry entry) {
							recoverOutboxOperation(remote, entry, holder[0], true);
						}

						/** {@inheritDoc} */
						@Override
						public void splitRejected(OutboxReviewPanel.Entry entry) {
							splitOutboxOperation(remote, entry, holder[0]);
						}

						/** {@inheritDoc} */
						@Override
						public void confirm(OutboxReviewPanel.Entry entry) {
							if (JOptionPane.showConfirmDialog(MainFrame.this,
									"Approve this reviewed draft for submission to the host?",
									"Approve rebased draft", JOptionPane.YES_NO_OPTION,
									JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
								return;
							}
							java.awt.Window dialog = javax.swing.SwingUtilities.getWindowAncestor(holder[0]);
							if (dialog != null) {
								dialog.dispose();
							}
							new javax.swing.SwingWorker<Void, Void>() {
								/** {@inheritDoc} */
								@Override
								protected Void doInBackground() {
									remote.confirmPending(entry.operationId());
									return null;
								}

								/** {@inheritDoc} */
								@Override
								protected void done() {
									try {
										get();
										if (controller.getStore() == remote) {
											refreshOutbox(remote);
										}
									} catch (InterruptedException interrupted) {
										Thread.currentThread().interrupt();
									} catch (java.util.concurrent.ExecutionException failure) {
										showError("Could not approve the draft",
												new IllegalStateException(failure.getCause()));
									}
								}
							}.execute();
						}
					});
					holder[0] = panel;
					panel.setEntries(snapshot.stream().map(item -> new OutboxReviewPanel.Entry(item.operationId(),
							item.before(), item.draft(), item.batch(), OutboxReviewPanel.Status.valueOf(item.status().name()),
							item.conflicts(), item.rejection(), item.definitivelyRejected())).toList());
					JOptionPane.showMessageDialog(MainFrame.this, panel, "Outbox review", JOptionPane.PLAIN_MESSAGE);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not read the outbox", new IllegalStateException(failure.getCause()));
				}
			}
		}.execute();
	}

	/**
	 * Confirms and splits a rejected edit without blocking the event thread.
	 *
	 * @param remote store holding the rejected edit
	 * @param entry rejected head
	 * @param panel review panel whose dialog should close after confirmation
	 */
	private void splitOutboxOperation(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			OutboxReviewPanel.Entry entry, OutboxReviewPanel panel) {
		if (controller.getStore() != remote || entry == null) {
			return;
		}
		if (JOptionPane.showConfirmDialog(this, "Split this rejected edit into smaller edits? "
				+ "The original queue will be archived first; the new edits may be submitted to the host.",
				"Split rejected edit", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION
				|| controller.getStore() != remote) {
			return;
		}
		java.awt.Window dialog = javax.swing.SwingUtilities.getWindowAncestor(panel);
		if (dialog != null) {
			dialog.dispose();
		}
		new javax.swing.SwingWorker<Void, Void>() {
			/** {@inheritDoc} */
			@Override
			protected Void doInBackground() {
				remote.splitRejected(entry.operationId());
				return null;
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					get();
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not split the rejected edit", new IllegalStateException(failure.getCause()));
				} finally {
					if (controller.getStore() == remote) {
						refreshOutbox(remote);
					}
				}
			}
		}.execute();
	}

	/**
	 * Confirms and performs an explicit retry or discard without blocking the event thread.
	 *
	 * @param remote store holding the reviewed operation
	 * @param entry selected operation
	 * @param panel review panel whose dialog should close after confirmation
	 * @param discard whether to discard rather than retry
	 */
	private void recoverOutboxOperation(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			OutboxReviewPanel.Entry entry, OutboxReviewPanel panel, boolean discard) {
		if (controller.getStore() != remote || entry == null) {
			return;
		}
		boolean needsSave = discard && (controller.hasUnsavedChanges() || hasPendingEditorInput()
				|| controller.getPersistenceStatus().durability()
						!= org.sarmanagement.icsforms.persistence.PersistenceStatus.Durability.SAVED);
		if (needsSave && !saveBeforeSwitch()) {
			return;
		}
		if (needsSave) {
			var pending = remote.pendingOperations();
			if (pending.size() != 1 || !pending.get(0).operationId().equals(entry.operationId())
					|| pending.get(0).batch() != null) {
				java.awt.Window reviewDialog = javax.swing.SwingUtilities.getWindowAncestor(panel);
				if (reviewDialog != null) {
					reviewDialog.dispose();
				}
				JOptionPane.showMessageDialog(this, "The outbox changed while saving editor drafts. "
						+ "Nothing was discarded; review the saved queue again.");
				if (controller.getStore() == remote) {
					refreshOutbox(remote);
				}
				return;
			}
		}
		String title = discard ? "Discard pending edit" : "Retry rejected edit";
		String message = discard
				? "Discard this sole edit and restore its previous document? "
						+ "The edit will be archived first. This cannot be undone in the outbox."
				: "Retry this rejected edit? It may be submitted to the host again with the same operation ID.";
		if (JOptionPane.showConfirmDialog(this, message, title, JOptionPane.YES_NO_OPTION,
				JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
			return;
		}
		if (controller.getStore() != remote) {
			return;
		}
		java.awt.Window dialog = javax.swing.SwingUtilities.getWindowAncestor(panel);
		if (dialog != null) {
			dialog.dispose();
		}
		if (discard) {
			detachMonitor();
			setEnabled(false);
		}
		new javax.swing.SwingWorker<AppController.RemoteRefreshOutcome, Void>() {
			private boolean discarded;

			/** {@inheritDoc} */
			@Override
			protected AppController.RemoteRefreshOutcome doInBackground() {
				if (discard) {
					remote.discardPending(entry.operationId());
					discarded = true;
					return controller.refreshFromCached(remote);
				}
				remote.retryRejected(entry.operationId());
				return null;
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				if (discard) {
					setEnabled(true);
				}
				try {
					AppController.RemoteRefreshOutcome outcome = get();
					if (outcome == AppController.RemoteRefreshOutcome.DRAFT_PRESERVED
							|| outcome == AppController.RemoteRefreshOutcome.RETRY) {
						JOptionPane.showMessageDialog(MainFrame.this, "The edit was discarded from the outbox, "
								+ "but the current document could not be refreshed. Save or recover any "
								+ "editor draft before refreshing.");
					}
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError(discard ? discarded ? "Edit discarded but refresh failed" : "Could not discard the pending edit"
							: "Could not retry the rejected edit",
							new IllegalStateException(failure.getCause()));
				} finally {
					if (controller.getStore() == remote) {
						refreshOutbox(remote);
						if (discard && remote.gateway() != null) {
							attachMonitor(remote, "Connected to " + remote.describe().location());
						}
					}
				}
			}
		}.execute();
	}

	/**
	 * Refreshes host conflict values and binds any rebased local revision before editing resumes.
	 *
	 * @param remote active remote store
	 * @param entry reviewed operation
	 */
	private void refreshOutboxConflict(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			OutboxReviewPanel.Entry entry) {
		detachMonitor();
		setEnabled(false);
		new javax.swing.SwingWorker<AppController.RemoteRefreshOutcome, Void>() {
			/** {@inheritDoc} */
			@Override
			protected AppController.RemoteRefreshOutcome doInBackground() {
				remote.refreshConflict(entry.operationId());
				return controller.refreshFromRemote();
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				setEnabled(true);
				try {
					if (get() == AppController.RemoteRefreshOutcome.DRAFT_PRESERVED) {
						JOptionPane.showMessageDialog(MainFrame.this, "The current editor draft was kept. "
								+ "Save or recover it before refreshing.");
					}
					if (controller.getStore() == remote) {
						refreshOutbox(remote);
						showOutbox();
					}
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not refresh the conflict", new IllegalStateException(failure.getCause()));
				} finally {
					if (controller.getStore() == remote && remote.gateway() != null) {
						attachMonitor(remote, "Connected to " + remote.describe().location());
					}
				}
			}
		}.execute();
	}

	/**
	 * Resolves a reviewed conflict without allowing editor input to race the new local revision.
	 *
	 * @param remote active remote store
	 * @param entry reviewed durable operation
	 * @param decisions explicit field choices
	 */
	private void resolveOutbox(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			OutboxReviewPanel.Entry entry, List<OutboxReviewPanel.Decision> decisions) {
		detachMonitor();
		setEnabled(false);
		new javax.swing.SwingWorker<AppController.RemoteRefreshOutcome, Void>() {
			/** {@inheritDoc} */
			@Override
			protected AppController.RemoteRefreshOutcome doInBackground() {
				synchronized (remote) {
					var current = remote.pendingOperations().stream()
							.filter(item -> item.operationId().equals(entry.operationId())).findFirst()
							.orElseThrow(() -> new IllegalStateException("The reviewed operation no longer exists"));
					if (!current.conflicts().equals(entry.conflicts())
							|| !java.util.Objects.equals(current.batch(), entry.batch())) {
						throw new IllegalStateException("The reviewed operation changed; review it again");
					}
					Map<org.sarmanagement.icsforms.persistence.RemoteIncidentStore.ConflictField,
							org.sarmanagement.icsforms.persistence.RemoteIncidentStore.ConflictChoice> choices =
									new LinkedHashMap<>();
					for (OutboxReviewPanel.Decision decision : decisions) {
						choices.put(new org.sarmanagement.icsforms.persistence.RemoteIncidentStore.ConflictField(
								decision.conflict().key(), decision.conflict().field()),
								org.sarmanagement.icsforms.persistence.RemoteIncidentStore.ConflictChoice
										.valueOf(decision.choice().name()));
					}
					try {
						remote.resolvePending(entry.operationId(), choices);
					} catch (org.sarmanagement.icsforms.persistence.StoreValidationException stale) {
						if (!org.sarmanagement.icsforms.persistence.RemoteIncidentStore.HOST_CHANGED
								.equals(stale.getMessage())) {
							throw stale;
						}
						// The stored host value moved on (for example the host rewrote a record after
						// an upgrade); show the current values instead of leaving the review stuck.
						remote.refreshConflict(entry.operationId());
						if (remote.pendingOperations().stream()
								.anyMatch(item -> item.operationId().equals(entry.operationId()))) {
							throw new IllegalStateException("The host changed since this review was opened. "
									+ "The stored values have been refreshed; check your choices and apply "
									+ "them again.");
						}
					}
				}
				return controller.refreshFromRemote();
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				setEnabled(true);
				try {
					if (get() == AppController.RemoteRefreshOutcome.DRAFT_PRESERVED) {
						JOptionPane.showMessageDialog(MainFrame.this, "The resolution is saved locally, but the "
								+ "current editor draft was kept. Save or recover it before refreshing.");
					}
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not resolve the conflict", new IllegalStateException(failure.getCause()));
				}
				if (controller.getStore() == remote) {
					refreshOutbox(remote);
					if (remote.gateway() != null) {
						attachMonitor(remote, "Connected to " + remote.describe().location());
					}
				}
			}
		}.execute();
	}

	/**
	 * Redeems an invitation and loads the first snapshot of the shared incident. Blocks on the network, so it
	 * must not run on the event thread.
	 *
	 * @param redeemer function from invitation text and device name to a paired remote store.
	 * @param invitationText invitation text.
	 * @param deviceName name shown to the host operator; blank uses a generic name.
	 * @param home directory holding the application's private state.
	 * @return the connected store and its first snapshot.
	 */
	private static Object[] pairAndLoad(java.util.function.BiFunction<String, String,
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore> redeemer, String invitationText,
			String deviceName, Path home) {
		org.sarmanagement.icsforms.persistence.RemoteIncidentStore paired =
				redeemer.apply(invitationText, deviceName.isBlank() ? "device" : deviceName);
		org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote;
		var gateway = paired.detachGateway();
		paired.close();
		try {
			remote = org.sarmanagement.icsforms.persistence.RemoteIncidentStore.connect(gateway,
					paired.incident(), cacheRoots(home));
		} catch (RuntimeException failure) {
			gateway.close();
			throw failure;
		}
		try {
			return new Object[] {remote, remote.loadSnapshot(remote.incident())};
		} catch (RuntimeException failure) {
			remote.close();
			throw failure;
		}
	}

	/**
	 * Connects to a host from an invitation before any editor window exists, as the startup dialog does. Blocks
	 * on the network, so call it from a persistence worker rather than the event thread.
	 *
	 * @param invitationText invitation text.
	 * @param deviceName name shown to the host operator.
	 * @param home directory holding the application's private state.
	 * @return the connected store and first snapshot, to pass to {@link #openConnected}.
	 */
	public static Object[] connectFromStartup(String invitationText, String deviceName, Path home) {
		return connectFromStartup(invitationText, deviceName, home, PairingCodeWindow.listener());
	}

	/**
	 * Like {@link #connectFromStartup(String, String, Path)}, showing the pairing number through the given listener.
	 *
	 * @param invitationText invitation text.
	 * @param deviceName name shown to the host operator.
	 * @param home directory holding the application's private state.
	 * @param listener receives the number the host operator must type.
	 * @return the connected store and first snapshot, to pass to {@link #openConnected}.
	 */
	static Object[] connectFromStartup(String invitationText, String deviceName, Path home,
			org.sarmanagement.icsforms.host.PairingListener listener) {
		return pairAndLoad(
				(text, name) -> org.sarmanagement.icsforms.host.HostGateway.pair(text, name, listener),
				invitationText, deviceName, home);
	}

	/**
	 * Opens the editor window for the result of {@link #connectFromStartup}.
	 *
	 * @param connection the store and first snapshot returned by {@link #connectFromStartup}.
	 * @param exportService PDF export service.
	 * @param validator validation service.
	 * @param home directory holding the application's private state.
	 * @return the visible connected window.
	 */
	public static MainFrame openConnected(Object[] connection, PdfExportService exportService,
			IncidentValidator validator, Path home) {
		return buildConnectedWindow((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) connection[0],
				(org.sarmanagement.icsforms.persistence.StoredIncident) connection[1], exportService, validator,
				home);
	}

	/**
	 * Redeems an invitation, loads the shared incident and opens it in a new window, reporting failures without
	 * changing this window.
	 *
	 * @param invitationText invitation text.
	 * @param deviceName name shown to the host operator.
	 */
	void connectWithInvitation(String invitationText, String deviceName) {
		new javax.swing.SwingWorker<Object[], Void>() {
			/**
			 * Pairs and loads off the event thread.
			 *
			 * @return the store and its first snapshot
			 */
			@Override
			protected Object[] doInBackground() {
				return pairAndLoad(invitationRedeemer, invitationText, deviceName, homeDirectory);
			}

			/**
			 * Opens the connected window or reports the failure.
			 */
			@Override
			protected void done() {
				try {
					Object[] result = get();
					openConnectedWindow((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) result[0],
							(org.sarmanagement.icsforms.persistence.StoredIncident) result[1]);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not connect to the host", failure.getCause() instanceof RuntimeException runtime
							? runtime : new IllegalStateException(failure.getCause()));
				}
			}
		}.execute();
	}

	/**
	 * Replaces how invitations are redeemed, so tests can inject a deliberately slow transport. The redeemer
	 * always runs on a background worker.
	 *
	 * @param redeemer function from invitation text and device name to a paired remote store.
	 */
	void setInvitationRedeemer(java.util.function.BiFunction<String, String,
			org.sarmanagement.icsforms.persistence.RemoteIncidentStore> redeemer) {
		this.invitationRedeemer = java.util.Objects.requireNonNull(redeemer, "redeemer");
	}

	/**
	 * Opens a connected window for an already paired remote store.
	 *
	 * @param remote paired remote store.
	 * @param first first snapshot of the shared incident.
	 */
	private void openConnectedWindow(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			org.sarmanagement.icsforms.persistence.StoredIncident first) {
		buildConnectedWindow(remote, first, controller.exportService(), controller.validator(), homeDirectory);
	}

	/**
	 * Creates, wires and shows a connected window for a paired remote store.
	 *
	 * @param remote paired remote store.
	 * @param first first snapshot of the shared incident.
	 * @param exportService PDF export service.
	 * @param validator validation service.
	 * @param home default directory for file choosers.
	 * @return the visible window.
	 */
	private static MainFrame buildConnectedWindow(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote,
			org.sarmanagement.icsforms.persistence.StoredIncident first, PdfExportService exportService,
			IncidentValidator validator, Path home) {
		MainFrame frame = new MainFrame(first.data(), remote, remote.incident(), exportService, validator, home);
		if (remote.gateway() == null) {
			frame.authorityText = "Offline cached incident";
			frame.showConnectionStatus();
			frame.refreshOutbox(remote);
		} else {
			String notice = remote.disconnectedStorageNotice().orElse(null);
			frame.attachMonitor(remote, "Connected to " + remote.describe().location()
					+ (notice == null ? "" : " (offline editing unavailable)"));
			if (notice != null) {
				javax.swing.SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(frame, notice,
						"Offline editing unavailable", JOptionPane.WARNING_MESSAGE));
			}
		}
		frame.setVisible(true);
		return frame;
	}

	/**
	 * Starts conditional polling of the host for this window and shows authority, connection state and the last
	 * confirmed time. A newer remote state refreshes a clean view and is kept out of a dirty one.
	 *
	 * @param remote remote store the controller edits through.
	 * @param authority authority text shown on the status line.
	 */
	void attachMonitor(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote, String authority) {
		detachMonitor();
		long generation = monitorGeneration;
		authorityText = authority;
		remoteNewer = false;
		connectionStatus = null;
		outboxKnown = false;
		unreviewedWorkHeld = false;
		promptedCutoff = null;
		cachedConfirmation = null;
		acceptedWorkspaces.clear();
		acceptedLogs.clear();
		workspaceQueueStatus = Map.of();
		logQueueStatus = Map.of();
		var monitoredGateway = remote.gateway();
		ClientStateReporter reporter = new ClientStateReporter(controller, remote,
				() -> connectionMonitor == null ? null : connectionMonitor.status(), UiSupport::getDateTimeDisplayZone);
		monitoredGateway.setClientState(reporter::heartbeat);
		clientReporter = reporter;
		org.sarmanagement.icsforms.persistence.ConnectionMonitor monitor =
				org.sarmanagement.icsforms.persistence.ConnectionMonitor.withDefaults(monitoredGateway,
						remote.incident(), 0, () -> {
							synchronized (remote) {
								try {
									remote.replayPending();
								} finally {
									publishOutbox(remote, remote.pendingOperations(), generation);
								}
							}
							reporter.tick();
						}, monitorChangeHandler(controller, newer -> remoteNewer = newer),
						status -> {
							RuntimeException cutoffFailure = null;
							boolean pending = false;
							try {
								synchronized (remote) {
									if (remote.gateway() == monitoredGateway) {
										remote.recordCredentialCutoff(status.reason());
										pending = !remote.pendingOperations().isEmpty();
									}
								}
							} catch (RuntimeException failure) {
								cutoffFailure = failure;
							}
							RuntimeException observedFailure = cutoffFailure;
							boolean hasPending = pending;
							javax.swing.SwingUtilities.invokeLater(() -> {
								if (generation == monitorGeneration && controller.getStore() == remote) {
									connectionStatus = status;
									showConnectionStatus();
									if (observedFailure != null) {
										showError("Could not retain the credential cutoff", observedFailure);
									} else if (status.reason() != promptedCutoff && hasPending
											&& (status.reason() == org.sarmanagement.icsforms.persistence.RemoteAccessException.Reason.CREDENTIAL_EXPIRED
												|| status.reason() == org.sarmanagement.icsforms.persistence.RemoteAccessException.Reason.CREDENTIAL_REVOKED)) {
										promptedCutoff = status.reason();
										promptCutoffExport(remote);
									}
								}
							});
						});
		connectionMonitor = monitor;
		showConnectionStatus();
		updateWorkspaceSyncIndicators();
		refreshOutbox(remote);
		monitor.start();
	}

	/**
	 * Creates the monitor callback without acknowledging changes whose refresh must be retried.
	 *
	 * @param controller controller receiving remote snapshots.
	 * @param newerHandler receives whether a newer remote snapshot was blocked by a draft.
	 * @return callback that acknowledges only handled changes.
	 */
	static org.sarmanagement.icsforms.persistence.ConnectionMonitor.ChangeHandler monitorChangeHandler(
			AppController controller, java.util.function.Consumer<Boolean> newerHandler) {
		return cursor -> {
			AppController.RemoteRefreshOutcome outcome = controller.refreshFromRemote();
			newerHandler.accept(outcome == AppController.RemoteRefreshOutcome.DRAFT_PRESERVED);
			return outcome.acknowledgesRemoteChange();
		};
	}

	/**
	 * Stops polling, when a monitor is attached.
	 */
	private void detachMonitor() {
		monitorGeneration++;
		org.sarmanagement.icsforms.persistence.ConnectionMonitor current = connectionMonitor;
		connectionMonitor = null;
		clientReporter = null;
		if (current != null) {
			current.close();
		}
	}

	/**
	 * Renders authority, connection state, last confirmed time and any kept draft on the status line.
	 */
	private void showConnectionStatus() {
		org.sarmanagement.icsforms.persistence.ConnectionMonitor.Status status = connectionStatus;
		StringBuilder text = new StringBuilder(authorityText);
		if (status != null) {
			text.append(" | ").append(status.detail());
			if (status.reason() == org.sarmanagement.icsforms.persistence.RemoteAccessException.Reason.CREDENTIAL_EXPIRED) {
				text.append(" — credential expired; request administrator renewal; outbox retained for export");
			} else if (status.reason()
					== org.sarmanagement.icsforms.persistence.RemoteAccessException.Reason.CREDENTIAL_REVOKED) {
				text.append(" — credential revoked; request invitation and administrator repair; outbox retained for export");
			}
		}
		java.time.Instant confirmed = status != null && status.lastConfirmed() != null
				? status.lastConfirmed() : cachedConfirmation;
		if (confirmed != null) {
			text.append(" | last confirmed ").append(java.time.format.DateTimeFormatter.ISO_LOCAL_TIME
					.format(confirmed.atZone(java.time.ZoneId.systemDefault()).toLocalTime()
							.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
		}
		if (status != null) {
			text.append(" | ").append(status.state());
		}
		if (controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore) {
			text.append(" | last successful sync ")
					.append(cachedConfirmation == null ? "unknown" : cachedConfirmation.toString());
			if (!outboxKnown) {
				text.append(" | outbox checking");
			} else {
				long pending = outbox.stream().filter(item -> item.status()
						== org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus.PENDING).count();
				long conflicts = outbox.stream().filter(item -> item.status()
						== org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus.CONFLICT).count();
				long rejected = outbox.stream().filter(item -> item.status()
						== org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus.REJECTED).count();
				long review = outbox.stream().filter(item -> item.status()
						== org.sarmanagement.icsforms.persistence.RemoteIncidentStore.PendingStatus.REVIEW_REQUIRED).count();
				text.append(" | pending ").append(pending).append(", conflicted ").append(conflicts)
						.append(", rejected ").append(rejected).append(", review required ").append(review)
						.append(", accepted ").append(acceptedReceipts);
			}
			if (unreviewedWorkHeld) {
				text.append(" | unreviewed work held; export for manual recovery");
			}
		}
		if (remoteNewer) {
			text.append(" | newer changes on the host; your draft is kept");
		}
		connectionLabel.setText(text.toString());
		connectionLabel.setToolTipText(text.toString());
	}

	/**
	 * Offers an explicit external recovery export without removing the durable queue.
	 *
	 * @param remote affected cached incident
	 */
	private void promptCutoffExport(org.sarmanagement.icsforms.persistence.RemoteIncidentStore remote) {
		if (JOptionPane.showConfirmDialog(this, "The host no longer accepts this credential. Your queued work "
				+ "is retained and cannot sync without administrator approval. Export the outbox now?",
				"Credential cutoff", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
			return;
		}
		chooseFile(homeDirectory, true, path -> new javax.swing.SwingWorker<Void, Void>() {
			/** {@inheritDoc} */
			@Override
			protected Void doInBackground() {
				remote.exportOutbox(path);
				return null;
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				try {
					get();
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException failure) {
					showError("Could not export the retained outbox", new IllegalStateException(failure.getCause()));
				}
			}
		}.execute());
	}

	/**
	 * Enables or disables New, Duplicate and Import from the active store's capabilities, explaining why an
	 * action is unavailable instead of letting it fail.
	 */
	private void applyStoreCapabilities() {
		org.sarmanagement.icsforms.persistence.IncidentStore store = controller.getStore();
		boolean create = store == null || store.supportsCreate();
		boolean importing = store == null || store.supportsImport();
		String createReason = "This store shares one incident; the host operator creates incidents.";
		String importReason = "This store does not accept imports; ask the host operator to import it.";
		newItem.setEnabled(create);
		newItem.setToolTipText(create ? null : createReason);
		duplicateItem.setEnabled(create);
		duplicateItem.setToolTipText(create ? null : createReason);
		importIncidentItem.setEnabled(importing);
		importIncidentItem.setToolTipText(importing ? null : importReason);
	}

	/**
	 * Returns the status line text for tests.
	 *
	 * @return authority and connection text
	 */
	String connectionStatusText() {
		return connectionLabel.getText();
	}

	/**
	 * Opens the shared incident manager and applies its open or new-incident action.
	 */
	private void showIncidentManager() {
		if (controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore) {
			JOptionPane.showMessageDialog(this, "A shared window is pinned to one incident. Open another window "
					+ "instead; its durable outbox remains associated with this incident.");
			return;
		}
		if (controller.getStore() == null || !saveBeforeSwitch()) {
			return;
		}
		IncidentManagerDialog manager = new IncidentManagerDialog(this, controller.getStore(),
				controller.getActiveIncidentId());
		IncidentId previousIncidentId = controller.getActiveIncidentId();
		manager.setVisible(true);
		try {
			StartupDialog.StartupAction action = manager.getChosenAction();
			if (action == null) {
				return;
			}
			switch (action) {
				case OPEN_EXISTING -> controller.open(manager.getChosenIncidentId());
				case OPEN_NEW_PERIOD -> {
					controller.open(manager.getChosenIncidentId());
					boolean promote = manager.isPromotePlannedIcs215();
					if (!promote || Ics215PromotionDialog.confirm(this, controller.getData())) {
						controller.newOperationalPeriod(false, promote);
					}
				}
				case NEW_PRE_OP -> controller.newDocument(IapPhase.PRE_OP, manager.getChosenMode());
				case NEW_INITIAL_RESPONSE ->
					controller.newDocument(IapPhase.INITIAL_RESPONSE, manager.getChosenMode());
				case NEW_OPERATIONAL_PERIOD ->
					controller.newDocument(IapPhase.DURING_OP, manager.getChosenMode());
			}
			refreshFromModel();
		} catch (RuntimeException exception) {
			restoreActiveSnapshot(previousIncidentId, exception);
			showSaveError(exception);
		}
	}

	/**
	 * Restores the original stored document after a partially completed incident switch.
	 * Failed loads that never replaced the document retain its live unsaved content.
	 *
	 * @param incidentId identity active before switching.
	 * @param failure original operation failure receiving suppressed recovery failures.
	 */
	private void restoreActiveSnapshot(IncidentId incidentId, RuntimeException failure) {
		try {
			if (incidentId != null && !incidentId.equals(controller.getActiveIncidentId())) {
				controller.replaceActiveDocumentFromStore(incidentId);
			} else {
				controller.withPlanReuseEditors(() -> { });
			}
		} catch (RuntimeException recoveryFailure) {
			failure.addSuppressed(recoveryFailure);
		}
	}

	/** Opens Operations while delegating every direct action to established editors. */
	private void openOperationsRolePanel() {
		RolePanelWindows.openOperations(this, controller, ics204Panel::openNewAssignmentEditor,
				sarTaskPanel::openAssignmentEditorById, sarTaskPanel::openTaskStatusDialogByAssignmentId,
				task -> showAddLogEntry(new LogEntryContext(sarTaskPanel, task.getTaskId(), task.getAssignmentId(),
						org.sarmanagement.icsforms.model.SarTaskSupport.taskResourceDisplayLabel(task))),
				clueLogPanel::openAddClueDialog, sarTaskPanel::openDebriefByAssignmentId,
				() -> HumanMedicalReferenceWindow.open(this, controller, this::openWorkspace),
				() -> CanineMedicalReferenceWindow.open(this, controller, this::openWorkspace),
				() -> openWorkspace(WorkspaceDestination.of(WorkspaceId.ICS_215)));
	}

	/** Opens Incident Command with the established assignment, log, and status workflows. */
	private void openIncidentCommandRolePanel() {
		JFrame frame = RolePanelWindows.openIncidentCommand(this, controller, this::openWorkspace,
				new IncidentCommandRolePanel.AssignmentActions() {
					/** {@inheritDoc} */
					@Override
					public void openIcs204(String assignmentId) {
						openIcs204EditorForAssignment(assignmentId);
					}

					/** {@inheritDoc} */
					@Override
					public void openSarTask(String assignmentId) {
						openSarTaskEditorForAssignment(assignmentId);
					}

					/** {@inheritDoc} */
					@Override
					public void addLogEntry(String assignmentId) {
						openAssignmentLogEntry(assignmentId);
					}

					/** {@inheritDoc} */
					@Override
					public void changeStatus(String assignmentId) {
						sarTaskPanel.openTaskStatusDialogByAssignmentId(assignmentId);
					}

					/** {@inheritDoc} */
					@Override
					public void debrief(String assignmentId) {
						sarTaskPanel.openDebriefByAssignmentId(assignmentId);
					}

					/** {@inheritDoc} */
					@Override
					public org.sarmanagement.icsforms.model.ResourceAssignment createSupportingAssignment(
							String objectiveId) {
						return ics204Panel.openNewAssignmentEditorForObjective(objectiveId);
					}
				});
		((IncidentCommandRolePanel) frame.getContentPane()).setShowObjectiveAssessments(showObjectiveAssessments);
	}

	/**
	 * Opens the shared activity entry for an assignment in its task context.
	 *
	 * @param assignmentId stable ICS 204 assignment identity.
	 */
	private void openAssignmentLogEntry(String assignmentId) {
		var task = controller.getData().getSarTaskAssignments().stream()
				.filter(candidate -> assignmentId.equals(candidate.getAssignmentId())).findFirst().orElse(null);
		if (task != null) {
			showAddLogEntry(new LogEntryContext(sarTaskPanel, task.getTaskId(), task.getAssignmentId(),
					org.sarmanagement.icsforms.model.SarTaskSupport.taskResourceDisplayLabel(task)));
			return;
		}
		var assignment = controller.getAssignmentResources().stream()
				.filter(candidate -> assignmentId.equals(candidate.getAssignmentId())).findFirst().orElse(null);
		if (assignment != null) {
			showAddLogEntry(new LogEntryContext(ics204Panel, "", assignment.getAssignmentId(),
					assignment.getResourceIdentifier()));
		}
	}

	/** Opens Communications while delegating import/export to established dialogs. */
	private void openCommunicationsRolePanel() {
		RolePanelWindows.openCommunications(this, controller, this::openWorkspace,
				() -> new RadioChannelCsvDialogs(ics205Panel, controller).importCsv(),
				() -> new RadioChannelCsvDialogs(ics205Panel, controller).exportCsv(false),
				() -> showAddLogEntry(new LogEntryContext(this, "", "", "")), communicationsSharing());
	}

	/**
	 * Offers registered form exports with non-persistent print-time layout choices.
	 *
	 * @param defaultDirectory initial destination directory.
	 */
	private void openFormsExportDialog(Path defaultDirectory) {
		openFormsExportDialog(defaultDirectory, null);
	}

	/**
	 * Offers registered form exports, preselecting a form requested by its workspace.
	 *
	 * @param defaultDirectory initial destination directory.
	 * @param requestedFormKey form key to add to the default selections.
	 */
	private void openFormsExportDialog(Path defaultDirectory, String requestedFormKey) {
		List<String> formKeys = sortExportFormKeys(controller.exportableFormKeys());
		if (formKeys.isEmpty()) {
			JOptionPane.showMessageDialog(this, "No PDF forms are available to export.", "Export forms as PDF",
					JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		JPanel form = UiSupport.formPanel();
		java.util.LinkedHashMap<String, javax.swing.JCheckBox> selectors = new java.util.LinkedHashMap<>();
		List<javax.swing.JCheckBox> formChecks = new ArrayList<>();
		for (String key : formKeys) {
			if (!isExportFormVisible(key, controller.getData())) {
				continue;
			}
			javax.swing.JCheckBox check = new javax.swing.JCheckBox(exportFormDisplayLabel(key),
					key.equals(requestedFormKey) || isExportFormSelectedByDefault(key, controller.getData()));
			if ("ICS 203".equals(key)) {
				check.setToolTipText("Individual export always available; IAP inclusion requires Org Chart entries "
						+ "and the optional setting in ICS 203 details.");
			}
			check.setOpaque(false);
			selectors.put(key, check);
			formChecks.add(check);
		}
		JPanel checksPanel = createExportFormChoicesPanel(formChecks);
		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
		JButton selectAll = new JButton("Select All");
		JButton selectNone = new JButton("Select None");
		selectAll.addActionListener(e -> selectors.values().forEach(c -> c.setSelected(true)));
		selectNone.addActionListener(e -> selectors.values().forEach(c -> c.setSelected(false)));
		controls.add(selectAll);
		controls.add(selectNone);
		ExportModeControls exportModeControls = createExportModeControls();
		PdfPrintOptionsPanel printOptions = new PdfPrintOptionsPanel(formKeys);
		JComboBox<String> ics215Period = new JComboBox<>(
				new String[] {"Active-period worksheet", "Next-period worksheet"});
		JLabel ics215PeriodNotice = new JLabel(" ");
		ics215PeriodNotice.setForeground(new java.awt.Color(150, 70, 0));
		Runnable refreshIcs215PeriodNotice = () -> {
			javax.swing.JCheckBox ics215Check = selectors.get("ICS 215");
			if (ics215Check == null || !ics215Check.isSelected()) {
				ics215PeriodNotice.setText(" ");
				return;
			}
			AppData current = controller.getData();
			boolean nextPeriod = ics215Period.getSelectedIndex() == 1;
			org.sarmanagement.icsforms.model.Ics215Form worksheet = nextPeriod
					? current.getNextPeriodForm215() : current.getForm215();
			if (!java.util.Objects.equals(worksheet.getTargetPeriodStart(),
					current.getIncidentContext().getOperationalPeriodStart())
					|| !java.util.Objects.equals(worksheet.getTargetPeriodEnd(),
							current.getIncidentContext().getOperationalPeriodEnd())) {
				ics215PeriodNotice.setText("<html>Warning: ICS 215 target dates differ from Shared context; "
						+ "the worksheet dates will print without changing Shared.</html>");
			} else {
				ics215PeriodNotice.setText(" ");
			}
		};
		ics215Period.addActionListener(event -> refreshIcs215PeriodNotice.run());
		if (selectors.containsKey("ICS 215")) {
			selectors.get("ICS 215").addActionListener(event -> refreshIcs215PeriodNotice.run());
		}
		UiSupport.addWideRow(form, 0, checksPanel);
		UiSupport.addRow(form, 1, "", controls);
		UiSupport.addRow(form, 2, "Output", exportModeControls.panel());
		UiSupport.addRow(form, 3, "Print options", printOptions);
		UiSupport.addRow(form, 4, "ICS 215 worksheet", ics215Period);
		UiSupport.addRow(form, 5, "Period check", ics215PeriodNotice);
		refreshIcs215PeriodNotice.run();
		if (!UiSupport.showResizableConfirmDialog(this, "Export forms as PDF", form, null)) {
			return;
		}

		List<String> selected = printOptions.selectedFormKeys(selectors.entrySet().stream()
				.filter(en -> en.getValue().isSelected()).map(Map.Entry::getKey).toList());
		if (selected.isEmpty()) {
			JOptionPane.showMessageDialog(this, "Select at least one form to export.", "Export forms as PDF",
					JOptionPane.WARNING_MESSAGE);
			return;
		}
		boolean ics215NextPeriod = ics215Period.getSelectedIndex() == 1;
		AppController.LinkSource source = linkSourceForTab(tabs.getSelectedIndex());
		chooseDirectory(defaultDirectory, directory -> {
			try {
				if (!handleValidationBeforeExport()) {
					return;
				}
				if (!pushToModel(source)) {
					return;
				}
				addSelectedFormsToIcs202Attachments(selected);
				if (exportModeControls.combined().isSelected()) {
					Path bundlePath = controller.exportSelectedIapBundle(selected, directory, source,
							printOptions.ics205Orientation(), printOptions.ics233Orientation(), ics215NextPeriod);
					JPanel completion = new JPanel(new BorderLayout(0, 8));
					JTextArea summary = new JTextArea(controller.getLastPdfBundleSummary(), 3, 50);
					summary.setEditable(false);
					summary.setLineWrap(true);
					summary.setWrapStyleWord(true);
					completion.add(summary, BorderLayout.NORTH);
					completion.add(createExportCompletePanel(List.of(bundlePath)), BorderLayout.CENTER);
					JOptionPane.showMessageDialog(this, completion, "Export complete",
							JOptionPane.INFORMATION_MESSAGE);
				} else {
					Map<String, Path> exported = controller.exportSelectedForms(selected, directory, source,
							printOptions.ics205Orientation(), printOptions.ics233Orientation(), ics215NextPeriod);
					JOptionPane.showMessageDialog(this, createExportCompletePanel(new ArrayList<>(exported.values())), "Export complete",
							JOptionPane.INFORMATION_MESSAGE);
				}
			} catch (IOException | RuntimeException exception) {
				showPdfExportError("Failed to export PDFs", exception);
			}
		});
	}

	/**
	 * Creates a full-height, non-scrolling list for the export form choices.
	 *
	 * @param checkboxes one checkbox per available form.
	 * @return panel containing every form choice.
	 */
	static JPanel createExportFormChoicesPanel(List<javax.swing.JCheckBox> checkboxes) {
		JPanel checksPanel = new JPanel();
		checksPanel.setLayout(new javax.swing.BoxLayout(checksPanel, javax.swing.BoxLayout.Y_AXIS));
		checkboxes.forEach(checksPanel::add);
		checksPanel.setPreferredSize(new Dimension(600, Math.max(28, checkboxes.size() * 25)));
		return checksPanel;
	}

	/**
	 * Creates a selectable list of exported paths with a filename-copy action.
	 *
	 * @param files successfully exported files in export order.
	 * @return completion panel with read-only paths and a clipboard button.
	 */
	static JPanel createExportCompletePanel(List<Path> files) {
		JTextArea paths = new JTextArea(String.join("\n", files.stream().map(Path::toString).toList()),
				Math.min(8, Math.max(2, files.size())), 50);
		paths.setEditable(false);
		paths.setCaretPosition(0);
		paths.getAccessibleContext().setAccessibleName("Exported files");
		JButton copy = new JButton("Copy filenames");
		copy.setEnabled(!files.isEmpty());
		copy.addActionListener(event -> {
			JTextArea filenames = new JTextArea(
					String.join("\n", files.stream().map(path -> path.getFileName().toString()).toList()));
			filenames.selectAll();
			filenames.copy();
		});
		JPanel panel = new JPanel(new BorderLayout(0, 8));
		panel.add(new JLabel("Exported files (select paths to copy):"), BorderLayout.NORTH);
		panel.add(new JScrollPane(paths), BorderLayout.CENTER);
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		actions.add(copy);
		panel.add(actions, BorderLayout.SOUTH);
		return panel;
	}

	/**
	 * Configures the local OpenRouteService credential used for geocoding and routing.
	 */
	private void openMedicalRoutingSettingsDialog() {
		JPasswordField apiKey = new JPasswordField(32);
		JPanel panel = new JPanel(new BorderLayout(4, 8));
		panel.add(new JLabel("<html>OpenRouteService is the default geocoder and driving-route provider. "
				+ "The API key is stored locally in ~/.icsforms/ors-api-key, not in incident data. "
				+ "ORS_API_KEY in the environment takes precedence.</html>"), BorderLayout.NORTH);
		JPanel keyRow = new JPanel(new BorderLayout(4, 0));
		keyRow.add(new JLabel("API key"), BorderLayout.WEST);
		keyRow.add(apiKey, BorderLayout.CENTER);
		panel.add(keyRow, BorderLayout.CENTER);
		if (JOptionPane.showConfirmDialog(this, panel, "Medical Routing (OpenRouteService)",
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
			return;
		}
		char[] key = apiKey.getPassword();
		try {
			new OrsApiKeyStore().saveApiKey(new String(key));
			JOptionPane.showMessageDialog(this, "OpenRouteService key saved locally.",
					"Medical Routing", JOptionPane.INFORMATION_MESSAGE);
		} catch (IOException | IllegalArgumentException exception) {
			JOptionPane.showMessageDialog(this, "Unable to save the local OpenRouteService key.",
					"Medical Routing", JOptionPane.ERROR_MESSAGE);
		} finally {
			java.util.Arrays.fill(key, '\0');
			apiKey.setText("");
		}
	}

	/** Edits paper size and page margins for PDF output. */
	private void openPdfExportSettingsDialog() {
		AppData data = controller.getData();
		PdfLayoutSettings settings = data.getPdfLayoutSettings();
		JPanel form = UiSupport.formPanel();
		JComboBox<PdfLayoutSettings.PaperSize> paperSize = new JComboBox<>(PdfLayoutSettings.PaperSize.values());
		paperSize.setSelectedItem(settings.getPaperSize());
		JSpinner marginInches = new JSpinner(
				new SpinnerNumberModel(pointsToInches(settings.getPageMarginPoints()), 0.0d, 5.0d, 0.25d));
		JFormattedTextField marginField = ((JSpinner.NumberEditor) marginInches.getEditor()).getTextField();
		marginField.setColumns(4);
		UiSupport.addRow(form, 0, "Paper size", paperSize);
		UiSupport.addRow(form, 1, "Page margin (in.)", marginInches);
		if (!UiSupport.showResizableConfirmDialog(this, "PDF Export", form, new Dimension(380, 180))) {
			return;
		}
		applyPdfLayoutSettings(data, (PdfLayoutSettings.PaperSize) paperSize.getSelectedItem(),
				((Number) marginInches.getValue()).doubleValue());
		controller.markDirty();
		rebaseEditorCommitBinding();
		refreshStatus();
	}

	/**
	 * Returns whether an export choice is offered for the active incident.
	 * @param formKey renderer key
	 * @param data active incident preferences
	 * @return false for the disabled tracker or the adapted layout offered as a print option
	 */
	static boolean isExportFormVisible(String formKey, AppData data) {
		return !PdfPrintOptionsPanel.ADAPTED_CLUE_LOG.equals(formKey)
				&& (!"ICS 233-CG".equals(formKey) || data.isOpenActionTrackerEnabled());
	}

	/**
	 * Returns standard clue-log defaults independently of legacy print preferences.
	 * @param formKey renderer key
	 * @param data active incident preferences
	 * @return true when selected by default
	 */
	static boolean isExportFormSelectedByDefault(String formKey, AppData data) {
		return switch (formKey) {
			case "ICS 201" -> hasBriefingContent(data.getForm201());
			case "ICS 205" -> data.isIcs205Enabled();
			case "ICS 215" -> false;
			case "ICS 233-CG" -> data.isOpenActionTrackerEnabled();
			case "Clue Log (ICS 233-CG adapted)" -> false;
			case "ICS 208", "ICS 215A" -> data.getForm202().getIncidentActionPlanAttachments().stream()
					.anyMatch(item -> formKey.equalsIgnoreCase(item));
			default -> true;
		};
	}

	/**
	 * Checks for entered briefing content rather than shared incident identity or
	 * automatically populated preparation names and dates. Empty table rows do not count.
	 *
	 * @param form incident briefing, possibly absent in an older document.
	 * @return true when briefing-specific content was entered.
	 */
	static boolean hasBriefingContent(Ics201Form form) {
		return form != null && (!form.getIncidentNumber().isBlank()
				|| !form.getMapSketch().isBlank()
				|| !form.getSituationSummary().isBlank()
				|| !form.getPreparedBySignature().isBlank()
				|| form.getCurrentObjectives().stream().anyMatch(value -> value != null && !value.isBlank())
				|| form.getCurrentActions().stream().anyMatch(row -> row != null
						&& (!row.getTime().isBlank() || !row.getActions().isBlank()))
				|| form.getResources().stream().anyMatch(row -> row != null
						&& (!row.getResource().isBlank() || !row.getResourceIdentifier().isBlank()
						|| row.getDateTimeOrdered() != null || row.getEta() != null || row.isArrived()
						|| !row.getNotes().isBlank())));
	}

	/**
	 * Adds printed forms to the ICS 202 attachment list without removing prior selections.
	 *
	 * @param selectedFormKeys forms selected in the export dialog.
	 */
	private void addSelectedFormsToIcs202Attachments(List<String> selectedFormKeys) {
		List<String> attachments = controller.getData().getForm202().getIncidentActionPlanAttachments();
		List<String> merged = mergeSelectedFormsWithIcs202Attachments(attachments, selectedFormKeys);
		attachments.clear();
		attachments.addAll(merged);
		Ics202Panel.synchronizeMedicalPlanInclusion(controller.getData(), merged);
		ics202Panel.refreshFromModel();
		controller.markDirty();
		rebaseEditorCommitBinding();
	}

	/**
	 * Adds print selections to the existing ICS 202 attachment list without deselecting prior forms.
	 *
	 * @param existingAttachments current ICS 202 attachments.
	 * @param selectedFormKeys forms selected for printing.
	 * @return case-insensitively deduplicated attachment list.
	 */
	static List<String> mergeSelectedFormsWithIcs202Attachments(List<String> existingAttachments,
			List<String> selectedFormKeys) {
		List<String> merged = new ArrayList<>();
		for (String formKey : existingAttachments) {
			if (formKey != null && !formKey.isBlank()
					&& merged.stream().noneMatch(item -> item.equalsIgnoreCase(formKey))) {
				merged.add(formKey);
			}
		}
		for (String formKey : selectedFormKeys) {
			if (formKey != null && !formKey.isBlank()
					&& merged.stream().noneMatch(item -> item.equalsIgnoreCase(formKey))) {
				merged.add(formKey);
			}
		}
		return merged;
	}

	/**
	 * Sorts ICS exports by form number while preserving the relative order of other exports.
	 *
	 * @param formKeys registered form identifiers.
	 * @return identifiers in display order.
	 */
	static List<String> sortExportFormKeys(List<String> formKeys) {
		return FormOrder.sort(formKeys);
	}

	/**
	 * Returns a descriptive export checkbox label.
	 *
	 * @param formKey renderer key
	 * @return display label
	 */
	static String exportFormDisplayLabel(String formKey) {
		return switch (formKey) {
			case "ICS 201" -> "ICS 201 – Incident Briefing";
			case "ICS 202" -> "ICS 202 – Incident Objectives";
			case "ICS 203" -> "ICS 203 – Organization Assignment List";
			case "ICS 205" -> "ICS 205 Incident Radio Communications Plan";
			case "ICS 205A" -> "ICS 205A Communications List";
			case "ICS 206" -> "ICS 206 – Medical Plan";
			case "ICS 206CANINE" -> "ICS 206Canine - Canine Medical Plan";
			case "ICS 204" -> "ICS 204 – Assignment List";
			case "ICS 207" -> "ICS 207 – Incident Organization Chart";
			case "ICS 208" -> "ICS 208 – Safety Message / Plan";
			case "ICS 214" -> "ICS 214 – Activity Log";
			case "ICS 215" -> "ICS 215 – Operational Planning Worksheet";
			case "ICS 215A" -> "ICS 215A – Incident Action Plan Safety Analysis";
			case "SAR Task Assignment" -> "SAR Task Assignment Forms";
			case "Clue Log" -> "Clue Log";
			case "ICS 233-CG" -> "ICS 233-CG – Open Action Tracker";
			case "Clue Log (ICS 233-CG adapted)" -> "Clue Log – Adapted ICS 233-CG";
			default -> formKey;
		};
	}

	/**
	 * Creates individual and combined PDF output choices.
	 * @return mutually exclusive controls, defaulting to combined output
	 */
	static ExportModeControls createExportModeControls() {
		JRadioButton individual = new JRadioButton("Export selected forms as individual PDFs");
		JRadioButton combined = new JRadioButton("Export selected forms as combined IAP PDF", true);
		ButtonGroup modeGroup = new ButtonGroup();
		modeGroup.add(individual);
		modeGroup.add(combined);
		JPanel modePanel = new JPanel();
		modePanel.setOpaque(false);
		modePanel.setLayout(new javax.swing.BoxLayout(modePanel, javax.swing.BoxLayout.Y_AXIS));
		modePanel.add(combined);
		modePanel.add(individual);
		return new ExportModeControls(individual, combined, modePanel);
	}

	/**
	 * Applies PDF page settings, converting inches to points.
	 * @param data active incident
	 * @param paperSize selected paper size
	 * @param marginInches nonnegative page margin in inches
	 */
	static void applyPdfLayoutSettings(AppData data, PdfLayoutSettings.PaperSize paperSize, double marginInches) {
		PdfLayoutSettings settings = data.getPdfLayoutSettings();
		settings.setPaperSize(paperSize);
		settings.setPageMarginPoints((float) (Math.max(0d, marginInches) * 72d));
	}

	/**
	 * Converts PDF points to inches rounded to two decimal places.
	 * @param points page margin in points
	 * @return nonnegative inches
	 */
	static double pointsToInches(float points) {
		return Math.round((Math.max(0f, points) / 72d) * 100d) / 100d;
	}

	/**
	 * Output mode controls grouped for embedding in the export dialog.
	 * @param individual individual file choice
	 * @param combined combined IAP choice
	 * @param panel container for both choices
	 */
	record ExportModeControls(JRadioButton individual, JRadioButton combined, JPanel panel) {
	}

	/**
	 * Exports a single form after validation.
	 *
	 * @param defaultDirectory
	 *            chooser starting directory.
	 * @param formKey
	 *            form to export.
	 */
	private void exportOne(Path defaultDirectory, String formKey) {
		AppController.LinkSource source = linkSourceForTab(tabs.getSelectedIndex());
		chooseDirectory(defaultDirectory, directory -> {
			try {
				if (!handleValidationBeforeExport()) {
					return;
				}
				if (!pushToModel(source)) {
					return;
				}
				Path output = controller.exportSelected(formKey, directory, source);
				JOptionPane.showMessageDialog(this, createExportCompletePanel(List.of(output)), "Export complete",
						JOptionPane.INFORMATION_MESSAGE);
			} catch (IOException | RuntimeException exception) {
				showPdfExportError("Failed to export " + formKey, exception);
			}
		});
	}

	/**
	 * Flushes all editor fields and synchronizes linked document data.
	 * @param source editor that initiated synchronization
	 * @return true when all editors accepted the flush.
	 */
	private boolean pushToModel(AppController.LinkSource source) {
		if (!pendingDraftComponents.isEmpty() && (flushingForAutosave || !resolvePendingDrafts())) {
			validationLabel.setText("A shared value changed while this editor had a partial draft. Save or leave "
					+ "this tab to choose which value to keep.");
			java.util.logging.Logger.getLogger(MainFrame.class.getName()).log(
					flushingForAutosave ? java.util.logging.Level.FINE : java.util.logging.Level.WARNING,
					"Editor commit blocked: retained partial draft in {0}", pendingDraftComponents);
			return false;
		}
		boolean committed;
		try {
			if (!controller.editorCommitBindingsCurrent()) {
				java.util.logging.Logger.getLogger(MainFrame.class.getName()).warning("Editor commit blocked: an editor commit guard is stale");
				validationLabel.setText("An editor is stale after another workspace changed the incident. "
						+ "Refresh it before saving or navigating.");
				return false;
			}
			committed = controller.commitEditorIfCurrent(editorCommitBinding, source, () -> {
				if (!incidentContextPanel.pushToModel()) {
					throw new IllegalStateException("The incident context editor rejected its draft.");
				}
				if (!organizationalChartPanel.pushToModel()) {
					throw new IllegalStateException("The Organizational Chart editor rejected its draft.");
				}
				if (!ics201Panel.pushToModel()) {
					throw new IllegalStateException("The ICS 201 editor rejected its draft.");
				}
				if (!ics202Panel.pushToModel()) {
					throw new IllegalStateException("The ICS 202 editor rejected its draft.");
				}
				if (!ics204Panel.pushToModel()) {
					throw new IllegalStateException("The ICS 204 editor rejected its draft.");
				}
				if (!ics205Panel.pushToModel()) {
					throw new IllegalStateException("The ICS 205 editor rejected its draft.");
				}
				if (!ics215Panel.pushToModel()) {
					throw new IllegalStateException("The ICS 215 editor rejected its draft.");
				}
				if (!medicalPlanPanel.pushToModel()) {
					throw new IllegalStateException("The human medical editor rejected its draft.");
				}
				if (!canineMedicalPanel.pushToModel()) {
					throw new IllegalStateException("The canine medical editor rejected its draft.");
				}
				safetyPanel.pushToModel();
				for (Ics214Panel panel : ics214Panels) {
					if (!panel.saveToModel()) {
						throw new IllegalStateException("An ICS 214 editor rejected its draft.");
					}
				}
				sarTaskPanel.pushToModel();
				clueLogPanel.pushToModel();
				tCardPanel.pushToModel();
			});
		} catch (RuntimeException exception) {
			java.util.logging.Logger.getLogger(MainFrame.class.getName()).log(java.util.logging.Level.WARNING, "Editor commit failed", exception);
			validationLabel.setText("Editor changes were not committed: " + exception.getMessage()
					+ " Correct the draft before retrying.");
			return false;
		}
		if (!committed) {
			validationLabel.setText("The incident or operational period changed since these editors were refreshed. "
					+ "No stale editor values were saved.");
			return false;
		}
		editorCommitBinding = controller.captureEditorCommitBinding();
		controller.rebaseEditorCommitGuards();
		captureEditorTextBaselines();
		return true;
	}

	/** Rebinds unchanged full editors after a MainFrame-owned model update. */
	private void rebaseEditorCommitBinding() {
		editorCommitBinding = controller.captureEditorCommitBinding();
		controller.rebaseEditorCommitGuards(editorCommitBinding);
	}

	/**
	 * Ensures the active document has its initial activity log.
	 * @param data active incident
	 */
	private void ensureLogs(AppData data) {
		if (data.getActivityLogs().isEmpty() && data.getIapPhase() != IapPhase.PRE_OP) {
			Ics214Form form = new Ics214Form();
			form.setPreparedByName(data.getForm204().getPreparedByName());
			form.setPreparedByPositionTitle(data.getForm204().getPreparedByPositionTitle());
			form.setPreparedDateTime(data.getForm204().getPreparedDateTime());
			data.getActivityLogs().add(form);
		}
	}

	/** Recreates activity-log editors for the current incident's logs. */
	private void rebuildLogTabs() {
		rebuildLogTabs(false);
	}

	/**
	 * Recreates activity-log editors, retaining matching panels for a remote refresh.
	 *
	 * @param remoteRefresh whether to match logs by stable identity.
	 */
	private void rebuildLogTabs(boolean remoteRefresh) {
		rebuildingTabs = true;
		try {
			Map<Ics214Form, Ics214Panel> existingPanels = new IdentityHashMap<>();
			Map<String, Ics214Panel> remotePanels = new LinkedHashMap<>();
			for (Ics214Panel panel : new ArrayList<>(ics214Panels)) {
				if (panel.getCurrentForm() != null) {
					existingPanels.put(panel.getCurrentForm(), panel);
					if (remoteRefresh) {
						remotePanels.put(panel.getCurrentForm().getLogId(), panel);
					}
				}
			}
			ics214Panels.clear();
			activityLogPanelsById.clear();
			AppData data = controller.getData();
			activityLogInstanceIds.keySet().retainAll(data.getActivityLogs());
			activityLogFormsById.entrySet().removeIf(entry -> !data.getActivityLogs().contains(entry.getValue()));
			for (Ics214Form form : data.getActivityLogs()) {
				String instanceId = activityLogInstanceId(form);
				if (closedLogForms.contains(form)) {
					continue;
				}
				Ics214Panel panel = existingPanels.remove(form);
				if (panel == null && remoteRefresh) {
					panel = remotePanels.remove(form.getLogId());
					if (panel != null) {
						existingPanels.values().remove(panel);
					}
				}
				if (panel == null) {
					panel = new Ics214Panel(controller);
				}
				panel.loadFromModel(form, data);
				ics214Panels.add(panel);
				registerActivityLogTab(panel, shortLogTabTitle(form, data), AppController.LinkSource.ICS214,
						ACTIVITY_LOGS_GROUP, instanceId);
			}
			existingPanels.values().forEach(tabWorkspaces::remove);
			editorRefreshStates.keySet().removeIf(component ->
					component instanceof Ics214Panel && !ics214Panels.contains(component));
		} finally {
			rebuildingTabs = false;
		}
	}

	/** Configures availability of the independent incident tracker. */
	private void openActionSettingsDialog() {
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		ActionTrackerSettingsPanel settings = new ActionTrackerSettingsPanel(controller.getData());
		if (UiSupport.showResizableConfirmDialog(this, "Open Action Tracker", settings,
				new Dimension(620, 220))) {
			settings.applyTo(controller.getData());
			controller.markDirty();
			refreshFromModel();
		}
	}

	/** Reloads panel state from the active incident document. */
	private void refreshFromModel() {
		refreshFromModel(true);
	}

	/**
	 * Refreshes changed editor inputs, reserving full reloads for structural changes.
	 *
	 * @param fullRefresh whether every editor must be reloaded.
	 */
	private void refreshFromModel(boolean fullRefresh) {
		refreshFromModel(fullRefresh, false);
	}

	/**
	 * Reloads editors, optionally retaining activity log panels by stable identity.
	 *
	 * @param fullRefresh whether every editor must be reloaded.
	 * @param remoteRefresh whether this is a clean refresh of the same incident.
	 */
	private void refreshFromModel(boolean fullRefresh, boolean remoteRefresh) {
		AppData data = controller.getData();
		ensureLogs(data);
		boolean reconcileTabs = fullRefresh || tabRefreshState.needsRefresh(data, data.getIncidentMode(), data.getIapPhase(),
				data.isOpenActionTrackerEnabled(), data.isIcs205Enabled(), data.isIcs215Enabled(),
				data.isCanineMedicalWorkspaceEligible(), activityLogTabState(data), configuredZoneId(data).getId());
		if (lastRefreshedIncident != null && lastRefreshedIncident != controller.getData()) {
			canineMedicalManuallyOpened = false;
		}
		lastRefreshedIncident = controller.getData();
		applyConfiguredTimeZone();
		Component selectedComponent = tabs.getSelectedComponent();
		int selectedLogIndex = remoteRefresh ? -1 : selectedLogIndex(selectedComponent);
		refreshEditor(fullRefresh, incidentContextPanel, incidentContextPanel::refreshFromModel,
				data.getIncidentContext(), data.getIapPhase(), controller.getStoreDisplayLabel(), data.getOrganizationalChart(), data.getTCards(),
				data.getIncidentLocations(), data.getCanineRoutingBaseLocationId(), data.getOperationalPeriodHistory(),
				data.getForm201());
		refreshEditor(fullRefresh, organizationalChartPanel, organizationalChartPanel::refreshFromModel,
				data.getIncidentContext(), data.getOrganizationalChart(), data.getTCards(),
				data.getForm207(), data.getMedicalUnitLeaderAssignment());
		refreshEditor(fullRefresh, ics201Panel, ics201Panel::refreshFromModel,
				data.getIncidentContext(), data.getIapPhase(), data.getOrganizationalChart(), data.getTCards(), data.getForm201());
		refreshEditor(fullRefresh, ics202Panel, ics202Panel::refreshFromSharedModelChange,
				data.getIncidentContext(), data.getOrganizationalChart(), data.getTCards(), data.getAllAssignmentResources(),
				data.getForm202(), data.getMedicalPlan(), data.getCanineMedicalPlan());
		refreshEditor(fullRefresh, ics204Panel, ics204Panel::refreshFromModel,
				data.getIncidentContext(), data.getOrganizationalChart(), data.getTCards(),
				data.getForm202(), data.getForm204(), data.getAdditionalForms204(), data.getSarTaskAssignments());
		refreshEditor(fullRefresh, ics205Panel, ics205Panel::refreshFromModel,
				data.getIncidentContext(), data.getOrganizationalChart(), data.getTCards(), data.getForm205(),
				data.getCommunicationsReview(), data.getPlanReviewStatus(org.sarmanagement.icsforms.model.PlanReviewArea.COMMUNICATIONS));
		refreshEditor(fullRefresh, ics215Panel, ics215Panel::refreshFromModel,
				data.getIncidentContext(), data.getTCards(), data.getAllAssignmentResources(),
				data.getForm205(), data.getForm215(), data.getNextPeriodForm215());
		refreshEditor(fullRefresh, medicalPlanPanel, medicalPlanPanel::refreshFromModel,
				data.getIncidentContext(), data.getTCards(), data.getMedicalPlan(), data.getMedicalUnitLeaderAssignment(),
				MedicalRoleSupport.safetyOfficerName(data),
				data.getHumanMedicalReview(), data.getPlanReviewStatus(org.sarmanagement.icsforms.model.PlanReviewArea.HUMAN_MEDICAL));
		refreshEditor(fullRefresh, canineMedicalPanel, canineMedicalPanel::refreshFromModel,
				data.getIncidentContext(), data.getTCards(),
				MedicalRoleSupport.safetyOfficerName(data),
				data.getCanineMedicalPlan(), data.getMedicalPlan(), data.getVetDirectory(), data.getStagingLocation(),
				data.getMedicalUnitLeaderAssignment(), data.getCanineMedicalReview(),
				data.getPlanReviewStatus(org.sarmanagement.icsforms.model.PlanReviewArea.CANINE_MEDICAL),
				data.getIncidentLocations(), data.getCanineRoutingBaseLocationId());
		medicalWorkspacePanel.setCanineVisible(
				canineMedicalManuallyOpened || controller.getData().isCanineMedicalWorkspaceEligible());
		refreshEditor(fullRefresh, safetyPanel, safetyPanel::refreshFromModel,
				data.getIncidentContext(), data.getIncidentMode(), data.getOrganizationalChart(), data.getTCards(),
				data.getSafetyReview(), data.getPlanReviewStatus(org.sarmanagement.icsforms.model.PlanReviewArea.SAFETY),
				data.getForm201(), MedicalRoleSupport.safetyOfficerName(data), data.getForm215a(), data.getForm208(), data.getSarTaskAssignments(),
				data.getCommonSafetyHazards(), data.getArchivedSafetyHazardReports());
		refreshEditor(fullRefresh, safetyDashboardPanel, () -> safetyDashboardPanel.refreshFromModel(data),
				data.getIncidentContext(), data.getMedicalUnitLeaderAssignment(), MedicalRoleSupport.safetyOfficerName(data),
				data.getForm215a(), data.getForm208(), data.getMedicalPlan(), data.getCanineMedicalPlan(),
				data.getStagingLocation(), data.getPdfLayoutSettings());
		if (lastData != controller.getData()) {
			closedLogForms.clear();
			activityLogInstanceIds.clear();
			activityLogFormsById.clear();
			activityLogPanelsById.clear();
			lastData = controller.getData();
		} else {
			closedLogForms.retainAll(controller.getData().getActivityLogs());
		}
		if (reconcileTabs) {
			rebuildLogTabs(remoteRefresh);
		}
		for (Ics214Panel panel : ics214Panels) {
			refreshEditor(fullRefresh, panel, () -> panel.loadFromModel(panel.getCurrentForm(), data),
					data.getIncidentContext(), data.getTCards(), data.getAllAssignmentResources(),
					data.getSarTaskAssignments(), data.getActivityEventTypes(), panel.getCurrentForm());
		}
		refreshEditor(fullRefresh, sarTaskPanel, sarTaskPanel::refreshFromModel,
				data.getAllAssignmentResources(), data.getSarTaskAssignments(), data.getClueLogEntries(), data.getActivityEventTypes());
		refreshEditor(fullRefresh, clueLogPanel, clueLogPanel::refreshFromModel,
				data.getClueLogEntries(), data.getSarTaskAssignments());
		refreshEditor(fullRefresh, openActionTrackerPanel, openActionTrackerPanel::refreshFromModel,
				data.getOpenActionItems());
		refreshEditor(fullRefresh, tCardPanel, tCardPanel::refreshFromModel, data.getIncidentMode(), data.getTCards(), data.getSarTaskAssignments());
		// Keep SAR-only tabs visible only in SAR mode.
		groupVisible.put(SAR_ONLY_GROUP, controller.getIncidentMode() == IncidentMode.SAR);
		groupVisible.put(SAFETY_DASHBOARD_GROUP, safetyDashboardManuallyVisible);
		groupVisible.put(ACTION_TRACKER_GROUP, controller.getData().isOpenActionTrackerEnabled());
		groupVisible.put(COMMUNICATIONS_GROUP, controller.getData().isIcs205Enabled());
		communicationsPlanItem.setSelected(controller.getData().isIcs205Enabled());
		groupVisible.put(ICS_215_GROUP, controller.getData().isIcs215Enabled());
		ics215Item.setSelected(controller.getData().isIcs215Enabled());
		bringForwardItem.setEnabled(controller.canReusePlans());
		// Reset ICS 201 group visibility to the phase-based default only when the phase
		// changes
		// (e.g. on document load or explicit phase switch). User toggles via the View
		// menu are
		// preserved during routine tab-switch refreshes where the phase has not
		// changed.
		IapPhase currentPhase = controller.getIapPhase();
		if (currentPhase != lastKnownPhase) {
			groupVisible.put(ICS_201_GROUP, currentPhase == IapPhase.INITIAL_RESPONSE);
			lastKnownPhase = currentPhase;
		}
		if (reconcileTabs) {
			rebuildVisibleTabs(selectedComponent, selectedLogIndex);
			UiSupport.applyDateTimeDisplayZone(this);
		}
		refreshStatus();
		editorCommitBinding = controller.captureEditorCommitBinding();
		controller.rebaseEditorCommitGuards(editorCommitBinding);
		captureEditorTextBaselines();
		tabRefreshState.needsRefresh(data, data.getIncidentMode(), data.getIapPhase(),
				data.isOpenActionTrackerEnabled(), data.isIcs205Enabled(), data.isIcs215Enabled(),
				data.isCanineMedicalWorkspaceEligible(), activityLogTabState(data), configuredZoneId(data).getId());
		tabRefreshState.complete();
	}

	/**
	 * Captures log identities, order, and titles without treating entry edits as tab changes.
	 *
	 * @param data active incident.
	 * @return tab-relevant log inputs.
	 */
	private List<String> activityLogTabState(AppData data) {
		return data.getActivityLogs().stream()
				.map(form -> activityLogInstanceId(form) + ":" + shortLogTabTitle(form, data)).toList();
	}

	/**
	 * Reloads an editor only when its shared or form-specific display inputs change.
	 *
	 * @param fullRefresh whether to force reloading.
	 * @param component editor identity.
	 * @param refresh editor reload callback.
	 * @param inputs form-specific display dependencies.
	 */
	private void refreshEditor(boolean fullRefresh, Component component, Runnable refresh, Object... inputs) {
		AppData data = controller.getData();
		boolean changed = editorRefreshStates.computeIfAbsent(component, ignored -> new UiRefreshState())
				.needsRefresh(data, configuredZoneId(data).getId(), inputs);
		if (fullRefresh || changed) {
			refresh.run();
			editorRefreshStates.get(component).needsRefresh(data, configuredZoneId(data).getId(), inputs);
			editorRefreshStates.get(component).complete();
		}
	}

	/**
	 * Refreshes full editors after a shared commit while retaining active drafts and
	 * view state.
	 *
	 * @param change committed incident notification.
	 */
	private void refreshEditorsAfterCommit(AppController.IncidentChange change) {
		AppData shown = controller.getData();
		if (change.kind() == AppController.IncidentChangeKind.REMOTE_REFRESHED && windowData != null) {
			IncidentWindowRegistry.rebindIncidentWindows(windowData, shown);
		}
		windowData = shown;
		if (!controller.isCurrent(change.binding()) || editorCommitBinding == null) {
			return;
		}
		AppController.EditorCommitBinding latest = controller.captureEditorCommitBinding();
		if (change.kind() == AppController.IncidentChangeKind.MODEL_COMMITTED
				&& editorCommitBinding.revision() == latest.revision()) {
			refreshStatus();
			return;
		}
		boolean remoteRefresh = change.kind() == AppController.IncidentChangeKind.REMOTE_REFRESHED
				&& editorCommitBinding.incidentBinding().generation() + 1 == change.binding().generation();
		boolean sameContext = controller.isCurrent(editorCommitBinding.incidentBinding())
				&& change.kind() == AppController.IncidentChangeKind.MODEL_COMMITTED;
		AppController.EditorCommitBinding previousBinding = editorCommitBinding;
		EditorViewState viewState = sameContext || remoteRefresh ? captureEditorViewState() : null;
		if (!sameContext && !remoteRefresh) {
			clearPendingDraft();
			lastFocusedEditor = null;
		}
		refreshFromModel(!sameContext, remoteRefresh);
		if (viewState != null) {
			restoreEditorViewState(viewState, previousBinding, latest, remoteRefresh);
		}
	}

	/**
	 * Reports whether any editor holds input that has not reached the model. Used by remote refresh, which defers
	 * instead of flushing: it covers edited text inputs and spinner text, table cells being edited, a retained
	 * conflicting draft, and open editor dialogs or detached windows. Must run on the event thread.
	 *
	 * @return true when replacing the document now could discard operator input.
	 */
	boolean hasPendingEditorInput() {
		return !pendingEditorInputReason().isEmpty();
	}

	/**
	 * Describes the first editor input that has not reached the model, naming the tab and component so a deferred
	 * remote refresh can be diagnosed. Must run on the event thread.
	 *
	 * @return the description, or an empty string when no editor holds uncommitted input.
	 */
	String pendingEditorInputReason() {
		if (!pendingDraftComponents.isEmpty()) {
			return "a retained editor draft (" + pendingDraftComponents.size() + " component(s))";
		}
		if (pendingEditorConflict) {
			return "a retained conflicting editor draft";
		}
		for (int index = 0; index < tabs.getTabCount(); index++) {
			if (!(tabs.getComponentAt(index) instanceof java.awt.Container tab)) {
				continue;
			}
			String where = "tab \"" + tabs.getTitleAt(index) + "\"";
			for (JTextComponent text : descendants(tab, JTextComponent.class)) {
				if (isTableEditor(text)) {
					continue;
				}
				if (text instanceof javax.swing.JFormattedTextField formatted && formatted.isEditable()
						&& hasUncommittedFormattedText(formatted)) {
					return "uncommitted formatted text \"" + formatted.getText() + "\" in " + where;
				}
				if (text.isEditable() && !java.util.Objects.equals(text.getText(),
						editorTextBaselines.getOrDefault(text, text.getText()))) {
					return "edited text in " + where + (text.getName() == null ? "" : " field " + text.getName());
				}
			}
			for (JTable table : descendants(tab, JTable.class)) {
				if (table.isEditing()) {
					return "a table cell being edited in " + where;
				}
			}
		}
		java.util.List<java.awt.Window> windows = IncidentWindowRegistry.windowsDeferringRefresh(this, controller.getData());
		if (!windows.isEmpty()) {
			String title = windows.get(0) instanceof java.awt.Dialog dialog ? dialog.getTitle()
					: windows.get(0) instanceof java.awt.Frame frame ? frame.getTitle() : "window";
			return windows.size() + " open editor window(s), e.g. \"" + title + "\"";
		}
		return "";
	}

	/**
	 * Reports whether a formatted field (such as spinner text) shows text that differs from its committed value.
	 *
	 * @param field formatted field to inspect.
	 * @return true when the displayed text has not been committed.
	 */
	static boolean hasUncommittedFormattedText(javax.swing.JFormattedTextField field) {
		javax.swing.JFormattedTextField.AbstractFormatter formatter = field.getFormatter();
		if (formatter == null) {
			return false;
		}
		try {
			return !java.util.Objects.equals(field.getText(), formatter.valueToString(field.getValue()));
		} catch (java.text.ParseException failure) {
			return true;
		}
	}

	/**
	 * Captures dirty text inputs, table selections, active cell edits and focus.
	 *
	 * @return detached view state for a safe live refresh.
	 */
	private EditorViewState captureEditorViewState() {
		Component focusOwner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		Component focused = focusOwner != null && javax.swing.SwingUtilities.isDescendingFrom(focusOwner, this)
				? focusOwner : lastFocusedEditor;
		JTextComponent focusedText = focused instanceof JTextComponent text
				&& javax.swing.SwingUtilities.isDescendingFrom(text, this) ? text : null;
		List<TextViewState> textInputs = new ArrayList<>();
		for (JTextComponent text : descendants(tabs, JTextComponent.class)) {
			if (!text.isEditable() || isTableEditor(text)) {
				continue;
			}
			String value = text.getText();
			boolean edited = !java.util.Objects.equals(value, editorTextBaselines.getOrDefault(text, value));
			if (edited || text == focusedText) {
				textInputs.add(new TextViewState(text, value, edited, text.getSelectionStart(), text.getSelectionEnd(),
						text.getCaretPosition()));
			}
		}
		List<TableViewState> tables = new ArrayList<>();
		for (JTable table : descendants(tabs, JTable.class)) {
			int[] selectedRows = table.getSelectedRows();
			int[] selectedColumns = table.getSelectedColumns();
			List<String> locationIds = new ArrayList<>();
			if (table == incidentContextPanel.locationsTable()) {
				for (int row : selectedRows) {
					Object id = table.getModel().getValueAt(table.convertRowIndexToModel(row), 3);
					if (id instanceof String value && !value.isBlank() && locationIdCount(table, value) == 1) {
						locationIds.add(value);
					}
				}
			}
			List<List<String>> signatures = new ArrayList<>();
			for (int row : selectedRows) {
				if (row >= 0 && row < table.getRowCount()) {
					signatures.add(rowSignature(table, row));
				}
			}
			int editingRow = table.isEditing() ? table.getEditingRow() : -1;
			int editingColumn = table.isEditing() ? table.getEditingColumn() : -1;
			Component editorComponent = table.isEditing() ? table.getEditorComponent() : null;
			String editorText = textOf(editorComponent);
			int selectionStart = editorComponent instanceof JTextComponent text ? text.getSelectionStart() : 0;
			int selectionEnd = editorComponent instanceof JTextComponent text ? text.getSelectionEnd() : 0;
			int caretPosition = editorComponent instanceof JTextComponent text ? text.getCaretPosition() : 0;
			boolean editorFocused = editorComponent == focusedText;
			boolean edited = table.isEditing() && editorText != null
					&& !java.util.Objects.equals(editorText, String.valueOf(table.getValueAt(editingRow, editingColumn)));
			tables.add(new TableViewState(table, selectedRows, selectedColumns, editingRow, editingColumn,
					editorText, edited, selectionStart, selectionEnd, caretPosition, editorFocused, locationIds,
					signatures));
			if (table.isEditing() && table.getCellEditor() != null) {
				table.getCellEditor().cancelCellEditing();
			}
		}
		Map<javax.swing.JViewport, java.awt.Point> scrollPositions = new IdentityHashMap<>();
		for (JScrollPane scroll : descendants(tabs, JScrollPane.class)) {
			scrollPositions.put(scroll.getViewport(), scroll.getViewport().getViewPosition());
		}
		return new EditorViewState(tables, textInputs, focusedText, focused, scrollPositions);
	}

	/**
	 * Restores view state and retains a conflicting partial draft without allowing it
	 * to overwrite the shared commit.
	 *
	 * @param state captured editor view state.
	 * @param previousBinding revision on which the preserved draft began.
	 * @param latestBinding current shared-model revision.
	 * @param remoteRefresh whether records were replaced by a remote snapshot.
	 */
	private void restoreEditorViewState(EditorViewState state,
			AppController.EditorCommitBinding previousBinding,
			AppController.EditorCommitBinding latestBinding, boolean remoteRefresh) {
		restoringEditorState = true;
		Component focusTarget = null;
		List<Component> conflictTargets = new ArrayList<>();
		Map<Component, String> conflictShared = new IdentityHashMap<>();
		for (TableViewState tableState : state.tables()) {
			JTable table = tableState.table();
			if (remoteRefresh) {
				if (table == incidentContextPanel.locationsTable()) {
					table.clearSelection();
					for (int row = 0; row < table.getRowCount(); row++) {
						Object id = table.getModel().getValueAt(table.convertRowIndexToModel(row), 3);
						if (id instanceof String value && tableState.locationIds().contains(value)
								&& locationIdCount(table, value) == 1) {
							table.addRowSelectionInterval(row, row);
						}
					}
				} else if (ics214Panels.stream().noneMatch(panel -> panel.resourcesTable() == table)) {
					table.clearSelection();
					reselectMatchingRows(table, tableState.rowSignatures());
				}
				continue;
			}
			if (ics214Panels.stream().noneMatch(panel -> panel.resourcesTable() == table)) {
				table.clearSelection();
				for (int row : tableState.selectedRows()) {
					if (row >= 0 && row < table.getRowCount()) {
						table.addRowSelectionInterval(row, row);
					}
				}
				for (int column : tableState.selectedColumns()) {
					if (column >= 0 && column < table.getColumnCount()) {
						table.addColumnSelectionInterval(column, column);
					}
				}
			}
			if (tableState.editingRow() >= 0 && tableState.editingColumn() >= 0
					&& tableState.editingRow() < table.getRowCount()
					&& tableState.editingColumn() < table.getColumnCount()
					&& table.editCellAt(tableState.editingRow(), tableState.editingColumn())) {
				Component editor = table.getEditorComponent();
				Object currentValue = table.getValueAt(tableState.editingRow(), tableState.editingColumn());
				if (tableState.edited() && !java.util.Objects.equals(tableState.editorText(),
						String.valueOf(currentValue))) {
					setText(editor, tableState.editorText());
					if (editor instanceof JTextComponent text) {
						restoreTextSelection(text, tableState.selectionStart(), tableState.selectionEnd(),
								tableState.caretPosition());
					}
					conflictTargets.add(editor);
					conflictShared.put(editor, String.valueOf(currentValue));
				}
				if (tableState.focused()) {
					focusTarget = editor;
					if (editor instanceof JTextComponent text) {
						lastFocusedEditor = text;
					}
				}
			}
		}
		for (TextViewState textState : state.textInputs()) {
			JTextComponent component = textState.component();
			if (!javax.swing.SwingUtilities.isDescendingFrom(component, this)) {
				continue;
			}
			String refreshedText = component.getText();
			if (!remoteRefresh && textState.edited() && !java.util.Objects.equals(textState.text(), refreshedText)) {
				component.setText(textState.text());
				conflictTargets.add(component);
				conflictShared.put(component, refreshedText);
			}
			if (component == state.focusedText() || textState.edited()) {
				restoreTextSelection(component, textState.selectionStart(), textState.selectionEnd(),
						textState.caretPosition());
			}
			if (component == state.focusedText()) {
				lastFocusedEditor = component;
				focusTarget = component;
			}
		}
		if (focusTarget == null && state.focused() != null
				&& javax.swing.SwingUtilities.isDescendingFrom(state.focused(), this) && state.focused().isShowing()) {
			focusTarget = state.focused();
		}
		if (focusTarget != null && KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() != focusTarget
				&& isActive()) {
			focusTarget.requestFocusInWindow();
		}
		javax.swing.SwingUtilities.invokeLater(() -> {
			if (controller.isCurrent(latestBinding.incidentBinding())) {
				state.scrollPositions().forEach((viewport, position) -> {
					if (javax.swing.SwingUtilities.isDescendingFrom(viewport, this)) {
						viewport.setViewPosition(position);
					}
				});
			}
		});
		restoringEditorState = false;
		if (!conflictTargets.isEmpty()) {
			pendingEditorConflict = true;
			for (Component conflictTarget : conflictTargets) {
				attachPendingDraftListeners(conflictTarget);
				pendingDraftSharedText.put(conflictTarget, conflictShared.getOrDefault(conflictTarget, ""));
				markPendingDraft(conflictTarget);
			}
			editorCommitBinding = previousBinding;
			controller.rebaseEditorCommitGuards(previousBinding);
		} else {
			pendingEditorConflict = false;
			editorCommitBinding = latestBinding;
			controller.rebaseEditorCommitGuards(latestBinding);
		}
	}

	/**
	 * Returns text from a text component when the active editor exposes one.
	 *
	 * @param component component to inspect.
	 * @return editor text, or null for non-text components.
	 */
	private static String textOf(Component component) {
		return component instanceof JTextComponent text ? text.getText() : null;
	}

	/**
	 * Counts occurrences of a location identity in a table model.
	 *
	 * @param table location table.
	 * @param id stable location identity.
	 * @return number of rows with that identity.
	 */
	private static int locationIdCount(JTable table, String id) {
		int count = 0;
		for (int row = 0; row < table.getModel().getRowCount(); row++) {
			if (id.equals(table.getModel().getValueAt(row, 3))) {
				count++;
			}
		}
		return count;
	}

	/** Records the current value of each editable full-form text input. */
	private void captureEditorTextBaselines() {
		Set<JTextComponent> present = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		for (JTextComponent text : descendants(tabs, JTextComponent.class)) {
			if (text.isEditable() && !isTableEditor(text)) {
				present.add(text);
				editorTextBaselines.put(text, text.getText());
			}
		}
		editorTextBaselines.keySet().retainAll(present);
	}

	/**
	 * Applies text to a text-based cell editor.
	 *
	 * @param component active editor component.
	 * @param value pending text value.
	 */
	private static void setText(Component component, String value) {
		if (component instanceof JTextComponent text) {
			text.setText(value);
		}
	}

	/**
	 * Restores a text selection without collapsing it while repositioning the caret.
	 *
	 * @param component text component.
	 * @param selectionStart selected text start.
	 * @param selectionEnd selected text end.
	 * @param originalCaretPosition caret location before refresh.
	 */
	private static void restoreTextSelection(JTextComponent component, int selectionStart, int selectionEnd,
			int originalCaretPosition) {
		int length = component.getText().length();
		int start = Math.min(selectionStart, length);
		int end = Math.min(selectionEnd, length);
		int caretPosition = Math.max(start, Math.min(end, originalCaretPosition));
		component.select(start, end);
		if (start < end && caretPosition == start) {
			component.getCaret().setDot(end);
			component.getCaret().moveDot(start);
		}
	}

	/**
	 * Finds all descendants of a requested Swing component type.
	 *
	 * @param root container to search.
	 * @param type component class to collect.
	 * @param <T> component type.
	 * @return matching descendants in component traversal order.
	 */
	private static <T extends Component> List<T> descendants(java.awt.Container root, Class<T> type) {
		List<T> result = new ArrayList<>();
		for (Component child : root.getComponents()) {
			if (type.isInstance(child)) {
				result.add(type.cast(child));
			}
			if (child instanceof java.awt.Container nested) {
				result.addAll(descendants(nested, type));
			}
		}
		return result;
	}

	/**
	 * Determines whether text component belongs to an active table cell editor.
	 *
	 * @param component text component to test.
	 * @return true when it is nested inside a JTable.
	 */
	private boolean isTableEditor(Component component) {
		for (Component parent = component; parent != null && parent != this; parent = parent.getParent()) {
			if (parent instanceof JTable) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Installs one-shot input listeners that rebase a retained draft after new input.
	 *
	 * @param component component containing the pending draft.
	 */
	private void attachPendingDraftListeners(Component component) {
		if (pendingDraftComponents.contains(component)) {
			return;
		}
		pendingDraftComponents.add(component);
		component.addKeyListener(pendingDraftKeyListener);
		if (component instanceof JTextComponent text) {
			pendingDraftDocumentListeners.put(component,
					UiSupport.onTextChange(text, () -> confirmPendingDraft(component)));
		}
	}

	/**
	 * Rebases a preserved partial draft after the operator edits that input again.
	 *
	 * @param component changed editor component.
	 */
	private void confirmPendingDraft(Component component) {
		if (restoringEditorState || !pendingEditorConflict || !pendingDraftComponents.contains(component)) {
			return;
		}
		component.removeKeyListener(pendingDraftKeyListener);
		javax.swing.event.DocumentListener listener = pendingDraftDocumentListeners.remove(component);
		if (listener != null && component instanceof JTextComponent text) {
			text.getDocument().removeDocumentListener(listener);
		}
		pendingDraftComponents.remove(component);
		unmarkPendingDraft(component);
		if (!pendingDraftComponents.isEmpty()) {
			return;
		}
		pendingEditorConflict = false;
		editorCommitBinding = controller.captureEditorCommitBinding();
		controller.rebaseEditorCommitGuards(editorCommitBinding);
		validationLabel.setText("Partial editor draft is based on the latest shared update.");
	}

	/** Removes temporary listeners from the retained draft component. */
	private void clearPendingDraftListeners() {
		for (Component component : new ArrayList<>(pendingDraftComponents)) {
			component.removeKeyListener(pendingDraftKeyListener);
			javax.swing.event.DocumentListener listener = pendingDraftDocumentListeners.remove(component);
			if (listener != null && component instanceof JTextComponent text) {
				text.getDocument().removeDocumentListener(listener);
			}
			unmarkPendingDraft(component);
		}
		pendingDraftComponents.clear();
		pendingDraftSharedText.clear();
	}

	/**
	 * Remembers how a component looked before a conflicting draft was flagged.
	 *
	 * @param background original background
	 * @param opaque original opacity
	 * @param tooltip original tooltip text
	 */
	private record DraftMark(java.awt.Color background, boolean opaque, String tooltip) {
	}

	/**
	 * Turns a conflicting draft field red so the operator can see which value needs a decision.
	 *
	 * @param component field holding the retained draft
	 */
	private void markPendingDraft(Component component) {
		if (!(component instanceof JComponent field) || pendingDraftMarks.containsKey(component)) {
			return;
		}
		pendingDraftMarks.put(component, new DraftMark(field.getBackground(), field.isOpaque(), field.getToolTipText()));
		field.setOpaque(true);
		field.setBackground(new java.awt.Color(255, 205, 205));
		field.setToolTipText("This value conflicts with a newer shared value. Save or leave this tab to choose "
				+ "which value to keep.");
	}

	/**
	 * Restores a field flagged by {@link #markPendingDraft(Component)}.
	 *
	 * @param component field to restore
	 */
	private void unmarkPendingDraft(Component component) {
		DraftMark mark = pendingDraftMarks.remove(component);
		if (mark != null && component instanceof JComponent field) {
			field.setBackground(mark.background());
			field.setOpaque(mark.opaque());
			field.setToolTipText(mark.tooltip());
		}
	}

	/**
	 * Describes a conflicting field by its tab and accessible name or table column.
	 *
	 * @param component conflicting field
	 * @return operator-facing description
	 */
	private String describeDraftField(Component component) {
		String name = component.getAccessibleContext() == null ? null
				: component.getAccessibleContext().getAccessibleName();
		JTable table = (JTable) javax.swing.SwingUtilities.getAncestorOfClass(JTable.class, component);
		if ((name == null || name.isBlank()) && table != null && table.getEditingColumn() >= 0) {
			name = table.getColumnName(table.getEditingColumn());
		}
		String tab = "";
		for (int index = 0; index < tabs.getTabCount(); index++) {
			if (javax.swing.SwingUtilities.isDescendingFrom(component, tabs.getComponentAt(index))) {
				tab = tabs.getTitleAt(index);
				break;
			}
		}
		String field = name == null || name.isBlank() ? "Text field" : name;
		return tab.isEmpty() ? field : tab + " \u2013 " + field;
	}

	/**
	 * Asks the operator which value to keep for each conflicting draft and applies the answer. The editors are
	 * rebased on the latest shared revision first so the chosen values commit normally.
	 *
	 * @return true when every conflict was resolved and editing can continue
	 */
	private boolean resolvePendingDrafts() {
		List<Component> targets = new ArrayList<>(pendingDraftComponents);
		List<DraftConflictDialog.Conflict> conflicts = new ArrayList<>();
		for (Component target : targets) {
			conflicts.add(new DraftConflictDialog.Conflict(describeDraftField(target),
					java.util.Objects.toString(textOf(target), ""), pendingDraftSharedText.getOrDefault(target, "")));
		}
		List<String> values = draftConflictResolver.apply(conflicts);
		if (values == null || values.size() != targets.size()) {
			return false;
		}
		clearPendingDraftListeners();
		pendingEditorConflict = false;
		editorCommitBinding = controller.captureEditorCommitBinding();
		controller.rebaseEditorCommitGuards(editorCommitBinding);
		for (int index = 0; index < targets.size(); index++) {
			if (!java.util.Objects.equals(textOf(targets.get(index)), values.get(index))) {
				setText(targets.get(index), values.get(index));
			}
		}
		validationLabel.setText("Conflicting edits resolved.");
		return true;
	}

	/**
	 * Replaces the prompt shown when a retained draft conflicts with a newer shared value, for tests.
	 *
	 * @param resolver receives the conflicts and returns the chosen text per field, or null to decide later
	 */
	void setDraftConflictResolver(java.util.function.Function<List<DraftConflictDialog.Conflict>, List<String>> resolver) {
		this.draftConflictResolver = resolver;
	}

	/** Discards temporary conflict state when the incident or frame is replaced. */
	private void clearPendingDraft() {
		clearPendingDraftListeners();
		pendingEditorConflict = false;
	}

	/**
	 * Captures table and editable text state across a live model refresh.
	 *
	 * @param tables active table states.
	 * @param textInputs locally edited or focused text inputs.
	 * @param focusedText most recently focused text input.
	 * @param focused focus owner before refresh.
	 * @param scrollPositions viewport positions before refresh.
	 */
	private record EditorViewState(List<TableViewState> tables, List<TextViewState> textInputs,
			JTextComponent focusedText, Component focused, Map<javax.swing.JViewport, java.awt.Point> scrollPositions) {
	}

	/**
	 * Captures one dirty text input and its selection.
	 *
	 * @param component input component.
	 * @param text local text before refresh.
	 * @param edited whether local text differs from the last loaded value.
	 * @param selectionStart selected text start.
	 * @param selectionEnd selected text end.
	 * @param caretPosition caret location.
	 */
	private record TextViewState(JTextComponent component, String text, boolean edited, int selectionStart,
			int selectionEnd, int caretPosition) {
	}

	/**
	 * Captures a table selection and a pending active cell edit.
	 *
	 * @param table table component.
	 * @param selectedRows selected view rows.
	 * @param selectedColumns selected view columns.
	 * @param editingRow active view row or -1.
	 * @param editingColumn active view column or -1.
	 * @param editorText pending text from the active cell.
	 * @param edited whether the active cell differs from its stored value.
	 * @param selectionStart selected text start.
	 * @param selectionEnd selected text end.
	 * @param caretPosition caret location.
	 * @param focused whether this cell editor owned focus before refresh.
	 * @param locationIds selected stable incident-location identifiers.
	 * @param rowSignatures cell text of each selected row, used to find the same rows after a reload.
	 */
	private record TableViewState(JTable table, int[] selectedRows, int[] selectedColumns, int editingRow,
			int editingColumn, String editorText, boolean edited, int selectionStart, int selectionEnd,
			int caretPosition, boolean focused, List<String> locationIds, List<List<String>> rowSignatures) {
	}

	/**
	 * Reselects rows whose cell text matches a previously selected row exactly once, so a refresh that reloads
	 * the model does not drop the operator's selection while another row's data is unchanged.
	 *
	 * @param table table to update.
	 * @param signatures cell text of the rows that were selected.
	 */
	static void reselectMatchingRows(JTable table, List<List<String>> signatures) {
		for (List<String> signature : signatures) {
			int match = -1;
			int count = 0;
			for (int row = 0; row < table.getRowCount(); row++) {
				if (rowSignature(table, row).equals(signature)) {
					match = row;
					count++;
				}
			}
			if (count == 1) {
				table.addRowSelectionInterval(match, match);
			}
		}
	}

	/**
	 * Captures the cell text of a table row so the row can be found again after the model reloads.
	 *
	 * @param table table holding the row.
	 * @param viewRow row in view coordinates.
	 * @return cell text of every column.
	 */
	static List<String> rowSignature(JTable table, int viewRow) {
		List<String> cells = new ArrayList<>();
		for (int column = 0; column < table.getColumnCount(); column++) {
			cells.add(String.valueOf(table.getValueAt(viewRow, column)));
		}
		return cells;
	}

	/**
	 * Opens selective plan reuse after preserving editor drafts, then reloads replaced plans.
	 * Rejected table values prevent replacement and remain available for correction.
	 */
	void openBringForwardPlans() {
		try {
			BringForwardDialog.showDialog(this, controller);
		} catch (RuntimeException exception) {
			showSaveError(exception);
		}
	}

	/** Applies the active incident display timezone, keeping stored dates in UTC. */
	private void applyConfiguredTimeZone() {
		AppData data = controller.getData();
		if (data.isUseSystemTimeZone()) {
			UiSupport.setDateTimeDisplayZone(ZoneId.systemDefault());
			return;
		}
		try {
			UiSupport.setDateTimeDisplayZone(ZoneId.of(data.getConfiguredTimeZoneId()));
		} catch (DateTimeException ex) {
			UiSupport.setDateTimeDisplayZone(ZoneId.systemDefault());
		}
	}

	/**
	 * Returns the configured timezone, falling back to the system default when the
	 * configured ID is invalid.
	 *
	 * @param data
	 *            incident document containing the timezone preference.
	 * @return configured display timezone.
	 */
	static ZoneId configuredZoneId(AppData data) {
		if (data == null || data.isUseSystemTimeZone()) {
			return ZoneId.systemDefault();
		}
		try {
			return ZoneId.of(data.getConfiguredTimeZoneId());
		} catch (DateTimeException exception) {
			return ZoneId.systemDefault();
		}
	}

	/**
	 * Returns the supported IANA timezone IDs sorted for use in the picker dialog.
	 *
	 * @return sorted timezone IDs.
	 */
	static List<String> supportedTimeZoneIds() {
		return ZoneId.getAvailableZoneIds().stream().sorted().toList();
	}

	/**
	 * Returns a human-readable timezone label including offset and abbreviation.
	 *
	 * @param zoneId
	 *            timezone to describe.
	 * @return readable timezone label.
	 */
	static String humanReadableTimeZone(ZoneId zoneId) {
		ZoneId resolved = zoneId == null ? ZoneId.systemDefault() : zoneId;
		java.time.ZonedDateTime now = UtcTimestamp.nowInstant().atZone(resolved);
		return resolved.getId() + " (UTC" + now.getOffset() + ", " + now.format(java.time.format.DateTimeFormatter.ofPattern("z"))
				+ ")";
	}

	/** Rebuilds visible tabs while retaining the current selection. */
	private void rebuildVisibleTabs() {
		rebuildVisibleTabs(tabs.getSelectedComponent(), selectedLogIndex(tabs.getSelectedComponent()));
	}

	/**
	 * Rebuilds the tab strip while retaining the selected editor where possible.
	 * @param preferredComponent previously selected editor
	 * @param preferredLogIndex previously selected activity log index
	 */
	private void rebuildVisibleTabs(Component preferredComponent, int preferredLogIndex) {
		rebuildingTabs = true;
		try {
			List<Component> desired = dashboardWorkspaces().stream()
					.filter(component -> visibleTabLabel(component) != null).toList();
			for (int index = tabs.getTabCount() - 1; index >= 0; index--) {
				if (!desired.contains(tabs.getComponentAt(index))) {
					tabs.removeTabAt(index);
				}
			}
			for (int index = 0; index < desired.size(); index++) {
				Component component = desired.get(index);
				String label = visibleTabLabel(component);
				int existing = tabs.indexOfComponent(component);
				if (existing != index) {
					if (existing >= 0) {
						tabs.removeTabAt(existing);
					}
					tabs.insertTab(label, null, component, null, index);
				} else if (!label.equals(tabs.getTitleAt(index))) {
					tabs.setTitleAt(index, label);
				}
			}
			Component selection = resolveSelection(preferredComponent, preferredLogIndex);
			if (selection != null && tabs.indexOfComponent(selection) >= 0) {
				tabs.setSelectedComponent(selection);
			} else if (tabs.getTabCount() > 0) {
				tabs.setSelectedIndex(0);
			}
		} finally {
			rebuildingTabs = false;
		}
		lastSelectedTabIndex = tabs.getSelectedIndex();
		updateWorkspaceSyncIndicators();
	}

	/**
	 * Resolves the stable full-workspace order of existing editor components.
	 *
	 * @return ordered shared workspaces and current activity logs.
	 */
	private List<Component> dashboardWorkspaces() {
		List<Component> ordered = new ArrayList<>();
		for (WorkspaceId id : WORKSPACE_ORDER) {
			if (id == WorkspaceId.ACTIVITY_LOG) {
				if (isGroupVisible(ACTIVITY_LOGS_GROUP)) {
					ordered.addAll(ics214Panels);
				}
				continue;
			}
			WorkspaceDefinition definition = workspaces.get(id);
			Component component = definition == null ? null : definition.component();
			if (component != null && !ordered.contains(component)) {
				ordered.add(component);
			}
		}
		for (WorkspaceId id : registeredWorkspaceIds) {
			Component component = workspaces.get(id).component();
			if (!ordered.contains(component)) {
				ordered.add(component);
			}
		}
		for (Ics214Panel panel : ics214Panels) {
			if (!ordered.contains(panel)) {
				ordered.add(panel);
			}
		}
		Component ics215 = workspaces.get(WorkspaceId.ICS_215).component();
		int ics215Index = ordered.indexOf(ics215);
		int lastActivityLogIndex = -1;
		for (int index = 0; index < ordered.size(); index++) {
			if (ordered.get(index) instanceof Ics214Panel) {
				lastActivityLogIndex = index;
			}
		}
		if (ics215Index >= 0 && lastActivityLogIndex >= 0 && ics215Index < lastActivityLogIndex) {
			ordered.remove(ics215Index);
			ordered.add(lastActivityLogIndex, ics215);
		}
		return ordered;
	}

	/**
	 * Opens an existing workspace after flushing edits and refreshing linked values in its editor.
	 *
	 * @param destination typed workspace navigation target.
	 */
	public void openWorkspace(WorkspaceDestination destination) {
		if (destination == null) {
			return;
		}
		try {
			long previousRevision = controller.captureEditorCommitBinding().revision();
			if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
				return;
			}
			if (previousRevision != controller.captureEditorCommitBinding().revision()) {
				refreshFromModel(false);
			}
		} catch (RuntimeException exception) {
			showSaveError(exception);
			return;
		}

		if (destination.workspaceId() == WorkspaceId.ACTIVITY_LOG) {
			openActivityLog(destination.instanceId());
			return;
		}

		WorkspaceDefinition definition = workspaces.get(destination.workspaceId());
		if (definition == null) {
			return;
		}
		if (destination.workspaceId() == WorkspaceId.HUMAN_MEDICAL_PLAN) {
			medicalWorkspacePanel.selectHumanPlan();
			rebaseAfterMedicalPlanSelection();
		} else if (destination.workspaceId() == WorkspaceId.CANINE_MEDICAL_PLAN) {
			canineMedicalManuallyOpened = true;
			medicalWorkspacePanel.openCaninePlan();
			rebaseAfterMedicalPlanSelection();
		} else if (destination.workspaceId() == WorkspaceId.SAFETY_OVERVIEW) {
			safetyDashboardManuallyVisible = true;
			groupVisible.put(SAFETY_DASHBOARD_GROUP, true);
		} else if (destination.workspaceId() == WorkspaceId.ICS_205) {
			controller.getData().setIcs205Enabled(true);
			controller.markDirty();
			rebaseEditorCommitBinding();
			communicationsPlanItem.setSelected(true);
			groupVisible.put(COMMUNICATIONS_GROUP, true);
		} else if (destination.workspaceId() == WorkspaceId.ICS_215) {
			controller.getData().setIcs215Enabled(true);
			controller.markDirty();
			rebaseEditorCommitBinding();
			ics215Item.setSelected(true);
			groupVisible.put(ICS_215_GROUP, true);
		}
		rebuildVisibleTabs(definition.component(), -1);
		refreshStatus();
	}

	/**
	 * Rebinds all editors after switching the nested medical plan's active editor.
	 */
	private void rebaseAfterMedicalPlanSelection() {
		editorCommitBinding = controller.captureEditorCommitBinding();
		controller.rebaseEditorCommitGuards(editorCommitBinding);
		captureEditorTextBaselines();
	}

	/**
	 * Opens the activity-log editor identified by its per-incident runtime ID.
	 *
	 * @param instanceId requested activity-log identifier.
	 */
	private void openActivityLog(String instanceId) {
		Ics214Form form = activityLogFormsById.get(instanceId);
		if (form == null || !controller.getData().getActivityLogs().contains(form)) {
			return;
		}
		groupVisible.put(ACTIVITY_LOGS_GROUP, true);
		if (closedLogForms.remove(form)) {
			rebuildLogTabs();
		}
		Ics214Panel panel = activityLogPanelsById.get(instanceId);
		if (panel != null) {
			int logIndex = ics214Panels.indexOf(panel);
			rebuildVisibleTabs(panel, logIndex);
			refreshStatus();
		}
	}

	/**
	 * Resolves the editor to select after rebuilding tabs.
	 * @param preferredComponent previously selected editor
	 * @param preferredLogIndex previously selected activity log index
	 * @return available editor, or null when none exists
	 */
	private Component resolveSelection(Component preferredComponent, int preferredLogIndex) {
		if (preferredComponent != null && tabs.indexOfComponent(preferredComponent) >= 0) {
			return preferredComponent;
		}
		if (preferredLogIndex >= 0 && preferredLogIndex < ics214Panels.size() && isGroupVisible(ACTIVITY_LOGS_GROUP)) {
			return ics214Panels.get(preferredLogIndex);
		}
		return incidentContextPanel;
	}

	/**
	 * Computes the label for an editor whose group is visible.
	 * @param component registered editor
	 * @return label, or null when the editor is hidden
	 */
	private String visibleTabLabel(Component component) {
		WorkspaceDefinition definition = tabWorkspaces.get(component);
		if (definition == null || (!CORE_GROUP.equals(definition.group())
				&& !isGroupVisible(definition.group()))) {
			return null;
		}
		return component instanceof Ics214Panel logPanel
				? activityLogTabLabel(logPanel.getCurrentForm(), definition.displayLabel(), descriptiveTabs)
				: workspaceTabLabel(definition.id(), definition.displayLabel(), descriptiveTabs);
	}

	/**
	 * Identifies a descriptive log tab by its recorded owner, retaining scope as a fallback.
	 *
	 * @param form activity log.
	 * @param compactLabel existing scope/link label.
	 * @param descriptive whether descriptive labels are enabled.
	 * @return configured activity-log label.
	 */
	static String activityLogTabLabel(Ics214Form form, String compactLabel, boolean descriptive) {
		String label = descriptive && !form.getName().isBlank()
				? "ICS 214 – " + truncate(form.getName(), 24) : compactLabel;
		return workspaceTabLabel(WorkspaceId.ACTIVITY_LOG, label, descriptive);
	}

	/**
	 * Adds optional descriptions without changing workspace identity or ordering.
	 *
	 * @param id stable workspace identifier.
	 * @param compactLabel existing label, including activity-log ownership.
	 * @param descriptive whether descriptive labels are enabled.
	 * @return configured tab label.
	 */
	static String workspaceTabLabel(WorkspaceId id, String compactLabel, boolean descriptive) {
		if (!descriptive) {
			return compactLabel;
		}
		return switch (id) {
			case ICS_202 -> "ICS-202 Objectives";
			case ICS_204 -> "ICS-204 Assignments";
			case ICS_215 -> "ICS-215 Operational Planning";
			case ICS_205 -> "ICS-205 Comms";
			case ACTIVITY_LOG -> compactLabel.replaceFirst("^ICS 214", "ICS-214 Log");
			default -> compactLabel;
		};
	}

	/**
	 * Returns the current visibility of a tab group.
	 * @param group group identifier
	 * @return visibility, defaulting to true
	 */
	private boolean isGroupVisible(String group) {
		return groupVisible.getOrDefault(group, true);
	}

	/**
	 * Registers one top-level workspace and its presentation metadata.
	 *
	 * @param id stable workspace identifier.
	 * @param component existing shared editor instance.
	 * @param source linked-data synchronization source.
	 * @param group tab visibility group.
	 */
	private void registerWorkspace(WorkspaceId id, Component component, AppController.LinkSource source,
			String group) {
		WorkspaceDefinition definition = new WorkspaceDefinition(id, id.displayLabel(), component, source, group);
		workspaces.put(id, definition);
		tabWorkspaces.put(component, definition);
		registeredWorkspaceIds.add(id);
	}

	/**
	 * Registers a nested destination that selects within an existing workspace.
	 *
	 * @param id nested destination identifier.
	 * @param component containing workspace component.
	 */
	private void registerNestedWorkspace(WorkspaceId id, Component component) {
		workspaces.put(id, new WorkspaceDefinition(id, id.displayLabel(), component,
				AppController.LinkSource.NONE, CORE_GROUP));
	}

	/**
	 * Returns the stable runtime identifier assigned to one activity-log form instance.
	 *
	 * @param form activity-log form.
	 * @return unique runtime instance identifier.
	 */
	private String activityLogInstanceId(Ics214Form form) {
		String instanceId = activityLogInstanceIds.computeIfAbsent(form, ignored -> UUID.randomUUID().toString());
		activityLogFormsById.put(instanceId, form);
		return instanceId;
	}

	/**
	 * Opens the registered tab for one component while preserving its label mapping.
	 *
	 * @param component existing workspace component.
	 * @param title display label for this particular tab instance.
	 * @param source linked-data synchronization source.
	 * @param group tab visibility group.
	 * @param instanceId unique activity-log identifier, or null for a base workspace.
	 */
	private void registerActivityLogTab(Ics214Panel component, String title, AppController.LinkSource source,
			String group, String instanceId) {
		tabWorkspaces.put(component, new WorkspaceDefinition(WorkspaceId.ACTIVITY_LOG, title, component, source, group));
		activityLogPanelsById.put(instanceId, component);
	}

	/**
	 * Immutable navigation mapping from an identifier to its existing workspace component.
	 *
	 * @param id stable navigation identifier.
	 * @param displayLabel user-facing label.
	 * @param component shared existing editor component.
	 * @param source linked-data synchronization source.
	 * @param group tab visibility group.
	 */
	private record WorkspaceDefinition(WorkspaceId id, String displayLabel, Component component,
			AppController.LinkSource source, String group) {
	}

	/**
	 * Resolves a visible tab to its linked-data synchronization source.
	 * @param tabIndex visible tab index
	 * @return source, or NONE when unavailable
	 */
	private AppController.LinkSource linkSourceForTab(int tabIndex) {
		if (tabIndex < 0 || tabIndex >= tabs.getTabCount()) {
			return AppController.LinkSource.NONE;
		}
		WorkspaceDefinition definition = tabWorkspaces.get(tabs.getComponentAt(tabIndex));
		return definition == null ? AppController.LinkSource.NONE : definition.source();
	}

	/**
	 * Updates status text and unsaved indicator.
	 */
	private void refreshStatus() {
		List<ValidationMessage> messages = controller.validate(linkSourceForTab(tabs.getSelectedIndex()));
		validationLabel.setText(messages.isEmpty() ? "Ready" : messages.get(0).message());
		IncidentId id = controller.getActiveIncidentId();
		String incidentName = controller.getData().getIncidentContext().getIncidentName();
		String label = incidentName == null || incidentName.isBlank() ? "(unnamed)" : incidentName.trim();
		setTitle((controller.isDirty() ? "* " : "") + "ICS Forms Desktop — " + label
				+ (id == null ? "" : " [" + id.value().substring(0, 8) + "]"));
	}

	/**
	 * Displays store durability separately from authority synchronization and validation.
	 * Status updates never reload editors or overwrite partial drafts.
	 *
	 * @param status current persistence state.
	 */
	private void refreshPersistenceStatus(org.sarmanagement.icsforms.persistence.PersistenceStatus status) {
		refreshIncidentInputAvailability();
		if (status.durability() == org.sarmanagement.icsforms.persistence.PersistenceStatus.Durability.SAVED
				&& editorCommitBinding != null && controller.isCurrent(editorCommitBinding.incidentBinding())
				&& (editorTextBaselines.entrySet().stream()
						.anyMatch(entry -> !java.util.Objects.equals(entry.getValue(), entry.getKey().getText()))
						|| descendants(tabs, JTable.class).stream().anyMatch(JTable::isEditing))) {
			controller.markEditorDraftDirty();
			return;
		}
		boolean remote = controller.getStore() instanceof org.sarmanagement.icsforms.persistence.RemoteIncidentStore;
		persistenceLabel.setText("Durability: " + status.durability().name().toLowerCase(java.util.Locale.ROOT)
				+ (remote ? " | Host synchronization: see outbox" : " | Synchronization: not applicable"));
		persistenceLabel.setToolTipText(status.failure() == null ? null : status.failure().getMessage());
		retryPersistenceButton.setEnabled(status.failure() != null);
		if (remote && status.durability()
				== org.sarmanagement.icsforms.persistence.PersistenceStatus.Durability.SAVED) {
			refreshOutbox((org.sarmanagement.icsforms.persistence.RemoteIncidentStore) controller.getStore());
		}
	}

	/** Pauses user input during synchronous worker waits without blocking Swing dispatch or asynchronous saves. */
	private void refreshIncidentInputAvailability() {
		if (hostTransitionActive || controller.isAtomicSavePending() || controller.isPersistenceWaitPending()) {
			List<java.awt.Window> windows = new ArrayList<>(IncidentWindowRegistry.outstandingIncidentWindows(this,
					controller.getData()));
			windows.add(this);
			for (java.awt.Window window : windows) {
				if (window.isEnabled()) {
					atomicDisabledWindows.add(window);
					window.setEnabled(false);
				}
			}
		} else {
			atomicDisabledWindows.forEach(window -> window.setEnabled(true));
			atomicDisabledWindows.clear();
		}
	}

	private String closeFailure;

	/**
	 * Saves pending edits before switching or managing incidents so rejected edits
	 * and failed saves cannot discard them or expose stale management backups.
	 *
	 * @return {@code true} if it is safe to switch incidents.
	 */
	private boolean saveBeforeSwitch() {
		return saveBeforeSwitch(true);
	}

	/**
	 * Saves pending edits before switching or closing.
	 *
	 * @param reportFailure whether a failed save opens its own dialog; closing reports it in the unsaved-incident
	 *            prompt instead so the operator sees one dialog, not a chain
	 * @return {@code true} if it is safe to continue.
	 */
	private boolean saveBeforeSwitch(boolean reportFailure) {
		if (!resolveOutstandingEditors()) {
			return false;
		}
		AppController.LinkSource source = linkSourceForTab(tabs.getSelectedIndex());
		try {
			if (!pushToModel(source)) {
				return false;
			}
			controller.save(source);
			return !controller.hasUnsavedChanges();
		} catch (RuntimeException exception) {
			if (reportFailure) {
				showSaveError(exception);
			} else {
				closeFailure = exception.getMessage();
			}
			return false;
		}
	}

	/**
	 * Requires pending editors to be saved or explicitly discarded before replacing
	 * their incident, including during save-conflict recovery.
	 *
	 * @return true when no outstanding editor can still modify the old incident.
	 */
	private boolean resolveOutstandingEditors() {
		List<java.awt.Window> outstanding = new ArrayList<>(
				IncidentWindowRegistry.outstandingIncidentWindows(this, controller.getData()));
		for (java.awt.Window window : new ArrayList<>(outstanding)) {
			if (IncidentWindowRegistry.flushIncidentWindow(window)) {
				outstanding.remove(window);
			}
		}
		if (outstanding.isEmpty()) {
			IncidentWindowRegistry.disposeIncidentWindows(controller.getData());
		} else {
			Object[] options = {"Return to editors to save", "Discard open editors", "Cancel"};
			int choice = JOptionPane.showOptionDialog(this,
					"Editors or detached logs are still open. Return to them to save pending edits before "
							+ "switching or closing this incident, or explicitly discard their pending edits.\n"
							+ "Activity entries already added to the incident will be retained.",
					"Resolve open incident editors", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
					null, options, options[0]);
			if (choice != 1) {
				if (choice == 0) {
					outstanding.get(outstanding.size() - 1).toFront();
				}
				return false;
			}
			outstanding.forEach(java.awt.Window::dispose);
			IncidentWindowRegistry.disposeIncidentWindows(controller.getData());
		}
		return true;
	}

	/**
	 * Asks for confirmation, then closes this connected window, which ends its connection to the host. Edits not yet
	 * sent stay in this device's cache and outbox and are sent when the incident is connected again.
	 */
	private void disconnectFromHost() {
		if (sharingRole() != SharingRole.CLIENT) {
			return;
		}
		String pending = outbox.isEmpty() ? ""
				: "\n\n" + outbox.size() + " change(s) have not reached the host yet. They stay in this device's "
						+ "outbox and are sent the next time you reconnect.";
		if (JOptionPane.showConfirmDialog(this,
				"Disconnect from the host and close this incident window? The incident stays on the host, and "
						+ "other devices are not affected." + pending,
				"Disconnect from host", JOptionPane.YES_NO_OPTION,
				JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) {
			closeAfterSave();
		}
	}

	/**
	 * Closes the editor only after its active incident has been saved successfully.
	 */
	private void closeAfterSave() {
		if (hostTransitionActive) {
			return;
		}
		if (hostSharingDialog != null && hostSharingDialog.isSharing()) {
			if (closeWhileSharingConfirmation
					.test(closeWhileSharingMessage(hostSharingDialog.connectedDeviceCount()))) {
				hostSharingDialog.stopAsync(this::closeAfterSave);
			}
			return;
		}
		closeFailure = null;
		autosaveRetry.stop();
		if (!saveBeforeSwitch(false)) {
			Object[] choices = {"Keep editing", "Export unsaved changes and close", "Discard changes and close"};
			int selected = JOptionPane.showOptionDialog(this,
					"The incident has not been saved"
							+ (closeFailure == null ? "" : " (" + closeFailure + ")")
							+ ". Export a recovery copy of your current edits "
							+ "before closing, or keep this window open.",
					"Unsaved incident", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
					null, choices, choices[0]);
			if (selected == 1) {
				chooseFile(controller.getFilePath() == null ? Path.of(".") : controller.getFilePath().getParent(),
						true, path -> {
							try {
								controller.exportUnsavedIncident(path,
										linkSourceForTab(tabs.getSelectedIndex()));
								finishClose();
							} catch (RuntimeException failure) {
								showError("Could not export unsaved incident", failure);
							}
						});
			} else if (selected == 2 && JOptionPane.showConfirmDialog(this,
					"Discard unsaved incident changes?", "Discard changes", JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) {
				finishClose();
				return;
			}
			autosaveRetry.restart();
			return;
		}
		finishClose();
	}

	/** Closes resources only after save, recovery export, or explicit discard has resolved pending edits. */
	private void finishClose() {
		autosaveRetry.stop();
		if (hostSharingDialog != null) {
			hostSharingDialog.dispose();
		}
		closeOwnedResources();
		controller.closeStore();
		dispose();
	}

	/**
	 * Releases controller and background work owned by this frame.
	 */
	private void closeOwnedResources() {
		detachMonitor();
		canineMedicalPanel.dispose();
		controller.close();
	}

	/**
	 * Creates the single-shot timer that retries a failed background save.
	 *
	 * @return the timer.
	 */
	private javax.swing.Timer createAutosaveRetry() {
		javax.swing.Timer timer = new javax.swing.Timer(15_000, event -> controller.retryPersistence());
		timer.setRepeats(false);
		return timer;
	}

	/**
	 * Handles a failed background save without interrupting the operator: the failure is logged and shown on the
	 * persistence status line, the edits stay in the window, and the save is retried quietly. Explicit save
	 * actions still report failures in a dialog.
	 *
	 * @param exception persistence failure.
	 */
	private void autosaveFailed(RuntimeException exception) {
		java.util.logging.Logger.getLogger(MainFrame.class.getName()).log(java.util.logging.Level.WARNING,
				"Background save failed; will retry", exception);
		persistenceLabel.setToolTipText(exception.getMessage());
		retryPersistenceButton.setEnabled(true);
		writeRecoveryCopy();
		if (exception instanceof StoreConflictException) {
			return;
		}
		autosaveRetry.restart();
	}

	/**
	 * Writes the current, unsaved edits to a recovery file under the user's data directory so that a failing
	 * save, a forced kill or a crash can never lose what was typed. The file is overwritten on each failure.
	 */
	private void writeRecoveryCopy() {
		if (entryInProgress()) {
			return;
		}
		try {
			String id = controller.getData().getIncidentId();
			Path directory = Path.of(System.getProperty("user.home"), ".icsforms", "recovery");
			Files.createDirectories(directory);
			Path target = directory.resolve((id == null || id.isBlank() ? "incident" : id) + "-unsaved.json");
			controller.exportUnsavedIncident(target, linkSourceForTab(tabs.getSelectedIndex()));
			persistenceLabel.setToolTipText(persistenceLabel.getToolTipText() + " (recovery copy: " + target + ")");
			java.util.logging.Logger.getLogger(MainFrame.class.getName()).warning("Unsaved edits copied to " + target);
		} catch (java.io.IOException | RuntimeException failure) {
			java.util.logging.Logger.getLogger(MainFrame.class.getName()).log(java.util.logging.Level.WARNING,
					"Could not write recovery copy", failure);
		}
	}

	/**
	 * Explains a save conflict without silently overwriting another editor's changes.
	 *
	 * @param exception persistence failure.
	 */
	private void showSaveError(RuntimeException exception) {
		if (exception instanceof StoreConflictException && controller.getStore() != null) {
			Object[] choices = {"Duplicate my changes", "Reload stored incident", "Keep editing",
					"Export unsaved changes"};
			boolean hosting = hostSharingDialog != null && hostSharingDialog.isSharing();
			int selected = JOptionPane.showOptionDialog(this,
					conflictMessage(hosting, exception.getMessage()),
					"Incident save conflict", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
					null, choices, choices[0]);
			if (selected == 0 && resolveOutstandingEditors()) {
				try {
					controller.duplicateIncident();
					refreshFromModel();
				} catch (RuntimeException duplicateFailure) {
					showError("Could not duplicate incident", duplicateFailure);
				}
			} else if (selected == 1 && resolveOutstandingEditors()
					&& JOptionPane.showConfirmDialog(this, "Discard your local changes and reload from the store?",
							"Discard local changes", JOptionPane.YES_NO_OPTION,
							JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION) {
				try {
					controller.replaceActiveDocumentFromStore();
				} catch (RuntimeException reloadFailure) {
					showError("Could not reload incident", reloadFailure);
				}
			} else if (selected == 3) {
				exportRecoveryCopy();
			}
		} else {
			Object[] choices = {"Keep editing", "Retry save", "Export unsaved changes"};
			int selected = JOptionPane.showOptionDialog(this,
					"Your edits remain in this window.\n" + exception.getMessage(),
					"Incident operation failed", JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE,
					null, choices, choices[0]);
			if (selected == 1) {
				controller.retryPersistence();
			} else if (selected == 2) {
				exportRecoveryCopy();
			}
		}

		refreshStatus();
	}

	/**
	 * Builds the multi-line prompt asked when the window closes while sharing: a headline, bulleted
	 * consequences and the question.
	 *
	 * @param devices number of connected devices
	 * @return message with one line per sentence
	 */
	static String closeWhileSharingMessage(int devices) {
		return "This window is sharing an incident (" + devices + (devices == 1 ? " device" : " devices")
				+ " connected)\n" + DialogSupport.BULLET + " Closing it stops sharing and tells clients the host is "
				+ "stopping.\n" + DialogSupport.BULLET + " Pending edits are saved first and are not discarded.\n"
				+ "Stop sharing and close?";
	}

	/**
	 * Replaces the confirmation asked when the window closes while sharing, for tests.
	 *
	 * @param confirmation receives the prompt text and returns true to stop sharing and close
	 */
	void setCloseWhileSharingConfirmation(java.util.function.Predicate<String> confirmation) {
		this.closeWhileSharingConfirmation = confirmation;
	}

	/**
	 * Builds the text explaining a save conflict. While hosting it explains that remote devices changed the
	 * incident, that the operator's edits are kept, and what to do next.
	 *
	 * @param hosting whether this window is sharing the incident
	 * @param detail conflict detail from the store
	 * @return message text
	 */
	static String conflictMessage(boolean hosting, String detail) {
		if (hosting) {
			return "Remote devices have changed this shared incident since your last save, so this window could "
					+ "not save over their changes. Nothing was lost: your edits are still in this window and "
					+ "the remote changes are kept in the stored incident.\n" + detail
					+ "\nExport your unsaved changes or duplicate them to keep your work, then reload the "
					+ "stored incident to see the remote changes. Reloading discards the edits in this window.";
		}
		return "Another editor changed or locked this incident. Your edits are still in this window.\n" + detail
				+ "\nDuplicate to preserve your edits, or reload to discard them.";
	}

	/** Offers a detached recovery export without requiring a successful store save. */
	private void exportRecoveryCopy() {
		chooseFile(Path.of("."), true, path -> {
			try {
				controller.exportUnsavedIncident(path, linkSourceForTab(tabs.getSelectedIndex()));
			} catch (RuntimeException failure) {
				showError("Could not export unsaved incident", failure);
			}
		});
	}

	/**
	 * Validates before export and shows a blocking summary when required fields are
	 * missing.
	 *
	 * @return {@code true} when export may continue.
	 */
	private boolean handleValidationBeforeExport() {
		AppController.LinkSource source = linkSourceForTab(tabs.getSelectedIndex());
		if (!pushToModel(source)) {
			return false;
		}
		List<ValidationMessage> messages = controller.validate(source);
		refreshStatus();
		if (!messages.isEmpty()) {
			StringBuilder builder = new StringBuilder("Please resolve the following before export:\n\n");
			for (ValidationMessage message : messages) {
				if (message.field().equals("incidentName") || message.field().equals("operationalPeriodStart")
						|| message.field().equals("operationalPeriodEnd") || message.field().equals("operationalPeriod")
						|| message.field().contains("assignmentTeamNumber")) {
					builder.append("- ").append(message.message()).append('\n');
				}
			}
			if (builder.toString().equals("Please resolve the following before export:\n\n")) {
				return true;
			}
			JOptionPane.showMessageDialog(this, builder.toString(), "Validation required", JOptionPane.WARNING_MESSAGE);
			return false;
		}
		return true;
	}

	/**
	 * Opens a file chooser for save/open operations.
	 *
	 * @param defaultDirectory
	 *            chooser starting directory.
	 * @param saveMode
	 *            whether chooser is for save.
	 * @param consumer
	 *            callback for selected path.
	 */
	private void chooseFile(Path defaultDirectory, boolean saveMode, java.util.function.Consumer<Path> consumer) {
		JFileChooser chooser = new JFileChooser(defaultDirectory.toFile());
		chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Incident JSON (*.json)", "json"));
		int result = saveMode ? chooser.showSaveDialog(this) : chooser.showOpenDialog(this);
		if (result == JFileChooser.APPROVE_OPTION) {
			Path selected = chooser.getSelectedFile().toPath();
			if (saveMode && !selected.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
				selected = selected.resolveSibling(selected.getFileName() + ".json");
			}
			if (saveMode && java.nio.file.Files.exists(selected)
					&& JOptionPane.showConfirmDialog(this, "Replace " + selected + "?", "Overwrite incident export",
							JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
				return;
			}
			consumer.accept(selected);
		}
	}

	/**
	 * Opens a directory chooser.
	 *
	 * @param defaultDirectory
	 *            chooser starting directory.
	 * @param consumer
	 *            callback for selected directory.
	 */
	private void chooseDirectory(Path defaultDirectory, java.util.function.Consumer<Path> consumer) {
		JFileChooser chooser = new JFileChooser(defaultDirectory.toFile());
		chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
		if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			consumer.accept(chooser.getSelectedFile().toPath());
		}
	}

	/** Opens the incident's activity-event type editor. */
	private void manageEventTypes() {
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		AppData data = controller.getData();
		List<ActivityEventType> initial = new ArrayList<>(data.getActivityEventTypes());
		Ics214Panel.EventTypeManagerDialog dialog = new Ics214Panel.EventTypeManagerDialog(initial);
		if (UiSupport.showResizableConfirmDialog(this, "Manage event types", dialog.contentPanel(),
				new Dimension(760, 440))) {
			try {
				List<ActivityEventType> eventTypes = dialog.getEventTypes();
				ActivityEventTypeCatalog.saveCustomTypes(ActivityEventTypeCatalog.supportedCustomTypes(eventTypes));
				data.setActivityEventTypes(eventTypes);
				controller.markDirty(AppController.LinkSource.ICS214);
				rebaseEditorCommitBinding();
				for (Ics214Panel panel : ics214Panels) {
					panel.refreshEventTypes();
				}
			} catch (IllegalArgumentException | IllegalStateException exception) {
				UiSupport.showDocumentMessage(this, exception.getMessage(), "Unable to save event types",
						JOptionPane.ERROR_MESSAGE);
			}
		}
	}

	/**
	 * Switches the incident operational mode and refreshes SAR-only tab visibility.
	 *
	 * @param mode
	 *            new incident mode.
	 */
	private void setIncidentMode(IncidentMode mode) {
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		controller.setIncidentMode(mode);
		groupVisible.put(SAR_ONLY_GROUP, mode == IncidentMode.SAR);
		rebuildVisibleTabs();
		refreshStatus();
	}

	/**
	 * Opens or creates the ICS 214 activity log for the given SAR task assignment.
	 *
	 * @param task
	 *            SAR task assignment to open the log for.
	 */
	private void openIcs214ForSarTask(SarTaskAssignment task) {
		if (task == null) {
			return;
		}
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		AppData data = controller.getData();
		String assignmentId = task.getAssignmentId();
		for (int i = 0; i < data.getActivityLogs().size(); i++) {
			Ics214Form existing = data.getActivityLogs().get(i);
			if (assignmentId.equals(existing.getLinkedSarTaskAssignmentId())) {
				openWorkspace(WorkspaceDestination.activityLog(activityLogInstanceId(existing)));
				return;
			}
		}
		// No existing log – create one linked to this SAR task.
		Ics214Form form = new Ics214Form();
		form.setLinkedSarTaskAssignmentId(assignmentId);
		form.setName(task.getResourceIdentifier());
		form.setResourcesAssigned(new ArrayList<>(task.getResourcesAssigned()));
		if (!task.getResourcesAssigned().isEmpty()) {
			form.setIcsPosition(task.getResourcesAssigned().get(0).getIcsPosition());
		}
		data.getActivityLogs().add(form);
		controller.markDirty(AppController.LinkSource.ICS214);
		rebaseEditorCommitBinding();
		rebuildLogTabs();
		openWorkspace(WorkspaceDestination.activityLog(activityLogInstanceId(form)));
	}

	/**
	 * Opens or creates an activity log for an assigned resource.
	 * @param resource resource requesting a log
	 */
	private void addOrOpenLog214ForResource(ResourceAssignment resource) {
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		AppData data = controller.getData();
		String assignmentId = resource.getAssignmentId();
		for (int i = 0; i < data.getActivityLogs().size(); i++) {
			Ics214Form existing = data.getActivityLogs().get(i);
			if (assignmentId.equals(existing.getLinkedSarTaskAssignmentId())) {
				openWorkspace(WorkspaceDestination.activityLog(activityLogInstanceId(existing)));
				return;
			}
		}
		Ics214Form form = new Ics214Form();
		form.setLinkedSarTaskAssignmentId(assignmentId);
		String resourceName = resource.getResourceIdentifier();
		form.setName(resourceName);
		// Look up the linked SAR task assignment to populate section 6 and derive the
		// leader's ICS position.
		data.getSarTaskAssignments().stream().filter(a -> assignmentId.equals(a.getAssignmentId())).findFirst()
				.ifPresentOrElse(taf -> {
					form.setResourcesAssigned(new java.util.ArrayList<>(taf.getResourcesAssigned()));
					taf.getResourcesAssigned().stream()
							.filter(r -> resource.getLeaderRole().equalsIgnoreCase(r.getFunction())
									|| resource.getLeaderRole().equalsIgnoreCase(r.getIcsPosition()))
							.findFirst().ifPresentOrElse(leader -> form.setIcsPosition(leader.getIcsPosition()),
									() -> form.setIcsPosition(resource.getLeaderRole()));
				}, () -> form.setIcsPosition(resource.getLeaderRole()));
		data.getActivityLogs().add(form);
		controller.markDirty(AppController.LinkSource.ICS214);
		rebaseEditorCommitBinding();
		rebuildLogTabs();
		openWorkspace(WorkspaceDestination.activityLog(activityLogInstanceId(form)));
	}

	/**
	 * Opens the SAR task linked to an assignment.
	 * @param assignmentId stable assignment identifier
	 */
	private void openSarTaskEditorForAssignment(String assignmentId) {
		openSarTaskEditorForAssignment(assignmentId, true);
	}

	/**
	 * Opens an assignment's SAR editor, optionally selecting the SAR tab.
	 * @param assignmentId stable assignment identifier
	 * @param switchToSarTab true to select the SAR tab
	 */
	private void openSarTaskEditorForAssignment(String assignmentId, boolean switchToSarTab) {
		if (assignmentId == null || assignmentId.isBlank()) {
			return;
		}
		sarTaskPanel.refreshFromModel();
		Component previousTab = tabs.getSelectedComponent();
		int previousLogIndex = selectedLogIndex(previousTab);
		groupVisible.put(SAR_ONLY_GROUP, true);
		rebuildVisibleTabs(switchToSarTab ? sarTaskPanel : previousTab, switchToSarTab ? -1 : previousLogIndex);
		if (switchToSarTab) {
			tabs.setSelectedComponent(sarTaskPanel);
		}
		if (!sarTaskPanel.openAssignmentEditorById(assignmentId)) {
			JOptionPane.showMessageDialog(this, "No SAR task found for assignment ID " + assignmentId, "Open SAR Task",
					JOptionPane.INFORMATION_MESSAGE);
			if (!switchToSarTab && previousTab != null && tabs.indexOfComponent(previousTab) >= 0) {
				tabs.setSelectedComponent(previousTab);
			}
			return;
		}
		if (!switchToSarTab && previousTab != null && tabs.indexOfComponent(previousTab) >= 0) {
			tabs.setSelectedComponent(previousTab);
		}
	}

	/**
	 * Opens the ICS 204 editor for a linked assignment.
	 * @param assignmentId stable assignment identifier
	 */
	private void openIcs204EditorForAssignment(String assignmentId) {
		if (assignmentId == null || assignmentId.isBlank()) {
			return;
		}
		ics204Panel.refreshFromModel();
		tabs.setSelectedComponent(ics204Panel);
		if (!ics204Panel.openEditorForAssignmentId(assignmentId)) {
			JOptionPane.showMessageDialog(this, "No ICS 204 assignment found for assignment ID " + assignmentId,
					"Open Assignment", JOptionPane.INFORMATION_MESSAGE);
		}
	}

	/**
	 * Launches the shared entry dialog without pushing or closing any pending editor.
	 *
	 * @param context initiating component and task/resource context
	 */
	private void showAddLogEntry(LogEntryContext context) {
		showAddLogEntry(context, null, "");
	}

	/**
	 * Opens a task-context activity entry prefilled by a quick-log action.
	 *
	 * @param source component that initiated the action.
	 * @param request quick-log event and narrative.
	 */
	private void showQuickLogEntry(Component source, SarTaskPanel.QuickLogRequest request) {
		var task = request.task();
		showAddLogEntry(new LogEntryContext(source, task.getTaskId(), task.getAssignmentId(),
				org.sarmanagement.icsforms.model.SarTaskSupport.taskResourceDisplayLabel(task)),
				request.eventTypeId(), request.activity());
	}

	/**
	 * Opens the shared activity entry dialog with optional quick-log defaults.
	 *
	 * @param context initiating component and task/resource context.
	 * @param eventTypeId preferred event type, or null.
	 * @param initialActivity initial activity narrative.
	 */
	private void showAddLogEntry(LogEntryContext context, String eventTypeId, String initialActivity) {
		AppData incident = controller.getData();
		int previousLogCount = incident.getActivityLogs().size();
		Component owner = ActivityEntryDialog.resolveOwner(context.source(), this);
		if (!new ActivityEntryDialog(controller, context, null, eventTypeId, initialActivity).show(owner)
				|| controller.getData() != incident) {
			return;
		}
		if (previousLogCount != controller.getData().getActivityLogs().size()) {
			rebuildLogTabs();
		}
		for (Ics214Panel panel : ics214Panels) {
			panel.refreshActivityEntries();
		}
		clueLogPanel.refreshFromModel();
	}

	/**
	 * Opens the best available task or assignment editor for a timeline row.
	 *
	 * @param assignmentId stable task/assignment identity.
	 */
	private void openTimelineAssignment(String assignmentId) {
		boolean hasSarTask = controller.getData().getSarTaskAssignments().stream()
				.anyMatch(task -> assignmentId.equals(task.getAssignmentId()));
		if (hasSarTask) {
			openSarTaskEditorForAssignment(assignmentId);
		} else {
			openIcs204EditorForAssignment(assignmentId);
		}
	}

	/** Creates an activity log using the selected scope and linked document. */
	private void addLog() {
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		AppData data = controller.getData();
		ensureLogs(data);
		javax.swing.JComboBox<ActivityLogScope> scopeCombo = new javax.swing.JComboBox<>(ActivityLogScope.values());
		javax.swing.JComboBox<AssociableDocument> linkedDocCombo = new javax.swing.JComboBox<>();
		documentsForScope(data, ActivityLogScope.ICP).forEach(linkedDocCombo::addItem);
		JPanel input = UiSupport.formPanel();
		UiSupport.addRow(input, 0, "Scope", scopeCombo);
		UiSupport.addRow(input, 1, "Associated document", linkedDocCombo);
		scopeCombo.addActionListener(event -> {
			ActivityLogScope selected = (ActivityLogScope) scopeCombo.getSelectedItem();
			linkedDocCombo.removeAllItems();
			documentsForScope(data, selected).forEach(linkedDocCombo::addItem);
		});
		javax.swing.JScrollPane scrollPane = new javax.swing.JScrollPane(input);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		if (!UiSupport.showResizableConfirmDialog(this, "Add Activity Log", scrollPane, new Dimension(480, 160))) {
			return;
		}
		Ics214Form form = new Ics214Form();
		AssociableDocument selectedDoc = (AssociableDocument) linkedDocCombo.getSelectedItem();
		if (selectedDoc != null) {
			if (!selectedDoc.ics204FormId().isBlank()) {
				form.setLinkedIcs204FormId(selectedDoc.ics204FormId());
			} else if (!selectedDoc.sarTaskAssignmentId().isBlank()) {
				form.setLinkedSarTaskAssignmentId(selectedDoc.sarTaskAssignmentId());
			}
		}
		data.getActivityLogs().add(form);
		controller.markDirty(AppController.LinkSource.ICS214);
		rebaseEditorCommitBinding();
		rebuildLogTabs();
		groupVisible.put(ACTIVITY_LOGS_GROUP, true);
		int newIndex = ics214Panels.size() - 1;
		rebuildVisibleTabs(newIndex >= 0 ? ics214Panels.get(newIndex) : null, newIndex);
		if (newIndex >= 0 && tabs.indexOfComponent(ics214Panels.get(newIndex)) >= 0) {
			tabs.setSelectedComponent(ics214Panels.get(newIndex));
		}
		refreshStatus();
	}

	/**
	 * Removes an open activity log from the interface, deleting it only if empty and not the ICP log.
	 */
	void removeLog() {
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		AppData data = controller.getData();
		ensureLogs(data);
		List<Ics214Form> openLogs = data.getActivityLogs().stream()
				.filter(log -> !closedLogForms.contains(log))
				.toList();
		if (openLogs.isEmpty()) {
			JOptionPane.showMessageDialog(this, "No open activity logs are available to remove.", "Remove Log",
					JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		Ics214Form activeForm = null;
		if (tabs.getSelectedComponent() instanceof Ics214Panel activePanel) {
			activeForm = activePanel.getCurrentForm();
		}
		JPanel panel = UiSupport.formPanel();
		JLabel explanation = new JLabel("<html><body style='width: 320px;'>"
				+ "This removes the log from the interface (and only deletes it if empty (no log entries), and the ICP log can't be deleted)."
				+ "</body></html>");
		JComboBox<LogRemovalChoice> logCombo = new JComboBox<>();
		LogRemovalChoice selectedChoice = null;
		for (Ics214Form log : openLogs) {
			LogRemovalChoice choice = new LogRemovalChoice(log, logMenuLabel(log));
			logCombo.addItem(choice);
			if (log == activeForm) {
				selectedChoice = choice;
			}
		}
		if (selectedChoice != null) {
			logCombo.setSelectedItem(selectedChoice);
		}
		UiSupport.addRow(panel, 0, "", explanation);
		UiSupport.addRow(panel, 1, "Log", logCombo);
		UiSupport.configureDialogComboBox(logCombo, 300);
		JScrollPane scrollPane = new JScrollPane(panel);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		if (!UiSupport.showResizableConfirmDialog(this, "Remove Log", scrollPane, new Dimension(480, 180))) {
			return;
		}
		LogRemovalChoice chosen = (LogRemovalChoice) logCombo.getSelectedItem();
		if (chosen == null || chosen.form() == null) {
			return;
		}
		Ics214Form formToRemove = chosen.form();
		boolean isIcp = formToRemove.getLogScope() == ActivityLogScope.ICP;
		boolean isEmpty = formToRemove.getActivityLog().isEmpty();
		if (isEmpty && !isIcp) {
			data.getActivityLogs().remove(formToRemove);
			closedLogForms.remove(formToRemove);
			Ics214Panel.closePopOutWindow(formToRemove);
		} else {
			closedLogForms.add(formToRemove);
		}
		controller.markDirty(AppController.LinkSource.ICS214);
		rebaseEditorCommitBinding();
		rebuildLogTabs();
		int newIndex = Math.max(0, ics214Panels.size() - 1);
		rebuildVisibleTabs(newIndex < ics214Panels.size() ? ics214Panels.get(newIndex) : incidentContextPanel,
				newIndex);
		refreshStatus();
	}

	/**
	 * Removes the current activity log, delegating to {@link #removeLog()}.
	 *
	 * @deprecated Use {@link #removeLog()} instead.
	 */
	@Deprecated
	void removeCurrentLog() {
		removeLog();
	}

	/**
	 * Refreshes available logs to open in detached windows.
	 *
	 * @param openLogInNewWindowMenu submenu to rebuild
	 */
	private void rebuildOpenLogInNewWindowMenu(JMenu openLogInNewWindowMenu) {
		openLogInNewWindowMenu.removeAll();
		List<Ics214Form> logs = controller.getData().getActivityLogs();
		for (Ics214Form log : logs) {
			JMenuItem item = new JMenuItem(logMenuLabel(log));
			item.addActionListener(event -> openLogInNewWindow(log));
			openLogInNewWindowMenu.add(item);
		}
		openLogInNewWindowMenu.setEnabled(!logs.isEmpty());
	}

	/**
	 * Opens an existing activity log in an independent window.
	 *
	 * @param log form to display in an independent window
	 */
	private void openLogInNewWindow(Ics214Form log) {
		if (log == null) {
			return;
		}
		if (!pushToModel(linkSourceForTab(tabs.getSelectedIndex()))) {
			return;
		}
		Ics214Panel.openInNewWindow(controller, log, controller.getData(), () -> {
			refreshStatus();
			for (Ics214Panel panel : ics214Panels) {
				if (panel.getCurrentForm() == log) {
					panel.refreshActivityEntries();
				}
			}
			clueLogPanel.refreshFromModel();
		});
	}

	/**
	 * Refreshes navigation choices for the current activity logs.
	 *
	 * @param logsListMenu navigation menu to rebuild
	 */
	private void rebuildLogsListMenu(JMenu logsListMenu) {
		logsListMenu.removeAll();
		ButtonGroup group = new ButtonGroup();
		Component selectedComponent = tabs.getSelectedComponent();
		Ics214Form activeForm = selectedComponent instanceof Ics214Panel panel ? panel.getCurrentForm() : null;
		List<Ics214Form> logs = controller.getData().getActivityLogs();
		for (Ics214Form log : logs) {
			JRadioButtonMenuItem item = new JRadioButtonMenuItem(logMenuLabel(log), log == activeForm);
			item.addActionListener(event -> openWorkspace(
					WorkspaceDestination.activityLog(activityLogInstanceId(log))));
			group.add(item);
			logsListMenu.add(item);
		}
		logsListMenu.setEnabled(!logs.isEmpty());
	}

	/**
	 * Selection item for log removal.
	 *
	 * @param form activity log form
	 * @param label display label
	 */
	private record LogRemovalChoice(Ics214Form form, String label) {
		/**
		 * Returns the display label for the selection choice.
		 *
		 * @return display label
		 */
		@Override
		public String toString() {
			return label;
		}
	}

	/**
	 * Resolves an editor to an activity-log index.
	 * @param component selected editor
	 * @return log index, or -1 when not an activity log
	 */
	private int selectedLogIndex(Component component) {
		if (component instanceof Ics214Panel panel) {
			return ics214Panels.indexOf(panel);
		}
		return -1;
	}

	/**
	 * Builds a descriptive activity-log navigation label.
	 * @param form activity log
	 * @return navigation label
	 */
	private String logMenuLabel(Ics214Form form) {
		String linked = resolveLinkedDocumentLabel(form, controller.getData());
		if (linked.isBlank()) {
			return form.getLogScope().getLabel();
		}
		return form.getLogScope().getLabel() + " – " + linked;
	}

	/**
	 * Builds a compact tab title using the log's scope and linkage.
	 * @param form activity log
	 * @param data active incident
	 * @return compact title
	 */
	private static String shortLogTabTitle(Ics214Form form, AppData data) {
		// For resource-linked logs (TASK_ASSIGNMENT), identify the tab by the resource
		// name (section 3)
		// so it reads "ICS 214 – Team X" matching the Resource column in the ICS 204
		// grid.
		if (form.getLogScope() == ActivityLogScope.TASK_ASSIGNMENT) {
			String name = form.getName();
			return name.isBlank() ? "ICS 214 – Task" : "ICS 214 – " + truncate(name, 20);
		}
		String scope = switch (form.getLogScope()) {
			case ICP -> "ICP";
			case ASSIGNMENT_LIST -> "Asmt";
			default -> "";
		};
		String linked = truncate(resolveLinkedDocumentLabel(form, data), 10);
		return linked.isBlank() ? "ICS 214 – " + scope : "ICS 214 – " + scope + " " + linked;
	}

	/**
	 * Resolves the display label for the document typed-linked to the given form.
	 * Returns an empty string for ICP-level logs.
	 */
	private static String resolveLinkedDocumentLabel(Ics214Form form, AppData data) {
		if (data == null) {
			return "";
		}
		String ics204Id = form.getLinkedIcs204FormId();
		if (!ics204Id.isBlank()) {
			if (ics204Id.equals(data.getForm204().getFormId())) {
				return labelStringFor204(data.getForm204(), 1);
			}
			List<Ics204Form> additional = data.getAdditionalForms204();
			for (int i = 0; i < additional.size(); i++) {
				if (ics204Id.equals(additional.get(i).getFormId())) {
					return labelStringFor204(additional.get(i), i + 2);
				}
			}
			return "";
		}
		String sarId = form.getLinkedSarTaskAssignmentId();
		if (!sarId.isBlank()) {
			return data.getSarTaskAssignments().stream().filter(a -> sarId.equals(a.getAssignmentId())).findFirst()
					.map(MainFrame::labelStringForAssignment).orElse("");
		}
		return "";
	}

	/**
	 * Shortens display text to a bounded length.
	 * @param value source text
	 * @param maxLength maximum display length
	 * @return shortened text
	 */
	private static String truncate(String value, int maxLength) {
		if (value == null) {
			return "";
		}
		String trimmed = value.trim();
		return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
	}

	/**
	 * A document that can be linked to an ICS 214 activity log.
	 *
	 * @param label
	 *            display label shown in selectors.
	 * @param ics204FormId
	 *            linked ICS 204 form identifier, or blank.
	 * @param sarTaskAssignmentId
	 *            linked SAR task assignment identifier, or blank.
	 */
	private record AssociableDocument(String label, String ics204FormId, String sarTaskAssignmentId) {
		/** No associated document (ICP-level log). */
		static AssociableDocument none() {
			return new AssociableDocument("(none)", "", "");
		}

		/**
		 * Linked to an ICS 204 assignment list, referenced by its stable
		 * {@code formId}.
		 */
		static AssociableDocument forIcs204(String label, String formId) {
			return new AssociableDocument(label, formId, "");
		}

		/** Linked to a SAR task assignment, referenced by its {@code assignmentId}. */
		static AssociableDocument forSarTask(String label, String assignmentId) {
			return new AssociableDocument(label, "", assignmentId);
		}

		@Override
		/** {@inheritDoc} */
		public String toString() {
			return label;
		}
	}

	/**
	 * Builds the list of documents available for linking based on the selected
	 * scope.
	 */
	private List<AssociableDocument> documentsForScope(AppData data, ActivityLogScope scope) {
		List<AssociableDocument> docs = new ArrayList<>();
		if (data == null || scope == ActivityLogScope.ICP) {
			docs.add(AssociableDocument.none());
			return docs;
		}
		if (scope == ActivityLogScope.ASSIGNMENT_LIST) {
			docs.add(labelFor204(data.getForm204(), 1));
			List<Ics204Form> additional = data.getAdditionalForms204();
			for (int i = 0; i < additional.size(); i++) {
				docs.add(labelFor204(additional.get(i), i + 2));
			}
		} else {
			for (SarTaskAssignment assignment : data.getSarTaskAssignments()) {
				docs.add(labelForAssignment(assignment));
			}
		}
		if (docs.isEmpty()) {
			docs.add(AssociableDocument.none());
		}
		return docs;
	}

	/**
	 * Creates a linkable ICS 204 document choice.
	 * @param form assignment list
	 * @param ordinal one-based list number
	 * @return document choice
	 */
	private static AssociableDocument labelFor204(Ics204Form form, int ordinal) {
		return AssociableDocument.forIcs204(labelStringFor204(form, ordinal), form.getFormId());
	}

	/**
	 * Builds an ICS 204 choice label from context or list number.
	 * @param form assignment list
	 * @param ordinal one-based list number
	 * @return display label
	 */
	private static String labelStringFor204(Ics204Form form, int ordinal) {
		String context = form.getSelectedContextValue();
		String heading = form.getSelectedContextHeading();
		if (context != null && !context.isBlank()) {
			return "ICS 204 – " + heading + " " + context;
		}
		if (form.getIapPage() != null && !form.getIapPage().isBlank()) {
			return "ICS 204 – Page " + form.getIapPage();
		}
		return "ICS 204 #" + ordinal;
	}

	/**
	 * Creates a linkable SAR assignment choice.
	 * @param assignment SAR task
	 * @return document choice
	 */
	private static AssociableDocument labelForAssignment(SarTaskAssignment assignment) {
		return AssociableDocument.forSarTask(labelStringForAssignment(assignment), assignment.getAssignmentId());
	}

	/**
	 * Builds a SAR choice label from its identifier and resource.
	 * @param assignment SAR task
	 * @return display label
	 */
	private static String labelStringForAssignment(SarTaskAssignment assignment) {
		String id = assignment.getAssignmentId();
		String resource = assignment.getResourceIdentifier();
		if (id != null && !id.isBlank()) {
			return "Assignment " + id + (resource != null && !resource.isBlank() ? " – " + resource : "");
		}
		if (resource != null && !resource.isBlank()) {
			return "Assignment – " + resource;
		}
		return "Assignment";
	}

	/**
	 * Logs a PDF failure with its complete cause and displays actionable details.
	 *
	 * @param title export operation that failed.
	 * @param exception rendering, validation, or filesystem failure.
	 */
	private void showPdfExportError(String title, Exception exception) {
		java.util.logging.Logger.getLogger(MainFrame.class.getName())
				.log(java.util.logging.Level.SEVERE, title, exception);
		String detail = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
		JOptionPane.showMessageDialog(this, title + ":\n" + detail, title, JOptionPane.ERROR_MESSAGE);
	}

	/**
	 * Shows an error dialog for unexpected failures.
	 *
	 * @param title
	 *            dialog title.
	 * @param exception
	 *            failure to display.
	 */
	private void showError(String title, Exception exception) {
		JOptionPane.showMessageDialog(this, title + ":\n" + exception.getMessage(), title, JOptionPane.ERROR_MESSAGE);
	}
}
