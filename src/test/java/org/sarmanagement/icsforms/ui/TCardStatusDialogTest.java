/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.TCard;
import org.sarmanagement.icsforms.model.TCardType;

class TCardStatusDialogTest {
	@Test
	void resourcesMoveFromRequestedToEnrouteToOnSceneAndDemobilized() throws Exception {
		TCard requested = card("Rita Requested", "Requested");
		TCard onScene = card("Olive Onscene", "");
		AppData data = new AppData();
		data.setTCards(List.of(requested, onScene));
		AppController controller = IncidentStoreTestFixtures.controller(data);
		TCardPanel panel = new TCardPanel(controller);

		SwingUtilities.invokeAndWait(() -> {
			panel.refreshFromModel();
			TCardStatusDialog dialog = new TCardStatusDialog(() -> panel.cardsForTest(), panel::applyLifecycle, true);
			JTabbedPane tabs = (JTabbedPane) dialog.content();
			assertEquals("Requested / enroute (1)", tabs.getTitleAt(0));
			assertEquals("On scene (1)", tabs.getTitleAt(1));
			assertEquals("Demobilized (0)", tabs.getTitleAt(2));

			JTable incoming = dialog.tableAt(0);
			JButton checkIn = button(tabs, "Check in on scene");
			JButton markEnroute = button(tabs, "Mark enroute");
			assertFalse(checkIn.isEnabled());
			incoming.setRowSelectionInterval(0, 0);
			assertTrue(checkIn.isEnabled());
			markEnroute.doClick();
			assertEquals("Enroute", statusOf(panel, "Rita Requested"));
			assertEquals(1, incoming.getRowCount());

			incoming.setRowSelectionInterval(0, 0);
			checkIn.doClick();
			assertEquals("Available", statusOf(panel, "Rita Requested"));
			assertEquals(0, incoming.getRowCount());
			assertEquals("On scene (2)", tabs.getTitleAt(1));
			assertTrue(controller.isDirty());

			JTable scene = dialog.tableAt(1);
			for (int row = 0; row < scene.getRowCount(); row++) {
				scene.addRowSelectionInterval(row, row);
			}
			button(tabs, "Demobilize").doClick();
			assertEquals("Demobilized (2)", tabs.getTitleAt(2));

			dialog.tableAt(2).setRowSelectionInterval(0, 0);
			button(tabs, "Return to scene (check in)").doClick();
			assertEquals("Demobilized (1)", tabs.getTitleAt(2));
		});
	}

	@Test
	void stageTablesCanBeFilteredAndSorted() throws Exception {
		AppData data = new AppData();
		data.setTCards(List.of(card("Bravo", "Requested"), card("Alpha", "Requested"), card("Charlie", "Enroute")));
		TCardPanel panel = new TCardPanel(IncidentStoreTestFixtures.controller(data));
		SwingUtilities.invokeAndWait(() -> {
			panel.refreshFromModel();
			TCardStatusDialog dialog = new TCardStatusDialog(() -> panel.cardsForTest(), panel::applyLifecycle, true);
			java.awt.Container tab = (java.awt.Container) ((JTabbedPane) dialog.content()).getComponentAt(0);
			javax.swing.JTextField filter = (javax.swing.JTextField) find(tab, javax.swing.JTextField.class);
			javax.swing.JComboBox<?> sort = (javax.swing.JComboBox<?>) find(tab, javax.swing.JComboBox.class);
			javax.swing.JCheckBox descending = (javax.swing.JCheckBox) find(tab, javax.swing.JCheckBox.class);
			JTable table = dialog.tableAt(0);
			assertEquals(3, table.getRowCount());
			filter.setText("alp");
			assertEquals(1, table.getRowCount());
			filter.setText("requested");
			assertEquals(0, table.getRowCount());
			filter.setText("");
			sort.setSelectedIndex(1);
			assertEquals("Alpha", String.valueOf(table.getValueAt(0, 0)).split(" ")[0]);
			descending.doClick();
			assertEquals("Charlie", String.valueOf(table.getValueAt(0, 0)).split(" ")[0]);
		});
	}

	@Test
	void onSceneTabShowsAssignmentColumn() throws Exception {
		AppData data = new AppData();
		data.setTCards(List.of(card("Olive Onscene", "Available")));
		TCardPanel panel = new TCardPanel(IncidentStoreTestFixtures.controller(data));
		SwingUtilities.invokeAndWait(() -> {
			panel.refreshFromModel();
			TCardStatusDialog dialog = new TCardStatusDialog(() -> panel.cardsForTest(), panel::applyLifecycle, true)
					.withAssignments(c -> "T-5 Search north");
			assertEquals("Assignment", dialog.tableAt(1).getColumnName(6));
			assertEquals("T-5 Search north", dialog.tableAt(1).getValueAt(0, 6));
			assertEquals(6, dialog.tableAt(0).getColumnCount());
			assertEquals("", panel.assignmentLabel(card("Nobody", "")));
		});
	}

