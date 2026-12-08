/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JSpinner;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.event.DocumentListener;
import java.awt.Component;
import java.awt.Color;
import java.awt.Dimension;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.text.JTextComponent;

import org.sarmanagement.icsforms.model.SarTaskAssignment;

/**
 * Shared Swing layout helpers for compact form editing panels.
 */
final class UiSupport {
	static final Color REQUIRED_FIELD_BACKGROUND = FormSupport.REQUIRED_FIELD_BACKGROUND;

	private UiSupport() {
	}

	/**
	 * Commits pending table editors before reading or replacing their models.
	 * Rejected input remains editable instead of being silently cancelled.
	 *
	 * @param tables tables participating in a save or navigation flush.
	 * @throws IllegalStateException if an editor rejects its pending value.
	 */
	static void commitTableEdits(JTable... tables) {
		ModelSync.commitTableEdits(tables);
	}

	/**
	 * Sets the accessible name (and description when given) that assistive technology announces for a component.
	 *
	 * @param <T> component type, returned unchanged so the call can wrap a field initializer.
	 * @param component component to name.
	 * @param name accessible name, such as the visible title of a table's section.
	 * @return the same component.
	 */
	static <T extends JComponent> T named(T component, String name) {
		return A11ySupport.named(component, name);
	}

	/**
	 * Registers a callback fired after any insert, removal or attribute change of a text component's document.
	 *
	 * <p>
	 * Panels keep their own loading and flushing guards inside the callback; this only removes the three-method
	 * listener boilerplate.
	 * </p>
	 *
	 * @param component text component whose document is observed.
	 * @param onChange callback run on every document change.
	 * @return the registered listener, so callers can remove it later.
	 */
	static DocumentListener onTextChange(JTextComponent component, Runnable onChange) {
		return ModelSync.onTextChange(component, onChange);
	}

	/**
	 * Updates displayed text only when its value differs, retaining unchanged caret and scroll state.
	 *
	 * @param component displayed text control.
	 * @param value intended display value, with null displayed as empty.
	 */
	static void setTextIfChanged(JTextComponent component, String value) {
		ModelSync.setTextIfChanged(component, value);
	}

	/**
	 * Reconciles immutable list projections without removing unchanged rows or selections.
	 *
	 * @param model displayed list model.
	 * @param rows desired detached row values.
	 * @param <T> projected row type.
	 */
	static <T> void reconcileList(DefaultListModel<T> model, List<T> rows) {
		ModelSync.reconcileList(model, rows);
	}

	/**
	 * Updates only changed cells in a detached table projection, retaining unchanged view state.
	 *
	 * @param model displayed table model.
	 * @param rows desired cell values in display order.
	 */
	static void reconcileTable(javax.swing.table.DefaultTableModel model, List<Object[]> rows) {
		ModelSync.reconcileTable(model, rows);
	}

	/**
	 * Returns the time zone in which timestamps are displayed and entered.
	 *
	 * @return active display zone.
	 */
	static ZoneId getDateTimeDisplayZone() {
		return DateTimeUi.getDateTimeDisplayZone();
	}

	/**
	 * Selects a stored value in a fixed-choice combo box, adding it first when it
	 * is not offered so loading never silently replaces a recorded value.
	 *
	 * @param combo target combo box.
	 * @param value stored value to display; blank values are ignored.
	 */
	static void selectOrAddItem(javax.swing.JComboBox<String> combo, String value) {
		ModelSync.selectOrAddItem(combo, value);
	}

	/**
	 * Sets the time zone used to display and enter timestamps; null restores the system default.
	 *
	 * @param zoneId new display zone, or null for the system default.
	 */
	static void setDateTimeDisplayZone(ZoneId zoneId) {
		DateTimeUi.setDateTimeDisplayZone(zoneId);
	}

