/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntPredicate;
import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;

/**
 * Shared conventions for the buttons that belong to a table: buttons sit below the table, buttons that act on rows are
 * enabled only while a row is selected, and every row action is also offered in the table's context menu.
 */
final class TableActions {
	private TableActions() {
	}

	/**
	 * Tells whether the table currently has a valid selected row.
	 *
	 * @param table table to inspect.
	 * @return true when a selected view row exists.
	 */
	static boolean hasSelection(JTable table) {
		int row = table.getSelectedRow();
		return row >= 0 && row < table.getRowCount();
	}

	/**
	 * Enables the buttons only while a row of the table is selected.
	 *
	 * @param table table whose selection drives the buttons.
	 * @param buttons buttons that act on the selected row.
	 */
	static void enableOnSelection(JTable table, AbstractButton... buttons) {
		for (AbstractButton button : buttons) {
			enableWhen(table, button, row -> true);
		}
	}

	/**
	 * Enables a button only while a row is selected and the condition accepts the selected view row.
	 *
	 * @param table table whose selection drives the button.
	 * @param button button that acts on the selected row.
	 * @param condition extra condition on the selected view row, such as "not the first row".
	 */
	static void enableWhen(JTable table, AbstractButton button, IntPredicate condition) {
		Runnable update = () -> button.setEnabled(hasSelection(table) && condition.test(table.getSelectedRow()));
		table.getSelectionModel().addListSelectionListener(event -> update.run());
		table.addPropertyChangeListener("model", event -> {
			update.run();
			if (event.getNewValue() instanceof javax.swing.table.TableModel model) {
				model.addTableModelListener(change -> update.run());
			}
		});
		table.getModel().addTableModelListener(event -> update.run());
		update.run();
	}

	/**
	 * Mirrors the buttons into the table's context menu, so each button action is also available from a right click
	 * on a row. A right click first selects the row under the pointer. Buttons already represented by a menu item with
	 * the same text are not added twice, and the menu items follow the buttons' enabled state.
	 *
	 * @param table table to extend.
	 * @param buttons buttons whose actions the menu should offer, in menu order.
	 * @return the table's context menu.
	 */
	static JPopupMenu installContextMenu(JTable table, AbstractButton... buttons) {
		JPopupMenu menu = table.getComponentPopupMenu();
		if (menu == null) {
			menu = new JPopupMenu();
			table.setComponentPopupMenu(menu);
			table.addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent event) {
					selectRowAt(table, event);
				}

				@Override
				public void mouseReleased(MouseEvent event) {
					selectRowAt(table, event);
				}
			});
		}
		for (AbstractButton button : buttons) {
			String text = plainText(button);
			boolean present = false;
			for (Component existing : menu.getComponents()) {
				if (existing instanceof JMenuItem item && plainText(item).equals(text)) {
					present = true;
				}
			}
			if (!present) {
				menu.add(mirror(button));
			}
		}
		return menu;
	}

	/**
	 * Selects the row under a popup-trigger mouse event unless that row is already part of the selection.
	 *
	 * @param table table that was clicked.
	 * @param event mouse event.
	 */
	private static void selectRowAt(JTable table, MouseEvent event) {
		if (!event.isPopupTrigger()) {
			return;
		}
		Point point = event.getPoint();
		int row = table.rowAtPoint(point);
		if (row >= 0 && !table.isRowSelected(row)) {
			table.setRowSelectionInterval(row, row);
		}
	}

	/**
	 * Builds a menu item that clicks the button and tracks its text and enabled state.
	 *
	 * @param button source button.
	 * @return menu item.
	 */
	private static JMenuItem mirror(AbstractButton button) {
		JMenuItem item = new JMenuItem(button.getText());
		item.setEnabled(button.isEnabled());
		item.addActionListener(event -> button.doClick(0));
		button.addPropertyChangeListener(change -> {
			if ("enabled".equals(change.getPropertyName())) {
				item.setEnabled(button.isEnabled());
			} else if ("text".equals(change.getPropertyName())) {
				item.setText(button.getText());
			}
		});
		return item;
	}

	/**
	 * Normalizes menu and button text for duplicate detection.
	 *
	 * @param button button or menu item.
	 * @return text without ellipsis or mnemonic markers.
	 */
	private static String plainText(AbstractButton button) {
		String text = button.getText() == null ? "" : button.getText();
		return text.replace("…", "").replace("...", "").replace("&", "").trim().toLowerCase(java.util.Locale.ROOT);
	}
}
