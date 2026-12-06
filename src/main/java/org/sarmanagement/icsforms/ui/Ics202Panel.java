/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.Ics202Form;
import org.sarmanagement.icsforms.model.IncidentObjective;
import org.sarmanagement.icsforms.model.ObjectiveAssessment;
import org.sarmanagement.icsforms.model.Ics204Form;
import org.sarmanagement.icsforms.model.ResourceAssignment;
import org.sarmanagement.icsforms.model.UtcTimestamp;
import org.sarmanagement.icsforms.pdf.PdfText;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JLabel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * First-cut editor for ICS 202 Incident Objectives content.
 */
public class Ics202Panel extends JPanel {
	private final AppController controller;
private final EditorCommitGuard editorCommitGuard;
	private final List<IncidentObjective> objectives = new ArrayList<>();
	private final ObjectivesTableModel objectivesModel = new ObjectivesTableModel();
	private final JTable objectivesTable = new JTable(objectivesModel);
	private final JTextField objectiveCellField = UiSupport.textField();
	private final JTextArea objectiveTextArea = UiSupport.textArea(4);
	private final JComboBox<ObjectiveAssessment> objectiveAssessment = new JComboBox<>(ObjectiveAssessment.values());
	private final JTextArea objectiveAssessmentNote = UiSupport.textArea(2);
	private final JLabel objectiveWarning = new JLabel(" ");
	private final JLabel objectiveDialogWarning = new JLabel(" ");
	private final Color objectiveBackground = objectiveTextArea.getBackground();
	private final JTextArea commandEmphasisArea = UiSupport.textArea(3);
	private final JTextArea situationalAwarenessArea = UiSupport.textArea(3);
	private final JCheckBox siteSafetyPlanRequired = new JCheckBox("Site safety plan required");
	private final JCheckBox includeIcs202 = new JCheckBox("ICS 202");
	private final JCheckBox includeIcs204 = new JCheckBox("ICS 204");
	private final JCheckBox includeIcs205 = new JCheckBox("ICS 205");
	private final JCheckBox includeIcs208 = new JCheckBox("ICS 208");
	private final JCheckBox includeIcs215a = new JCheckBox("ICS 215A");
	private final JCheckBox includeIcs206 = new JCheckBox("ICS 206");
	private final JCheckBox includeCanine206 = new JCheckBox("ICS 206CANINE (adapted)");
	private final JCheckBox includeSarTaskAssignment = new JCheckBox("SAR Task Assignment");
	private final JCheckBox includeMapPacket = new JCheckBox("Map packet");
	private final JTextField additionalFormsField = UiSupport.named(UiSupport.textField(), "Other items to include");
	private final java.util.Map<String, JCheckBox> formChecks = new java.util.LinkedHashMap<>();
	private final JTextField preparedByNameField = UiSupport.textField();
	private final JTextField preparedByPositionField = UiSupport.textField();
	private final JTextField approvedByNameField = UiSupport.textField();
	private final javax.swing.JSpinner approvedDateTimeField = UiSupport.dateTimeSpinner();
	private AppController.IncidentBinding objectiveBinding;
	private boolean objectiveDialogOpen;

	/**
	 * Creates the ICS 202 editor panel.
	 *
	 * @param controller
	 *            application controller.
	 */
	public Ics202Panel(AppController controller) {
		super(new BorderLayout());
		this.controller = controller;
		editorCommitGuard = controller.createEditorCommitGuard();
		objectiveBinding = controller.captureIncidentBinding();
		JPanel form = UiSupport.formPanel();
		UiSupport.section(form, "ICS 202 Incident Objectives");
		UiSupport.addRow(form, 0, "Objectives", objectiveEditor());
		UiSupport.addRow(form, 1, "Command emphasis", new JScrollPane(commandEmphasisArea));
		UiSupport.addRow(form, 2, "General situational awareness", new JScrollPane(situationalAwarenessArea));
		UiSupport.addRow(form, 3, "Safety plan", siteSafetyPlanRequired);
		UiSupport.addRow(form, 4, "Included forms / attachments", includedFormsPanel());
		UiSupport.addRow(form, 5, "Prepared by name", preparedByNameField);
		UiSupport.addRow(form, 6, "Prepared by position/title", preparedByPositionField);
		preparedByNameField.setEditable(false);
		preparedByPositionField.setEditable(false);
		UiSupport.addRow(form, 7, "Incident commander", approvedByNameField);
		UiSupport.addRow(form, 8, "IC Approval date/time", approvedDateTimeField);
		JScrollPane scrollPane = new JScrollPane(form);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		add(scrollPane, BorderLayout.CENTER);
	}