	private static java.awt.Component find(java.awt.Container root, Class<?> type) {
		for (java.awt.Component child : root.getComponents()) {
			if (type.isInstance(child)) {
				return child;
			}
			if (child instanceof java.awt.Container container) {
				java.awt.Component found = find(container, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	@Test
	void addButtonsPassTheInitialStatusAndExistingIncomingResourcesAreFound() throws Exception {
		TCard requested = card("Rita Requested", "Requested");
		TCard enroute = card("Eli Enroute", "Enroute");
		TCard onScene = card("Olive Onscene", "Available");
		AppData data = new AppData();
		data.setTCards(List.of(requested, enroute, onScene));
		TCardPanel panel = new TCardPanel(IncidentStoreTestFixtures.controller(data));
		SwingUtilities.invokeAndWait(() -> {
			panel.refreshFromModel();
			List<String> statuses = new java.util.ArrayList<>();
			TCardStatusDialog dialog = new TCardStatusDialog(() -> panel.cardsForTest(), panel::applyLifecycle, true,
					(owner, status) -> statuses.add(status));
			JTabbedPane tabs = (JTabbedPane) dialog.content();
			button(tabs, "Add requested resource…").doClick();
			button(tabs, "Add resource…").doClick();
			assertEquals(List.of("Requested", "Available"), statuses);
			assertTrue(button(tabs, "Add requested resource…").isEnabled());

			assertEquals(requested.peekResourceId(), panel.findIncomingMatch(card("rita requested", "")).peekResourceId());
			assertEquals(enroute.peekResourceId(), panel.findIncomingMatch(card("Eli Enroute", "")).peekResourceId());
			assertNull(panel.findIncomingMatch(card("Olive Onscene", "")));
			assertNull(panel.findIncomingMatch(card("Someone New", "")));
		});
	}

	@Test
	void directoryShowsRequestedAndDemobilizedResourcesAndOffersAllStatuses() throws Exception {
		AppData data = new AppData();
		TCard engine = card("", "Requested");
		engine.setCardType(TCardType.ENGINE);
		engine.setResourceIdentifier("Engine 5");
		data.setTCards(List.of(engine, card("Dana Demob", "Demobilized")));
		TCardPanel panel = new TCardPanel(IncidentStoreTestFixtures.controller(data));
		SwingUtilities.invokeAndWait(() -> {
			panel.refreshFromModel();
			JTable directory = (JTable) read(panel, "directoryTable");
			assertEquals(2, directory.getRowCount());
			@SuppressWarnings("unchecked")
			JComboBox<String> status = (JComboBox<String>) read(panel, "directoryStatusFilter");
			for (String expected : List.of("Requested", "Enroute", "Available", "Assigned", "Out of Service",
					"Demobilized")) {
				boolean found = false;
				for (int i = 0; i < status.getItemCount(); i++) {
					found |= expected.equals(status.getItemAt(i));
				}
				assertTrue(found, expected);
			}
			status.setSelectedItem("Demobilized");
			assertEquals(1, directory.getRowCount());
		});
	}

	private static TCard card(String name, String status) {
		TCard card = new TCard();
		card.setCardType(TCardType.PERSONNEL);
		card.setPersonName(name);
		card.setStatus(status);
		return card;
	}

	private static String statusOf(TCardPanel panel, String name) {
		return panel.cardsForTest().stream().filter(card -> name.equals(card.getPersonName())).findFirst()
				.orElseThrow().getStatus();
	}

	private static Object read(TCardPanel panel, String name) {
		try {
			Field field = TCardPanel.class.getDeclaredField(name);
			field.setAccessible(true);
			return field.get(panel);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private static JButton button(Container root, String text) {
		for (Component component : root.getComponents()) {
			if (component instanceof JButton button && text.equals(button.getText())) {
				return button;
			}
			if (component instanceof Container container) {
				JButton found = findButton(container, text);
				if (found != null) {
					return found;
				}
			}
		}
		throw new AssertionError("No button " + text);
	}

	private static JButton findButton(Container root, String text) {
		for (Component component : root.getComponents()) {
			if (component instanceof JButton button && text.equals(button.getText())) {
				return button;
			}
			if (component instanceof Container container) {
				JButton found = findButton(container, text);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}
}