	/**
	 * Formats a UTC timestamp in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @param formatter timestamp formatter.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatDateTime(LocalDateTime value, DateTimeFormatter formatter) {
		return DateTimeUi.formatDateTime(value, formatter);
	}

	/**
	 * Formats a UTC timestamp in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatDateTime(LocalDateTime value) {
		return DateTimeUi.formatDateTime(value);
	}

	/**
	 * Formats an instant in the active display timezone.
	 *
	 * @param value instant.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatInstant(Instant value) {
		return DateTimeUi.formatInstant(value);
	}

	/**
	 * Formats a UTC timestamp as ISO local date/time in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @return ISO timestamp, or an empty string when the value is null.
	 */
	static String formatIsoDateTime(LocalDateTime value) {
		return DateTimeUi.formatIsoDateTime(value);
	}

	/**
	 * Parses a timestamp entered in the active display timezone into UTC.
	 *
	 * @param value displayed timestamp.
	 * @param formatter timestamp formatter.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseDateTime(String value, DateTimeFormatter formatter) {
		return DateTimeUi.parseDateTime(value, formatter);
	}

	/**
	 * Parses a timestamp entered in the active display timezone into UTC.
	 *
	 * @param value displayed timestamp.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseDateTime(String value) {
		return DateTimeUi.parseDateTime(value);
	}

	/**
	 * Parses an ISO date/time entered in the active display timezone into UTC.
	 *
	 * @param value displayed ISO timestamp.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseIsoDateTime(String value) {
		return DateTimeUi.parseIsoDateTime(value);
	}

	/**
	 * Applies the active display zone to every date/time spinner below a component, re-rendering committed text.
	 *
	 * @param root component tree to update; null is ignored.
	 */
	static void applyDateTimeDisplayZone(Component root) {
		DateTimeUi.applyDateTimeDisplayZone(root);
	}

	/**
	 * Creates a standard form panel with grid bag layout.
	 *
	 * @return configured panel.
	 */
	static JPanel formPanel() {
		return FormSupport.formPanel();
	}

	/**
	 * Adds a labeled component to a form panel.
	 *
	 * @param panel
	 *            target panel.
	 * @param row
	 *            row index.
	 * @param label
	 *            label text.
	 * @param component
	 *            field component.
	 */
	static void addRow(JPanel panel, int row, String label, JComponent component) {
		FormSupport.addRow(panel, row, label, component);
	}

	/**
	 * Adds a labeled required component to a form panel.
	 *
	 * @param panel
	 *            target panel.
	 * @param row
	 *            row index.
	 * @param label
	 *            label text.
	 * @param component
	 *            field component.
	 */
	static void addRequiredRow(JPanel panel, int row, String label, JComponent component) {
		FormSupport.addRequiredRow(panel, row, label, component);
	}

	/**
	 * Adds a full-width component row to a form panel.
	 *
	 * @param panel
	 *            target panel.
	 * @param row
	 *            row index.
	 * @param component
	 *            row component.
	 */
	static void addWideRow(JPanel panel, int row, JComponent component) {
		FormSupport.addWideRow(panel, row, component);
	}

	/** Client property naming the inner field a composite row component's label and required marking apply to. */
	static final String LABEL_TARGET_PROPERTY = A11ySupport.LABEL_TARGET_PROPERTY;

	/**
	 * Sets the keyboard mnemonic (Alt+key) of a button, underlining the first matching letter of its text.
	 *
	 * @param <T> button type, returned unchanged so the call can wrap a constructor.
	 * @param button button to configure.
	 * @param key mnemonic character, which should appear in the button text.
	 * @return the same button.
	 */
	static <T extends javax.swing.AbstractButton> T mnemonic(T button, char key) {
		return A11ySupport.mnemonic(button, key);
	}

	/**
	 * Installs standard keyboard behavior on a dialog: Enter activates the default button and Escape activates the
	 * cancel button, unless a focused component such as a cell editor or open combo popup consumes the key first.
	 *
	 * @param dialog dialog to configure.
	 * @param defaultButton button activated by Enter, or null to leave the default unchanged.
	 * @param cancelButton button activated by Escape, or null to leave Escape unbound.
	 */
	static void installDialogKeys(JDialog dialog, JButton defaultButton, JButton cancelButton) {
		A11ySupport.installDialogKeys(dialog, defaultButton, cancelButton);
	}