	/**
	 * Creates the objective editor with a nonblocking, accessible PDF warning.
	 *
	 * @return objective text editor and inline warning.
	 */
	private JPanel objectiveEditor() {
		JPanel panel = new JPanel(new BorderLayout(0, 4));
		panel.setOpaque(false);
		objectiveWarning.setForeground(new Color(160, 40, 40));
		objectiveWarning.getAccessibleContext().setAccessibleName("Objective PDF export warning");
		objectivesTable.getAccessibleContext().setAccessibleName("Incident objectives");
		objectivesTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		objectivesTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
		objectivesTable.setPreferredScrollableViewportSize(new java.awt.Dimension(480, 100 + objectivesTable.getRowHeight()));
		objectivesTable.getColumnModel().getColumn(0).setMaxWidth(45);
		objectivesTable.getColumnModel().getColumn(0).setPreferredWidth(45);
		objectivesTable.getColumnModel().getColumn(1).setPreferredWidth(435);
		objectiveCellField.getDocument().putProperty("filterNewlines", Boolean.FALSE);
		objectivesTable.getColumnModel().getColumn(1).setCellEditor(new javax.swing.DefaultCellEditor(objectiveCellField));
		objectivesTable.getColumnModel().getColumn(1).getCellEditor()
				.addCellEditorListener(new javax.swing.event.CellEditorListener() {
					/** {@inheritDoc} */
					@Override
					public void editingStopped(javax.swing.event.ChangeEvent event) {
						javax.swing.SwingUtilities.invokeLater(() -> updateObjectiveWarning());
					}

					/** {@inheritDoc} */
					@Override
					public void editingCanceled(javax.swing.event.ChangeEvent event) {
						javax.swing.SwingUtilities.invokeLater(() -> updateObjectiveWarning());
					}
				});
		objectivesTable.setFillsViewportHeight(true);
		JPanel actions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING));
		JButton add = new JButton("Add objective");
		JButton apply = new JButton("Apply to assignments…");
		JButton edit = new JButton("Edit objective…");
		JButton up = new JButton("Move up");
		JButton down = new JButton("Move down");
		JButton remove = new JButton("Remove…");
		add.addActionListener(event -> addObjective());
		apply.addActionListener(event -> applySelectedObjective());
		edit.addActionListener(event -> editSelectedObjective());
		up.addActionListener(event -> moveSelectedObjective(-1));
		down.addActionListener(event -> moveSelectedObjective(1));
		remove.addActionListener(event -> removeSelectedObjective());
		actions.add(add);
		actions.add(edit);
		actions.add(apply);
		actions.add(up);
		actions.add(down);
		actions.add(remove);
		panel.add(new JScrollPane(objectivesTable), BorderLayout.CENTER);
		TableActions.enableOnSelection(objectivesTable, edit, apply, remove);
		TableActions.enableWhen(objectivesTable, up, row -> objectivesTable.convertRowIndexToModel(row) > 0);
		TableActions.enableWhen(objectivesTable, down,
				row -> objectivesTable.convertRowIndexToModel(row) < objectivesTable.getModel().getRowCount() - 1);
		TableActions.installContextMenu(objectivesTable, edit, apply, up, down, remove);
		JPanel south = new JPanel(new BorderLayout(0, 4));
		south.setOpaque(false);
		south.add(actions, BorderLayout.NORTH);
		south.add(objectiveWarning, BorderLayout.SOUTH);
		panel.add(south, BorderLayout.SOUTH);
		UiSupport.onTextChange(objectiveTextArea, this::updateObjectiveWarning);
		UiSupport.onTextChange(objectiveCellField, this::updateObjectiveWarning);
		updateObjectiveWarning();
		return panel;
	}

	/**
	 * Updates export guidance without rejecting edits, paste, tab switches, or saves.
	 */
	private void updateObjectiveWarning() {
		try {
			if (objectiveDialogOpen) {
				PdfText.validate(objectiveTextArea.getText(), "ICS 202", "Objectives");
			}
			if (objectivesTable.isEditing()) {
				PdfText.validate(objectiveCellField.getText(), "ICS 202", "Objectives");
			}
			for (int index = 0; index < objectives.size(); index++) {
				if (!(objectiveDialogOpen && objectives.get(index) == selectedObjective())
						&& !(objectivesTable.isEditing()
								&& index == objectivesTable.convertRowIndexToModel(objectivesTable.getEditingRow()))) {
					PdfText.validate(objectives.get(index).getText(), "ICS 202", "Objectives");
				}
			}
			objectiveWarning.setText(" ");
			objectiveDialogWarning.setText(" ");
			objectiveWarning.setToolTipText(null);
			objectiveTextArea.setToolTipText(null);
			objectiveTextArea.setBackground(objectiveBackground);
			objectiveCellField.setToolTipText(null);
			objectiveCellField.setBackground(objectiveBackground);
		} catch (IllegalArgumentException exception) {
			String message = exception.getMessage();
			int advice = message.indexOf(". Edit this field");
			objectiveWarning.setText("PDF export warning: " + (advice < 0 ? message : message.substring(0, advice + 1)));
			objectiveDialogWarning.setText(objectiveWarning.getText());
			objectiveDialogWarning.setForeground(objectiveWarning.getForeground());
			objectiveDialogWarning.setToolTipText(message);
			objectiveWarning.setToolTipText(message);
			objectiveTextArea.setToolTipText(message);
			objectiveTextArea.setBackground(new Color(255, 242, 224));
			objectiveCellField.setToolTipText(message);
			objectiveCellField.setBackground(new Color(255, 242, 224));
		}
	}

	/**
	 * Commits the active cell, retaining a rejected edit for correction.
	 *
	 * @return whether editing completed in the originating incident.
	 */
	private boolean finishObjectiveEdit() {
		return controller.isCurrent(objectiveBinding)
				&& (!objectivesTable.isEditing() || objectivesTable.getCellEditor().stopCellEditing());
	}

	/**
	 * Returns the selected stable row.
	 *
	 * @return selected objective, or null.
	 */
	private IncidentObjective selectedObjective() {
		int row = objectivesTable.getSelectedRow();
		return row < 0 ? null : objectives.get(objectivesTable.convertRowIndexToModel(row));
	}

	/** Adds and selects a normal stable objective. */
	private void addObjective() {
		if (!finishObjectiveEdit()) {
			return;
		}
		IncidentObjective objective = new IncidentObjective("", objectives.size());
		objectives.add(objective);
		controller.getData().getForm202().setStructuredObjectives(modelObjectives());
		objectivesModel.fireTableDataChanged();
		updateObjectiveWarning();
		int viewRow = objectivesTable.convertRowIndexToView(objectives.size() - 1);
		objectivesTable.setRowSelectionInterval(viewRow, viewRow);
		objectivesTable.editCellAt(viewRow, 1);
		objectivesTable.getEditorComponent().requestFocusInWindow();
		controller.markDirty();
	}

	/**
	 * Adds a labelled row to the objective detail dialog; rows with a weight stretch to fill spare height.
	 *
	 * @param panel grid-bag panel.
	 * @param row grid row.
	 * @param label label text.
	 * @param labelTarget component the label describes.
	 * @param component component to place, possibly a scroll pane around the target.
	 * @param weight vertical weight, or 0 for a fixed-height row.
	 */
	private static void addDetailRow(JPanel panel, int row, String label, javax.swing.JComponent labelTarget,
			javax.swing.JComponent component, double weight) {
		JLabel fieldLabel = new JLabel(label);
		fieldLabel.setLabelFor(labelTarget);
		java.awt.GridBagConstraints left = new java.awt.GridBagConstraints();
		left.gridy = row;
		left.anchor = java.awt.GridBagConstraints.NORTHWEST;
		left.insets = new java.awt.Insets(3, 3, 3, 8);
		panel.add(fieldLabel, left);
		java.awt.GridBagConstraints right = new java.awt.GridBagConstraints();
		right.gridx = 1;
		right.gridy = row;
		right.weightx = 1;
		right.weighty = weight;
		right.fill = weight > 0 ? java.awt.GridBagConstraints.BOTH : java.awt.GridBagConstraints.HORIZONTAL;
		right.insets = new java.awt.Insets(3, 0, 3, 3);
		panel.add(component, right);
	}

	/** Opens an explicit text and assessment draft, saving only on confirmation. */
	private void editSelectedObjective() {
		if (!finishObjectiveEdit()) {
			return;
		}
		IncidentObjective objective = selectedObjective();
		if (objective == null) {
			return;
		}
		AppController.IncidentBinding binding = controller.captureIncidentBinding();
		objectiveDialogOpen = true;
		objectiveTextArea.setText(objective.getText());
		objectiveAssessment.setSelectedItem(objective.getAssessment());
		objectiveAssessmentNote.setText(objective.getAssessmentNote());
		JPanel detail = new JPanel(new java.awt.GridBagLayout());
		addDetailRow(detail, 0, "Objective text", objectiveTextArea, new JScrollPane(objectiveTextArea), 2.0);
		addDetailRow(detail, 1, "Assessment", objectiveAssessment, objectiveAssessment, 0);
		addDetailRow(detail, 2, "Assessment note", objectiveAssessmentNote, new JScrollPane(objectiveAssessmentNote),
				1.0);
		java.awt.GridBagConstraints warning = new java.awt.GridBagConstraints();
		warning.gridy = 3;
		warning.gridwidth = 2;
		warning.fill = java.awt.GridBagConstraints.HORIZONTAL;
		warning.anchor = java.awt.GridBagConstraints.WEST;
		detail.add(objectiveDialogWarning, warning);
		int choice;
		try {
			choice = UiSupport.showResizableOptionDialog(this, "Edit incident objective", detail,
					new java.awt.Dimension(640, 300), new Object[]{"Save", "Cancel"}, "Save");
		} finally {
			objectiveDialogOpen = false;
		}
		if (choice != 0
				|| !controller.isCurrent(binding)
				|| !controller.getData().getForm202().getStructuredObjectives().contains(objective)) {
			objectiveTextArea.setText("");
			updateObjectiveWarning();
			return;
		}
		ObjectiveAssessment previous = objective.getAssessment();
		String previousNote = objective.getAssessmentNote();
		objective.setText(objectiveTextArea.getText());
		objective.setAssessment((ObjectiveAssessment) objectiveAssessment.getSelectedItem());
		objective.setAssessmentNote(objectiveAssessmentNote.getText().trim());
		if (previous != objective.getAssessment()
				|| !java.util.Objects.equals(previousNote, objective.getAssessmentNote())) {
			objective.setAssessedBy(controller.getData().getIncidentContext().getCurrentUser());
			objective.setAssessedAt(UtcTimestamp.now().withSecond(0).withNano(0));
		}
		controller.getData().getForm202().setStructuredObjectives(modelObjectives());
		int row = objectiveIndex(objectives, objective.getObjectiveId());
		if (row >= 0) {
			objectivesModel.fireTableRowsUpdated(row, row);
			int viewRow = objectivesTable.convertRowIndexToView(row);
			if (viewRow >= 0) {
				objectivesTable.setRowSelectionInterval(viewRow, viewRow);
			}
		}
		objectiveTextArea.setText("");
		updateObjectiveWarning();
		controller.markDirty();
	}

	/**
	 * Finds a unique objective by its stable identity.
	 *
	 * @param rows objective records.
	 * @param objectiveId stable objective UUID.
	 * @return matching model row, or {@code -1} when absent or ambiguous.
	 */
	private static int objectiveIndex(List<IncidentObjective> rows, String objectiveId) {
		if (objectiveId == null || objectiveId.isBlank()) {
			return -1;
		}
		int match = -1;
		for (int i = 0; i < rows.size(); i++) {
			if (objectiveId.equals(rows.get(i).getObjectiveId())) {
				if (match >= 0) {
					return -1;
				}
				match = i;
			}
		}
		return match;
	}

	/** Selects existing assignments grouped by branch, division and group. */
	private void applySelectedObjective() {
		if (!finishObjectiveEdit() || selectedObjective() == null) {
			return;
		}
		AppController.IncidentBinding binding = controller.captureIncidentBinding();
		IncidentObjective objective = selectedObjective();
		AssignmentSelection selection = new AssignmentSelection(controller.getData(), objective.getObjectiveId());
		while (controller.isCurrent(binding)
				&& controller.getData().getForm202().getStructuredObjectives().contains(objective)) {
			int choice = UiSupport.showResizableOptionDialog(this, "Apply objective to assignments", selection,
					new java.awt.Dimension(720, 360), new Object[]{"Apply", "Cancel"}, "Apply");
			if (choice != 0 || !controller.isCurrent(binding)) {
				return;
			}
			if (selection.finishEditing()) {
				if (controller.getData().getForm202().getStructuredObjectives().contains(objective)) {
					selection.apply(objective.getObjectiveId());
					controller.markDirty();
				}
				return;
			}
		}
	}

	/**
	 * Moves a selected stable objective without changing its identity.
	 *
	 * @param offset negative to move up, positive to move down.
	 */
	private void moveSelectedObjective(int offset) {
		if (!finishObjectiveEdit()) {
			return;
		}
		int viewSource = objectivesTable.getSelectedRow();
		int source = viewSource < 0 ? -1 : objectivesTable.convertRowIndexToModel(viewSource);
		int target = source + offset;
		if (source < 0 || target < 0 || target >= objectives.size()) {
			return;
		}
		IncidentObjective objective = objectives.remove(source);
		objectives.add(target, objective);
		controller.getData().getForm202().setStructuredObjectives(modelObjectives());
		objectivesModel.fireTableDataChanged();
		updateObjectiveWarning();
		int viewTarget = objectivesTable.convertRowIndexToView(target);
		objectivesTable.setRowSelectionInterval(viewTarget, viewTarget);
		controller.markDirty();
	}

	/** Removes an objective after explicit resolution of assignment links. */
	private void removeSelectedObjective() {
		if (!finishObjectiveEdit()) {
			return;
		}
		AppController.IncidentBinding binding = controller.captureIncidentBinding();
		IncidentObjective objective = selectedObjective();
		if (objective == null) {
			return;
		}
		boolean unlink = false;
		if (!controller.getData().getAssignmentsForObjective(objective.getObjectiveId()).isEmpty()) {
			int choice = JOptionPane.showConfirmDialog(this,
					"This objective has linked assignments. Explicitly unlink them and remove the objective?",
					"Resolve objective links", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
			if (choice != JOptionPane.OK_OPTION) {
				return;
			}
			unlink = true;
		}
		if (!controller.isCurrent(binding)) {
			return;
		}
		controller.getData().removeObjective(objective.getObjectiveId(), "", unlink);
		refreshObjectives(controller.getData().getForm202(), true);
		controller.markDirty();
	}

	/**
	 * Returns stable objectives currently displayed by the ordered editor.
	 *
	 * @return ordered objective list.
	 */
	private List<IncidentObjective> modelObjectives() {
		return new ArrayList<>(objectives);
	}

	/**
	 * Reloads stable objective rows without creating new identities.
	 *
	 * @param form active ICS 202 form.
	 * @param commitPendingEdit whether an accepted table edit should be committed first.
	 * @throws IllegalStateException if an active edit in the current incident is rejected.
	 */
	private void refreshObjectives(Ics202Form form, boolean commitPendingEdit) {
		if (objectivesTable.isEditing()) {
			if (commitPendingEdit && controller.isCurrent(objectiveBinding)) {
				UiSupport.commitTableEdits(objectivesTable);
			} else {
				objectivesTable.getCellEditor().cancelCellEditing();
			}
		}
		String selectedId = selectedObjective() == null
				? ""
				: selectedObjective().getObjectiveId();
		objectives.clear();
		objectives.addAll(form.getStructuredObjectives());
		objectiveBinding = controller.captureIncidentBinding();
		objectivesModel.fireTableDataChanged();
		updateObjectiveWarning();
		for (int index = 0; index < objectives.size(); index++) {
			if (selectedId.equals(objectives.get(index).getObjectiveId())) {
				int viewRow = objectivesTable.convertRowIndexToView(index);
				objectivesTable.setRowSelectionInterval(viewRow, viewRow);
				return;
			}
		}
		if (!objectives.isEmpty()) {
			int viewRow = objectivesTable.convertRowIndexToView(0);
			objectivesTable.setRowSelectionInterval(viewRow, viewRow);
		}
	}

	/**
	 * Loads values after committing current-incident table edits.
	 *
	 * @throws IllegalStateException if the current incident's active edit is rejected.
	 */
	public void refreshFromModel() {
		refreshFromModel(true);
	}

	/**
	 * Refreshes after a shared-model change without committing a stale active cell.
	 */
	void refreshFromSharedModelChange() {
		refreshFromModel(false);
	}

	/**
	 * Refreshes the full form with an explicit policy for a pending objective cell.
	 *
	 * @param commitPendingObjectiveEdit whether an accepted objective-cell edit is committed.
	 */
	private void refreshFromModel(boolean commitPendingObjectiveEdit) {
		Ics202Form form = controller.getData().getForm202();
		refreshObjectives(form, commitPendingObjectiveEdit);
		commandEmphasisArea.setText(nullSafe(form.getCommandEmphasis()));
		situationalAwarenessArea.setText(nullSafe(form.getSituationalAwareness()));
		siteSafetyPlanRequired.setSelected(form.isSiteSafetyPlanRequired());
		setIncludedForms(form.getIncidentActionPlanAttachments());
		// Content-driven checks are folded into the model so an unchanged tab switch is not seen as an edit.
		form.setIncidentActionPlanAttachments(getIncludedForms());
		preparedByNameField.setText(nullSafe(form.getPreparedByName()));
		preparedByPositionField.setText(nullSafe(form.getPreparedByPositionTitle()));
		approvedByNameField.setText(nullSafe(form.getApprovedByIncidentCommanderName()));
		UiSupport.loadDateTime(approvedDateTimeField, form.getApprovedDateTime());
		editorCommitGuard.rebase();
	}

	/**
	 * Applies values without discarding objective text or blocking incident saves.
	 * Unsupported PDF characters remain in the model for export-time diagnostics.
	 *
	 * @return true when the current editor draft was committed.
	 */
	public boolean pushToModel() {
		return editorCommitGuard.commit(AppController.LinkSource.ICS202, this::flushToModel);
	}

	/**
	 * Writes objective and form values after verifying the editor revision.
	 */
	private void flushToModel() {
		if (!finishObjectiveEdit()) {
			if (!controller.isCurrent(objectiveBinding)) {
				throw new IllegalStateException("The ICS 202 objective editor is stale.");
			}
			throw new IllegalStateException("Finish or cancel the incident objective edit before saving.");
		}
		Ics202Form form = controller.getData().getForm202();
		form.setStructuredObjectives(modelObjectives());
		form.setCommandEmphasis(commandEmphasisArea.getText().trim());
		form.setSituationalAwareness(situationalAwarenessArea.getText().trim());
		form.setSiteSafetyPlanRequired(siteSafetyPlanRequired.isSelected());
		List<String> includedForms = getIncludedForms();
		form.setIncidentActionPlanAttachments(includedForms);
		synchronizeMedicalPlanInclusion(controller.getData(), includedForms);
		form.setApprovedByIncidentCommanderName(approvedByNameField.getText().trim());
		form.setPreparedByName(preparedByNameField.getText().trim());
		form.setPreparedByPositionTitle(preparedByPositionField.getText().trim());
		form.setApprovedDateTime(UiSupport.readDateTime(approvedDateTimeField));
	}

	/** Compact ordered grid; only objective text is editable inline. */
	private class ObjectivesTableModel extends AbstractTableModel {
		/** {@inheritDoc} */
		@Override
		public int getRowCount() {
			return objectives.size();
		}

		/** {@inheritDoc} */
		@Override
		public int getColumnCount() {
			return 2;
		}

		/** {@inheritDoc} */
		@Override
		public String getColumnName(int column) {
			return column == 0 ? "#" : "Objective";
		}

		/** {@inheritDoc} */
		@Override
		public Object getValueAt(int row, int column) {
			return column == 0 ? row + 1 : objectives.get(row).getText();
		}

		/** {@inheritDoc} */
		@Override
		public boolean isCellEditable(int row, int column) {
			return column == 1;
		}

		/** {@inheritDoc} */
		@Override
		public void setValueAt(Object value, int row, int column) {
			if (column != 1 || !controller.isCurrent(objectiveBinding)) {
				return;
			}
			objectives.get(row).setText(value == null ? "" : value.toString());
			controller.getData().getForm202().setStructuredObjectives(modelObjectives());
			fireTableCellUpdated(row, column);
			updateObjectiveWarning();
			controller.markDirty();
		}
	}

	/** Detached checkbox selection of existing assignments, ordered by their context. */
	static class AssignmentSelection extends JPanel {
		private final List<ResourceAssignment> assignments = new ArrayList<>();
		private final List<String> contexts = new ArrayList<>();
		private final List<Boolean> selected = new ArrayList<>();
		private final JTable table;

		/**
		 * Creates an assignment selection without modifying any model links.
		 *
		 * @param data originating incident.
		 * @param objectiveId objective whose links are being edited.
		 */
		AssignmentSelection(AppData data, String objectiveId) {
			super(new BorderLayout());
			List<Ics204Form> forms = new ArrayList<>();
			forms.add(data.getForm204());
			forms.addAll(data.getAdditionalForms204());
			forms.sort(java.util.Comparator.comparing(AssignmentSelection::context));
			java.util.Set<String> seen = new java.util.HashSet<>();
			for (Ics204Form form : forms) {
				for (ResourceAssignment assignment : form.getResourcesAssigned()) {
					if (seen.add(assignment.getAssignmentId())) {
						assignments.add(assignment);
						contexts.add(context(form));
						selected.add(assignment.getObjectiveIds().contains(objectiveId));
					}
				}
			}
			table = new JTable(new AbstractTableModel() {
				/** {@inheritDoc} */
				@Override
				public int getRowCount() {
					return assignments.size();
				}

				/** {@inheritDoc} */
				@Override
				public int getColumnCount() {
					return 4;
				}

				/** {@inheritDoc} */
				@Override
				public String getColumnName(int column) {
					return new String[]{"Linked", "Branch / Division / Group", "Assignment/Team #", "Resource"}[column];
				}

				/** {@inheritDoc} */
				@Override
				public Class<?> getColumnClass(int column) {
					return column == 0 ? Boolean.class : String.class;
				}

				/** {@inheritDoc} */
				@Override
				public Object getValueAt(int row, int column) {
					return switch (column) {
						case 0 -> selected.get(row);
						case 1 -> contexts.get(row);
						case 2 -> assignments.get(row).getAssignmentTeamNumber();
						default -> assignments.get(row).getResourceIdentifier();
					};
				}

				/** {@inheritDoc} */
				@Override
				public boolean isCellEditable(int row, int column) {
					return column == 0;
				}

				/** {@inheritDoc} */
				@Override
				public void setValueAt(Object value, int row, int column) {
					if (column == 0) {
						selected.set(row, Boolean.TRUE.equals(value));
						fireTableCellUpdated(row, column);
					}
				}
			});
			table.getColumnModel().getColumn(0).setMaxWidth(60);
			table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
			add(new JLabel("Select zero or more existing assignments. Other objective links are preserved."),
					BorderLayout.NORTH);
			add(new JScrollPane(table), BorderLayout.CENTER);
		}

		/**
		 * Labels a form's branch, division and group for contiguous grouping.
		 *
		 * @param form assignment context.
		 * @return readable context, including an incident-level fallback.
		 */
		private static String context(Ics204Form form) {
			List<String> parts = new ArrayList<>();
			if (!form.getBranch().isBlank()) {
				parts.add("Branch: " + form.getBranch());
			}
			if (!form.getDivision().isBlank()) {
				parts.add("Division: " + form.getDivision());
			}
			if (!form.getGroup().isBlank()) {
				parts.add("Group: " + form.getGroup());
			}
			return parts.isEmpty() ? "Incident" : String.join(" / ", parts);
		}

		/**
		 * Commits any pending checkbox change.
		 *
		 * @return whether the selection editor accepted its value.
		 */
		boolean finishEditing() {
			return !table.isEditing() || table.getCellEditor().stopCellEditing();
		}

		/**
		 * Applies only this objective's links, preserving all other links.
		 *
		 * @param objectiveId objective being applied.
		 */
		void apply(String objectiveId) {
			for (int index = 0; index < assignments.size(); index++) {
				ResourceAssignment assignment = assignments.get(index);
				List<String> links = new ArrayList<>(assignment.getObjectiveIds());
				if (selected.get(index)) {
					if (!links.contains(objectiveId)) {
						links.add(objectiveId);
					}
				} else {
					links.remove(objectiveId);
				}
				assignment.setObjectiveIds(links);
			}
		}
	}

	/**
	 * Creates the attachment choices.
	 *
	 * @return attachment controls.
	 */
	private JPanel includedFormsPanel() {
		registerFormChecks();
		JPanel panel = new JPanel(new BorderLayout(0, 4));
		panel.setOpaque(false);
		// Width is capped so wide platform fonts truncate a label (tooltips carry the full text) instead of forcing
		// a horizontal scroll bar on the whole form.
		JPanel checks = new JPanel(new GridLayout(0, 4, 4, 4)) {
			/** {@inheritDoc} */
			@Override
			public java.awt.Dimension getPreferredSize() {
				java.awt.Dimension size = super.getPreferredSize();
				return new java.awt.Dimension(Math.min(size.width, 640), size.height);
			}

			/** {@inheritDoc} */
			@Override
			public java.awt.Dimension getMinimumSize() {
				return new java.awt.Dimension(0, super.getMinimumSize().height);
			}
		};
		checks.setOpaque(false);
		formChecks.values().forEach(checks::add);
		panel.add(checks, BorderLayout.NORTH);
		JPanel other = new JPanel(new BorderLayout(6, 0));
		other.setOpaque(false);
		JPanel label = new JPanel(new BorderLayout(6, 0));
		label.setOpaque(false);
		label.add(includeMapPacket, BorderLayout.WEST);
		label.add(UiSupport.label("Other items", additionalFormsField), BorderLayout.CENTER);
		other.add(label, BorderLayout.WEST);
		other.add(additionalFormsField, BorderLayout.CENTER);
		panel.add(other, BorderLayout.SOUTH);
		return panel;
	}

	/**
	 * Registers one checkbox per attachable form, in form order, followed by the map packet.
	 */
	private void registerFormChecks() {
		java.util.Map<String, JCheckBox> existing = java.util.Map.of("ICS 202", includeIcs202, "ICS 204", includeIcs204,
				"ICS 205", includeIcs205, "ICS 208", includeIcs208, "ICS 215A", includeIcs215a, "ICS 206",
				includeIcs206, "ICS 206CANINE", includeCanine206, "SAR Task Assignment", includeSarTaskAssignment);
		for (String key : org.sarmanagement.icsforms.pdf.FormOrder.formKeys()) {
			// The adapted clue log is a print-time variant of the clue log, not a separate inclusion choice.
			if (!PdfPrintOptionsPanel.ADAPTED_CLUE_LOG.equals(key)) {
				formChecks.put(key, existing.getOrDefault(key, new JCheckBox(key)));
			}
		}
		includeMapPacket.setOpaque(false);
		formChecks.forEach((key, check) -> {
			check.setOpaque(false);
			check.setToolTipText(MainFrame.exportFormDisplayLabel(key));
		});
	}

	/**
	 * Marks forms that have content, and colors them by approval state: green when approved and current, yellow
	 * when content is unapproved or changed since approval. The state is also exposed as the accessible
	 * description so color is not the only cue.
	 */
	private void applyAttachmentStatus() {
		AppData data = controller.getData();
		formChecks.forEach((key, check) -> {
			if (IapAttachmentStatus.hasContent(data, key)) {
				check.setSelected(true);
			}
			IapAttachmentStatus.Approval approval = IapAttachmentStatus.approval(data, key);
			String description = switch (approval) {
				case APPROVED -> "Approved and current";
				case PENDING -> "Has content; not approved or changed since approval";
				case NONE -> IapAttachmentStatus.hasContent(data, key) ? "Has content" : "No content";
			};
			check.getAccessibleContext().setAccessibleDescription(description);
			check.setToolTipText(MainFrame.exportFormDisplayLabel(key) + " — " + description);
			check.setOpaque(approval != IapAttachmentStatus.Approval.NONE);
			check.setBackground(switch (approval) {
				case APPROVED -> new Color(198, 232, 198);
				case PENDING -> new Color(255, 240, 160);
				case NONE -> null;
			});
		});
	}

	/**
	 * Loads selected attachments.
	 *
	 * @param items selected form names.
	 */
	private void setIncludedForms(List<String> items) {
		formChecks.values().forEach(check -> check.setSelected(false));
		includeMapPacket.setSelected(false);
		List<String> additional = new ArrayList<>();
		for (String requested : items) {
			String item = PdfPrintOptionsPanel.ADAPTED_CLUE_LOG.equalsIgnoreCase(requested) ? "Clue Log" : requested;
			JCheckBox match = "Map packet".equalsIgnoreCase(item) ? includeMapPacket
					: formChecks.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(item))
							.map(java.util.Map.Entry::getValue).findFirst().orElse(null);
			if (match != null) {
				match.setSelected(true);
			} else {
				additional.add(item);
			}
		}
		additionalFormsField.setText(String.join("; ", additional));
		applyAttachmentStatus();
	}

	/**
	 * Collects selected attachments.
	 *
	 * @return selected form names.
	 */
	private List<String> getIncludedForms() {
		List<String> items = new ArrayList<>();
		formChecks.forEach((key, check) -> {
			if (check.isSelected()) {
				items.add(key);
			}
		});
		if (includeMapPacket.isSelected()) {
			items.add("Map packet");
		}
		items.addAll(lines(additionalFormsField.getText().replace(';', '\n')));
		return items;
	}

	/**
	 * Keeps legacy active flags aligned with the ICS 202 attachment selections.
	 *
	 * @param data incident whose medical plans are being configured.
	 * @param includedForms selected ICS 202 attachments.
	 */
	static void synchronizeMedicalPlanInclusion(AppData data, List<String> includedForms) {
		data.getMedicalPlan().setActive(includedForms.stream().anyMatch(item -> "ICS 206".equalsIgnoreCase(item)));
		data.getCanineMedicalPlan().setActive(
				includedForms.stream().anyMatch(item -> "ICS 206CANINE".equalsIgnoreCase(item)));
	}

	/**
	 * Splits textarea input into non-empty lines.
	 *
	 * @param value
	 *            textarea content.
	 * @return non-empty lines.
	 */
	private List<String> lines(String value) {
		List<String> items = new ArrayList<>();
		for (String line : PdfText.normalize(value).split("\n")) {
			if (!line.isBlank()) {
				items.add(line.trim());
			}
		}
		return items;
	}

	/**
	 * Converts null text to empty text.
	 *
	 * @param value
	 *            input value.
	 * @return safe text.
	 */
	private String nullSafe(String value) {
		return value == null ? "" : value;
	}
}
