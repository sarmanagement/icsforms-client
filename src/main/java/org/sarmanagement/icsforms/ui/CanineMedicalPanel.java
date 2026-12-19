/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.sarmanagement.icsforms.medical.AddressGeocoder;
import org.sarmanagement.icsforms.medical.DrivingRouteProvider;
import org.sarmanagement.icsforms.medical.OpenRouteServiceDrivingRouter;
import org.sarmanagement.icsforms.medical.OpenRouteServiceGeocoder;
import org.sarmanagement.icsforms.medical.VetDirectoryFileService;
import org.sarmanagement.icsforms.medical.VetRoutingService;
import org.sarmanagement.icsforms.medical.VetShortlistSelector;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.CanineMedicalPlan;
import org.sarmanagement.icsforms.model.IncidentLocation;
import org.sarmanagement.icsforms.model.IdentityMigration;
import org.sarmanagement.icsforms.model.MedicalPlan;
import org.sarmanagement.icsforms.model.StagingLocation;
import org.sarmanagement.icsforms.model.VetDirectory;
import org.sarmanagement.icsforms.model.VetFacility;
import org.sarmanagement.icsforms.model.UtcTimestamp;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JRadioButton;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTabbedPane;
import javax.swing.SwingWorker;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Canine-specific medical workspace with local regional records and road routing.
 */
public class CanineMedicalPanel extends JPanel {
	private static final String UNKNOWN = "Unknown";
	private final AppController controller;
	private final EditorCommitGuard editorCommitGuard;
	private final Path defaultDirectory;
	private final AddressGeocoder geocoder;
	private final DrivingRouteProvider routeProvider;
	private final VetDirectoryFileService fileService = new VetDirectoryFileService();
	private final JTextField stagingLabel = new JTextField();
	private final JTextField stagingAddress = new JTextField();
	private final JTextField stagingLatitude = new JTextField();
	private final JTextField stagingLongitude = new JTextField();
	private final JComboBox<RoutingBaseChoice> routingBaseLocations = new JComboBox<>();
	private final JTextField shortlistLimit = new JTextField("8", 4);
	private final JButton geocodeBaseButton = new JButton("Look up address…");
	private final JButton setBaseCoordinatesButton = new JButton("Set coordinates");
	private final JButton saveBaseLocationButton = new JButton("Save as incident location…");
	private final JButton calculateRoutesButton = new JButton("3. Calculate routes");
	private final JButton previewSelectionButton = new JButton("4. Review closest…");
	private final JButton geocodeVetButton = new JButton("2. Look up selected address(es)…");
	private final JButton includeSelectedButton = new JButton("Include selected directory rows");
	private final DefaultTableModel directoryModel = new DefaultTableModel(new String[] {
			"ID", "Name", "Town", "Address", "Contacts (; separated)", "24 Hours", "Availability notes",
			"Capabilities / notes", "Verified at", "Latitude", "Longitude", "Source", "State", "ZIP", "Fax",
			"Record", "Road distance (mi)", "Drive time (min)"
	}, 0) {
		@Override
		public boolean isCellEditable(int row, int column) {
			return column > 0 && column < 15;
		}
	};
	private final DefaultTableModel selectionModel = new DefaultTableModel(new String[] {
			"Name", "Town", "State", "ZIP", "Address", "Contact numbers", "Fax", "24 Hours", "Road distance (mi)",
			"Drive time (min)", "Method", "Capabilities / notes", "ID", "Record"
	}, 0) {
		@Override
		public boolean isCellEditable(int row, int column) {
			return column <= 7 || column == 11;
		}
	};
	private final DefaultTableModel transportModel = new DefaultTableModel(new String[] {
			"Service", "Location", "Contact numbers", "Frequency", "Air or ground", "Level of service", "Record ID"
	}, 0) {
		@Override
		public boolean isCellEditable(int row, int column) {
			return true;
		}
	};
	private final JTable directoryTable = new JTable(directoryModel);
	private final JTable selectionTable = new JTable(selectionModel);
	private final JTable transportTable = new JTable(transportModel);
	private final JPopupMenu directoryPopupMenu = new JPopupMenu();
	private final JTextField poisonContact = new JTextField();
	private final JTextArea aidStations = new JTextArea(2, 70);
	private final JTextArea transportServices = new JTextArea(2, 40);
	private final JTextField onsiteVet = new JTextField();
	private final javax.swing.DefaultListModel<PersonChoice> linkedPersonnel = new javax.swing.DefaultListModel<>();
	private final JList<PersonChoice> veterinaryPersonnel = new JList<>(linkedPersonnel);
	private transient List<PersonChoice> personnelCards = List.of();
	private final JTextArea capabilityNotes = new JTextArea(2, 50);
	private final JTextArea procedures = new JTextArea(2, 70);
	private final JCheckBox aviationUsed = new JCheckBox("Aviation assets are used; coordinate with Air Operations");
	private final JTextField preparedBy = new JTextField();
	private final JTextField preparedAt = new JTextField();
	private final JTextField safetyOfficer = new JTextField();
	private final JComboBox<String> reviewStatus = new JComboBox<>(
			new String[] {"Not reviewed", "Reviewed", "Approved"});
	private final JLabel status = new JLabel(
			"OpenRouteService is the default provider. Configure its API key in Configuration > Medical Routing.");
	private final JProgressBar progress = new JProgressBar();
	private final JButton cancelRequest = new JButton("Cancel request");
	private final JTabbedPane workspace = new JTabbedPane();
	private final JTabbedPane planSections = new JTabbedPane();
	private java.awt.Component hospitalArea;
	private Consumer<String> exportRequest = ignored -> { };
	private boolean loading;
	private boolean flushing;
	private final JButton bringForward = new JButton("Bring Forward…");
	private AppData lastLoadedIncident;
	private SwingWorker<?, ?> activeWorker;

	/**
	 * Selectable view of an incident-owned address for canine routing.
	 */
	private static final class RoutingBaseChoice {
		private final String locationId;
		private final String label;
		private final String locationName;
		private final String address;

		/**
		 * Creates one selectable shared incident location.
		 *
		 * @param locationId location identifier, blank for the manual base.
		 * @param label visible choice label.
		 * @param locationName name copied into the routing origin.
		 * @param address location address.
		 */
		private RoutingBaseChoice(String locationId, String label, String locationName, String address) {
			this.locationId = locationId;
			this.label = label;
			this.locationName = locationName;
			this.address = address;
		}

		/**
		 * Returns the stable incident-location identifier.
		 *
		 * @return location identifier or blank for manual entry.
		 */
		private String locationId() {
			return locationId;
		}

		/**
		 * Returns the shared location label.
		 *
		 * @return visible location name.
		 */
		private String label() {
			return label;
		}

		/**
		 * Returns the incident location name used on the routing origin.
		 *
		 * @return location name.
		 */
		private String locationName() {
			return locationName;
		}

		/**
		 * Returns the shared location address.
		 *
		 * @return location address.
		 */
		private String address() {
			return address;
		}

		/** {@inheritDoc} */
		@Override
		public String toString() {
			return label;
		}
	}

	/**
	 * Creates the canine medical workspace using OpenRouteService as the road provider.
	 *
	 * @param controller application controller.
	 * @param defaultDirectory default local file chooser location.
	 */
	public CanineMedicalPanel(AppController controller, Path defaultDirectory) {
		this(controller, defaultDirectory, new OpenRouteServiceGeocoder(), new OpenRouteServiceDrivingRouter());
	}

	/**
	 * Creates the workspace with injectable geocoding and routing providers.
	 *
	 * @param controller application controller.
	 * @param defaultDirectory default local file chooser location.
	 * @param geocoder address geocoder.
	 * @param routeProvider ground routing provider.
	 */
	public CanineMedicalPanel(AppController controller, Path defaultDirectory, AddressGeocoder geocoder,
			DrivingRouteProvider routeProvider) {
		super(new BorderLayout(6, 6));
		this.controller = controller;
		editorCommitGuard = controller.createEditorCommitGuard();
		transportTable.removeColumn(transportTable.getColumnModel().getColumn(transportModel.getColumnCount() - 1));
		RadioChannelPicker.install(transportTable, 3, controller);
		this.defaultDirectory = defaultDirectory;
		this.geocoder = geocoder;
		this.routeProvider = routeProvider;
		JPanel heading = new JPanel(new BorderLayout());
		heading.add(buildTop(), BorderLayout.NORTH);
		bringForward.addActionListener(event -> BringForwardDialog.showFromEditorIfCurrent(this, controller,
				this::pushToModel, this::refreshFromModel));
		heading.add(bringForward, BorderLayout.CENTER);
		heading.add(new PlanReviewStrip(controller,
				org.sarmanagement.icsforms.model.PlanReviewArea.CANINE_MEDICAL, () -> {
					if (!pushToModel()) {
						throw new IllegalStateException("The canine medical editor rejected its draft.");
					}
				}),
				BorderLayout.SOUTH);
		add(heading, BorderLayout.NORTH);
		workspace.addTab("Canine ICS 206CANINE plan", UiSupport.verticalScroll(buildPlanFields()));
		workspace.addTab("Facilities and Routes Directory", buildDirectoryArea());
		add(workspace, BorderLayout.CENTER);
		progress.setIndeterminate(true);
		progress.setVisible(false);
		JPanel footer = new JPanel(new BorderLayout(6, 2));
		footer.add(progress, BorderLayout.WEST);
		footer.add(status, BorderLayout.CENTER);
		cancelRequest.setVisible(false);
		cancelRequest.addActionListener(event -> cancelWorker());
		footer.add(cancelRequest, BorderLayout.EAST);
		add(footer, BorderLayout.SOUTH);
		configureListeners();
		refreshFromModel();
	}

	/**
	 * Returns the plan and veterinary subtabs for focused UI tests.
	 *
	 * @return canine workspace tabs.
	 */
	JTabbedPane workspaceTabs() {
		return workspace;
	}

	/**
	 * Sets the shared ICS 206CANINE export action.
	 *
	 * @param exportRequest export callback; null disables the shortcut.
	 */
	public void setExportRequest(Consumer<String> exportRequest) {
		this.exportRequest = exportRequest == null ? ignored -> { } : exportRequest;
	}

	/**
	 * Refreshes the editor while retaining the model's directory and accepted snapshots.
	 */
	public void refreshFromModel() {
		PlanReviewStrip.refreshAll(this);
		bringForward.setEnabled(controller.canReusePlans());
		loading = true;
		try {
			AppData data = controller.getData();
			if (lastLoadedIncident != null && lastLoadedIncident != data) {
				cancelWorker();
			}
			lastLoadedIncident = data;
			StagingLocation staging = data.getStagingLocation();
			CanineMedicalPlan plan = data.getCanineMedicalPlan();
			loadRoutingBaseChoices(data);
			RoutingBaseChoice selectedBase = (RoutingBaseChoice) routingBaseLocations.getSelectedItem();
			if (selectedBase != null && !selectedBase.locationId().isBlank()) {
				staging.setLabel(selectedBase.locationName());
				staging.setAddress(selectedBase.address());
			}
			stagingLabel.setText(staging.getLabel());
			stagingAddress.setText(staging.getAddress());
			stagingLatitude.setText(staging.getLatitude() == null ? "" : staging.getLatitude().toString());
			stagingLongitude.setText(staging.getLongitude() == null ? "" : staging.getLongitude().toString());
			aidStations.setText(plan.getAidStationInformation());
			transportServices.setText(plan.getTransportServices());
			loadTransport(plan.getTransportServiceEntries());
			poisonContact.setText(plan.getPoisonControlContact());
			onsiteVet.setText(plan.getOnsiteVeterinarian());
			loadVeterinaryPersonnel(data, plan);
			capabilityNotes.setText(plan.getVeterinaryCapabilityNotes());
			procedures.setText(plan.getEmergencyProcedures());
			aviationUsed.setSelected(plan.isAviationAssetsUsed());
			preparedBy.setText(MedicalRoleSupport.medicalUnitLeaderName(data));
			preparedAt.setText(UiSupport.formatIsoDateTime(plan.getPreparedAt()));
			safetyOfficer.setText(MedicalRoleSupport.safetyOfficerName(data));
			UiSupport.selectOrAddItem(reviewStatus, plan.getReviewStatus());
			loadDirectory(CanineMedicalFacilityTools.directoryFacilities(data));
			loadSelection(plan.getSelectedFacilities());
		} finally {
			loading = false;
		}
		refreshWorkflowControls();
		editorCommitGuard.rebase();
	}

