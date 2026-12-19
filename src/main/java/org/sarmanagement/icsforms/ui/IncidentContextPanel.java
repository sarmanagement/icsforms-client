/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.IncidentContext;
import org.sarmanagement.icsforms.model.IncidentLocation;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.time.LocalDateTime;
import org.sarmanagement.icsforms.model.UtcTimestamp;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.ArrayList;

/**
 * Global editor for incident metadata shared by ICS 202, ICS 204, and SAR
 * scaffolding.
 *
 * <p>
 * In addition to the editable fields, this panel shows read-only status
 * information: the incident store location, the current IAP phase, and a table of
 * past operational periods (each with start/end date-times and the incident
 * commander names recorded at that time).
 * </p>
 */
public class IncidentContextPanel extends JPanel {
	private static final String[] POSITION_PRESETS = {"", "Incident Commander", "Unified Command", "Safety Officer",
			"Operations Section Chief", "Planning Section Chief", "Logistics Section Chief",
			"Finance / Admin Section Chief", "Documentation Unit Leader"};
	private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	private final AppController controller;
	private final EditorCommitGuard editorCommitGuard;

	// Read-only status labels (refreshed from model)
	private final JLabel filePathLabel = new JLabel(" ");
	private final JLabel phaseLabel = new JLabel(" ");

	// Editable fields
	private final JTextField incidentNameField = UiSupport.textField();
	private final JTextField incidentNumberField = UiSupport.textField();
	/** Incident number as last loaded or written, so an unchanged field never overwrites an ICS 201 edit. */
	private String loadedIncidentNumber = "";
	/** Period lengths, in hours, offered as end-time shortcuts. */
	private static final int[] PERIOD_LENGTH_HOURS = {8, 12, 24};
	/** Length, in hours, of the period offered when starting now. */
	private static final int DEFAULT_PERIOD_HOURS = 8;
	private final JSpinner startField = UiSupport.dateTimeSpinner();
	private final JSpinner endField = UiSupport.dateTimeSpinner();
	private final JTextField taskMapField = UiSupport.textField();
	private final JTextField currentUserField = UiSupport.textField();
	private final JComboBox<String> currentUserPositionCombo = new JComboBox<>(POSITION_PRESETS);
	private final DefaultTableModel locationsModel = new DefaultTableModel(
			new String[]{"Type", "Name", "Address", "ID"}, 0) {
		@Override
		public boolean isCellEditable(int row, int column) {
			return column < 3;
		}
	};
	private static final int VISIBLE_TABLE_ROWS = 5;
	private final JTable locationsTable = UiSupport.named(new JTable(locationsModel), "Incident locations");
	private boolean loadingLocations;
	private boolean savingLocations;

	/**
	 * Returns the location table, whose hidden fourth column contains stable identities.
	 *
	 * @return incident locations table.
	 */
	JTable locationsTable() {
		return locationsTable;
	}

	// Operational period history table
	private final DefaultTableModel historyTableModel = new DefaultTableModel(
			new String[]{"#", "Period Start", "Period End", "Incident Commander(s)"}, 0) {
		@Override
		public boolean isCellEditable(int row, int column) {
			return false;
		}
	};
	private final JTable historyTable = UiSupport.named(new JTable(historyTableModel), "Incident context history");

