/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;

/**
 * Form-building helpers: grid-bag form panels and labelled rows, required-field marking, standard text
 * controls, titled sections, button bars, inline captioned rows and null-safe cell/text readers.
 */
final class FormSupport {
	static final Color REQUIRED_FIELD_BACKGROUND = new Color(255, 248, 225);
	private static final String FORM_SPACER_PROPERTY = "uiSupport.formSpacer";

	private FormSupport() {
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

	static void addRow(JPanel panel, int row, String label, JComponent component, boolean required) {
		JLabel fieldLabel = new JLabel(required ? label + " (required)" : label);
		fieldLabel.setLabelFor(A11ySupport.labelTarget(component));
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

	static void updateBottomSpacer(JPanel panel, int row) {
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

	static void markRequired(JComponent component, String label) {
		applyRequiredBackground(component);
		JComponent accessibleTarget = A11ySupport.labelTarget(component);
		if (accessibleTarget != component && component.getClientProperty(A11ySupport.LABEL_TARGET_PROPERTY) != null) {
			applyRequiredBackground(accessibleTarget);
		}
		String existingDescription = accessibleTarget.getAccessibleContext().getAccessibleDescription();
		String requiredDescription = label + " is a required field.";
		accessibleTarget.getAccessibleContext()
				.setAccessibleDescription(existingDescription == null || existingDescription.isBlank()
						? requiredDescription
						: existingDescription + " " + requiredDescription);
	}

	static void applyRequiredBackground(JComponent component) {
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
	static JPanel inlineFieldPanel(UiSupport.LabeledField... fields) {
		JPanel panel = new JPanel(new java.awt.GridLayout(1, fields.length, 8, 0));
		panel.setOpaque(false);
		for (UiSupport.LabeledField field : fields) {
			JPanel cell = new JPanel(new BorderLayout(0, 2));
			cell.setOpaque(false);
			cell.add(new JLabel(field.label()), BorderLayout.NORTH);
			cell.add(field.component(), BorderLayout.CENTER);
			panel.add(cell);
		}
		return panel;
	}

	/**
	 * Builds one line holding an incident name field followed by a captioned incident number field, for use as the
	 * component of a row labelled with the name caption.
	 *
	 * @param nameField incident name input, which takes the spare width.
	 * @param numberLabel caption for the number field.
	 * @param numberField incident number input.
	 * @return transparent panel with both inputs on a single line.
	 */
	static JPanel nameAndNumberRow(JTextField nameField, String numberLabel, JTextField numberField) {
		JPanel panel = new JPanel(new java.awt.GridBagLayout());
		panel.setOpaque(false);
		java.awt.GridBagConstraints constraints = new java.awt.GridBagConstraints();
		constraints.fill = java.awt.GridBagConstraints.HORIZONTAL;
		constraints.weightx = 1.0;
		panel.add(nameField, constraints);
		JLabel label = new JLabel(numberLabel);
		label.setLabelFor(numberField);
		constraints = new java.awt.GridBagConstraints();
		constraints.insets = new java.awt.Insets(0, 12, 0, 6);
		panel.add(label, constraints);
		numberField.setColumns(14);
		constraints = new java.awt.GridBagConstraints();
		panel.add(numberField, constraints);
		return panel;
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
	 * Titles a section with the row count of its table, for example "Resources Assigned (36)", and keeps the count
	 * current as rows are added, removed or replaced. The accessible name stays the plain title.
	 *
	 * @param <T> panel type.
	 * @param component panel to title.
	 * @param title base title without the count.
	 * @param table table whose row count is shown.
	 * @return the same panel.
	 */
	static <T extends JComponent> T countedSection(T component, String title, javax.swing.JTable table) {
		component.getAccessibleContext().setAccessibleName(title);
		javax.swing.border.TitledBorder border = BorderFactory.createTitledBorder(title);
		component.setBorder(border);
		Runnable update = () -> {
			border.setTitle(title + " (" + table.getRowCount() + ")");
			component.repaint();
		};
		update.run();
		table.getModel().addTableModelListener(e -> update.run());
		return component;
	}

	/**
	 * Wraps a stack of regions in a scroll pane that scrolls vertically only when the viewport is shorter than the
	 * content, and otherwise lets the content fill the viewport, so a table inside never collapses to nothing.
	 *
	 * @param content content whose preferred height must stay reachable.
	 * @return scroll pane showing the content at the viewport width.
	 */
	static JScrollPane verticalScroll(JComponent content) {
		return verticalScroll(content, true);
	}

	/**
	 * Wraps content in a scroll pane that follows the viewport width and always scrolls vertically at the content's
	 * preferred height, never stretching or squeezing it.
	 *
	 * @param content content to scroll.
	 * @param fillHeight whether content grows to fill a taller viewport.
	 * @return scroll pane showing the content at the viewport width.
	 */
	static JScrollPane verticalScroll(JComponent content, boolean fillHeight) {
		compactDefaultTables(content);
		ViewportTrackingPanel view = new ViewportTrackingPanel(new BorderLayout());
		view.fillHeight = fillHeight;
		view.add(content, BorderLayout.CENTER);
		JScrollPane scroll = new JScrollPane(view);
		scroll.setBorder(BorderFactory.createEmptyBorder());
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		return scroll;
	}

	/**
	 * Gives tables that still have Swing's 450x400 default viewport a compact height, so several tables stacked in a
	 * scrolled page do not demand a full 400 pixels each.
	 *
	 * @param root container to search.
	 */
	private static void compactDefaultTables(Component root) {
		if (root instanceof javax.swing.JTable table
				&& table.getPreferredScrollableViewportSize().equals(new java.awt.Dimension(450, 400))) {
			table.setPreferredScrollableViewportSize(
					new java.awt.Dimension(450, Math.max(table.getRowHeight(), 16) * 6));
		}
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				compactDefaultTables(child);
			}
		}
	}

	/** Scroll view that follows the viewport width, and its height whenever the content fits. */
	private static final class ViewportTrackingPanel extends JPanel implements javax.swing.Scrollable {
		private static final long serialVersionUID = 1L;
		/** Whether the view stretches to a taller viewport. */
		private boolean fillHeight = true;

		/**
		 * Creates the view.
		 *
		 * @param layout layout manager for the single content region.
		 */
		ViewportTrackingPanel(java.awt.LayoutManager layout) {
			super(layout);
		}

		/** {@inheritDoc} */
		@Override
		public java.awt.Dimension getPreferredScrollableViewportSize() {
			return getPreferredSize();
		}

		/** {@inheritDoc} */
		@Override
		public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
			return 16;
		}

		/** {@inheritDoc} */
		@Override
		public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
			return Math.max(16, visible.height - 16);
		}

		/** {@inheritDoc} */
		@Override
		public boolean getScrollableTracksViewportWidth() {
			return true;
		}

		/** {@inheritDoc} */
		@Override
		public boolean getScrollableTracksViewportHeight() {
			return fillHeight && getParent() instanceof JViewport viewport && viewport.getHeight() >= getPreferredSize().height;
		}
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
}