	/**
	 * Flushes editor state and any active table edits to the incident model.
	 *
	 * @return true when the editor commit succeeds.
	 */
	public boolean pushToModel() {
		return editorCommitGuard.commit(AppController.LinkSource.NONE, this::flushToModel);
	}

	/**
	 * Flushes canine controls after validating the incident and model revision.
	 */
	private void flushToModel() {
		if (flushing) {
			return;
		}
		flushing = true;
		try {
			stopEditing(directoryTable);
			stopEditing(selectionTable);
			stopEditing(transportTable);
			AppData data = controller.getData();
			StagingLocation staging = data.getStagingLocation();
			String previousBaseAddress = staging.getAddress();
			staging.setLabel(stagingLabel.getText());
			staging.setAddress(stagingAddress.getText());
			String selectedLocationId = data.getCanineRoutingBaseLocationId();
			if (!selectedLocationId.isBlank() && data.getIncidentLocations().stream().noneMatch(location ->
					location != null && selectedLocationId.equals(location.getId())
							&& location.getAddress().equals(staging.getAddress()))) {
				data.setCanineRoutingBaseLocationId("");
			}
			Double latitude = coordinate(stagingLatitude.getText(), -90, 90);
			Double longitude = coordinate(stagingLongitude.getText(), -180, 180);
			if (!previousBaseAddress.equals(staging.getAddress())) {
				stagingLatitude.setText("");
				stagingLongitude.setText("");
			} else if (latitude != null && longitude != null
					&& (!latitude.equals(staging.getLatitude()) || !longitude.equals(staging.getLongitude()))) {
				staging.setResolution(stagingAddress.getText(), latitude, longitude, "manual",
						"Operator-entered coordinates", UtcTimestamp.nowInstant());
			}
			data.getCanineMedicalPlan().setAidStationInformation(aidStations.getText());
			data.getCanineMedicalPlan().setTransportServices(transportServices.getText());
			saveTransport(data.getCanineMedicalPlan());
			data.getCanineMedicalPlan().setPoisonControlContact(poisonContact.getText());
			data.getCanineMedicalPlan().setOnsiteVeterinarian(onsiteVet.getText());
			data.getCanineMedicalPlan().setVeterinaryPersonnelResourceIds(
					java.util.Collections.list(linkedPersonnel.elements()).stream().map(PersonChoice::resourceId).toList());
			data.getCanineMedicalPlan().setVeterinaryCapabilityNotes(capabilityNotes.getText());
			data.getCanineMedicalPlan().setEmergencyProcedures(procedures.getText());
			data.getCanineMedicalPlan().setAviationAssetsUsed(aviationUsed.isSelected());
			setPreparedAt(data.getCanineMedicalPlan());
			data.getCanineMedicalPlan().setReviewStatus(String.valueOf(reviewStatus.getSelectedItem()));
			saveDirectory(data.getVetDirectory());
			saveSelection(data.getCanineMedicalPlan());
		} finally {
			flushing = false;
		}
	}

	/**
	 * Builds the canine export toolbar and IAP inclusion note.
	 *
	 * @return top control panel.
	 */
	private JPanel buildTop() {
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton export = new JButton("Export ICS 206CANINE PDF");
		export.addActionListener(event -> {
			if (!pushToModel()) {
				return;
			}
			exportRequest.accept("ICS 206CANINE");
		});
		bar.add(export);
		bar.add(new JLabel("IAP inclusion is selected on ICS 202."));
		return bar;
	}

	/**
	 * Builds compact shared staging/base and route controls above the regional directory.
	 *
	 * @return staging and routing controls.
	 */
	private JPanel buildBaseLocationPanel() {
		JButton load = new JButton("1. Load regional JSON/CSV…");
		load.addActionListener(event -> importFiles());
		JButton save = new JButton("Save directory JSON/CSV…");
		save.addActionListener(event -> exportDirectory());
		JPanel base = new JPanel(new GridLayout(0, 6, 4, 3));
		UiSupport.section(base, "Staging / base location");
		base.add(UiSupport.label("Incident location", routingBaseLocations));
		base.add(routingBaseLocations);
		saveBaseLocationButton.addActionListener(event -> saveBaseAsIncidentLocation());
		base.add(saveBaseLocationButton);
		base.add(new JLabel(""));
		base.add(new JLabel(""));
		base.add(new JLabel(""));
		base.add(UiSupport.label("Label", stagingLabel));
		base.add(stagingLabel);
		base.add(UiSupport.label("Full address", stagingAddress));
		base.add(stagingAddress);
		geocodeBaseButton.setText("2. Look up base address…");
		geocodeBaseButton.addActionListener(event -> geocodeBase());
		base.add(geocodeBaseButton);
		setBaseCoordinatesButton.setText("2. Set coordinates");
		setBaseCoordinatesButton.addActionListener(event -> setManualBaseCoordinates());
		base.add(setBaseCoordinatesButton);
		base.add(UiSupport.label("Latitude", stagingLatitude));
		base.add(stagingLatitude);
		base.add(UiSupport.label("Longitude", stagingLongitude));
		base.add(stagingLongitude);
		base.add(UiSupport.label("Closest N", shortlistLimit));
		base.add(shortlistLimit);
		calculateRoutesButton.addActionListener(event -> calculateRoutes());
		base.add(calculateRoutesButton);
		previewSelectionButton.addActionListener(event -> previewSelection());
		base.add(previewSelectionButton);
		base.add(load);
		base.add(save);
		JPanel root = new JPanel(new BorderLayout(4, 4));
		root.add(base, BorderLayout.CENTER);
		JPanel note = new JPanel(new GridLayout(0, 1, 2, 2));
		note.add(new JLabel("<html><b>Workflow:</b> 1. Load a regional JSON/CSV directory. "
				+ "2. Resolve the base coordinates and select facilities without coordinates to look up/confirm "
				+ "each address. 3. Calculate road routes for facilities with coordinates. "
				+ "4. Review the closest facilities sorted by road distance and add the "
				+ "selected results to the plan; each shows its 24-hour status. Availability does not limit route calculations.</html>"));
		note.add(createAttribution());
		root.add(note, BorderLayout.SOUTH);
		return root;
	}

	/**
	 * Rebuilds the routing-origin choices from incident-owned location snapshots.
	 *
	 * @param data active incident.
	 */
	private void loadRoutingBaseChoices(AppData data) {
		String selectedId = data.getCanineRoutingBaseLocationId();
		routingBaseLocations.removeAllItems();
		routingBaseLocations.addItem(new RoutingBaseChoice("", "Manual / existing staging base", "", ""));
		int selectedIndex = 0;
		for (IncidentLocation location : data.getIncidentLocations()) {
			if (location == null) {
				continue;
			}
			String name = location.getName().isBlank() ? location.getType() : location.getName();
			String display = location.getType().isBlank() ? name : location.getType() + " — " + name;
			routingBaseLocations.addItem(new RoutingBaseChoice(location.getId(), display, name,
					location.getAddress()));
			if (location.getId().equals(selectedId)) {
				selectedIndex = routingBaseLocations.getItemCount() - 1;
			}
		}
		routingBaseLocations.setSelectedIndex(selectedIndex);
	}

	/**
	 * Copies a selected shared incident location into the routing origin.
	 */
	private void applyRoutingBaseChoice() {
		if (loading || !(routingBaseLocations.getSelectedItem() instanceof RoutingBaseChoice choice)) {
			return;
		}
		AppData data = controller.getData();
		data.setCanineRoutingBaseLocationId(choice.locationId());
		if (!choice.locationId().isBlank()) {
			loading = true;
			try {
				StagingLocation staging = data.getStagingLocation();
				staging.clearResolution();
				staging.setLabel(choice.locationName());
				staging.setAddress(choice.address());
				stagingLabel.setText(choice.locationName());
				stagingAddress.setText(choice.address());
				stagingLatitude.setText("");
				stagingLongitude.setText("");
				for (IncidentLocation location : data.getIncidentLocations()) {
					if (location != null && location.getId().equals(choice.locationId()) && location.hasCoordinates()) {
						staging.setResolution(choice.address(), location.getLatitude(), location.getLongitude(),
								"manual", "Coordinates from incident location", UtcTimestamp.nowInstant());
					}
				}
			} finally {
				loading = false;
			}
		}
		inputChanged(true);
	}

	/**
	 * Finds a facility's current model row after table sorting or editor commits.
	 *
	 * @param facilityId stable facility identifier.
	 * @return model row, or -1 if removed.
	 */
	private int directoryModelRow(String facilityId) {
		for (int row = 0; row < directoryModel.getRowCount(); row++) {
			if (facilityId.equals(record(directoryModel.getValueAt(row, 15)).getId())) {
				return row;
			}
		}
		return -1;
	}

	/**
	 * Builds the directory and accepted-plan tables without truncating source data.
	 *
	 * @return table area, scrolled vertically when the tab is too short for the base-location controls and table.
	 */
	private JScrollPane buildDirectoryArea() {
		configureTables();
		directoryTable.setPreferredScrollableViewportSize(new java.awt.Dimension(
				directoryTable.getPreferredScrollableViewportSize().width, directoryTable.getRowHeight() * 8));
		JPanel directory = new JPanel(new BorderLayout(4, 4));
		directory.setBorder(BorderFactory.createTitledBorder(
				"Regional veterinary directory — 24-hour availability is explicit and editable"));
		directory.add(new JScrollPane(directoryTable), BorderLayout.CENTER);
		JPanel directoryControls = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton add = new JButton("Add facility");
		add.addActionListener(event -> addFacility());
		JButton remove = new JButton("Remove selected");
		remove.addActionListener(event -> removeDirectoryRows());
		directoryControls.add(add);
		directoryControls.add(remove);
		TableActions.enableOnSelection(directoryTable, remove);
		TableActions.installContextMenu(directoryTable, remove);
		geocodeVetButton.addActionListener(event -> geocodeSelectedVet());
		directoryControls.add(geocodeVetButton);
		directory.add(directoryControls, BorderLayout.SOUTH);

		includeSelectedButton.addActionListener(event -> addSelectedFacilities());
		directoryControls.add(includeSelectedButton);
		JPanel area = new JPanel(new BorderLayout(4, 4));
		area.add(buildBaseLocationPanel(), BorderLayout.NORTH);
		area.add(directory, BorderLayout.CENTER);
		return UiSupport.verticalScroll(area);
	}

	/**
	 * Builds editable canine procedures and acknowledgment fields.
	 *
	 * @return canine plan details.
	 */
	private JPanel buildPlanFields() {
		aidStations.setLineWrap(true);
		aidStations.setWrapStyleWord(true);
		capabilityNotes.setLineWrap(true);
		capabilityNotes.setWrapStyleWord(true);
		procedures.setLineWrap(true);
		procedures.setWrapStyleWord(true);
		planSections.addTab("Aid Stations & Special Procedures", buildAidAndProceduresArea());
		planSections.addTab("Transportation", buildTransportArea());
		hospitalArea = buildVeterinaryHospitalArea();
		planSections.addTab("Veterinary Hospitals (0)", hospitalArea);
		JPanel review = new JPanel(new GridLayout(2, 4, 4, 2));
		UiSupport.section(review, "Preparation / Safety review");
		review.add(UiSupport.label("Medical Unit Leader", preparedBy));
		review.add(preparedBy);
		review.add(UiSupport.label("Prepared at", preparedAt));
		review.add(preparedAt);
		review.add(UiSupport.label("Safety Officer", safetyOfficer));
		review.add(safetyOfficer);
		review.add(UiSupport.label("Review status", reviewStatus));
		review.add(reviewStatus);
		JPanel root = new JPanel(new BorderLayout());
		root.add(planSections, BorderLayout.CENTER);
		root.add(review, BorderLayout.SOUTH);
		return root;
	}