	/**
	 * Creates the shared incident context editor.
	 *
	 * @param controller
	 *            application controller.
	 */
	public IncidentContextPanel(AppController controller) {
		super(new BorderLayout());
		this.controller = controller;
		editorCommitGuard = controller.createEditorCommitGuard();
		currentUserPositionCombo.setEditable(true);

		// --- Status section (read-only) ---
		JPanel statusForm = UiSupport.formPanel();
		UiSupport.section(statusForm, "Incident Status (read-only)");
		UiSupport.addRow(statusForm, 0, "Incident store", filePathLabel);
		UiSupport.addRow(statusForm, 1, "Current phase", phaseLabel);

		// --- Editable context section ---
		JPanel editForm = UiSupport.formPanel();
		UiSupport.section(editForm, "Shared Incident Context");
		UiSupport.addRow(editForm, 0, "Incident name",
				UiSupport.nameAndNumberRow(incidentNameField, "Incident number", incidentNumberField));
		UiSupport.addRow(editForm, 1, "Operational period", periodRow());
		UiSupport.addRow(editForm, 2, "Task map / CalTopo id", taskMapField);

		// Preparer / current user — plain text entry with an optional person picker.
		JPanel userRow = new JPanel(new BorderLayout(4, 0));
		userRow.setOpaque(false);
		userRow.add(currentUserField, BorderLayout.CENTER);
		JButton pickUserButton = new JButton("Pick…");
		pickUserButton.setToolTipText("Select from known personnel (T-cards)");
		pickUserButton.addActionListener(e -> UiSupport.openInstalledNamePicker(currentUserField));
		userRow.add(pickUserButton, BorderLayout.EAST);
		UiSupport.addRow(editForm, 3, "Preparer / current user", userRow);
		UiSupport.addRow(editForm, 4, "Preparer position/title", currentUserPositionCombo);
		UiSupport.installNameAutocomplete(currentUserField, controller::getPersonnelNames,
				selectedName -> controller.markDirty(), this::createCurrentUserPersonnelCard);

		// --- Operational period history table ---
		JPanel historyPanel = new JPanel(new BorderLayout());
		UiSupport.section(historyPanel, "Operational Period History");
		historyTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
		historyTable.setFillsViewportHeight(false);
		historyPanel.add(new JScrollPane(showRows(historyTable, VISIBLE_TABLE_ROWS)), BorderLayout.CENTER);

		JPanel locationsPanel = new JPanel(new BorderLayout(4, 4));
		UiSupport.section(locationsPanel, "Incident Locations");
		locationsTable.setFillsViewportHeight(true);
		locationsTable.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(
				new JComboBox<>(new String[]{"ICP", "Staging Area", "Base", "Other"})));
		locationsTable.getColumnModel().getColumn(3).setMinWidth(0);
		locationsTable.getColumnModel().getColumn(3).setMaxWidth(0);
		locationsTable.getColumnModel().getColumn(3).setWidth(0);
		locationsPanel.add(new JScrollPane(showRows(locationsTable, VISIBLE_TABLE_ROWS)), BorderLayout.CENTER);
		JPanel locationControls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
		addLocationButton(locationControls, "Add ICP", "ICP");
		addLocationButton(locationControls, "Add staging area", "Staging Area");
		addLocationButton(locationControls, "Add base", "Base");
		addLocationButton(locationControls, "Add other", "Other");
		JButton removeLocation = new JButton("Remove selected");
		removeLocation.addActionListener(event -> {
			int row = locationsTable.getSelectedRow();
			if (row >= 0) {
				locationsModel.removeRow(locationsTable.convertRowIndexToModel(row));
			}
		});
		locationControls.add(removeLocation);
		TableActions.enableOnSelection(locationsTable, removeLocation);
		TableActions.installContextMenu(locationsTable, removeLocation);
		locationsPanel.add(locationControls, BorderLayout.SOUTH);
		locationsModel.addTableModelListener(event -> {
			if (!loadingLocations && !savingLocations) {
				editorCommitGuard.commitField(this::saveIncidentLocations);
			}
		});

		JPanel content = new JPanel();
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		content.setOpaque(false);
		content.add(statusForm);
		content.add(Box.createVerticalStrut(6));
		content.add(editForm);
		content.add(Box.createVerticalStrut(6));
		content.add(locationsPanel);
		content.add(Box.createVerticalStrut(6));
		content.add(historyPanel);