	/**
	 * Installs standard keyboard behavior on a root pane; see
	 * {@link #installDialogKeys(JDialog, JButton, JButton)}.
	 *
	 * @param rootPane root pane of the dialog.
	 * @param defaultButton button activated by Enter, or null to leave the default unchanged.
	 * @param cancelButton button activated by Escape, or null to leave Escape unbound.
	 */
	static void installDialogKeys(javax.swing.JRootPane rootPane, JButton defaultButton, JButton cancelButton) {
		A11ySupport.installDialogKeys(rootPane, defaultButton, cancelButton);
	}

	/**
	 * Creates a label associated with the component it describes, so assistive technology announces the label as
	 * the component's name and the label's mnemonic (if any) focuses the component.
	 *
	 * @param text visible label text.
	 * @param target component the label describes; a scroll pane is resolved to the view it wraps.
	 * @return label whose {@code labelFor} is the target.
	 */
	static JLabel label(String text, JComponent target) {
		return A11ySupport.label(text, target);
	}

	/**
	 * Creates a multiline text area with line wrapping.
	 *
	 * @param rows
	 *            preferred row count.
	 * @return configured text area.
	 */
	static JTextArea textArea(int rows) {
		return FormSupport.textArea(rows);
	}

	/**
	 * Creates a standard text field.
	 *
	 * @return configured text field.
	 */
	static JTextField textField() {
		return FormSupport.textField();
	}

	/**
	 * Creates a standard date/time spinner.
	 *
	 * @return configured date/time spinner.
	 */
	static JSpinner dateTimeSpinner() {
		return DateTimeUi.dateTimeSpinner();
	}

	/**
	 * Creates a standard text field pre-filled with a value.
	 *
	 * @param value
	 *            initial text; null is treated as blank.
	 * @param editable
	 *            whether the user may edit the field.
	 * @param columns
	 *            preferred column count.
	 * @return configured text field.
	 */
	static JTextField textField(String value, boolean editable, int columns) {
		return FormSupport.textField(value, editable, columns);
	}

	/**
	 * Creates a standard date/time spinner showing a value, or blank when null.
	 *
	 * @param value
	 *            initial local date/time, or null for a blank display.
	 * @param width
	 *            preferred width in pixels, or zero to keep the default.
	 * @return configured date/time spinner.
	 */
	static JSpinner dateTimeSpinner(LocalDateTime value, int width) {
		return DateTimeUi.dateTimeSpinner(value, width);
	}

	/**
	 * Creates a scrollable wrapping text area pre-filled with a value.
	 *
	 * @param value
	 *            initial text; null is treated as blank.
	 * @param rows
	 *            preferred row count.
	 * @param editable
	 *            whether the user may edit the text.
	 * @return scroll pane whose view is the text area.
	 */
	static JScrollPane scrollableTextArea(String value, int rows, boolean editable) {
		return FormSupport.scrollableTextArea(value, rows, editable);
	}

	/**
	 * Builds a single row of captioned components with equal widths.
	 *
	 * @param fields
	 *            captions and components, left to right.
	 * @return transparent panel holding the captioned components.
	 */
	static JPanel inlineFieldPanel(LabeledField... fields) {
		return FormSupport.inlineFieldPanel(fields);
	}

	/**
	 * Builds one line holding an incident name field followed by a captioned incident number field.
	 *
	 * @param nameField
	 *            incident name input.
	 * @param numberLabel
	 *            caption for the number field.
	 * @param numberField
	 *            incident number input.
	 * @return transparent panel with both inputs on a single line.
	 */
	static JPanel nameAndNumberRow(JTextField nameField, String numberLabel, JTextField numberField) {
		return FormSupport.nameAndNumberRow(nameField, numberLabel, numberField);
	}

	/**
	 * A caption paired with the component it describes in an inline row.
	 *
	 * @param label
	 *            caption text.
	 * @param component
	 *            captioned component.
	 */
	record LabeledField(String label, Component component) {
	}