	/**
	 * Builds a compact, wide aid-station and special-procedures editor with unused space below.
	 *
	 * @return combined aid-station and special-procedures section.
	 */
	private JPanel buildAidAndProceduresArea() {
		JPanel fields = new JPanel(new java.awt.GridBagLayout());
		UiSupport.section(fields, "Medical aid stations and special procedures");
		java.awt.GridBagConstraints constraints = new java.awt.GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridwidth = java.awt.GridBagConstraints.REMAINDER;
		constraints.weightx = 1;
		constraints.fill = java.awt.GridBagConstraints.HORIZONTAL;
		constraints.anchor = java.awt.GridBagConstraints.WEST;
		constraints.insets = new java.awt.Insets(2, 4, 2, 4);

		constraints.gridy = 0;
		fields.add(UiSupport.label("Medical aid stations", aidStations), constraints);
		constraints.gridy = 1;
		fields.add(new JScrollPane(aidStations), constraints);
		constraints.gridy = 2;
		fields.add(UiSupport.label("Poison-control contact", poisonContact), constraints);
		constraints.gridy = 3;
		fields.add(poisonContact, constraints);
		constraints.gridy = 4;
		fields.add(UiSupport.label("Special medical emergency procedures", procedures), constraints);
		constraints.gridy = 5;
		fields.add(new JScrollPane(procedures), constraints);
		constraints.gridy = 6;
		constraints.weighty = 1;
		constraints.fill = java.awt.GridBagConstraints.BOTH;
		fields.add(new JPanel(), constraints);
		return fields;
	}

	/**
	 * Builds structured canine transportation rows with optional notes and shared ambulance import.
	 *
	 * @return transportation editor.
	 */
	private JPanel buildTransportArea() {
		JPanel panel = new JPanel(new BorderLayout(4, 4));
		UiSupport.section(panel, "Canine transportation services");
		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton add = new JButton("Add service");
		add.addActionListener(event -> transportModel.addRow(new Object[] {"", "", "", "", "", "",
				UUID.randomUUID().toString()}));
		JButton remove = new JButton("Remove selected");
		remove.addActionListener(event -> removeTransportRows());
		JButton importCsv = new JButton("Import transport CSV…");
		importCsv.addActionListener(event -> importTransportCsv());
		JButton exportCsv = new JButton("Export transport CSV…");
		exportCsv.addActionListener(event -> exportTransportCsv());
		JButton copyAmbulance = new JButton("Copy ambulance services from Medical Plan");
		copyAmbulance.addActionListener(event -> copyMedicalAmbulanceServices());
		for (JButton button : List.of(add, remove, importCsv, exportCsv, copyAmbulance)) {
			controls.add(button);
		}
		TableActions.enableOnSelection(transportTable, remove);
		TableActions.installContextMenu(transportTable, remove);
		JPanel tableArea = new JPanel(new BorderLayout(4, 4));
		tableArea.add(new JScrollPane(transportTable), BorderLayout.CENTER);
		tableArea.add(controls, BorderLayout.SOUTH);
		panel.add(tableArea, BorderLayout.CENTER);
		JPanel notes = new JPanel(new BorderLayout(4, 4));
		transportServices.setLineWrap(true);
		transportServices.setWrapStyleWord(true);
		UiSupport.section(notes, "Additional canine transport notes");
		notes.add(new JScrollPane(transportServices), BorderLayout.CENTER);
		JPanel lower = new JPanel(new BorderLayout(4, 4));
		lower.add(notes, BorderLayout.CENTER);
		JPanel aviationPanel = new JPanel(new BorderLayout(4, 4));
		UiSupport.section(aviationPanel, "Aviation coordination");
		aviationUsed.setText("Aviation assets are used for rescue; coordinate with Air Operations Branch");
		aviationPanel.add(aviationUsed, BorderLayout.CENTER);
		lower.add(aviationPanel, BorderLayout.SOUTH);
		panel.add(lower, BorderLayout.SOUTH);
		return panel;
	}

	/**
	 * Builds the accepted veterinary hospital snapshot table and its plan controls.
	 *
	 * @return veterinary hospital section.
	 */
	private JPanel buildVeterinaryHospitalArea() {
		JPanel hospitals = new JPanel(new BorderLayout(4, 4));
		JPanel details = UiSupport.formPanel();
		veterinaryPersonnel.setVisibleRowCount(3);
		veterinaryPersonnel.getAccessibleContext().setAccessibleName("Linked veterinary personnel T-cards");
		JPanel linkedPanel = new JPanel(new BorderLayout(4, 4));
		linkedPanel.add(new JScrollPane(veterinaryPersonnel), BorderLayout.CENTER);
		JButton addPersonnel = new JButton("Add personnel T-cards...");
		addPersonnel.addActionListener(event -> addVeterinaryPersonnel());
		JButton removePersonnel = new JButton("Remove selected");
		removePersonnel.addActionListener(event -> removeVeterinaryPersonnel());
		JPanel personnelButtons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
		personnelButtons.add(addPersonnel);
		personnelButtons.add(removePersonnel);
		linkedPanel.add(personnelButtons, BorderLayout.SOUTH);
		UiSupport.addRow(details, 0, "Onsite veterinarian", onsiteVet);
		UiSupport.addRow(details, 1, "Linked veterinary personnel (recorded status/location only)", linkedPanel);
		UiSupport.addRow(details, 2, "Veterinary capabilities / notes", new JScrollPane(capabilityNotes));
		hospitals.add(details, BorderLayout.NORTH);
		JPanel snapshots = new JPanel(new BorderLayout(4, 4));
		snapshots.setBorder(BorderFactory.createTitledBorder(
				"Accepted veterinary hospital snapshots (directory records remain intact)"));
		selectionTable.setPreferredScrollableViewportSize(
				new java.awt.Dimension(600, Math.max(selectionTable.getRowHeight(), 16) * 4));
		snapshots.add(new JScrollPane(selectionTable), BorderLayout.CENTER);
		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton excludeSelected = new JButton("Exclude selected");
		excludeSelected.addActionListener(event -> removeSelectionRows());
		JButton up = new JButton("Move up");
		up.addActionListener(event -> moveSelection(-1));
		JButton down = new JButton("Move down");
		down.addActionListener(event -> moveSelection(1));
		controls.add(excludeSelected);
		controls.add(up);
		controls.add(down);
		TableActions.enableOnSelection(selectionTable, excludeSelected);
		TableActions.enableWhen(selectionTable, up, row -> row > 0);
		TableActions.enableWhen(selectionTable, down, row -> row < selectionTable.getRowCount() - 1);
		TableActions.installContextMenu(selectionTable, excludeSelected, up, down);
		snapshots.add(controls, BorderLayout.SOUTH);
		hospitals.add(snapshots, BorderLayout.CENTER);
		return hospitals;
	}

	/**
	 * Loads the personnel T-cards available to link, and lists only the people the plan already links. A link to a
	 * card that no longer exists stays listed, marked missing, so it is not silently dropped.
	 *
	 * @param data active incident.
	 * @param plan canine medical plan.
	 */
	private void loadVeterinaryPersonnel(AppData data, CanineMedicalPlan plan) {
		personnelCards = data.getTCards().stream()
				.filter(card -> card.getCardType() == null
						|| card.getCardType() == org.sarmanagement.icsforms.model.TCardType.PERSONNEL)
				.map(card -> new PersonChoice(card.getResourceId(), card.getPersonName(), card.getStatus(),
						card.getLocation()))
				.toList();
		linkedPersonnel.clear();
		for (String id : plan.getVeterinaryPersonnelResourceIds()) {
			PersonChoice card = personnelCards.stream().filter(candidate -> candidate.resourceId().equals(id))
					.findFirst().orElse(new PersonChoice(id, "(missing personnel T-card " + id + ")", "", ""));
			linkedPersonnel.addElement(card);
		}
	}

	/** Lets the operator pick personnel T-cards that are not yet linked and links them to the plan. */
	private void addVeterinaryPersonnel() {
		java.util.Set<String> linked = new java.util.HashSet<>();
		java.util.Collections.list(linkedPersonnel.elements()).forEach(choice -> linked.add(choice.resourceId()));
		List<PersonChoice> candidates = personnelCards.stream().filter(card -> !linked.contains(card.resourceId()))
				.toList();
		if (candidates.isEmpty()) {
			JOptionPane.showMessageDialog(this, personnelCards.isEmpty()
					? "There are no personnel T-cards yet. Add the person on the T-Cards tab first."
					: "Every personnel T-card is already linked.", "Link veterinary personnel",
					JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		JList<PersonChoice> picker = new JList<>(candidates.toArray(PersonChoice[]::new));
		picker.getAccessibleContext().setAccessibleName("Personnel T-cards available to link");
		JScrollPane scroll = new JScrollPane(picker);
		scroll.setPreferredSize(new java.awt.Dimension(520, 220));
		if (JOptionPane.showConfirmDialog(this, scroll, "Link veterinary personnel T-cards",
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
			return;
		}
		picker.getSelectedValuesList().forEach(linkedPersonnel::addElement);
		inputChanged(false);
	}

	/** Unlinks the selected people from the plan; their T-cards are untouched. */
	private void removeVeterinaryPersonnel() {
		List<PersonChoice> selected = veterinaryPersonnel.getSelectedValuesList();
		if (selected.isEmpty()) {
			return;
		}
		selected.forEach(linkedPersonnel::removeElement);
		inputChanged(false);
	}

	/**
	 * Personnel T-card choice preserving status and location semantics.
	 *
	 * @param resourceId stable resource identifier.
	 * @param name recorded person name.
	 * @param status recorded status.
	 * @param location recorded location.
	 */
	private record PersonChoice(String resourceId, String name, String status, String location) {
		/** @return recorded card details without availability inference. */
		@Override
		public String toString() {
			return name + " — recorded status: " + status + "; location: " + location;
		}
	}

	/**
	 * Creates a titled multiline editor used by a canine medical-plan section.
	 *
	 * @param title section label.
	 * @param area editable text area.
	 * @return titled text editor.
	 */
	private JPanel labeledTextArea(String title, JTextArea area) {
		JPanel panel = new JPanel(new BorderLayout(4, 4));
		UiSupport.section(panel, title);
		panel.add(new JScrollPane(area), BorderLayout.CENTER);
		return panel;
	}

	/**
	 * Returns the parallel canine medical-plan section tabs for focused tests.
	 *
	 * @return canine medical-plan sections.
	 */
	JTabbedPane planSectionTabs() {
		return planSections;
	}

	/**
	 * Configures table columns and hides only internal object references.
	 */
	private void configureTables() {
		directoryTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		selectionTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		directoryTable.setAutoCreateRowSorter(true);
		directoryTable.getColumnModel().getColumn(0).setMinWidth(0);
		directoryTable.getColumnModel().getColumn(0).setMaxWidth(0);
		directoryTable.getColumnModel().getColumn(0).setWidth(0);
		directoryTable.getColumnModel().getColumn(15).setMinWidth(0);
		directoryTable.getColumnModel().getColumn(15).setMaxWidth(0);
		directoryTable.getColumnModel().getColumn(15).setWidth(0);
		if (directoryTable.getRowSorter() instanceof javax.swing.table.TableRowSorter<?> sorter) {
			sorter.setComparator(16, (first, second) ->
					Double.compare(sortValue(first), sortValue(second)));
			sorter.setComparator(17, (first, second) ->
					Double.compare(sortValue(first), sortValue(second)));
		}
		selectionTable.getColumnModel().getColumn(12).setMinWidth(0);
		selectionTable.getColumnModel().getColumn(12).setMaxWidth(0);
		selectionTable.getColumnModel().getColumn(12).setWidth(0);
		selectionTable.getColumnModel().getColumn(13).setMinWidth(0);
		selectionTable.getColumnModel().getColumn(13).setMaxWidth(0);
		selectionTable.getColumnModel().getColumn(13).setWidth(0);
		directoryTable.getColumnModel().getColumn(5).setCellEditor(
				new DefaultCellEditor(new JComboBox<>(new String[] {"Yes", "No", UNKNOWN})));
		selectionTable.getColumnModel().getColumn(7).setCellEditor(
				new DefaultCellEditor(new JComboBox<>(new String[] {"Yes", "No", UNKNOWN})));
		installDirectoryContextMenu();
	}

	/**
	 * Installs row-specific lookup, edit, and plan actions on the regional directory.
	 */
	private void installDirectoryContextMenu() {
		JMenuItem lookup = new JMenuItem("Lookup coordinates from address…");
		lookup.addActionListener(event -> geocodeSelectedVet());
		lookup.setEnabled(geocodeVetButton.isEnabled());
		geocodeVetButton.addPropertyChangeListener("enabled", event -> lookup.setEnabled(geocodeVetButton.isEnabled()));
		directoryPopupMenu.add(lookup);
		JMenuItem edit = new JMenuItem("Edit details…");
		edit.addActionListener(event -> {
			int row = directoryTable.getSelectedRow();
			if (row >= 0) {
				editFacilityDetails(row);
			}
		});
		directoryPopupMenu.add(edit);
		JMenuItem include = new JMenuItem("Include in plan");
		include.addActionListener(event -> addSelectedFacilities());
		include.setEnabled(includeSelectedButton.isEnabled());
		includeSelectedButton.addPropertyChangeListener("enabled",
				event -> include.setEnabled(includeSelectedButton.isEnabled()));
		directoryPopupMenu.add(include);
		directoryTable.setComponentPopupMenu(directoryPopupMenu);
		directoryTable.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent event) {
				selectContextRow(event);
			}

			@Override
			public void mouseReleased(MouseEvent event) {
				selectContextRow(event);
			}
		});
	}

