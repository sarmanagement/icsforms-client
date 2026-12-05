/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JSpinner;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerDateModel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.text.JTextComponent;

import org.sarmanagement.icsforms.model.SarTaskAssignment;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.UtcTimestamp;

/**
 * Shared Swing layout helpers for compact form editing panels.
 */
final class UiSupport {
	private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	static final Color REQUIRED_FIELD_BACKGROUND = new Color(255, 248, 225);
	private static final String FORM_SPACER_PROPERTY = "uiSupport.formSpacer";
	private static ZoneId dateTimeDisplayZone = ZoneId.systemDefault();
	private static final java.util.Map<Window, AppData> INCIDENT_WINDOWS = new java.util.WeakHashMap<>();
	private static final java.util.Set<Window> OBSERVING_WINDOWS =
			java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
	private static final java.util.Map<Window, java.util.function.BooleanSupplier> OBSERVING_DRAFT_PROBES =
			new java.util.WeakHashMap<>();
	private static final java.util.Map<Window, java.util.function.BiConsumer<AppData, AppData>> WINDOW_REBINDERS =
			new java.util.WeakHashMap<>();
	private static final java.util.Map<Window, Boolean> INCIDENT_WINDOW_BLOCKING = new java.util.WeakHashMap<>();
	private static final java.util.Map<Window, java.util.function.BooleanSupplier> INCIDENT_WINDOW_FLUSH = new java.util.WeakHashMap<>();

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
		for (JTable table : tables) {
			if (table.isEditing() && table.getCellEditor() != null && !table.getCellEditor().stopCellEditing()) {
				throw new IllegalStateException("Finish editing the table value before saving or leaving this form.");
			}

		}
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
		component.getAccessibleContext().setAccessibleName(name);
		return component;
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
		DocumentListener listener = new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent event) {
				onChange.run();
			}

			@Override
			public void removeUpdate(DocumentEvent event) {
				onChange.run();
			}

			@Override
			public void changedUpdate(DocumentEvent event) {
				onChange.run();
			}
		};
		component.getDocument().addDocumentListener(listener);
		return listener;
	}

	/**
	 * Updates displayed text only when its value differs, retaining unchanged caret and scroll state.
	 *
	 * @param component displayed text control.
	 * @param value intended display value, with null displayed as empty.
	 */
	static void setTextIfChanged(JTextComponent component, String value) {
		String text = value == null ? "" : value;
		if (!text.equals(component.getText())) {
			component.setText(text);
		}
	}

	/**
	 * Reconciles immutable list projections without removing unchanged rows or selections.
	 *
	 * @param model displayed list model.
	 * @param rows desired detached row values.
	 * @param <T> projected row type.
	 */
	static <T> void reconcileList(DefaultListModel<T> model, List<T> rows) {
		for (int index = 0; index < rows.size(); index++) {
			T row = rows.get(index);
			if (index >= model.size()) {
				model.addElement(row);
			} else if (!java.util.Objects.equals(row, model.get(index))) {
				model.set(index, row);
			}

		}
		if (model.size() > rows.size()) {
			model.removeRange(rows.size(), model.size() - 1);
		}
	}

	/**
	 * Updates only changed cells in a detached table projection, retaining unchanged view state.
	 *
	 * @param model displayed table model.
	 * @param rows desired cell values in display order.
	 */
	static void reconcileTable(javax.swing.table.DefaultTableModel model, List<Object[]> rows) {
		for (int row = 0; row < rows.size(); row++) {
			if (row >= model.getRowCount()) {
				model.addRow(rows.get(row));
			} else {
				for (int column = 0; column < rows.get(row).length; column++) {
					if (!java.util.Objects.equals(model.getValueAt(row, column), rows.get(row)[column])) {
						model.setValueAt(rows.get(row)[column], row, column);
					}
				}
			}
		}
		if (model.getRowCount() > rows.size()) {
			model.setRowCount(rows.size());
		}
	}

	static ZoneId getDateTimeDisplayZone() {
		return dateTimeDisplayZone;
	}

	/**
	 * Selects a stored value in a fixed-choice combo box, adding it first when it
	 * is not offered so loading never silently replaces a recorded value.
	 *
	 * @param combo target combo box.
	 * @param value stored value to display; blank values are ignored.
	 */
	static void selectOrAddItem(javax.swing.JComboBox<String> combo, String value) {
		if (value != null && !value.isBlank()) {
			boolean present = false;
			for (int i = 0; i < combo.getItemCount() && !present; i++) {
				present = value.equals(combo.getItemAt(i));
			}
			if (!present) {
				combo.addItem(value);
			}
		}
		combo.setSelectedItem(value);
	}

	static void setDateTimeDisplayZone(ZoneId zoneId) {
		dateTimeDisplayZone = zoneId == null ? ZoneId.systemDefault() : zoneId;
	}

	/**
	 * Formats a UTC timestamp in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @param formatter timestamp formatter.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatDateTime(LocalDateTime value, DateTimeFormatter formatter) {
		return value == null ? ""
				: value.atOffset(ZoneOffset.UTC).atZoneSameInstant(dateTimeDisplayZone).format(formatter);
	}

	/**
	 * Formats a UTC timestamp in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatDateTime(LocalDateTime value) {
		return formatDateTime(value, DATE_TIME_FORMATTER);
	}

	/**
	 * Formats an instant in the active display timezone.
	 *
	 * @param value instant.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatInstant(Instant value) {
		return value == null ? "" : DATE_TIME_FORMATTER.withZone(dateTimeDisplayZone).format(value);
	}

	/**
	 * Formats a UTC timestamp as ISO local date/time in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @return ISO timestamp, or an empty string when the value is null.
	 */
	static String formatIsoDateTime(LocalDateTime value) {
		return value == null ? ""
				: value.atOffset(ZoneOffset.UTC).atZoneSameInstant(dateTimeDisplayZone).toLocalDateTime().toString();
	}

	/**
	 * Parses a timestamp entered in the active display timezone into UTC.
	 *
	 * @param value displayed timestamp.
	 * @param formatter timestamp formatter.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseDateTime(String value, DateTimeFormatter formatter) {
		if (value == null || value.isBlank()) {
			return null;
		}
		LocalDateTime displayed = LocalDateTime.parse(value.trim(), formatter);
		return displayed.atZone(dateTimeDisplayZone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

	/**
	 * Parses a timestamp entered in the active display timezone into UTC.
	 *
	 * @param value displayed timestamp.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseDateTime(String value) {
		return parseDateTime(value, DATE_TIME_FORMATTER);
	}

	/**
	 * Parses an ISO date/time entered in the active display timezone into UTC.
	 *
	 * @param value displayed ISO timestamp.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseIsoDateTime(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		LocalDateTime displayed = LocalDateTime.parse(value.trim());
		return displayed.atZone(dateTimeDisplayZone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

	static void applyDateTimeDisplayZone(Component root) {
		if (root == null) {
			return;
		}
		if (root instanceof JSpinner spinner) {
			if (spinner.getEditor() instanceof JSpinner.DateEditor editor) {
				boolean uncommitted = MainFrame.hasUncommittedFormattedText(editor.getTextField());
				editor.getFormat().setTimeZone(java.util.TimeZone.getTimeZone(dateTimeDisplayZone));
				if (!uncommitted) {
					// The text keeps the old zone until re-rendered, and would then look like unsaved input.
					editor.getTextField().setValue(spinner.getValue());
				}
			}
			spinner.setToolTipText("Displayed in " + dateTimeDisplayZone + "; stored in UTC");
		}
		if (root instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) {
				applyDateTimeDisplayZone(child);
			}
		}
	}

	/**
	 * Creates a standard form panel with grid bag layout.
	 *
	 * @return configured panel.
	 */
	static JPanel formPanel() {
		JPanel panel = new JPanel(new GridBagLayout());
		panel.setOpaque(false);
		return panel;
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
		addRow(panel, row, label, component, false);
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
		addRow(panel, row, label, component, true);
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
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = row;
		constraints.gridwidth = 2;
		constraints.weightx = 1.0;
		constraints.anchor = GridBagConstraints.NORTHWEST;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		constraints.insets = new Insets(3, 3, 3, 3);
		panel.add(component, constraints);
		updateBottomSpacer(panel, row + 1);
	}

	/** Client property naming the inner field a composite row component's label and required marking apply to. */
	static final String LABEL_TARGET_PROPERTY = "icsforms.labelTarget";

	private static void addRow(JPanel panel, int row, String label, JComponent component, boolean required) {
		JLabel fieldLabel = new JLabel(required ? label + " (required)" : label);
		fieldLabel.setLabelFor(labelTarget(component));
		if (required) {
			markRequired(component, label);
		}

		GridBagConstraints left = new GridBagConstraints();
		left.gridx = 0;
		left.gridy = row;
		left.anchor = GridBagConstraints.NORTHWEST;
		left.insets = new Insets(3, 3, 3, 8);
		panel.add(fieldLabel, left);

		GridBagConstraints right = new GridBagConstraints();
		right.gridx = 1;
		right.gridy = row;
		right.weightx = 1.0;
		right.anchor = GridBagConstraints.NORTHWEST;
		right.fill = GridBagConstraints.HORIZONTAL;
		right.insets = new Insets(3, 0, 3, 3);
		panel.add(component, right);
		updateBottomSpacer(panel, row + 1);
	}

	private static void updateBottomSpacer(JPanel panel, int row) {
		Object existing = panel.getClientProperty(FORM_SPACER_PROPERTY);
		if (existing instanceof JPanel spacer) {
			panel.remove(spacer);
		}
		JPanel spacer = new JPanel();
		spacer.setOpaque(false);
		GridBagConstraints filler = new GridBagConstraints();
		filler.gridx = 0;
		filler.gridy = row;
		filler.gridwidth = 2;
		filler.weightx = 1.0;
		filler.weighty = 1.0;
		filler.fill = GridBagConstraints.BOTH;
		panel.add(spacer, filler);
		panel.putClientProperty(FORM_SPACER_PROPERTY, spacer);
	}

	/**
	 * Sets the keyboard mnemonic (Alt+key) of a button, underlining the first matching letter of its text.
	 *
	 * @param <T> button type, returned unchanged so the call can wrap a constructor.
	 * @param button button to configure.
	 * @param key mnemonic character, which should appear in the button text.
	 * @return the same button.
	 */
	static <T extends javax.swing.AbstractButton> T mnemonic(T button, char key) {
		button.setMnemonic(Character.toUpperCase(key));
		return button;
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
		installDialogKeys(dialog.getRootPane(), defaultButton, cancelButton);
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
		if (defaultButton != null) {
			rootPane.setDefaultButton(defaultButton);
		}
		if (cancelButton != null) {
			String actionKey = "icsforms.dialogCancel";
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
					.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), actionKey);
			rootPane.getActionMap().put(actionKey, new javax.swing.AbstractAction() {
				private static final long serialVersionUID = 1L;

				/** {@inheritDoc} */
				@Override
				public void actionPerformed(java.awt.event.ActionEvent event) {
					if (cancelButton.isEnabled()) {
						cancelButton.doClick();
					}
				}
			});
		}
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
		JLabel label = new JLabel(text);
		label.setLabelFor(labelTarget(target));
		return label;
	}

	private static JComponent labelTarget(JComponent component) {
		if (component.getClientProperty(LABEL_TARGET_PROPERTY) instanceof JComponent target) {
			return target;
		}
		if (component instanceof JScrollPane scrollPane
				&& scrollPane.getViewport().getView() instanceof JComponent child) {
			return child;
		}
		return component;
	}

	private static void markRequired(JComponent component, String label) {
		applyRequiredBackground(component);
		JComponent accessibleTarget = labelTarget(component);
		if (accessibleTarget != component && component.getClientProperty(LABEL_TARGET_PROPERTY) != null) {
			applyRequiredBackground(accessibleTarget);
		}
		String existingDescription = accessibleTarget.getAccessibleContext().getAccessibleDescription();
		String requiredDescription = label + " is a required field.";
		accessibleTarget.getAccessibleContext()
				.setAccessibleDescription(existingDescription == null || existingDescription.isBlank()
						? requiredDescription
						: existingDescription + " " + requiredDescription);
	}

	private static void applyRequiredBackground(JComponent component) {
		if (component instanceof JScrollPane scrollPane) {
			JViewport viewport = scrollPane.getViewport();
			viewport.setOpaque(true);
			viewport.setBackground(REQUIRED_FIELD_BACKGROUND);
			if (viewport.getView() instanceof JComponent child) {
				child.setOpaque(true);
				child.setBackground(REQUIRED_FIELD_BACKGROUND);
			}
			return;
		}
		component.setOpaque(true);
		component.setBackground(REQUIRED_FIELD_BACKGROUND);
	}

	/**
	 * Creates a multiline text area with line wrapping.
	 *
	 * @param rows
	 *            preferred row count.
	 * @return configured text area.
	 */
	static JTextArea textArea(int rows) {
		JTextArea area = new JTextArea(rows, 40);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setTabSize(4);
		return area;
	}

	/**
	 * Creates a standard text field.
	 *
	 * @return configured text field.
	 */
	static JTextField textField() {
		return new JTextField(24);
	}

	/**
	 * Creates a standard date/time spinner.
	 *
	 * @return configured date/time spinner.
	 */
	static JSpinner dateTimeSpinner() {
		JSpinner spinner = new JSpinner(new SpinnerDateModel());
		spinner.setEditor(new JSpinner.DateEditor(spinner, "yyyy-MM-dd HH:mm"));
		if (spinner.getEditor() instanceof JSpinner.DateEditor editor) {
			editor.getFormat().setTimeZone(java.util.TimeZone.getTimeZone(dateTimeDisplayZone));
		}
		spinner.setToolTipText("Displayed in " + dateTimeDisplayZone + "; stored in UTC");
		spinner.setValue(Date.from(UtcTimestamp.nowInstant()));
		spinner.setPreferredSize(new Dimension(180, spinner.getPreferredSize().height));
		return spinner;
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
		JTextField field = textField();
		field.setColumns(columns);
		field.setText(value == null ? "" : value);
		field.setEditable(editable);
		return field;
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
		JSpinner spinner = dateTimeSpinner();
		if (width > 0) {
			spinner.setPreferredSize(new Dimension(width, spinner.getPreferredSize().height));
		}
		if (value == null) {
			((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setText("");
		} else {
			spinner.setValue(Date.from(value.atOffset(ZoneOffset.UTC).toInstant()));
		}
		return spinner;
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
		JTextArea area = textArea(rows);
		area.setText(value == null ? "" : value);
		area.setEditable(editable);
		return new JScrollPane(area);
	}

	/**
	 * Builds a single row of captioned components with equal widths.
	 *
	 * @param fields
	 *            captions and components, left to right.
	 * @return transparent panel holding the captioned components.
	 */
	static JPanel inlineFieldPanel(LabeledField... fields) {
		JPanel panel = new JPanel(new java.awt.GridLayout(1, fields.length, 8, 0));
		panel.setOpaque(false);
		for (LabeledField field : fields) {
			JPanel cell = new JPanel(new BorderLayout(0, 2));
			cell.setOpaque(false);
			cell.add(new JLabel(field.label()), BorderLayout.NORTH);
			cell.add(field.component(), BorderLayout.CENTER);
			panel.add(cell);
		}
		return panel;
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
		component.setBorder(BorderFactory.createTitledBorder(title));
		if (component.getAccessibleContext().getAccessibleName() == null) {
			component.getAccessibleContext().setAccessibleName(title);
		}
		return component;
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
		JPanel bar = new JPanel(new java.awt.FlowLayout(alignment));
		for (Component component : components) {
			bar.add(component);
		}
		return bar;
	}

	/**
	 * Returns text, or blank for null.
	 *
	 * @param value
	 *            nullable text.
	 * @return non-null text.
	 */
	static String safe(String value) {
		return value == null ? "" : value;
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
		Object value = model.getValueAt(row, column);
		return value == null ? "" : value.toString();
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
		return cell(model, row, column).trim();
	}

	/**
	 * Loads a nullable timestamp while retaining the original value until edited.
	 *
	 * @param spinner timestamp editor.
	 * @param value original UTC value, possibly null.
	 */
	static void loadDateTime(JSpinner spinner, java.time.LocalDateTime value) {
		spinner.setValue(AppController.toDate(value));
		spinner.putClientProperty("icsforms.dateTimeBaseline", spinner.getValue());
		spinner.putClientProperty("icsforms.dateTimeOriginal", value);
	}

	/**
	 * Returns whether a timestamp spinner still shows its loaded value.
	 *
	 * @param spinner timestamp editor.
	 * @return true when unchanged since loading.
	 */
	static boolean dateTimeUnchanged(JSpinner spinner) {
		return java.util.Objects.equals(spinner.getValue(), spinner.getClientProperty("icsforms.dateTimeBaseline"));
	}

	/**
	 * Reads a timestamp without turning an untouched null into the spinner's default.
	 *
	 * @param spinner timestamp editor.
	 * @return original or edited UTC timestamp.
	 */
	static java.time.LocalDateTime readDateTime(JSpinner spinner) {
		return dateTimeUnchanged(spinner)
				? (java.time.LocalDateTime) spinner.getClientProperty("icsforms.dateTimeOriginal")
				: AppController.toLocalDateTime((Date) spinner.getValue());
	}

	/**
	 * Scrolls a table so its last row is visible.
	 *
	 * @param table
	 *            table to scroll.
	 */
	static void scrollTableToLastRow(JTable table) {
		if (table == null || table.getRowCount() <= 0) {
			return;
		}
		int lastRow = table.getRowCount() - 1;
		javax.swing.SwingUtilities.invokeLater(() -> {
			Rectangle cellRect = table.getCellRect(lastRow, 0, true);
			table.scrollRectToVisible(cellRect);
			if (table.getParent() instanceof JViewport viewport) {
				int targetY = Math.max(0, cellRect.y + cellRect.height - viewport.getExtentSize().height);
				viewport.setViewPosition(new Point(0, targetY));
			}
		});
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
		if (comboBox == null) {
			return;
		}
		comboBox.setMaximumRowCount(16);
		Dimension preferredSize = comboBox.getPreferredSize();
		comboBox.setPreferredSize(new Dimension(Math.max(preferredSize.width, minimumWidth), preferredSize.height));
		installPopupOpenOnClick(comboBox, comboBox);
		installPopupOpenOnKeys(comboBox, comboBox);
		if (comboBox.getEditor() != null && comboBox.getEditor().getEditorComponent() instanceof JTextComponent editor) {
			installPopupOpenOnClick(comboBox, editor);
			installPopupOpenOnKeys(comboBox, editor);
		}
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
		JTextField anchorField = new JTextField();
		anchorField.setText(selectedValue == null ? "" : selectedValue);
		final String[] selected = new String[1];
		openSelectionPickerDialog(anchorField, title, fieldLabel, options, selectedValue, choice -> selected[0] = choice);
		return selected[0];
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
		if (preferredSize != null) {
			component.setPreferredSize(preferredSize);
		}
		JOptionPane optionPane = new JOptionPane(ScreenFit.bounded(component, parent), JOptionPane.PLAIN_MESSAGE,
				JOptionPane.OK_CANCEL_OPTION);
		JDialog dialog = optionPane.createDialog(parent, title);
		dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		dialog.setResizable(true);
		dialog.pack();
		if (preferredSize != null) {
			dialog.setSize(new Dimension(Math.max(dialog.getWidth(), preferredSize.width),
					Math.max(dialog.getHeight(), preferredSize.height)));
		}
		ScreenFit.fit(dialog);
		dialog.setVisible(true);
		Object value = optionPane.getValue();
		dialog.dispose();
		return Integer.valueOf(JOptionPane.OK_OPTION).equals(value);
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
		JOptionPane pane = new JOptionPane(message, messageType, JOptionPane.DEFAULT_OPTION);
		JDialog dialog = pane.createDialog(parent, title);
		dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		try {
			dialog.setVisible(true);
		} finally {
			dialog.dispose();
		}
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
		if (preferredSize != null) {
			component.setPreferredSize(preferredSize);
		}
		JOptionPane optionPane = new JOptionPane(ScreenFit.bounded(component, parent), JOptionPane.PLAIN_MESSAGE,
				JOptionPane.DEFAULT_OPTION);
		optionPane.setOptions(options);
		optionPane.setInitialValue(initialValue);
		JDialog dialog = optionPane.createDialog(parent, title);
		dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		dialog.setResizable(true);
		dialog.pack();
		if (preferredSize != null) {
			dialog.setSize(new Dimension(Math.max(dialog.getWidth(), preferredSize.width),
					Math.max(dialog.getHeight(), preferredSize.height)));
		}
		ScreenFit.fit(dialog);
		dialog.setVisible(true);
		Object value = optionPane.getValue();
		dialog.dispose();
		if (value == null || options == null) {
			return -1;
		}
		for (int i = 0; i < options.length; i++) {
			if (value.equals(options[i])) {
				return i;
			}
		}
		return -1;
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
		installNameAutocomplete(nameField, suggestions, onSelected, null);
	}

	static void installNameAutocomplete(JTextField nameField, Supplier<List<String>> suggestions,
			Consumer<String> onSelected, java.util.function.Function<String, String> onCreate) {
		java.util.function.Consumer<String> openPicker = initialFilter -> openNamePicker(nameField, suggestions,
				onSelected, onCreate, initialFilter);
		nameField.putClientProperty("uiSupport.namePicker.open", openPicker);
		nameField.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getButton() != MouseEvent.BUTTON1)
					return;
				openPicker.accept(nameField.getText().trim());
			}
		});
		nameField.addKeyListener(new KeyAdapter() {
			@Override
			public void keyTyped(KeyEvent e) {
				char ch = e.getKeyChar();
				if (Character.isISOControl(ch) || e.isAltDown() || e.isControlDown() || e.isMetaDown()) {
					return;
				}
				openPicker.accept(String.valueOf(ch));
				e.consume();
			}
		});
	}

	@SuppressWarnings("unchecked")
	static void openInstalledNamePicker(JTextField nameField) {
		Object opener = nameField.getClientProperty("uiSupport.namePicker.open");
		if (opener instanceof java.util.function.Consumer<?> consumer) {
			((java.util.function.Consumer<String>) consumer).accept(nameField.getText().trim());
		}
	}

	static void openNamePicker(JTextField nameField, Supplier<List<String>> suggestions, Consumer<String> onSelected,
			java.util.function.Function<String, String> onCreate, String initialFilter) {
		if (Boolean.TRUE.equals(nameField.getClientProperty("uiSupport.namePicker.opening"))) {
			return;
		}
		nameField.putClientProperty("uiSupport.namePicker.opening", Boolean.TRUE);
		try {
			List<String> all = suggestions.get();
			openPickerDialog(nameField, all, onSelected, onCreate, initialFilter);
		} finally {
			nameField.putClientProperty("uiSupport.namePicker.opening", Boolean.FALSE);
		}
	}

	/**
	 * Opens the modal name-picker dialog anchored to {@code anchor}.
	 *
	 * <p>
	 * The dialog contains a filter field and a scrollable list. Typing in the
	 * filter field narrows the list to prefix-matching entries. Double-clicking an
	 * item (or pressing Enter when one is selected) fills {@code nameField} and
	 * fires {@code onSelected}.
	 * </p>
	 *
	 * @param nameField initiating name field.
	 * @param allNames available personnel names.
	 * @param onSelected selected-name callback.
	 * @param onCreate optional personnel creation callback.
	 * @param initialFilter initial search text.
	 */
	private static void openPickerDialog(JTextField nameField, List<String> allNames, Consumer<String> onSelected,
			java.util.function.Function<String, String> onCreate, String initialFilter) {
		Window owner = nameField.isShowing() ? (Window) javax.swing.SwingUtilities.getWindowAncestor(nameField) : null;
		JDialog dialog = new JDialog(owner, "Select person", java.awt.Dialog.ModalityType.DOCUMENT_MODAL);

		// Filter field
		JTextField filterField = new JTextField(initialFilter == null ? "" : initialFilter.trim(), 20);

		// List model + list
		DefaultListModel<String> listModel = new DefaultListModel<>();
		JList<String> list = new JList<>(listModel);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setVisibleRowCount(10);

		// Populate list according to current filter text
		JButton createButton = new JButton("Create");
		createButton.setVisible(onCreate != null);

		Runnable applyFilter = () -> {
			String filter = filterField.getText().trim().toLowerCase(Locale.ROOT);
			listModel.clear();
			allNames.stream().filter(s -> filter.isEmpty() || s.trim().toLowerCase(Locale.ROOT).contains(filter))
					.forEach(listModel::addElement);
			if (!listModel.isEmpty()) {
				list.setSelectedIndex(0);
			}
			createButton.setEnabled(onCreate != null && listModel.isEmpty() && !filterField.getText().trim().isBlank());
		};
		applyFilter.run();

		filterField.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				applyFilter.run();
			}
			@Override
			public void removeUpdate(DocumentEvent e) {
				applyFilter.run();
			}
			@Override
			public void changedUpdate(DocumentEvent e) {
			}
		});

		// Accept selection and close
		Runnable accept = () -> {
			String selected = list.getSelectedValue();
			if (selected != null) {
				nameField.setText(selected);
				dialog.dispose();
				if (onSelected != null) {
					onSelected.accept(selected);
				}
			}
		};

		// Double-click on list item
		list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() >= 2)
					accept.run();
			}
		});

		// Enter key in filter field or list triggers acceptance
		filterField.addActionListener(ev -> accept.run());
		list.addKeyListener(new java.awt.event.KeyAdapter() {
			@Override
			public void keyPressed(java.awt.event.KeyEvent e) {
				if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER)
					accept.run();
			}
		});

		// Buttons
		JButton okButton = new JButton("Select");
		okButton.addActionListener(ev -> accept.run());
		createButton.addActionListener(ev -> {
			if (onCreate == null) {
				return;
			}
			String createdName = onCreate.apply(filterField.getText().trim());
			if (createdName != null && !createdName.isBlank()) {
				nameField.setText(createdName.trim());
				dialog.dispose();
				if (onSelected != null) {
					onSelected.accept(createdName.trim());
				}
			}
		});
		JButton cancelButton = new JButton("Cancel");
		cancelButton.addActionListener(ev -> dialog.dispose());

		JPanel buttonPanel = new JPanel();
		buttonPanel.add(okButton);
		buttonPanel.add(createButton);
		buttonPanel.add(cancelButton);

		JPanel top = new JPanel(new BorderLayout(4, 4));
		top.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4));
		top.add(new JLabel("Name / filter (or new name):"), BorderLayout.WEST);
		top.add(filterField, BorderLayout.CENTER);

		JPanel center = new JPanel(new BorderLayout());
		center.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		center.add(new JScrollPane(list), BorderLayout.CENTER);

		dialog.getContentPane().setLayout(new BorderLayout());
		dialog.getContentPane().add(top, BorderLayout.NORTH);
		dialog.getContentPane().add(center, BorderLayout.CENTER);
		dialog.getContentPane().add(buttonPanel, BorderLayout.SOUTH);
		dialog.pack();
		dialog.setMinimumSize(new Dimension(260, 280));
		dialog.setLocationRelativeTo(nameField);
		filterField.requestFocusInWindow();
		dialog.setVisible(true);
	}

	/**
	 * Opens a generic filterable selection dialog.
	 *
	 * @param anchor
	 *            anchor field used for dialog placement.
	 * @param title
	 *            dialog title.
	 * @param fieldLabel
	 *            filter field label.
	 * @param allOptions
	 *            available options.
	 * @param selectedValue
	 *            option to pre-select when present.
	 * @param onSelected
	 *            callback receiving the chosen option.
	 */
	private static void openSelectionPickerDialog(JTextField anchor, String title, String fieldLabel, List<String> allOptions,
			String selectedValue, Consumer<String> onSelected) {
		Window owner = anchor.isShowing() ? (Window) javax.swing.SwingUtilities.getWindowAncestor(anchor) : null;
		JDialog dialog = new JDialog(owner, title, java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		JTextField filterField = new JTextField(selectedValue == null ? "" : selectedValue.trim(), 24);
		DefaultListModel<String> listModel = new DefaultListModel<>();
		JList<String> list = new JList<>(listModel);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setVisibleRowCount(12);

		Runnable applyFilter = () -> {
			String filter = filterField.getText().trim().toLowerCase(Locale.ROOT);
			listModel.clear();
			allOptions.stream().filter(option -> filter.isEmpty() || option.toLowerCase(Locale.ROOT).contains(filter))
					.forEach(listModel::addElement);
			if (!listModel.isEmpty()) {
				int selectedIndex = 0;
				if (selectedValue != null && !selectedValue.isBlank()) {
					for (int i = 0; i < listModel.size(); i++) {
						if (selectedValue.equals(listModel.get(i))) {
							selectedIndex = i;
							break;
						}
					}
				}
				list.setSelectedIndex(selectedIndex);
				list.ensureIndexIsVisible(selectedIndex);
			}
		};
		applyFilter.run();
		filterField.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent event) {
				applyFilter.run();
			}

			@Override
			public void removeUpdate(DocumentEvent event) {
				applyFilter.run();
			}

			@Override
			public void changedUpdate(DocumentEvent event) {
			}
		});

		Runnable accept = () -> {
			String choice = list.getSelectedValue();
			if (choice != null) {
				dialog.dispose();
				onSelected.accept(choice);
			}
		};
		filterField.addActionListener(event -> accept.run());
		list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent event) {
				if (event.getClickCount() >= 2) {
					accept.run();
				}
			}
		});
		list.addKeyListener(new KeyAdapter() {
			@Override
			public void keyPressed(KeyEvent event) {
				if (event.getKeyCode() == KeyEvent.VK_ENTER) {
					accept.run();
				}
			}
		});

		JButton selectButton = new JButton("Select");
		selectButton.addActionListener(event -> accept.run());
		JButton cancelButton = new JButton("Cancel");
		cancelButton.addActionListener(event -> dialog.dispose());

		JPanel top = new JPanel(new BorderLayout(4, 4));
		top.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4));
		top.add(new JLabel(fieldLabel), BorderLayout.WEST);
		top.add(filterField, BorderLayout.CENTER);

		JPanel center = new JPanel(new BorderLayout());
		center.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		center.add(new JScrollPane(list), BorderLayout.CENTER);

		JPanel buttons = new JPanel();
		buttons.add(selectButton);
		buttons.add(cancelButton);

		dialog.getContentPane().setLayout(new BorderLayout());
		dialog.getContentPane().add(top, BorderLayout.NORTH);
		dialog.getContentPane().add(center, BorderLayout.CENTER);
		dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
		dialog.pack();
		dialog.setMinimumSize(new Dimension(320, 320));
		dialog.setLocationRelativeTo(parentFor(anchor));
		filterField.requestFocusInWindow();
		dialog.setVisible(true);
	}

	/**
	 * Returns the best parent component for positioning child dialogs.
	 *
	 * @param component
	 *            anchor component.
	 * @return parent window or the component itself.
	 */
	private static Component parentFor(Component component) {
		Window owner = component == null ? null : javax.swing.SwingUtilities.getWindowAncestor(component);
		return owner == null ? component : owner;
	}

	/**
	 * Registers an independent editor window for incident-switch protection.
	 *
	 * @param window independent document root.
	 * @param data incident edited by the window.
	 */
	static void registerIncidentWindow(Window window, AppData data) {
		registerIncidentWindow(window, data, true);
	}

	/**
	 * Registers an independent incident window and whether its own visibility blocks
	 * switching. Modal descendants always block switching.
	 *
	 * @param window independent document root.
	 * @param data incident shown or edited by the window.
	 * @param blocksSwitch true when uncommitted editor presentation may exist.
	 */
	static void registerIncidentWindow(Window window, AppData data, boolean blocksSwitch) {
		INCIDENT_WINDOWS.put(window, data);
		INCIDENT_WINDOW_BLOCKING.put(window, blocksSwitch);
	}

	/**
	 * Registers a window that stays open to follow the incident, such as a role panel. It still protects against
	 * switching or closing the incident, but it never delays a refresh from the host: it re-reads the model on
	 * every change.
	 *
	 * @param window independent document root.
	 * @param data incident shown by the window.
	 */
	static void registerObservingWindow(Window window, AppData data) {
		registerIncidentWindow(window, data, true);
		OBSERVING_WINDOWS.add(window);
	}

	/**
	 * Registers an observing window that can hold typed input not yet in the model, and how it follows a document
	 * that replaces its own. Such a window delays a refresh only while the probe reports unsaved input.
	 *
	 * @param window window registered with {@link #registerObservingWindow}.
	 * @param hasUnsavedInput reports whether the window holds input that has not reached the model.
	 * @param rebinder moves the window from the replaced document to its replacement, or closes it when the item
	 *            it edits no longer exists.
	 */
	static void registerObservingEditor(Window window, java.util.function.BooleanSupplier hasUnsavedInput,
			java.util.function.BiConsumer<AppData, AppData> rebinder) {
		OBSERVING_DRAFT_PROBES.put(window, hasUnsavedInput);
		WINDOW_REBINDERS.put(window, rebinder);
	}

	/**
	 * Re-associates windows with a document that replaced theirs after a remote refresh, so switch protection and
	 * reuse still find them, and lets editors rebind to the matching item in the new document.
	 *
	 * @param previous document the windows were registered with.
	 * @param replacement document now shown.
	 */
	static void rebindIncidentWindows(AppData previous, AppData replacement) {
		if (previous == replacement) {
			return;
		}
		List<Window> affected = INCIDENT_WINDOWS.entrySet().stream().filter(entry -> entry.getValue() == previous)
				.map(java.util.Map.Entry::getKey).toList();
		INCIDENT_WINDOWS.replaceAll((window, data) -> data == previous ? replacement : data);
		RolePanelWindows.rebind(previous, replacement);
		for (Window window : affected) {
			java.util.function.BiConsumer<AppData, AppData> rebinder = WINDOW_REBINDERS.get(window);
			if (rebinder != null) {
				rebinder.accept(previous, replacement);
			}
		}
	}

	/**
	 * Lists the windows that must delay a remote refresh because they hold input that would be lost: dialogs and
	 * unit-edit windows, and observing windows only while they report unsaved typed input.
	 *
	 * @param mainWindow main incident document root.
	 * @param data active incident.
	 * @return windows that defer a remote refresh.
	 */
	static List<Window> windowsDeferringRefresh(Window mainWindow, AppData data) {
		return outstandingIncidentWindows(mainWindow, data).stream().filter(window -> {
			if (!OBSERVING_WINDOWS.contains(window)) {
				return true;
			}
			java.util.function.BooleanSupplier probe = OBSERVING_DRAFT_PROBES.get(window);
			return probe != null && probe.getAsBoolean();
		}).toList();
	}

	/**
	 * Registers how an independent incident window saves its pending edits without user input.
	 *
	 * @param window independent document root registered for the incident.
	 * @param flush saves pending edits and returns true only when nothing is left unsaved.
	 */
	static void registerIncidentWindowFlush(Window window, java.util.function.BooleanSupplier flush) {
		INCIDENT_WINDOW_FLUSH.put(window, flush);
	}

	/**
	 * Saves a window's pending edits so it can be closed without asking. Modal dialogs cannot be flushed.
	 * Windows without a registered flush have their in-progress table cells committed.
	 *
	 * @param window outstanding incident window.
	 * @return true when the window holds no unsaved edit afterwards.
	 */
	static boolean flushIncidentWindow(Window window) {
		if (window instanceof java.awt.Dialog dialog && dialog.isModal()) {
			return false;
		}
		try {
			java.util.function.BooleanSupplier flush = INCIDENT_WINDOW_FLUSH.get(window);
			if (flush != null) {
				return flush.getAsBoolean();
			}
			for (JTable table : descendantTables(window)) {
				commitTableEdits(table);
			}
			return true;
		} catch (RuntimeException exception) {
			return false;
		}
	}

	/**
	 * Collects every table below a container.
	 *
	 * @param container root to search.
	 * @return tables found, in component order.
	 */
	private static List<JTable> descendantTables(java.awt.Container container) {
		List<JTable> tables = new java.util.ArrayList<>();
		for (Component child : container.getComponents()) {
			if (child instanceof JTable table) {
				tables.add(table);
			}
			if (child instanceof java.awt.Container nested) {
				tables.addAll(descendantTables(nested));
			}
		}
		return tables;
	}

	/**
	 * Lists visible detached roots and operational dialogs editing an incident.
	 *
	 * @param mainWindow main incident document root.
	 * @param data active incident.
	 * @return windows which must be resolved before switching or closing.
	 */
	static List<Window> outstandingIncidentWindows(Window mainWindow, AppData data) {
		return java.util.Arrays.stream(Window.getWindows())
				.filter(Window::isShowing)
				.filter(window -> window != mainWindow)
				.filter(window -> INCIDENT_WINDOWS.get(window) == data
						&& INCIDENT_WINDOW_BLOCKING.getOrDefault(window, true)
						|| window instanceof java.awt.Dialog dialog
						&& dialog.getModalityType() == java.awt.Dialog.ModalityType.DOCUMENT_MODAL
						&& (documentRoot(window) == mainWindow
								|| INCIDENT_WINDOWS.get(documentRoot(window)) == data))
				.toList();
	}

	/**
	 * Resolves the ownership-tree root used by Swing document modality.
	 *
	 * @param window window to inspect.
	 * @return independent document root.
	 */
	static Window documentRoot(Window window) {
		Window root = window;
		while (root != null && root.getOwner() != null) {
			root = root.getOwner();
		}
		return root;
	}

	/**
	 * Disposes an incident's independent windows after explicit discard or close.
	 *
	 * @param data incident whose windows must no longer accept edits.
	 */
	static void disposeIncidentWindows(AppData data) {
		for (Window window : new java.util.ArrayList<>(INCIDENT_WINDOWS.keySet())) {
			if (INCIDENT_WINDOWS.get(window) == data) {
				window.dispose();
				INCIDENT_WINDOWS.remove(window);
				INCIDENT_WINDOW_BLOCKING.remove(window);
			}
		}
	}

	/**
	 * Installs left-click popup-open behavior on a combo box or its editor.
	 *
	 * @param comboBox
	 *            combo box to open.
	 * @param target
	 *            component receiving the click.
	 */
	private static void installPopupOpenOnClick(JComboBox<?> comboBox, Component target) {
		if (target == null) {
			return;
		}
		target.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent event) {
				if (event.getButton() == MouseEvent.BUTTON1 && comboBox.isEnabled() && !comboBox.isPopupVisible()) {
					javax.swing.SwingUtilities.invokeLater(comboBox::showPopup);
				}
			}
		});
	}

	/**
	 * Installs keyboard shortcuts that open a combo box popup from the focused
	 * field or editor.
	 *
	 * @param comboBox
	 *            combo box to open.
	 * @param target
	 *            focused component that should respond to the shortcut.
	 */
	private static void installPopupOpenOnKeys(JComboBox<?> comboBox, Component target) {
		if (!(target instanceof JComponent component)) {
			return;
		}
		component.registerKeyboardAction(event -> showPopup(comboBox),
				javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK),
				JComponent.WHEN_FOCUSED);
		component.registerKeyboardAction(event -> showPopup(comboBox), javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0),
				JComponent.WHEN_FOCUSED);
	}

	/**
	 * Opens a combo box popup when the control is enabled.
	 *
	 * @param comboBox
	 *            combo box to open.
	 */
	private static void showPopup(JComboBox<?> comboBox) {
		if (comboBox != null && comboBox.isEnabled()) {
			javax.swing.SwingUtilities.invokeLater(comboBox::showPopup);
		}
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