	/**
	 * Gives a component a titled border and, when it has none, the same text as its
	 * accessible name so assistive technology announces the group.
	 *
	 * @param component
	 *            panel or other component to frame.
	 * @param title
	 *            visible group title.
	 * @param <T>
	 *            component type.
	 * @return the same component, for chaining.
	 */
	static <T extends JComponent> T section(T component, String title) {
		return FormSupport.section(component, title);
	}

	/**
	 * Titles a section with the live row count of its table, for example "Resources Assigned (36)".
	 *
	 * @param <T> panel type.
	 * @param component panel to title.
	 * @param title base title without the count.
	 * @param table table whose row count is shown.
	 * @return the same panel.
	 */
	static <T extends JComponent> T countedSection(T component, String title, javax.swing.JTable table) {
		return FormSupport.countedSection(component, title, table);
	}

	/**
	 * Builds a single row of buttons or other controls with standard flow spacing.
	 *
	 * @param alignment
	 *            a {@link java.awt.FlowLayout} alignment constant.
	 * @param components
	 *            controls to add, left to right.
	 * @return panel holding the controls.
	 */
	static JPanel buttonBar(int alignment, Component... components) {
		return FormSupport.buttonBar(alignment, components);
	}

	/**
	 * Wraps content in a scroll pane that scrolls vertically only when the viewport is too short for it.
	 *
	 * @param content content whose preferred height must stay reachable.
	 * @return scroll pane showing the content at the viewport width.
	 */
	static javax.swing.JScrollPane verticalScroll(javax.swing.JComponent content) {
		return FormSupport.verticalScroll(content);
	}

	/**
	 * Wraps content in a scroll pane that follows the viewport width and keeps the content at its preferred height.
	 *
	 * @param content content to scroll.
	 * @param fillHeight whether content grows to fill a taller viewport.
	 * @return scroll pane showing the content at the viewport width.
	 */
	static javax.swing.JScrollPane verticalScroll(javax.swing.JComponent content, boolean fillHeight) {
		return FormSupport.verticalScroll(content, fillHeight);
	}

	/**
	 * Returns text, or blank for null.
	 *
	 * @param value
	 *            nullable text.
	 * @return non-null text.
	 */
	static String safe(String value) {
		return FormSupport.safe(value);
	}

	/**
	 * Returns table cell text, or blank for null.
	 *
	 * @param model
	 *            table model.
	 * @param row
	 *            model row index.
	 * @param column
	 *            model column index.
	 * @return non-null cell text.
	 */
	static String cell(javax.swing.table.TableModel model, int row, int column) {
		return FormSupport.cell(model, row, column);
	}

	/**
	 * Returns trimmed table cell text, or blank for null.
	 *
	 * @param model
	 *            table model.
	 * @param row
	 *            model row index.
	 * @param column
	 *            model column index.
	 * @return trimmed non-null cell text.
	 */
	static String trimmedCell(javax.swing.table.TableModel model, int row, int column) {
		return FormSupport.trimmedCell(model, row, column);
	}

	/**
	 * Loads a nullable timestamp while retaining the original value until edited.
	 *
	 * @param spinner timestamp editor.
	 * @param value original UTC value, possibly null.
	 */
	static void loadDateTime(JSpinner spinner, java.time.LocalDateTime value) {
		DateTimeUi.loadDateTime(spinner, value);
	}

	/**
	 * Returns whether a timestamp spinner still shows its loaded value.
	 *
	 * @param spinner timestamp editor.
	 * @return true when unchanged since loading.
	 */
	static boolean dateTimeUnchanged(JSpinner spinner) {
		return DateTimeUi.dateTimeUnchanged(spinner);
	}

	/**
	 * Reads a timestamp without turning an untouched null into the spinner's default.
	 *
	 * @param spinner timestamp editor.
	 * @return original or edited UTC timestamp.
	 */
	static java.time.LocalDateTime readDateTime(JSpinner spinner) {
		return DateTimeUi.readDateTime(spinner);
	}

	/**
	 * Scrolls a table so its last row is visible.
	 *
	 * @param table
	 *            table to scroll.
	 */
	static void scrollTableToLastRow(JTable table) {
		ModelSync.scrollTableToLastRow(table);
	}