	/**
	 * Selects the context-clicked row, unless already selected, before the action menu is displayed.
	 *
	 * @param event mouse event.
	 */
	private void selectContextRow(MouseEvent event) {
		if (!event.isPopupTrigger()) {
			return;
		}
		int viewRow = directoryTable.rowAtPoint(event.getPoint());
		if (viewRow < 0) {
			return;
		}
		if (!directoryTable.isRowSelected(viewRow)) {
			directoryTable.setRowSelectionInterval(viewRow, viewRow);
		}
	}

	/**
	 * Attaches change listeners and cancels stale network work when data changes.
	 */
	private void configureListeners() {
		aviationUsed.addActionListener(event -> inputChanged(false));
		reviewStatus.addActionListener(event -> inputChanged(false));
		routingBaseLocations.addActionListener(event -> applyRoutingBaseChoice());
		for (JTextField field : List.of(stagingLabel, stagingAddress, stagingLatitude, stagingLongitude,
				shortlistLimit, poisonContact, onsiteVet, preparedAt, safetyOfficer)) {
			watch(field, field == stagingAddress || field == stagingLatitude || field == stagingLongitude);
		}
		watchMedicalUnitLeader();
		UiSupport.installNameAutocomplete(preparedBy, controller::getPersonnelNames,
				name -> MedicalRoleSupport.setMedicalUnitLeaderName(controller.getData(), name));
		UiSupport.installNameAutocomplete(safetyOfficer, controller::getPersonnelNames,
				name -> MedicalRoleSupport.setSafetyOfficerName(controller.getData(), name));
		watch(capabilityNotes, false);
		watch(procedures, false);
		watch(aidStations, false);
		watch(transportServices, false);
		directoryModel.addTableModelListener(event -> inputChanged(true));
		selectionModel.addTableModelListener(event -> {
			updateHospitalTabTitle();
			inputChanged(false);
		});
		transportModel.addTableModelListener(event -> inputChanged(false));
		directoryTable.getSelectionModel().addListSelectionListener(event -> refreshWorkflowControls());
	}

	/**
	 * Binds typed edits and explicit clearing directly to the shared role assignment.
	 */
	private void watchMedicalUnitLeader() {
		UiSupport.onTextChange(preparedBy, this::medicalUnitLeaderChanged);
	}

	/**
	 * Saves the live Medical Unit Leader edit before any panel state flush occurs.
	 */
	private void medicalUnitLeaderChanged() {
		if (!loading && !flushing) {
			MedicalRoleSupport.setMedicalUnitLeaderName(controller.getData(), preparedBy.getText());
			inputChanged(false);
		}
	}

	/**
	 * Registers a document listener, saving live Safety Officer edits before panel flushes.
	 *
	 * @param field editable field.
	 * @param invalidatesRouting whether an edit invalidates route requests.
	 */
	private void watch(JTextField field, boolean invalidatesRouting) {
		field.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent event) {
				updateSafetyOfficer();
				inputChanged(invalidatesRouting);
			}

			@Override
			public void removeUpdate(DocumentEvent event) {
				updateSafetyOfficer();
				inputChanged(invalidatesRouting);
			}

			@Override
			public void changedUpdate(DocumentEvent event) {
				updateSafetyOfficer();
				inputChanged(invalidatesRouting);
			}

