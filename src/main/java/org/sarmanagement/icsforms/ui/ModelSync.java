/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;
import javax.swing.DefaultListModel;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

/**
 * Helpers that keep Swing models and widgets in step with document data: text-change listeners, change-only
 * updates that preserve caret and selection, list and table reconciliation, and table edit commits.
 */
final class ModelSync {

	private ModelSync() {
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
}