	/**
	 * Configures a combo box for use inside compact dialogs.
	 *
	 * <p>
	 * The combo is widened to a sensible minimum and left-clicking the field or its
	 * editor opens the popup so editable combos behave consistently with other
	 * pickers in the application.
	 * </p>
	 *
	 * @param comboBox
	 *            combo box to configure.
	 * @param minimumWidth
	 *            preferred minimum width in pixels.
	 */
	static void configureDialogComboBox(JComboBox<?> comboBox, int minimumWidth) {
		DialogSupport.configureDialogComboBox(comboBox, minimumWidth);
	}

	/**
	 * Opens a filterable single-selection dialog for a list of string values.
	 *
	 * @param parent
	 *            parent component.
	 * @param title
	 *            dialog title.
	 * @param fieldLabel
	 *            filter field label.
	 * @param options
	 *            available selectable values.
	 * @param selectedValue
	 *            value to pre-select when present.
	 * @return selected value, or {@code null} when cancelled.
	 */
	static String showFilterableSelectionDialog(Component parent, String title, String fieldLabel, List<String> options,
			String selectedValue) {
		return DialogSupport.showFilterableSelectionDialog(parent, title, fieldLabel, options, selectedValue);
	}

	/**
	 * Shows a resizable OK/cancel dialog for richer editors.
	 *
	 * @param parent
	 *            parent component.
	 * @param title
	 *            dialog title.
	 * @param component
	 *            dialog content.
	 * @param preferredSize
	 *            preferred minimum content size.
	 * @return {@code true} when OK was selected.
	 */
	static boolean showResizableConfirmDialog(Component parent, String title, JComponent component,
			Dimension preferredSize) {
		return DialogSupport.showResizableConfirmDialog(parent, title, component, preferredSize);
	}

	/**
	 * Shows operational feedback without blocking independent incident windows.
	 *
	 * @param parent initiating component or editor.
	 * @param message feedback content.
	 * @param title dialog title.
	 * @param messageType JOptionPane message severity.
	 */
	static void showDocumentMessage(Component parent, Object message, String title, int messageType) {
		DialogSupport.showDocumentMessage(parent, message, title, messageType);
	}

	/**
	 * Shows a resizable option dialog with a custom shared button row.
	 *
	 * @param parent initiating component or editor.
	 * @param title dialog title.
	 * @param component dialog content.
	 * @param preferredSize minimum dialog size.
	 * @param options available actions.
	 * @param initialValue initially selected action.
	 * @return selected option index, or -1 when dismissed.
	 */
	static int showResizableOptionDialog(Component parent, String title, JComponent component, Dimension preferredSize,
			Object[] options, Object initialValue) {
		return DialogSupport.showResizableOptionDialog(parent, title, component, preferredSize, options, initialValue);
	}

	/**
	 * Installs a name picker on a text field.
	 *
	 * <p>
	 * The field remains fully editable for free-form input. Clicking the field when
	 * the suggestion list is non-empty opens a modal pick-list dialog: a filter
	 * text box narrows the list in real time, and double-clicking (or pressing
	 * Enter on) an entry fills the field and fires the optional {@code onSelected}
	 * callback to auto-fill adjacent fields. This avoids focus-stealing and flicker
	 * problems associated with pop-up menu approaches.
	 * </p>
	 *
	 * @param nameField
	 *            target text field.
	 * @param suggestions
	 *            lazy supplier of the current suggestion list (queried at
	 *            dialog-open time).
	 * @param onSelected
	 *            optional callback fired when a suggestion is chosen; receives the
	 *            selected name string. May be {@code null}.
	 */
	static void installNameAutocomplete(JTextField nameField, Supplier<List<String>> suggestions,
			Consumer<String> onSelected) {
		DialogSupport.installNameAutocomplete(nameField, suggestions, onSelected);
	}

	/**
	 * Installs a name picker on a text field: a dialog listing suggestions that can be filtered, selected or extended
	 * with a new name.
	 *
	 * @param nameField field edited by the picker.
	 * @param suggestions supplies the current candidate names.
	 * @param onSelected receives the chosen name.
	 * @param onCreate creates a name from typed text when none matches, or null to disallow new names.
	 */
	static void installNameAutocomplete(JTextField nameField, Supplier<List<String>> suggestions,
			Consumer<String> onSelected, java.util.function.Function<String, String> onCreate) {
		DialogSupport.installNameAutocomplete(nameField, suggestions, onSelected, onCreate);
	}