			/** Saves only direct Safety Officer edits, never stale fields during a refresh or flush. */
			private void updateSafetyOfficer() {
				if (field == safetyOfficer && !loading && !flushing) {
					MedicalRoleSupport.setSafetyOfficerName(controller.getData(), field.getText());
				}
			}
		});
	}

	/**
	 * Registers a document listener for a multiline field.
	 *
	 * @param area editable field.
	 * @param invalidatesRouting whether an edit invalidates route requests.
	 */
	private void watch(JTextArea area, boolean invalidatesRouting) {
		UiSupport.onTextChange(area, () -> inputChanged(invalidatesRouting));
	}

	/**
	 * Flushes edits and schedules ordinary incident autosave.
	 *
	 * @param invalidateRoutes whether the edit changes input locations or directory data.
	 */
	private void inputChanged(boolean invalidateRoutes) {
		if (!loading && !flushing) {
			if (invalidateRoutes) {
				cancelWorker();
			}
			if (!pushToModel()) {
				status.setText("Canine medical editor is stale. Keep the draft and refresh before retrying.");
				return;
			}
			refreshWorkflowControls();
		}
	}

	/**
	 * Cancels any address lookup or route request owned by this workspace.
	 */
	void dispose() {
		cancelWorker();
	}

	/**
	 * Enables each veterinary workflow action only when its inputs are available.
	 */
	private void refreshWorkflowControls() {
		if (loading || flushing) {
			return;
		}
		AppData data = controller.getData();
		boolean working = activeWorker != null && !activeWorker.isDone();
		geocodeBaseButton.setEnabled(!working && !stagingAddress.getText().isBlank());
		saveBaseLocationButton.setEnabled(!working && !stagingAddress.getText().isBlank());
		setBaseCoordinatesButton.setEnabled(!working && !stagingAddress.getText().isBlank()
				&& coordinate(stagingLatitude.getText(), -90, 90) != null
				&& coordinate(stagingLongitude.getText(), -180, 180) != null);
		boolean selectedAddressNeedsCoordinates = false;
		int validSelectedRows = 0;
		for (int selectedViewRow : directoryTable.getSelectedRows()) {
			int selectedRow = directoryTable.convertRowIndexToModel(selectedViewRow);
			if (selectedRow < 0 || selectedRow >= directoryModel.getRowCount()) {
				continue;
			}
			validSelectedRows++;
			VetFacility selected = record(directoryModel.getValueAt(selectedRow, 15));
			selectedAddressNeedsCoordinates |= !geocodingAddress(selected).isBlank()
					&& !hasValidCoordinates(selected);
		}
		geocodeVetButton.setEnabled(!working && selectedAddressNeedsCoordinates);
		includeSelectedButton.setEnabled(!working && validSelectedRows > 0);
		boolean hasRoutableFacility = data.getVetDirectory().getFacilities().stream()
				.anyMatch(CanineMedicalPanel::hasValidCoordinates);
		calculateRoutesButton.setEnabled(!working && data.getStagingLocation().hasValidCoordinates()
				&& hasRoutableFacility);
		boolean hasShortlistCandidate = !CanineMedicalFacilityTools.proposeFacilities(data,
				integer(shortlistLimit.getText(), VetShortlistSelector.DEFAULT_LIMIT)).isEmpty();
		previewSelectionButton.setEnabled(!working && hasShortlistCandidate);
	}

	/**
	 * Returns whether a facility has a valid latitude/longitude pair.
	 *
	 * @param facility veterinary facility.
	 * @return true when both coordinates are in geographic range.
	 */
	private static boolean hasValidCoordinates(VetFacility facility) {
		return facility.getLatitude() != null && facility.getLongitude() != null
				&& Double.isFinite(facility.getLatitude()) && facility.getLatitude() >= -90
				&& facility.getLatitude() <= 90 && Double.isFinite(facility.getLongitude())
				&& facility.getLongitude() >= -180 && facility.getLongitude() <= 180;
	}

	/**
	 * Creates visible HeiGIT/OpenStreetMap attribution with a clickable copyright link.
	 *
	 * @return attributed service label.
	 */
	private JEditorPane createAttribution() {
		JEditorPane attribution = new JEditorPane("text/html",
				"<html>© openrouteservice by HeiGIT | Data from "
						+ "<a href=\"https://openstreetmap.org/copyright\">OpenStreetMap</a></html>");
		attribution.setEditable(false);
		attribution.setOpaque(false);
		attribution.setBorder(null);
		attribution.addHyperlinkListener(event -> {
			if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
				try {
					if (Desktop.isDesktopSupported()) {
						Desktop.getDesktop().browse(URI.create(event.getURL().toString()));
					}
				} catch (IOException | UnsupportedOperationException exception) {
					status.setText("Could not open the OpenStreetMap copyright page.");
				}
			}
		});
		return attribution;
	}

	/**
	 * Loads all reusable directory entries into the regional table.
	 *
	 * @param directory incident-owned directory.
	 */
	private void loadDirectory(List<VetFacility> facilities) {
		directoryModel.setRowCount(0);
		for (VetFacility facility : facilities) {
			directoryModel.addRow(directoryRow(facility));
		}
	}

	/**
	 * Shows the count of accepted veterinary hospitals in the plan section tab title.
	 */
	private void updateHospitalTabTitle() {
		int index = planSections.indexOfComponent(hospitalArea);
		if (index >= 0) {
			planSections.setTitleAt(index, "Veterinary Hospitals (" + selectionModel.getRowCount() + ")");
		}
	}

	/**
	 * Loads accepted snapshots independently from the regional directory.
	 *
	 * @param facilities plan snapshots.
	 */
	private void loadSelection(List<VetFacility> facilities) {
		selectionModel.setRowCount(0);
		for (VetFacility facility : facilities) {
			selectionModel.addRow(selectionRow(facility));
		}
	}

	/**
	 * Loads structured transport records into the canine plan table.
	 *
	 * @param services canine transport records.
	 */
	private void loadTransport(List<MedicalPlan.TransportService> services) {
		transportModel.setRowCount(0);
		for (MedicalPlan.TransportService service : services) {
			if (service != null) {
				transportModel.addRow(transportRow(service));
			}
		}
	}

	/**
	 * Saves every directory table row without replacing the accepted shortlist.
	 *
	 * @param directory destination directory.
	 */
	private void saveDirectory(VetDirectory directory) {
		List<VetFacility> facilities = new ArrayList<>();
		for (int row = 0; row < directoryModel.getRowCount(); row++) {
			VetFacility facility = record(directoryModel.getValueAt(row, 15));
			String oldAddress = geocodingAddress(facility);
			facility.setName(UiSupport.cell(directoryModel, row, 1));
			facility.setTown(UiSupport.cell(directoryModel, row, 2));
			facility.setAddress(UiSupport.cell(directoryModel, row, 3));
			facility.setState(UiSupport.cell(directoryModel, row, 12));
			facility.setPostalCode(UiSupport.cell(directoryModel, row, 13));
			facility.setContactNumbers(contacts(UiSupport.cell(directoryModel, row, 4)));
			facility.setAvailable24Hours(parseBoolean(UiSupport.cell(directoryModel, row, 5)));
			facility.setAvailabilityNotes(UiSupport.cell(directoryModel, row, 6));
			facility.setCapabilities(UiSupport.cell(directoryModel, row, 7));
			Double latitude = coordinate(UiSupport.cell(directoryModel, row, 9), -90, 90);
			Double longitude = coordinate(UiSupport.cell(directoryModel, row, 10), -180, 180);
			if (!oldAddress.equals(geocodingAddress(facility))) {
				directoryModel.setValueAt("", row, 9);
				directoryModel.setValueAt("", row, 10);
			} else if (latitude != null && longitude != null
					&& (!latitude.equals(facility.getLatitude()) || !longitude.equals(facility.getLongitude()))) {
				facility.setCoordinates(latitude, longitude, "manual", "Operator-entered coordinates");
			}
			facility.setSourceName(UiSupport.cell(directoryModel, row, 11));
			facility.setFax(UiSupport.cell(directoryModel, row, 14));
			storeFacilityIfChanged(directoryModel, row, 15, facility);
			storeValueIfChanged(directoryModel, row, 16, distanceMiles(facility));
			storeValueIfChanged(directoryModel, row, 17, durationMinutes(facility));
			facilities.add(facility);
		}
		directory.setFacilities(facilities);
	}

	/**
	 * Saves accepted editable rows as independent snapshots.
	 *
	 * @param plan canine plan.
	 */
	private void saveSelection(CanineMedicalPlan plan) {
		List<VetFacility> facilities = new ArrayList<>();
		for (int row = 0; row < selectionModel.getRowCount(); row++) {
			VetFacility facility = record(selectionModel.getValueAt(row, 13));
			facility.setName(UiSupport.cell(selectionModel, row, 0));
			facility.setTown(UiSupport.cell(selectionModel, row, 1));
			facility.setState(UiSupport.cell(selectionModel, row, 2));
			facility.setPostalCode(UiSupport.cell(selectionModel, row, 3));
			String previousAddress = geocodingAddress(facility);
			facility.setAddress(UiSupport.cell(selectionModel, row, 4));
			facility.setContactNumbers(contacts(UiSupport.cell(selectionModel, row, 5)));
			facility.setFax(UiSupport.cell(selectionModel, row, 6));
			facility.setAvailable24Hours(parseBoolean(UiSupport.cell(selectionModel, row, 7)));
			if (!previousAddress.equals(geocodingAddress(facility))) {
				facility.clearDistance();
				selectionModel.setValueAt("", row, 8);
				selectionModel.setValueAt("", row, 9);
				selectionModel.setValueAt("", row, 10);
			}
			facility.setCapabilities(UiSupport.cell(selectionModel, row, 11));
			storeFacilityIfChanged(selectionModel, row, 13, facility);
			facilities.add(facility);
		}
		plan.setSelectedFacilities(facilities);
	}

	/**
	 * Retains the detached facility snapshot when a flush has not changed its fields.
	 *
	 * @param model facility table model.
	 * @param row model row.
	 * @param column hidden snapshot column.
	 * @param facility committed facility values.
	 * @throws IllegalStateException when facility values cannot be compared.
	 */
	private static void storeFacilityIfChanged(DefaultTableModel model, int row, int column, VetFacility facility) {
		try {
			if (!java.util.Arrays.equals(UiRefreshState.serialize(model.getValueAt(row, column)),
					UiRefreshState.serialize(facility))) {
				model.setValueAt(facility.copy(), row, column);
			}
		} catch (IOException exception) {
			throw new IllegalStateException("Unable to compare facility values", exception);
		}
	}

	/**
	 * Updates derived table cells only when their displayed value differs.
	 *
	 * @param model facility table model.
	 * @param row model row.
	 * @param column derived value column.
	 * @param value intended value.
	 */
	private static void storeValueIfChanged(DefaultTableModel model, int row, int column, Object value) {
		if (!java.util.Objects.equals(model.getValueAt(row, column), value)) {
			model.setValueAt(value, row, column);
		}
	}

	/**
	 * Saves every structured canine transportation table row to the plan.
	 *
	 * @param plan canine medical plan.
	 */
	private void saveTransport(CanineMedicalPlan plan) {
		List<MedicalPlan.TransportService> services = new ArrayList<>();
		for (int row = 0; row < transportModel.getRowCount(); row++) {
			MedicalPlan.TransportService service = new MedicalPlan.TransportService(transportRecordId(row));
			service.setService(UiSupport.cell(transportModel, row, 0));
			service.setLocation(UiSupport.cell(transportModel, row, 1));
			service.setContactNumbers(UiSupport.cell(transportModel, row, 2));
			service.setFrequency(UiSupport.cell(transportModel, row, 3));
			service.setAirOrGround(UiSupport.cell(transportModel, row, 4));
			service.setLevelOfService(UiSupport.cell(transportModel, row, 5));
			services.add(service);
		}
		plan.setTransportServiceEntries(services);
	}

	/**
	 * Creates one editable table row from a structured transport service.
	 *
	 * @param service source transport service.
	 * @return row cells.
	 */
	private Object[] transportRow(MedicalPlan.TransportService service) {
		return new Object[] {service.getService(), service.getLocation(), service.getContactNumbers(),
				service.getFrequency(), service.getAirOrGround(), service.getLevelOfService(), service.getId()};
	}

	/**
	 * Returns the transport row UUID, assigning one for an uninitialized new row.
	 *
	 * @param row model row index.
	 * @return stable transport record UUID.
	 */
	private String transportRecordId(int row) {
		int column = transportModel.getColumnCount() - 1;
		Object value = transportModel.getValueAt(row, column);
		if (value == null || value.toString().isBlank()) {
			value = UUID.randomUUID().toString();
			transportModel.setValueAt(value, row, column);
		}
		return value.toString();
	}

	/**
	 * Builds one editable regional table row.
	 *
	 * @param facility source facility.
	 * @return all display cells plus the source record.
	 */
	private Object[] directoryRow(VetFacility facility) {
		return new Object[] {facility.getId(), facility.getName(), facility.getTown(), facility.getAddress(),
				String.join(";", facility.getContactNumbers()), availability(facility.getAvailable24Hours()),
				facility.getAvailabilityNotes(), facility.getCapabilities(),
				UiSupport.formatInstant(facility.getVerifiedAt()),
				value(facility.getLatitude()), value(facility.getLongitude()), facility.getSourceName(),
				facility.getState(), facility.getPostalCode(), facility.getFax(), facility.copy(),
				distanceMiles(facility), durationMinutes(facility)};
	}

	/**
	 * Builds one editable accepted-plan table row.
	 *
	 * @param facility source snapshot.
	 * @return display cells plus stable ID and record.
	 */
	private Object[] selectionRow(VetFacility facility) {
		return new Object[] {facility.getName(), facility.getTown(), facility.getState(), facility.getPostalCode(),
				facility.getAddress(), String.join("; ", facility.getContactNumbers()), facility.getFax(),
				availability(facility.getAvailable24Hours()), distanceMiles(facility), durationMinutes(facility),
				facility.getDistanceMethod(), facility.getCapabilities(), facility.getId(), facility.copy()};
	}

	/**
	 * Adds a local directory record.
	 */
	private void addFacility() {
		VetFacility facility = new VetFacility();
		loading = true;
		directoryModel.addRow(directoryRow(facility));
		loading = false;
		inputChanged(true);
	}

	/**
	 * Removes selected regional records after confirmation.
	 */
	private void removeDirectoryRows() {
		int[] selected = directoryTable.getSelectedRows();
		if (selected.length == 0) {
			return;
		}
		if (JOptionPane.showConfirmDialog(this,
				"Remove " + selected.length + " record(s) from this incident directory? The source files are unchanged.",
				"Remove regional records", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
			return;
		}
		removeDirectoryRows(selected);
	}

	/**
	 * Removes selected table rows after resolving any active editor before structural changes.
	 *
	 * @param selectedViewRows selected JTable view row indexes.
	 */
	void removeDirectoryRows(int[] selectedViewRows) {
		stopEditing(directoryTable);
		for (int index = selectedViewRows.length - 1; index >= 0; index--) {
			int viewRow = selectedViewRows[index];
			if (viewRow >= 0 && viewRow < directoryTable.getRowCount()) {
				directoryModel.removeRow(directoryTable.convertRowIndexToModel(viewRow));
			}
		}
	}

	/**
	 * Manually adds selected facilities as plan snapshots, including explicit exceptions.
	 */
	private void addSelectedFacilities() {
		if (!pushToModel()) {
			return;
		}
		int[] selected = directoryTable.getSelectedRows();
		if (selected.length == 0) {
			return;
		}
		int exceptions = 0;
		for (int viewRow : selected) {
			int row = directoryTable.convertRowIndexToModel(viewRow);
			VetFacility facility = record(directoryModel.getValueAt(row, 15));
			if (!Boolean.TRUE.equals(facility.getAvailable24Hours())) {
				exceptions++;
			}
		}
		if (exceptions > 0 && JOptionPane.showConfirmDialog(this,
				exceptions + " selected record(s) are not confirmed 24-hour facilities. Include with status shown?",
				"Confirm availability exception", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
			return;
		}
		for (int viewRow : selected) {
			int row = directoryTable.convertRowIndexToModel(viewRow);
			addSnapshot(record(directoryModel.getValueAt(row, 15)));
		}
	}

	/**
	 * Opens an editable details form for one regional directory entry.
	 *
	 * @param viewRow selected JTable view row.
	 */
	private void editFacilityDetails(int viewRow) {
		if (viewRow < 0 || viewRow >= directoryTable.getRowCount()) {
			return;
		}
		String facilityId = record(directoryModel.getValueAt(
				directoryTable.convertRowIndexToModel(viewRow), 15)).getId();
		if (!pushToModel()) {
			return;
		}
		int row = directoryModelRow(facilityId);
		if (row < 0 || row >= directoryModel.getRowCount()) {
			return;
		}
		JTextField name = new JTextField(UiSupport.cell(directoryModel, row, 1), 32);
		JTextField address = new JTextField(UiSupport.cell(directoryModel, row, 3), 32);
		JTextField town = new JTextField(UiSupport.cell(directoryModel, row, 2), 24);
		JTextField state = new JTextField(UiSupport.cell(directoryModel, row, 12), 8);
		JTextField postalCode = new JTextField(UiSupport.cell(directoryModel, row, 13), 10);
		JTextField contacts = new JTextField(UiSupport.cell(directoryModel, row, 4), 24);
		JTextField fax = new JTextField(UiSupport.cell(directoryModel, row, 14), 20);
		JComboBox<String> availability = new JComboBox<>(new String[] {"Yes", "No", UNKNOWN});
		availability.setSelectedItem(UiSupport.cell(directoryModel, row, 5));
		JTextArea availabilityNotes = new JTextArea(UiSupport.cell(directoryModel, row, 6), 3, 32);
		JTextArea capabilities = new JTextArea(UiSupport.cell(directoryModel, row, 7), 4, 32);
		JTextField verifiedAt = new JTextField(UiSupport.cell(directoryModel, row, 8), 24);
		JTextField source = new JTextField(UiSupport.cell(directoryModel, row, 11), 24);
		JPanel fields = new JPanel(new GridLayout(0, 2, 6, 4));
		addDetailField(fields, "Hospital name", name);
		addDetailField(fields, "Street address", address);
		addDetailField(fields, "City / town", town);
		addDetailField(fields, "State", state);
		addDetailField(fields, "ZIP / postal code", postalCode);
		addDetailField(fields, "Contact numbers (; separated)", contacts);
		addDetailField(fields, "Fax", fax);
		addDetailField(fields, "Confirmed 24-hour availability", availability);
		addDetailField(fields, "Availability notes", new JScrollPane(availabilityNotes));
		addDetailField(fields, "Capabilities / notes", new JScrollPane(capabilities));
		addDetailField(fields, "Verified at", verifiedAt);
		addDetailField(fields, "Source", source);
		JScrollPane content = new JScrollPane(fields);
		content.setPreferredSize(new java.awt.Dimension(720, 480));
		if (JOptionPane.showConfirmDialog(this, content, "Edit veterinary facility details",
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
			return;
		}
		loading = true;
		try {
			directoryModel.setValueAt(name.getText(), row, 1);
			directoryModel.setValueAt(town.getText(), row, 2);
			directoryModel.setValueAt(address.getText(), row, 3);
			directoryModel.setValueAt(contacts.getText(), row, 4);
			directoryModel.setValueAt(availability.getSelectedItem(), row, 5);
			directoryModel.setValueAt(availabilityNotes.getText(), row, 6);
			directoryModel.setValueAt(capabilities.getText(), row, 7);
			directoryModel.setValueAt(verifiedAt.getText(), row, 8);
			directoryModel.setValueAt(source.getText(), row, 11);
			directoryModel.setValueAt(state.getText(), row, 12);
			directoryModel.setValueAt(postalCode.getText(), row, 13);
			directoryModel.setValueAt(fax.getText(), row, 14);
		} finally {
			loading = false;
		}
		inputChanged(true);
	}

	/**
	 * Adds one labeled field to the veterinary details form.
	 *
	 * @param fields form panel.
	 * @param label field label.
	 * @param component editor component.
	 */
	private void addDetailField(JPanel fields, String label, java.awt.Component component) {
		fields.add(new JLabel(label));
		fields.add(component);
	}

	/**
	 * Adds one independent plan snapshot unless already present by stable ID.
	 *
	 * @param source source facility.
	 * @return true if a new plan snapshot was added.
	 */
	private boolean addSnapshot(VetFacility source) {
		String sourceId = source.getSourceFacilityId().isBlank() ? source.getId() : source.getSourceFacilityId();
		for (int row = 0; row < selectionModel.getRowCount(); row++) {
			VetFacility existing = record(selectionModel.getValueAt(row, 13));
			if (sourceId.equals(existing.getId()) || sourceId.equals(existing.getSourceFacilityId())) {
				return false;
			}
		}
		VetFacility snapshot = source.copy();
		IdentityMigration.remint(snapshot);
		snapshot.setSourceFacilityId(sourceId);
		selectionModel.addRow(selectionRow(snapshot));
		return true;
	}

	/**
	 * Adds unique facility snapshots and keeps all existing plan entries.
	 *
	 * @param facilities proposed facilities.
	 * @return number of new snapshots added.
	 */
	int addSnapshots(List<VetFacility> facilities) {
		int added = 0;
		for (VetFacility facility : facilities) {
			if (addSnapshot(facility)) {
				added++;
			}
		}
		return added;
	}

	/**
	 * Removes selected plan snapshots without touching regional records.
	 */
	private void removeSelectionRows() {
		int[] selected = selectionTable.getSelectedRows();
		for (int index = selected.length - 1; index >= 0; index--) {
			selectionModel.removeRow(selectionTable.convertRowIndexToModel(selected[index]));
		}
	}

	/**
	 * Moves one accepted facility within the shortlist.
	 *
	 * @param direction -1 to move up or 1 to move down.
	 */
	private void moveSelection(int direction) {
		int viewRow = selectionTable.getSelectedRow();
		if (viewRow < 0) {
			return;
		}
		int row = selectionTable.convertRowIndexToModel(viewRow);
		int target = row + direction;
		if (target < 0 || target >= selectionModel.getRowCount()) {
			return;
		}
		Object[] values = rowValues(selectionModel, row);
		selectionModel.removeRow(row);
		selectionModel.insertRow(target, values);
		selectionTable.setRowSelectionInterval(target, target);
	}

	/**
	 * Loads local regional files and presents the merge report before changing incident state.
	 */
	private void importFiles() {
		JFileChooser chooser = new JFileChooser(defaultDirectory.toFile());
		chooser.setMultiSelectionEnabled(true);
		chooser.setFileFilter(new FileNameExtensionFilter("Regional veterinarian files (*.json, *.csv)", "json", "csv"));
		if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		if (!pushToModel()) {
			return;
		}
		List<Path> files = java.util.Arrays.stream(chooser.getSelectedFiles()).map(java.io.File::toPath).toList();
		AppData incident = controller.getData();
		AppController.EditorCommitBinding operationBinding = controller.captureEditorCommitBinding();
		VetDirectory existing = copyDirectory(incident.getVetDirectory());
		startWorker(new SwingWorker<VetDirectoryFileService.ImportResult, Void>() {
			@Override
			protected VetDirectoryFileService.ImportResult doInBackground() {
				return fileService.importFiles(files, existing);
			}

			@Override
			protected void done() {
				try {
					VetDirectoryFileService.ImportResult result = get();
					if (!isCurrent(operationBinding, incident, -1) || !isActive(this)) {
						return;
					}
					String preview = "Imported records: " + result.directory().getFacilities().size()
							+ "\nDuplicates skipped: " + result.duplicateCount()
							+ "\nConflicting IDs retained with new IDs: " + result.conflicts().size()
							+ "\nParse errors: " + result.errors().size();
					if (!result.conflicts().isEmpty()) {
						preview += "\n\nConflicts:\n" + String.join("\n", result.conflicts());
					}
					if (!result.errors().isEmpty()) {
						preview += "\n\nErrors:\n" + String.join("\n", result.errors());
					}
					if (JOptionPane.showConfirmDialog(CanineMedicalPanel.this, preview,
							"Preview regional directory merge", JOptionPane.OK_CANCEL_OPTION)
							!= JOptionPane.OK_OPTION || !isCurrent(operationBinding, incident, -1)
									|| !isActive(this)) {
						return;
					}
					Map<String, VetDirectoryFileService.ConflictResolution> choices = new HashMap<>();
					for (VetDirectoryFileService.ConflictRecord conflict : result.conflictRecords()) {
						Object[] options = {"Keep both", "Replace existing", "Skip imported", "Cancel merge"};
						int choice = JOptionPane.showOptionDialog(CanineMedicalPanel.this,
								"An imported facility reuses an existing ID but has different details.\n"
										+ "Existing record: " + conflict.existingId() + "\nImported record: "
										+ conflict.importedName() + " (" + conflict.sourceName() + ")\n"
										+ "Choose explicitly; Keep both retains both complete records.",
								"Resolve regional record conflict", JOptionPane.DEFAULT_OPTION,
								JOptionPane.WARNING_MESSAGE, null, options, options[0]);
						if (choice < 0 || choice == 3) {
							return;
						}
						VetDirectoryFileService.ConflictResolution resolution = switch (choice) {
							case 1 -> VetDirectoryFileService.ConflictResolution.REPLACE_EXISTING;
							case 2 -> VetDirectoryFileService.ConflictResolution.SKIP_IMPORTED;
							default -> VetDirectoryFileService.ConflictResolution.KEEP_BOTH;
						};
						choices.put(conflict.importedId(), resolution);
					}
					if (isCurrent(operationBinding, incident, -1) && isActive(this)) {
						incident.setVetDirectory(fileService.resolveConflicts(result, choices));
						controller.markDirty();
						refreshFromModel();
					}
				} catch (CancellationException exception) {
					status.setText("Directory import cancelled.");
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException exception) {
					showFileError(exception.getCause());
				} finally {
					finishWorker(this);
				}
			}
		});
	}

	/**
	 * Explicitly exports the current incident directory after overwrite confirmation.
	 */
	private void exportDirectory() {
		if (!pushToModel()) {
			return;
		}
		JFileChooser chooser = new JFileChooser(defaultDirectory.toFile());
		chooser.setFileFilter(new FileNameExtensionFilter("JSON regional directory (*.json)", "json"));
		chooser.addChoosableFileFilter(new FileNameExtensionFilter("CSV regional directory (*.csv)", "csv"));
		if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		Path target = chooser.getSelectedFile().toPath();
		boolean overwrite = false;
		if (java.nio.file.Files.exists(target)) {
			if (JOptionPane.showConfirmDialog(this, "Replace " + target.getFileName() + "?",
					"Confirm overwrite", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
				return;
			}
			overwrite = true;
		}
		boolean replaceExisting = overwrite;
		VetDirectory snapshot = copyDirectory(controller.getData().getVetDirectory());
		startWorker(new SwingWorker<Boolean, Void>() {
			@Override
			protected Boolean doInBackground() throws IOException {
				return fileService.save(target, snapshot, replaceExisting);
			}

			@Override
			protected void done() {
				try {
					if (get()) {
						status.setText("Regional directory explicitly saved to " + target.getFileName());
					}
				} catch (CancellationException exception) {
					status.setText("Directory export cancelled.");
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException exception) {
					showFileError(exception.getCause());
				} finally {
					finishWorker(this);
				}
			}
		});
	}

	/**
	 * Imports ambulance rows from the human medical plan without assuming canine capability.
	 */
	private void copyMedicalAmbulanceServices() {
		if (!pushToModel()) {
			return;
		}
		int added = addAmbulanceServicesFromMedicalPlan();
		if (added > 0) {
			if (!pushToModel()) {
				return;
			}
			controller.markDirty();
			status.setText(added + " ambulance service(s) copied. Confirm canine transport capability.");
		} else {
			status.setText("No new ambulance services found in the human Medical Plan.");
		}
	}

	/**
	 * Copies unique ambulance records from the incident's human medical plan.
	 *
	 * @return number of new canine transport rows.
	 */
	int addAmbulanceServicesFromMedicalPlan() {
		List<MedicalPlan.TransportService> ambulanceServices = controller.getData().getMedicalPlan()
				.getTransportServices().stream()
				.filter(service -> service != null
						&& service.getService().toLowerCase(java.util.Locale.ROOT).contains("ambulance"))
				.toList();
		int added = 0;
		loading = true;
		try {
			for (MedicalPlan.TransportService source : ambulanceServices) {
				if (!hasTransportService(source)) {
					transportModel.addRow(transportRow(copyTransportService(source)));
					added++;
				}
			}
		} finally {
			loading = false;
		}
		return added;
	}

	/**
	 * Opens and merges a separate structured transport CSV into the canine plan.
	 */
	private void importTransportCsv() {
		JFileChooser chooser = new JFileChooser(defaultDirectory.toFile());
		chooser.setFileFilter(new FileNameExtensionFilter("Canine transport services (*.csv)", "csv"));
		if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		if (!pushToModel()) {
			return;
		}
		try {
			int added = appendTransportServices(fileService.importTransportCsv(chooser.getSelectedFile().toPath()));
			if (!pushToModel()) {
				return;
			}
			controller.markDirty();
			status.setText(added + " transport service(s) imported.");
		} catch (IOException | IllegalArgumentException exception) {
			showFileError(exception);
		}
	}

	/**
	 * Appends imported transport records without duplicating existing service details.
	 *
	 * @param services imported structured records.
	 * @return number of new rows appended.
	 */
	int appendTransportServices(List<MedicalPlan.TransportService> services) {
		int added = 0;
		loading = true;
		try {
			for (MedicalPlan.TransportService service : services) {
				if (service != null && !hasTransportService(service)) {
					transportModel.addRow(transportRow(copyTransportService(service)));
					added++;
				}
			}
		} finally {
			loading = false;
		}
		return added;
	}

	/**
	 * Explicitly exports structured canine transportation services to CSV.
	 */
	private void exportTransportCsv() {
		if (!pushToModel()) {
			return;
		}
		JFileChooser chooser = new JFileChooser(defaultDirectory.toFile());
		chooser.setFileFilter(new FileNameExtensionFilter("Canine transport services (*.csv)", "csv"));
		if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		Path target = chooser.getSelectedFile().toPath();
		boolean overwrite = false;
		if (java.nio.file.Files.exists(target)) {
			if (JOptionPane.showConfirmDialog(this, "Replace " + target.getFileName() + "?",
					"Confirm overwrite", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
				return;
			}
			overwrite = true;
		}
		try {
			fileService.saveTransportCsv(target, controller.getData().getCanineMedicalPlan()
					.getTransportServiceEntries(), overwrite);
			status.setText("Canine transport services explicitly saved to " + target.getFileName());
		} catch (IOException exception) {
			showFileError(exception);
		}
	}

	/**
	 * Removes selected transport table rows after committing any active cell edit.
	 */
	private void removeTransportRows() {
		stopEditing(transportTable);
		int[] selected = transportTable.getSelectedRows();
		for (int index = selected.length - 1; index >= 0; index--) {
			transportModel.removeRow(transportTable.convertRowIndexToModel(selected[index]));
		}
	}

	/**
	 * Checks whether all displayed fields of a transport entry already exist in the editor.
	 *
	 * @param candidate transport entry to compare.
	 * @return true when an equivalent row exists.
	 */
	private boolean hasTransportService(MedicalPlan.TransportService candidate) {
		for (int row = 0; row < transportModel.getRowCount(); row++) {
			if (sameText(UiSupport.cell(transportModel, row, 0), candidate.getService())
					&& sameText(UiSupport.cell(transportModel, row, 1), candidate.getLocation())
					&& sameText(UiSupport.cell(transportModel, row, 2), candidate.getContactNumbers())
					&& sameText(UiSupport.cell(transportModel, row, 3), candidate.getFrequency())
					&& sameText(UiSupport.cell(transportModel, row, 4), candidate.getAirOrGround())
					&& sameText(UiSupport.cell(transportModel, row, 5), candidate.getLevelOfService())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Compares editable service text without case or surrounding whitespace differences.
	 *
	 * @param first first text value.
	 * @param second second text value.
	 * @return true when normalized values match.
	 */
	private boolean sameText(String first, String second) {
		return first.trim().equalsIgnoreCase(second == null ? "" : second.trim());
	}

	/**
	 * Copies all human medical transport fields into an independent record.
	 *
	 * @param source source human transport record.
	 * @return independent transport service.
	 */
	private MedicalPlan.TransportService copyTransportService(MedicalPlan.TransportService source) {
		MedicalPlan.TransportService copy = new MedicalPlan.TransportService();
		copy.setService(source.getService());
		copy.setLocation(source.getLocation());
		copy.setContactNumbers(source.getContactNumbers());
		copy.setFrequency(source.getFrequency());
		copy.setAirOrGround(source.getAirOrGround());
		copy.setLevelOfService(source.getLevelOfService());
		return copy;
	}

	/**
	 * Geocodes the staging/base address off the EDT and asks the operator to confirm a candidate.
	 */
	private void geocodeBase() {
		if (!pushToModel()) {
			return;
		}
		AppData incident = controller.getData();
		String address = incident.getStagingLocation().getAddress();
		long baseGeneration = incident.getStagingLocation().getGeneration();
		AppController.EditorCommitBinding operationBinding = controller.captureEditorCommitBinding();
		startWorker(new SwingWorker<List<AddressGeocoder.Candidate>, Void>() {
			@Override
			protected List<AddressGeocoder.Candidate> doInBackground() throws Exception {
				return geocoder.geocode(address);
			}

			@Override
			protected void done() {
				try {
					List<AddressGeocoder.Candidate> candidates = get();
					if (!isCurrent(operationBinding, incident, baseGeneration) || !isActive(this)) {
						return;
					}
					AddressGeocoder.Candidate candidate = confirmCandidate(candidates);
					if (candidate != null) {
						incident.getStagingLocation().setResolution(candidate.label(), candidate.point().latitude(),
								candidate.point().longitude(), "openrouteservice-geocoder",
								"Operator-confirmed candidate; confidence " + candidate.confidence(),
								UtcTimestamp.nowInstant());
						CanineMedicalFacilityTools.syncLinkedLocation(incident);
						controller.markDirty();
						refreshFromModel();
						status.setText("Confirmed base coordinates from ORS geocoding.");
					}
				} catch (CancellationException exception) {
					status.setText("Geocoding request cancelled.");
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException exception) {
					showProviderError(exception.getCause());
				} finally {
					finishWorker(this);
				}
			}
		});
	}

	/**
	 * Geocodes selected facilities without coordinates and confirms each result on the EDT.
	 */
	private void geocodeSelectedVet() {
		if (!pushToModel()) {
			return;
		}
		int[] selectedRows = directoryTable.getSelectedRows();
		if (selectedRows.length == 0) {
			return;
		}
		AppData incident = controller.getData();
		AppController.EditorCommitBinding operationBinding = controller.captureEditorCommitBinding();
		List<FacilityAddress> addresses = new ArrayList<>();
		for (int viewRow : selectedRows) {
			int row = directoryTable.convertRowIndexToModel(viewRow);
			VetFacility facility = record(directoryModel.getValueAt(row, 15));
			String address = geocodingAddress(facility);
			if (!address.isBlank() && !hasValidCoordinates(facility)) {
				addresses.add(new FacilityAddress(facility.getId(), address));
			}
		}
		if (addresses.isEmpty()) {
			status.setText("Select at least one facility with an address and no coordinates.");
			return;
		}
		long baseGeneration = incident.getStagingLocation().getGeneration();
		startWorker(new SwingWorker<List<FacilityGeocodeResult>, Void>() {
			@Override
			protected List<FacilityGeocodeResult> doInBackground() throws Exception {
				List<FacilityGeocodeResult> results = new ArrayList<>();
				for (FacilityAddress address : addresses) {
					if (isCancelled() || Thread.currentThread().isInterrupted()) {
						throw new InterruptedException("Geocoding cancelled");
					}
					try {
						results.add(new FacilityGeocodeResult(address,
								geocoder.geocode(address.fullAddress()), ""));
					} catch (IOException exception) {
						results.add(new FacilityGeocodeResult(address, List.of(), "Lookup failed"));
					}
				}
				return results;
			}

			@Override
			protected void done() {
				try {
					List<FacilityGeocodeResult> results = get();
					if (!isCurrent(operationBinding, incident, baseGeneration) || !isActive(this)) {
						return;
					}
					AppController.EditorCommitBinding currentBinding = operationBinding;
					int confirmed = 0;
					int failed = 0;
					for (FacilityGeocodeResult result : results) {
						if (!result.error().isBlank()) {
							failed++;
							continue;
						}
						AddressGeocoder.Candidate candidate = confirmCandidate(result.candidates());
						if (candidate != null && applyGeocodedVetCandidate(currentBinding, incident,
								result.address().facilityId(), result.address().fullAddress(), candidate)) {
							confirmed++;
							currentBinding = controller.captureEditorCommitBinding();
						}
					}
					status.setText("Confirmed coordinates for " + confirmed + " of " + results.size()
							+ " selected facilities." + (failed == 0 ? "" : " " + failed + " lookups failed."));
				} catch (CancellationException exception) {
					status.setText("Geocoding request cancelled.");
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException exception) {
					showProviderError(exception.getCause());
				} finally {
					finishWorker(this);
				}
			}
		});
	}

	/**
	 * Applies a confirmed candidate only when the facility still has the queried full address.
	 *
	 * @param incident incident captured by the geocoding request.
	 * @param facilityId stable directory facility identifier.
	 * @param requestedAddress complete address sent to the geocoder.
	 * @param candidate operator-confirmed geocoding candidate.
	 * @return true when the candidate was applied to the current incident.
	 */
	boolean applyGeocodedVetCandidate(AppData incident, String facilityId, String requestedAddress,
			AddressGeocoder.Candidate candidate) {
		return applyGeocodedVetCandidate(controller.captureEditorCommitBinding(), incident, facilityId,
				requestedAddress, candidate);
	}

	/**
	 * Applies a geocoding result only when its operation binding is still current.
	 *
	 * @param binding binding captured when the request began.
	 * @param incident incident that owns the requested facility.
	 * @param facilityId stable facility identifier.
	 * @param requestedAddress requested full address.
	 * @param candidate operator-confirmed result.
	 * @return true when the current facility was updated.
	 */
	private boolean applyGeocodedVetCandidate(AppController.EditorCommitBinding binding, AppData incident,
			String facilityId, String requestedAddress, AddressGeocoder.Candidate candidate) {
		if (!isCurrent(binding, incident, -1)) {
			return false;
		}
		VetFacility current = CanineMedicalFacilityTools.findDirectoryFacility(incident, facilityId);
		if (current == null || !geocodingAddress(current).equals(requestedAddress)) {
			return false;
		}
		if (!controller.commitEditorIfCurrent(binding, AppController.LinkSource.NONE,
				() -> current.setCoordinates(candidate.point().latitude(), candidate.point().longitude(),
						"openrouteservice-geocoder", "Operator-confirmed: " + candidate.label()))) {
			return false;
		}
		refreshFromModel();
		return true;
	}

	/**
	 * Captures the facility identity and full address for a geocoding request.
	 *
	 * @param facilityId stable incident-directory identifier.
	 * @param fullAddress complete address query.
	 */
	private record FacilityAddress(String facilityId, String fullAddress) {
	}

	/**
	 * Stores geocoding results or a sanitized failure for one selected directory row.
	 *
	 * @param address captured facility identity and query.
	 * @param candidates provider-ordered candidates.
	 * @param error sanitized failure summary, or blank on success.
	 */
	private record FacilityGeocodeResult(FacilityAddress address, List<AddressGeocoder.Candidate> candidates,
			String error) {
	}

	/**
	 * Requests all eligible road routes without straight-line prefiltering.
	 */
	private void calculateRoutes() {
		if (!pushToModel()) {
			return;
		}
		AppData incident = controller.getData();
		AppController.EditorCommitBinding operationBinding = controller.captureEditorCommitBinding();
		StagingLocation base = copyStaging(incident.getStagingLocation());
		long baseGeneration = base.getGeneration();
		VetDirectory snapshot = copyDirectory(incident.getVetDirectory());
		int limit = integer(shortlistLimit.getText(), VetShortlistSelector.DEFAULT_LIMIT);
		startWorker(new SwingWorker<RouteWorkResult, Void>() {
			@Override
			protected RouteWorkResult doInBackground() throws Exception {
				VetRoutingService.CalculationReport report =
						CanineMedicalFacilityTools.calculateRoutes(routeProvider, base, snapshot, false);
				return new RouteWorkResult(snapshot, report, limit);
			}

			@Override
			protected void done() {
				try {
					RouteWorkResult result = get();
					if (!isCurrent(operationBinding, incident, baseGeneration) || !isActive(this)) {
						status.setText("Discarded stale route results; incident/base/directory changed.");
						return;
					}
					mergeRouteResults(incident, result.directory(), baseGeneration);
					controller.markDirty();
					refreshFromModel();
					status.setText("Road routes calculated: " + result.report().calculated() + "; cached: "
							+ result.report().cached() + "; skipped: "
							+ result.report().skipped() + ". " + String.join(" ", result.report().warnings()));
				} catch (CancellationException exception) {
					status.setText("Route calculation cancelled.");
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
				} catch (ExecutionException exception) {
					showProviderError(exception.getCause());
				} finally {
					finishWorker(this);
				}
			}
		});
	}

	/**
	 * Shows a proposal and replaces the existing accepted snapshots only after confirmation.
	 */
	private void previewSelection() {
		if (!pushToModel()) {
			return;
		}
		AppData data = controller.getData();
		List<VetFacility> proposal = CanineMedicalFacilityTools.proposeFacilities(data,
				integer(shortlistLimit.getText(), VetShortlistSelector.DEFAULT_LIMIT));
		if (proposal.isEmpty()) {
			JOptionPane.showMessageDialog(this,
					"No current ORS driving results for facilities. Resolve locations and calculate routes first.",
					"No route proposal", JOptionPane.INFORMATION_MESSAGE);
			return;
		}
		DefaultTableModel preview = new DefaultTableModel(
				new String[] {"Name", "Town", "Address", "24 Hours", "Road distance (mi)", "Drive time (min)"}, 0);
		for (VetFacility facility : proposal) {
			preview.addRow(new Object[] {facility.getName(), facility.getTown(), facility.getAddress(),
					availability(facility.getAvailable24Hours()), distanceMiles(facility),
					durationMinutes(facility)});
		}
		JTable previewTable = new JTable(preview);
		previewTable.setSelectionMode(javax.swing.ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		JOptionPane pane = new JOptionPane(new JScrollPane(previewTable), JOptionPane.PLAIN_MESSAGE,
				JOptionPane.DEFAULT_OPTION);
		JButton addSelected = new JButton("Add selected to plan");
		JButton addAll = new JButton("Add all to plan");
		JButton cancel = new JButton("Cancel");
		addSelected.addActionListener(event -> pane.setValue(0));
		addAll.addActionListener(event -> pane.setValue(1));
		cancel.addActionListener(event -> pane.setValue(2));
		pane.setOptions(new Object[] {addSelected, addAll, cancel});
		pane.setInitialValue(addSelected);
		TableActions.enableOnSelection(previewTable, addSelected);
		TableActions.installContextMenu(previewTable, addSelected);
		javax.swing.JDialog dialog = pane.createDialog(this, "Review nearest road routes");
		dialog.setVisible(true);
		dialog.dispose();
		int choice = pane.getValue() instanceof Integer value ? value : -1;
		if (choice < 0 || choice == 2) {
			return;
		}
		List<VetFacility> additions = new ArrayList<>();
		if (choice == 1) {
			additions.addAll(proposal);
		} else {
			for (int viewRow : previewTable.getSelectedRows()) {
				additions.add(proposal.get(viewRow));
			}
			if (additions.isEmpty()) {
				JOptionPane.showMessageDialog(this, "Select one or more facilities, or choose Add all to plan.",
						"No facilities selected", JOptionPane.INFORMATION_MESSAGE);
				return;
			}
		}
		int added = addSnapshots(additions);
		if (!pushToModel()) {
			return;
		}
		controller.markDirty();
		status.setText("Added " + added + " facility/facilities; existing plan entries and duplicates were preserved.");
	}

	/**
	 * Lets the operator record the staging/base location as a new incident location or update an
	 * existing one with its address and coordinates.
	 */
	private void saveBaseAsIncidentLocation() {
		if (!pushToModel()) {
			return;
		}
		AppData data = controller.getData();
		JRadioButton createNew = new JRadioButton("Create a new incident location", true);
		JRadioButton updateExisting = new JRadioButton("Update an existing incident location:");
		javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
		group.add(createNew);
		group.add(updateExisting);
		JComboBox<RoutingBaseChoice> existing = new JComboBox<>();
		for (IncidentLocation location : data.getIncidentLocations()) {
			if (location != null) {
				String name = location.getName().isBlank() ? location.getType() : location.getName();
				existing.addItem(new RoutingBaseChoice(location.getId(), location.getType() + " — " + name, name,
						location.getAddress()));
			}
		}
		updateExisting.setEnabled(existing.getItemCount() > 0);
		existing.setEnabled(existing.getItemCount() > 0);
		String linked = data.getCanineRoutingBaseLocationId();
		for (int index = 0; index < existing.getItemCount(); index++) {
			if (existing.getItemAt(index).locationId().equals(linked)) {
				existing.setSelectedIndex(index);
				updateExisting.setSelected(true);
			}
		}
		JPanel form = new JPanel(new GridLayout(0, 1, 4, 4));
		form.add(new JLabel("Record \"" + stagingLabel.getText() + "\" (" + stagingAddress.getText()
				+ ") and its coordinates as an incident location."));
		form.add(createNew);
		form.add(updateExisting);
		form.add(existing);
		if (JOptionPane.showConfirmDialog(this, form, "Save as incident location", JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
			return;
		}
		String targetId = updateExisting.isSelected() && existing.getSelectedItem() instanceof RoutingBaseChoice choice
				? choice.locationId()
				: "";
		IncidentLocation saved = CanineMedicalFacilityTools.saveStagingAsIncidentLocation(data, targetId);
		controller.markDirty();
		refreshFromModel();
		status.setText("Saved the base as incident location \"" + saved.getName() + "\".");
	}

	/**
	 * Saves validated manually entered base coordinates.
	 */
	private void setManualBaseCoordinates() {
		if (!pushToModel()) {
			return;
		}
		Double latitude = coordinate(stagingLatitude.getText(), -90, 90);
		Double longitude = coordinate(stagingLongitude.getText(), -180, 180);
		if (latitude == null || longitude == null) {
			status.setText("Enter valid finite latitude and longitude values.");
			return;
		}
		controller.getData().getStagingLocation().setResolution(stagingAddress.getText(), latitude, longitude,
				"manual", "Operator-entered coordinates", UtcTimestamp.nowInstant());
		CanineMedicalFacilityTools.syncLinkedLocation(controller.getData());
		controller.markDirty();
		refreshFromModel();
	}

	/**
	 * Requests the operator to select a geocoding candidate.
	 *
	 * @param candidates ordered geocoding candidates.
	 * @return selected candidate, or null when no match/cancel.
	 */
	private AddressGeocoder.Candidate confirmCandidate(List<AddressGeocoder.Candidate> candidates) {
		if (candidates.isEmpty()) {
			JOptionPane.showMessageDialog(this, "No address candidates were returned.", "Geocoding",
					JOptionPane.INFORMATION_MESSAGE);
			return null;
		}
		Object selected = JOptionPane.showInputDialog(this, "Confirm the resolved location:",
				"Choose geocoding result", JOptionPane.QUESTION_MESSAGE, null,
				candidates.toArray(), candidates.get(0));
		return selected instanceof AddressGeocoder.Candidate candidate ? candidate : null;
	}

	/**
	 * Combines separately stored address fields into a complete geocoder query.
	 *
	 * @param facility veterinary facility.
	 * @return street, city, state, and postal code query.
	 */
	private String geocodingAddress(VetFacility facility) {
		return java.util.stream.Stream.of(facility.getAddress(), facility.getTown(), facility.getState(),
				facility.getPostalCode()).filter(value -> value != null && !value.isBlank())
				.collect(java.util.stream.Collectors.joining(", "));
	}

	/**
	 * Starts one background worker and shows cancellable progress.
	 *
	 * @param worker background task.
	 */
	private void startWorker(SwingWorker<?, ?> worker) {
		cancelWorker();
		activeWorker = worker;
		progress.setVisible(true);
		cancelRequest.setVisible(true);
		status.setText("Working with the selected address/route provider.");
		refreshWorkflowControls();
		worker.execute();
	}

	/**
	 * Cancels any running address or route request.
	 */
	private void cancelWorker() {
		if (activeWorker != null && !activeWorker.isDone()) {
			activeWorker.cancel(true);
		}
		activeWorker = null;
		progress.setVisible(false);
		cancelRequest.setVisible(false);
		refreshWorkflowControls();
	}

	/**
	 * Hides the progress indicator after a worker completes.
	 */
	private void finishWorker(SwingWorker<?, ?> worker) {
		if (activeWorker == worker) {
			activeWorker = null;
			progress.setVisible(false);
			cancelRequest.setVisible(false);
			refreshWorkflowControls();
		}
	}

	/**
	 * Checks that an asynchronous worker remains the active request.
	 *
	 * @param worker request to check.
	 * @return true when the worker has not been superseded or cancelled.
	 */
	private boolean isActive(SwingWorker<?, ?> worker) {
		return activeWorker == worker && !worker.isCancelled();
	}

	/**
	 * Checks that asynchronous results still belong to the same incident and base.
	 *
	 * @param incident captured incident object.
	 * @param baseGeneration captured base generation.
	 * @return true when the response may be applied.
	 */
	private boolean isCurrent(AppController.EditorCommitBinding binding, AppData incident, long baseGeneration) {
		return controller.getData() == incident
				&& controller.isCurrent(binding.incidentBinding())
				&& controller.captureEditorCommitBinding().revision() == binding.revision()
				&& (baseGeneration < 0 || incident.getStagingLocation().getGeneration() == baseGeneration);
	}

	/**
	 * Copies a directory for background route calculation.
	 *
	 * @param source current incident directory.
	 * @return independent route snapshot.
	 */
	private VetDirectory copyDirectory(VetDirectory source) {
		VetDirectory copy = new VetDirectory();
		for (VetFacility facility : source.getFacilities()) {
			copy.getFacilities().add(facility.copy());
		}
		for (VetDirectory.Source metadata : source.getSources()) {
			VetDirectory.Source item = new VetDirectory.Source();
			item.setName(metadata.getName());
			item.setFormat(metadata.getFormat());
			item.setImportedAt(metadata.getImportedAt());
			copy.getSources().add(item);
		}
		return copy;
	}

	/**
	 * Copies the base fields and current generation into a request snapshot.
	 *
	 * @param source current base.
	 * @return immutable-in-practice location snapshot.
	 */
	private StagingLocation copyStaging(StagingLocation source) {
		return source.copy();
	}

	/**
	 * Copies route results to matching unchanged directory entries only.
	 *
	 * @param incident captured incident.
	 * @param routedDirectory worker result.
	 * @param baseGeneration staging generation.
	 */
	private void mergeRouteResults(AppData incident, VetDirectory routedDirectory, long baseGeneration) {
		for (VetFacility routed : routedDirectory.getFacilities()) {
			VetFacility current = CanineMedicalFacilityTools.findDirectoryFacility(incident, routed.getId());
			if (current != null && current.getAddress().equals(routed.getAddress())
					&& routed.hasCurrentDistance(baseGeneration)) {
				current.setDistance(routed.getDistanceMeters(), routed.getDurationSeconds(),
						routed.getDistanceMethod(), routed.getDistanceProvenance(), routed.getCalculatedAt(),
						baseGeneration);
			}
		}
	}

	/**
	 * Displays only sanitized provider errors.
	 *
	 * @param failure worker error.
	 */
	private void showProviderError(Throwable failure) {
		String message = failure instanceof IOException ? failure.getMessage() : "Provider request failed";
		status.setText(message);
		JOptionPane.showMessageDialog(this, message, "Location service", JOptionPane.WARNING_MESSAGE);
	}

	/**
	 * Displays a local regional-file error without changing incident state.
	 *
	 * @param failure file-service failure.
	 */
	private void showFileError(Throwable failure) {
		String message = failure == null || failure.getMessage() == null
				? "Regional directory file operation failed" : failure.getMessage();
		status.setText(message);
		JOptionPane.showMessageDialog(this, message, "Regional directory", JOptionPane.WARNING_MESSAGE);
	}

	/**
	 * Parses a preparation time without clearing the previous model value on invalid input.
	 *
	 * @param plan canine plan.
	 */
	private void setPreparedAt(CanineMedicalPlan plan) {
		if (preparedAt.getText().isBlank()) {
			plan.setPreparedAt(null);
			return;
		}
		try {
			plan.setPreparedAt(UiSupport.parseIsoDateTime(preparedAt.getText().trim()));
		} catch (RuntimeException exception) {
			status.setText("Preparation date/time must use yyyy-MM-ddTHH:mm.");
		}
	}

	/**
	 * Commits an active cell editor before model replacement, retaining rejected input.
	 *
	 * @param table table to flush.
	 */
	private void stopEditing(JTable table) {
		UiSupport.commitTableEdits(table);
	}

	/**
	 * Returns a snapshot object from a hidden table column.
	 *
	 * @param value stored object.
	 * @return independent facility.
	 */
	private static VetFacility record(Object value) {
		return value instanceof VetFacility facility ? facility.copy() : new VetFacility();
	}

	/**
	 * Serializes one table row for manual reordering.
	 *
	 * @param model source table model.
	 * @param row row index.
	 * @return row cell values.
	 */
	private static Object[] rowValues(DefaultTableModel model, int row) {
		Object[] values = new Object[model.getColumnCount()];
		for (int column = 0; column < values.length; column++) {
			values[column] = model.getValueAt(row, column);
		}
		return values;
	}

	/**
	 * Parses semicolon-separated contacts.
	 *
	 * @param value contact cell.
	 * @return individual contact values.
	 */
	private static List<String> contacts(String value) {
		return java.util.Arrays.stream(value.split(";")).map(String::trim).filter(item -> !item.isBlank()).toList();
	}

	/**
	 * Parses one optional geographic coordinate.
	 *
	 * @param value source text.
	 * @param minimum geographic minimum.
	 * @param maximum geographic maximum.
	 * @return valid coordinate or null.
	 */
	private static Double coordinate(String value, double minimum, double maximum) {
		try {
			double coordinate = Double.parseDouble(value.trim());
			return Double.isFinite(coordinate) && coordinate >= minimum && coordinate <= maximum ? coordinate : null;
		} catch (RuntimeException exception) {
			return null;
		}
	}

	/**
	 * Parses the explicit three-state availability value.
	 *
	 * @param value table text.
	 * @return nullable availability.
	 */
	private static Boolean parseBoolean(String value) {
		if ("yes".equalsIgnoreCase(value)) {
			return true;
		}
		if ("no".equalsIgnoreCase(value)) {
			return false;
		}
		return null;
	}

	/**
	 * Formats nullable availability without implying unknown is verified.
	 *
	 * @param value availability.
	 * @return Yes, No, or Unknown.
	 */
	private static String availability(Boolean value) {
		return CanineMedicalFacilityTools.availabilityLabel(value);
	}

	/**
	 * Formats a missing numeric value as blank.
	 *
	 * @param value number.
	 * @return number text.
	 */
	private static String value(Double value) {
		return value == null ? "" : value.toString();
	}

	/**
	 * Formats a road distance in miles.
	 *
	 * @param facility route record.
	 * @return miles to one decimal place, or blank when unavailable.
	 */
	private static String distanceMiles(VetFacility facility) {
		return CanineMedicalFacilityTools.distanceValue(facility);
	}

	/**
	 * Formats a provider-supplied route duration in minutes.
	 *
	 * @param facility route record.
	 * @return minutes to one decimal place, or blank when unavailable.
	 */
	private static String durationMinutes(VetFacility facility) {
		return CanineMedicalFacilityTools.durationValue(facility);
	}

	/**
	 * Converts a sortable display value to a number, placing unavailable values last.
	 *
	 * @param value displayed numeric value.
	 * @return parsed number or NaN when blank/invalid.
	 */
	private static double sortValue(Object value) {
		try {
			return Double.parseDouble(String.valueOf(value));
		} catch (NumberFormatException exception) {
			return Double.NaN;
		}
	}

	/**
	 * Parses a positive closest-N count with the documented default.
	 *
	 * @param value user text.
	 * @param defaultValue default count.
	 * @return positive limit.
	 */
	private static int integer(String value, int defaultValue) {
		try {
			int number = Integer.parseInt(value.trim());
			return number > 0 ? number : defaultValue;
		} catch (RuntimeException exception) {
			return defaultValue;
		}
	}

	/**
	 * One worker result retaining the full copied directory.
	 *
	 * @param directory directory containing calculated routes.
	 * @param report partial route status.
	 * @param limit requested shortlist limit.
	 */
	private record RouteWorkResult(VetDirectory directory, VetRoutingService.CalculationReport report, int limit) {
	}
}
