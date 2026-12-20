/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

class TableActionsTest {
	@Test
	void buttonsFollowSelectionAndExtraConditions() {
		DefaultTableModel model = new DefaultTableModel(new Object[] {"a"}, 0);
		model.addRow(new Object[] {"1"});
		model.addRow(new Object[] {"2"});
		JTable table = new JTable(model);
		JButton remove = new JButton("Remove selected");
		JButton up = new JButton("Move up");
		TableActions.enableOnSelection(table, remove);
		TableActions.enableWhen(table, up, row -> row > 0);
		assertFalse(remove.isEnabled());
		assertFalse(up.isEnabled());
		table.setRowSelectionInterval(0, 0);
		assertTrue(remove.isEnabled());
		assertFalse(up.isEnabled());
		table.setRowSelectionInterval(1, 1);
		assertTrue(up.isEnabled());
		model.removeRow(1);
		assertFalse(remove.isEnabled());
	}

	@Test
	void contextMenuMirrorsButtonsWithoutDuplicatesAndFollowsEnabledState() {
		JTable table = new JTable(new DefaultTableModel(new Object[] {"a"}, 1));
		JButton edit = new JButton("Edit selected…");
		AtomicInteger clicks = new AtomicInteger();
		edit.addActionListener(event -> clicks.incrementAndGet());
		edit.setEnabled(false);
		JPopupMenu menu = TableActions.installContextMenu(table, edit);
		TableActions.installContextMenu(table, edit);
		assertEquals(1, menu.getComponentCount());
		JMenuItem item = (JMenuItem) menu.getComponent(0);
		assertFalse(item.isEnabled());
		edit.setEnabled(true);
		assertTrue(item.isEnabled());
		item.doClick(0);
		assertEquals(1, clicks.get());
	}

	@Test
	void countedSectionTitleTracksRowCount() {
		DefaultTableModel model = new DefaultTableModel(new Object[] {"a"}, 2);
		JTable table = new JTable(model);
		javax.swing.JPanel panel = UiSupport.countedSection(new javax.swing.JPanel(), "Resources Assigned", table);
		javax.swing.border.TitledBorder border = (javax.swing.border.TitledBorder) panel.getBorder();
		assertEquals("Resources Assigned (2)", border.getTitle());
		model.addRow(new Object[] {"x"});
		assertEquals("Resources Assigned (3)", border.getTitle());
		model.setRowCount(0);
		assertEquals("Resources Assigned (0)", border.getTitle());
		assertEquals("Resources Assigned", panel.getAccessibleContext().getAccessibleName());
	}
}