	/**
	 * Opens the picker installed on a field, seeded with the field's current text; does nothing when none is
	 * installed.
	 *
	 * @param nameField field that may have a picker installed.
	 */
	static void openInstalledNamePicker(JTextField nameField) {
		DialogSupport.openInstalledNamePicker(nameField);
	}

	/**
	 * Opens the name picker dialog for a field.
	 *
	 * @param nameField field the dialog is anchored to.
	 * @param suggestions supplies the current candidate names.
	 * @param onSelected receives the chosen name.
	 * @param onCreate creates a name from typed text when none matches, or null to disallow new names.
	 * @param initialFilter text initially entered in the filter box.
	 */
	static void openNamePicker(JTextField nameField, Supplier<List<String>> suggestions, Consumer<String> onSelected,
			java.util.function.Function<String, String> onCreate, String initialFilter) {
		DialogSupport.openNamePicker(nameField, suggestions, onSelected, onCreate, initialFilter);
	}

	/**
	 * Returns a human-readable label for a SAR task assignment, combining the team
	 * number and assignment name when both are available. Used in picklists and
	 * dialogs.
	 *
	 * @param task
	 *            the assignment to label.
	 * @return a non-null label string (may be empty if neither field is set).
	 */
	static String taskLabel(SarTaskAssignment task) {
		if (task == null) {
			return "";
		}
		String number = task.getAssignmentTeamNumber() != null ? task.getAssignmentTeamNumber().trim() : "";
		String resource = task.getResourceIdentifier() != null ? task.getResourceIdentifier().trim() : "";
		String leader = task.getLeader() != null ? task.getLeader().trim() : "";
		String assignmentPreview = firstWords(task.getAssignment(), 6);
		StringBuilder label = new StringBuilder();
		if (!number.isBlank()) {
			label.append(number);
		}
		if (!resource.isBlank()) {
			if (!label.isEmpty())
				label.append(" · ");
			label.append(resource);
		}
		if (!leader.isBlank()) {
			if (!label.isEmpty())
				label.append(" · ");
			label.append("Lead: ").append(leader);
		}
		if (!assignmentPreview.isBlank()) {
			if (!label.isEmpty())
				label.append(" · ");
			label.append(assignmentPreview);
		}
		return label.toString();
	}

	/**
	 * Returns a detecting-task label combining the task team number and the
	 * resource identifier (ICS 214 form name) of the resource reporting the clue.
	 * Format: {@code "<teamNumber> – <resourceName>"}.
	 *
	 * <p>
	 * Used when recording and displaying the detecting task in the clue log so the
	 * entry shows both which task and which specific resource observed the clue.
	 * </p>
	 *
	 * @param task
	 *            the SAR task assignment (provides the team number).
	 * @param resourceName
	 *            the ICS 214 form name / resource identifier for the detecting
	 *            resource.
	 * @return a combined label; falls back to just the resource name if the team
	 *         number is blank.
	 */
	static String detectingTaskLabel(SarTaskAssignment task, String resourceName) {
		String number = task != null && task.getAssignmentTeamNumber() != null
				? task.getAssignmentTeamNumber().trim()
				: "";
		String name = resourceName != null ? resourceName.trim() : "";
		String base = taskLabel(task);
		if (!base.isBlank() && !name.isBlank()) {
			return base + " · " + name;
		}
		if (!number.isBlank() && !name.isBlank()) {
			return number + " · " + name;
		}
		return !number.isBlank() ? number : name;
	}

	private static String firstWords(String value, int maxWords) {
		if (value == null || value.isBlank()) {
			return "";
		}
		String[] words = value.trim().split("\\s+");
		int limit = Math.min(maxWords, words.length);
		String joined = String.join(" ", java.util.Arrays.copyOf(words, limit));
		return words.length > limit ? joined + "…" : joined;
	}
}
