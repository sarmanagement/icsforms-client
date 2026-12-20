/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sarmanagement.icsforms.model.AppData;

import javax.swing.JButton;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that Shared incident locations are edited and persisted in the incident model.
 */
class IncidentContextPanelTest {
	@TempDir
	Path tempDirectory;

	@Test
	void quickAddAndEditsPersistSharedIncidentLocations() throws Exception {
		AppData data = new AppData();
		AppController controller = IncidentStoreTestFixtures.controller(data);
		IncidentContextPanel[] panel = new IncidentContextPanel[1];

		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new IncidentContextPanel(controller);
			panel[0].refreshFromModel();
			button(panel[0], "Add ICP").doClick();
			JTable table = table(panel[0]);
			DefaultTableModel model = (DefaultTableModel) table.getModel();
			model.setValueAt("Fictional Incident Command Post", 0, 1);
			model.setValueAt("10 Fictional Main Street", 0, 2);
		});

		assertEquals(1, data.getIncidentLocations().size());
		assertEquals("ICP", data.getIncidentLocations().get(0).getType());
		assertEquals("Fictional Incident Command Post", data.getIncidentLocations().get(0).getName());
		assertEquals("10 Fictional Main Street", data.getIncidentLocations().get(0).getAddress());
	}

	@Test
	void periodShortcutsSetEndFromStartAndStartNow() throws Exception {
		AppData data = new AppData();
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SwingUtilities.invokeAndWait(() -> {
			IncidentContextPanel panel = new IncidentContextPanel(controller);
			panel.refreshFromModel();
			button(panel, "Start now").doClick();
			java.time.LocalDateTime start = data.getIncidentContext().getOperationalPeriodStart();
			java.time.LocalDateTime end = data.getIncidentContext().getOperationalPeriodEnd();
			assertEquals(IncidentContextPanel.defaultPeriodEnd(start, UiSupport.getDateTimeDisplayZone()), end);
			assertTrue(controller.isDirty());
			for (int hours : new int[] {8, 12, 24}) {
				button(panel, hours + " h").doClick();
				assertEquals(start.plusHours(hours), data.getIncidentContext().getOperationalPeriodEnd());
			}
		});
	}

	@Test
	void defaultPeriodEndRoundsToNearestHourEightHoursOn() {
		java.time.ZoneId utc = java.time.ZoneOffset.UTC;
		assertEquals(java.time.LocalDateTime.of(2026, 1, 1, 16, 0),
				IncidentContextPanel.defaultPeriodEnd(java.time.LocalDateTime.of(2026, 1, 1, 8, 29), utc));
		assertEquals(java.time.LocalDateTime.of(2026, 1, 1, 17, 0),
				IncidentContextPanel.defaultPeriodEnd(java.time.LocalDateTime.of(2026, 1, 1, 8, 30), utc));
		assertEquals(java.time.LocalDateTime.of(2026, 1, 2, 0, 0),
				IncidentContextPanel.defaultPeriodEnd(java.time.LocalDateTime.of(2026, 1, 1, 16, 10), utc));
	}

	@Test
	void incidentNameAndNumberShareALineAndNumberIsStoredOnTheBriefing() throws Exception {
		AppData data = new AppData();
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SwingUtilities.invokeAndWait(() -> {
			IncidentContextPanel panel = new IncidentContextPanel(controller);
			panel.refreshFromModel();
			{
				javax.swing.JTextField name = (javax.swing.JTextField) Ics205PanelTest.field(panel, "incidentNameField");
				javax.swing.JTextField number = (javax.swing.JTextField) Ics205PanelTest.field(panel,
						"incidentNumberField");
				assertSame(name.getParent(), number.getParent());
				name.setText("Fictional Search");
				number.setText("2026-0042");
				assertTrue(panel.pushToModel());
				assertEquals("Fictional Search", data.getIncidentContext().getIncidentName());
				assertEquals("2026-0042", data.getForm201().getIncidentNumber());
				data.getForm201().setIncidentNumber("2026-0043");
				panel.refreshFromModel();
				assertEquals("2026-0043", number.getText());
			}
		});
	}

	@Test
	void removeSelectedFollowsSelectionAndIsInContextMenu() throws Exception {
		AppController controller = IncidentStoreTestFixtures.controller(new AppData());
		SwingUtilities.invokeAndWait(() -> {
			IncidentContextPanel panel = new IncidentContextPanel(controller);
			panel.refreshFromModel();
			button(panel, "Add ICP").doClick();
			JTable table = table(panel);
			table.clearSelection();
			JButton remove = button(panel, "Remove selected");
			assertTrue(!remove.isEnabled());
			table.setRowSelectionInterval(0, 0);
			assertTrue(remove.isEnabled());
			assertTrue(java.util.Arrays.stream(table.getComponentPopupMenu().getComponents())
					.anyMatch(item -> item instanceof javax.swing.JMenuItem menu
							&& "Remove selected".equals(menu.getText())));
		});
	}

	@Test
	void defaultLayoutFitsWithoutScrollingAndKeepsPeriodOnOneLine() throws Exception {
		AppController controller = IncidentStoreTestFixtures.controller(new AppData());
		IncidentContextPanel[] panel = new IncidentContextPanel[1];
		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new IncidentContextPanel(controller);
			panel[0].refreshFromModel();
			JTable locations = table(panel[0]);
			assertEquals(5 * locations.getRowHeight(), locations.getPreferredScrollableViewportSize().height);
			assertTrue(panel[0].getPreferredSize().height <= 640, "preferred height " + panel[0].getPreferredSize().height);
		});
	}

	/**
	 * Finds a button by its visible label.
	 *
	 * @param root component tree root.
	 * @param label button text.
	 * @return matching button.
	 */
	private static JButton button(Component root, String label) {
		if (root instanceof JButton button && label.equals(button.getText())) {
			return button;
		}
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				JButton found = buttonOrNull(child, label);
				if (found != null) {
					return found;
				}
			}
		}
		throw new IllegalStateException("Button not found: " + label);
	}

	/**
	 * Searches descendants for a matching button without throwing during traversal.
	 *
	 * @param root component tree root.
	 * @param label button text.
	 * @return matching button or null.
	 */
	private static JButton buttonOrNull(Component root, String label) {
		if (root instanceof JButton button && label.equals(button.getText())) {
			return button;
		}
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				JButton found = buttonOrNull(child, label);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	/**
	 * Reads the shared location table for focused editor assertions.
	 *
	 * @param panel shared context panel.
	 * @return editable incident locations.
	 */
	private static JTable table(IncidentContextPanel panel) {
		try {
			Field field = IncidentContextPanel.class.getDeclaredField("locationsTable");
			field.setAccessible(true);
			return (JTable) field.get(panel);
		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