		JPanel topAligned = new JPanel(new BorderLayout());
		topAligned.setOpaque(false);
		topAligned.add(content, BorderLayout.NORTH);
		JScrollPane scrollPane = new JScrollPane(topAligned);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		add(scrollPane, BorderLayout.CENTER);
	}

	/**
	 * Builds the operational period editor: start and end fields, plus one-click shortcuts to start now and to set
	 * the end 8, 12 or 24 hours after the start.
	 *
	 * @return panel holding the labelled date/time fields and shortcut buttons.
	 */
	private JPanel periodRow() {
		JPanel fields = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
		fields.setOpaque(false);
		fields.add(UiSupport.label("Start", startField));
		fields.add(startField);
		fields.add(UiSupport.label("End", endField));
		fields.add(endField);

		JPanel shortcuts = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
		shortcuts.setOpaque(false);
		JButton startNow = new JButton("Start now");
		startNow.setToolTipText("Start the period now and end it at the hour nearest 8 hours from now");
		startNow.addActionListener(event -> startPeriodNow());
		shortcuts.add(startNow);
		shortcuts.add(new JLabel("End after:"));
		for (int hours : PERIOD_LENGTH_HOURS) {
			JButton button = new JButton(hours + " h");
			button.setToolTipText("End the period " + hours + " hours after its start");
			button.getAccessibleContext().setAccessibleName("End " + hours + " hours after start");
			button.addActionListener(event -> setPeriodLength(hours));
			shortcuts.add(button);
		}

		JPanel row = new JPanel();
		row.setLayout(new javax.swing.BoxLayout(row, javax.swing.BoxLayout.Y_AXIS));
		row.setOpaque(false);
		fields.setAlignmentX(LEFT_ALIGNMENT);
		shortcuts.setAlignmentX(LEFT_ALIGNMENT);
		row.add(fields);
		row.add(Box.createVerticalStrut(3));
		row.add(shortcuts);
		return row;
	}

	/**
	 * Starts the operational period at the current minute and ends it at the hour nearest eight hours later.
	 */
	private void startPeriodNow() {
		LocalDateTime start = UtcTimestamp.now().withSecond(0).withNano(0);
		applyPeriod(start, defaultPeriodEnd(start, UiSupport.getDateTimeDisplayZone()));
	}

	/**
	 * Ends the operational period a number of hours after its current start, starting now when no start is set.
	 *
	 * @param hours period length in hours.
	 */
	private void setPeriodLength(int hours) {
		LocalDateTime start = UiSupport.readDateTime(startField);
		if (start == null) {
			start = UtcTimestamp.now().withSecond(0).withNano(0);
		}
		applyPeriod(start, start.plusHours(hours));
	}

	/**
	 * Shows a period in the editors and records the change.
	 *
	 * @param start period start in UTC.
	 * @param end period end in UTC.
	 */
	private void applyPeriod(LocalDateTime start, LocalDateTime end) {
		startField.setValue(AppController.toDate(start));
		endField.setValue(AppController.toDate(end));
		editorCommitGuard.commitField(this::flushToModel);
	}

	/**
	 * Computes the default end of a period starting at the given time: the whole hour, in the display zone, nearest
	 * to eight hours after the start.
	 *
	 * @param start period start in UTC.
	 * @param zone zone in which hours are rounded.
	 * @return period end in UTC.
	 */
	static LocalDateTime defaultPeriodEnd(LocalDateTime start, java.time.ZoneId zone) {
		java.time.ZonedDateTime target = start.atOffset(java.time.ZoneOffset.UTC).atZoneSameInstant(zone)
				.plusHours(DEFAULT_PERIOD_HOURS);
		java.time.ZonedDateTime hour = target.truncatedTo(java.time.temporal.ChronoUnit.HOURS);
		if (target.getMinute() >= 30) {
			hour = hour.plusHours(1);
		}
		return hour.withZoneSameInstant(java.time.ZoneOffset.UTC).toLocalDateTime();
	}

	/**
	 * Sizes a table's scroll viewport to show a number of rows without scrolling.
	 *
	 * @param table
	 *            table to size.
	 * @param rows
	 *            rows to keep visible by default.
	 * @return the same table.
	 */
	private static JTable showRows(JTable table, int rows) {
		table.setPreferredScrollableViewportSize(
				new java.awt.Dimension(table.getPreferredScrollableViewportSize().width, table.getRowHeight() * rows));
		return table;
	}

	/**
	 * Loads field values from the model.
	 */
	public void refreshFromModel() {
		IncidentContext context = controller.getData().getIncidentContext();
		incidentNameField.setText(nullSafe(context.getIncidentName()));
		incidentNumberField.setText(nullSafe(controller.getData201().getIncidentNumber()));
		loadedIncidentNumber = incidentNumberField.getText();
		UiSupport.loadDateTime(startField, context.getOperationalPeriodStart());
		UiSupport.loadDateTime(endField, context.getOperationalPeriodEnd());
		taskMapField.setText(nullSafe(context.getTaskMap()));
		currentUserField.setText(nullSafe(context.getCurrentUser()));
		currentUserPositionCombo.setSelectedItem(nullSafe(context.getCurrentUserPositionTitle()));
		loadIncidentLocations(controller.getData().getIncidentLocations());

		// Refresh read-only status labels.
		filePathLabel.setText(controller.getStoreDisplayLabel());
		phaseLabel.setText(phaseDisplayName(controller.getData().getIapPhase()));

		// Rebuild the period history table.
		historyTableModel.setRowCount(0);
		List<AppData.OperationalPeriodRecord> history = controller.getData().getOperationalPeriodHistory();
		for (int i = 0; i < history.size(); i++) {
			AppData.OperationalPeriodRecord rec = history.get(i);
			historyTableModel.addRow(new Object[]{i + 1, formatDateTime(rec.getPeriodStart()),
					formatDateTime(rec.getPeriodEnd()), String.join("; ", rec.getIncidentCommanders())});
		}
		// The "current" period always appears as the last row (in progress).
		List<String> currentIcs = controller.getData().getOrganizationalChart().getIncidentCommanders();
		if (currentIcs == null) {
			currentIcs = List.of();
		}
		historyTableModel.addRow(new Object[]{history.size() + 1, formatDateTime(context.getOperationalPeriodStart()),
				formatDateTime(context.getOperationalPeriodEnd()),
				currentIcs.isEmpty() ? "(current)" : String.join("; ", currentIcs) + " (current)"});
		editorCommitGuard.rebase();
	}

	/**
	 * Creates a personnel card from a name entered in the shared context.
	 *
	 * @param proposedName suggested person name.
	 * @return selected personnel name, or blank when creation is cancelled.
	 */
	private String createCurrentUserPersonnelCard(String proposedName) {
		var card = controller.createPersonnelCardViaDialog(proposedName, "", "");
		if (card == null) {
			return "";
		}
		return card.getPersonName();
	}

	/**
	 * Applies field values to the model.
	 *
	 * @return true when the editor commit succeeds.
	 */
	public boolean pushToModel() {
		return editorCommitGuard.commit(AppController.LinkSource.SHARED, this::flushToModel);
	}

	/**
	 * Writes incident context fields after validating the editor binding.
	 */
	private void flushToModel() {
		IncidentContext context = controller.getData().getIncidentContext();
		context.setIncidentName(incidentNameField.getText().trim());
		if (!incidentNumberField.getText().equals(loadedIncidentNumber)) {
			controller.getData201().setIncidentNumber(incidentNumberField.getText().trim());
			loadedIncidentNumber = incidentNumberField.getText();
		}
		context.setOperationalPeriodStart(UiSupport.readDateTime(startField));
		context.setOperationalPeriodEnd(UiSupport.readDateTime(endField));
		context.setTaskMap(taskMapField.getText().trim());
		context.setCurrentUser(currentUserField.getText().trim());
		Object posVal = currentUserPositionCombo.getSelectedItem();
		context.setCurrentUserPositionTitle(posVal == null ? "" : posVal.toString().trim());
		saveIncidentLocations();
	}

	/**
	 * Adds a quick-create button for a common incident location type.
	 *
	 * @param controls location action bar.
	 * @param label button label.
	 * @param type location category.
	 */
	private void addLocationButton(JPanel controls, String label, String type) {
		JButton button = new JButton(label);
		button.addActionListener(event -> {
			if ("ICP".equals(type) && hasIcp() && JOptionPane.showConfirmDialog(this,
					"An ICP is already recorded for this incident. An incident normally has one ICP; add a second"
							+ " only if the ICP moved and you want to keep both locations.\n\nAdd another ICP?",
					"Second ICP", JOptionPane.YES_NO_OPTION,
					JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
				return;
			}
			locationsModel.addRow(new Object[]{type, "", "", ""});
		});
		controls.add(button);
	}

	/**
	 * Rebuilds the editable location table from the active incident.
	 *
	 * @param locations incident-owned locations.
	 */
	private void loadIncidentLocations(List<IncidentLocation> locations) {
		loadingLocations = true;
		try {
			locationsModel.setRowCount(0);
			for (IncidentLocation location : locations) {
				if (location != null) {
					locationsModel.addRow(new Object[]{location.getType(), location.getName(), location.getAddress(),
							location.getId()});
				}
			}
		} finally {
			loadingLocations = false;
		}
	}

	/**
	 * Reports whether the location table already contains an ICP.
	 *
	 * @return true when any row has the ICP type.
	 */
	private boolean hasIcp() {
		for (int row = 0; row < locationsModel.getRowCount(); row++) {
			if ("ICP".equals(String.valueOf(locationsModel.getValueAt(row, 0)))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Applies edited table rows to the active incident while retaining location identifiers.
	 */
	private void saveIncidentLocations() {
		savingLocations = true;
		try {
			UiSupport.commitTableEdits(locationsTable);
			List<IncidentLocation> locations = new ArrayList<>();
			for (int row = 0; row < locationsModel.getRowCount(); row++) {
				IncidentLocation location = new IncidentLocation(
						String.valueOf(locationsModel.getValueAt(row, 3)));
				// The table has no coordinate columns, so carry them over from the stored location.
				for (IncidentLocation stored : controller.getData().getIncidentLocations()) {
					if (stored != null && stored.getId().equals(location.getId()) && stored.hasCoordinates()) {
						location.setCoordinates(stored.getLatitude(), stored.getLongitude());
					}
				}
				location.setType(String.valueOf(locationsModel.getValueAt(row, 0)));
				location.setName(String.valueOf(locationsModel.getValueAt(row, 1)));
				location.setAddress(String.valueOf(locationsModel.getValueAt(row, 2)));
				locations.add(location);
			}
			String selectedBaseId = controller.getData().getCanineRoutingBaseLocationId();
			if (!selectedBaseId.isBlank() && locations.stream().noneMatch(location ->
					selectedBaseId.equals(location.getId()))) {
				controller.getData().setCanineRoutingBaseLocationId("");
			}
			controller.getData().setIncidentLocations(locations);
		} finally {
			savingLocations = false;
		}
	}

	/**
	 * Converts an incident-local date/time to the Swing spinner representation.
	 *
	 * @param value incident date/time.
	 * @return matching date value.
	 */
	private Date toDate(java.time.LocalDateTime value) {
		return AppController.toDate(value);
	}

	/**
	 * Formats an operational-period date/time for the history table.
	 *
	 * @param value incident date/time.
	 * @return formatted timestamp or blank when absent.
	 */
	private String formatDateTime(LocalDateTime value) {
		return UiSupport.formatDateTime(value, DT_FMT);
	}

	/**
	 * Returns an operator-facing label for the current IAP phase.
	 *
	 * @param phase current incident phase.
	 * @return phase description.
	 */
	private String phaseDisplayName(org.sarmanagement.icsforms.model.IapPhase phase) {
		if (phase == null)
			return "Pre-Operational";
		return switch (phase) {
			case PRE_OP -> "Pre-Operational (planning)";
			case INITIAL_RESPONSE -> "Initial Incident Response (ICS 201 active)";
			case DURING_OP -> "Subsequent Operational Period (ICS 201 read-only)";
		};
	}

	/**
	 * Converts null strings to empty text for display.
	 *
	 * @param value
	 *            input value.
	 * @return display-safe text.
	 */
	private String nullSafe(String value) {
		return value == null ? "" : value;
	}
}
