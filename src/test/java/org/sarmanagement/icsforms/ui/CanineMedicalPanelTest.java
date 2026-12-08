/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.IncidentLocation;
import org.sarmanagement.icsforms.model.MedicalPlan;
import org.sarmanagement.icsforms.model.VetFacility;
import org.sarmanagement.icsforms.medical.AddressGeocoder;
import org.sarmanagement.icsforms.medical.GeoPoint;

import javax.swing.JLabel;
import javax.swing.JButton;
import javax.swing.AbstractButton;
import javax.swing.JEditorPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies canine editor role pickers and the simplified veterinary controls. */
class CanineMedicalPanelTest {
	@TempDir
	Path tempDirectory;

	@Test
	void canineEditorUsesPersonPickersWithoutRedundantDvmOrAvailabilityRouteOption() throws Exception {
		AppController controller = IncidentStoreTestFixtures.controller(new AppData());
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);

		SwingUtilities.invokeAndWait(() -> {
			assertTrue(field(panel, "preparedBy").getClientProperty("uiSupport.namePicker.open")
					instanceof Consumer<?>);
			assertTrue(field(panel, "safetyOfficer").getClientProperty("uiSupport.namePicker.open")
					instanceof Consumer<?>);
			assertFalse(hasLabel(panel, "DVM"));
			assertFalse(hasLabel(panel, "Also route unknown 24-hour status (not confirmed)"));
		});
	}

	@Test
	void linkedVeterinaryPersonnelListsOnlyLinkedPeopleAndKeepsMissingLinks() throws Exception {
		AppData data = new AppData();
		org.sarmanagement.icsforms.model.TCard linked = new org.sarmanagement.icsforms.model.TCard();
		linked.setPersonName("Linked Vet");
		org.sarmanagement.icsforms.model.TCard other = new org.sarmanagement.icsforms.model.TCard();
		other.setPersonName("Unlinked Person");
		data.getTCards().addAll(List.of(linked, other));
		data.getCanineMedicalPlan().setVeterinaryPersonnelResourceIds(List.of(linked.getResourceId(), "gone"));
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);

		SwingUtilities.invokeAndWait(() -> {
			javax.swing.DefaultListModel<?> model = (javax.swing.DefaultListModel<?>) fieldValue(panel,
					"linkedPersonnel");
			assertEquals(2, model.size());
			assertTrue(model.get(0).toString().startsWith("Linked Vet"));
			assertTrue(model.get(1).toString().contains("missing personnel T-card gone"));
			assertEquals(List.of(linked.getResourceId(), "gone"),
					data.getCanineMedicalPlan().getVeterinaryPersonnelResourceIds());
		});
	}

	@Test
	void localStoreCanineEditorInputIsNeverBlockedByNewerModelRevision() throws Exception {
		AppData data = new AppData();
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);
		JTextArea procedures = (JTextArea) fieldValue(panel, "procedures");
		JLabel status = (JLabel) fieldValue(panel, "status");

		SwingUtilities.invokeAndWait(() -> {
			controller.markDirty();
			data.getCanineMedicalPlan().setEmergencyProcedures("Newer role-panel value");
			procedures.setText("Stale full-editor value");
			assertEquals("Stale full-editor value", data.getCanineMedicalPlan().getEmergencyProcedures());
			assertFalse(status.getText().contains("is stale"));
			controller.close();
		});
	}

	@Test
	void shortVeterinaryTabScrollsAndKeepsDirectoryTableUsable() throws Exception {
		org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
		AppController controller = IncidentStoreTestFixtures.controller(new AppData());
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);
		javax.swing.JFrame[] holder = new javax.swing.JFrame[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				javax.swing.JFrame frame = new javax.swing.JFrame();
				holder[0] = frame;
				frame.add(panel);
				panel.workspaceTabs().setSelectedIndex(1);
				javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) panel.workspaceTabs().getComponentAt(1);
				JTable directory = (JTable) fieldValue(panel, "directoryTable");
				frame.setSize(1100, 380);
				frame.setVisible(true);
				frame.validate();
				assertTrue(scroll.getVerticalScrollBar().isVisible(), "scrolls when short");
				assertTrue(directory.getParent().getParent().getHeight() >= directory.getRowHeight() * 6,
						"directory table keeps usable height");
				frame.setSize(1100, 1600);
			});
			// The native window resize is asynchronous, so wait for it outside the event dispatch thread.
			long deadline = System.currentTimeMillis() + 5000;
			int[] height = new int[1];
			while (height[0] < 1000 && System.currentTimeMillis() < deadline) {
				Thread.sleep(50);
				SwingUtilities.invokeAndWait(() -> height[0] = holder[0].getHeight());
			}
			SwingUtilities.invokeAndWait(() -> {
				javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) panel.workspaceTabs().getComponentAt(1);
				holder[0].validate();
				holder[0].validate();
				assertFalse(scroll.getVerticalScrollBar().isVisible(), "no scroll bar when tall: view wants "
						+ scroll.getViewport().getView().getPreferredSize().height + ", viewport "
						+ scroll.getViewport().getHeight() + ", frame " + holder[0].getHeight());
			});
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (holder[0] != null) {
					holder[0].dispose();
				}
			});
		}
	}

	@Test
	void caninePlanHasMatchingSectionsAndCanSelectSharedRoutingBase() throws Exception {
		AppData data = new AppData();
		IncidentLocation base = new IncidentLocation();
		base.setType("Base");
		base.setName("Fictional Base");
		base.setAddress("1 Fictional Road");
		data.getIncidentLocations().add(base);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);

		SwingUtilities.invokeAndWait(() -> {
			assertEquals(3, panel.planSectionTabs().getTabCount());
			assertEquals("Aid Stations & Special Procedures", panel.planSectionTabs().getTitleAt(0));
			assertEquals("Transportation", panel.planSectionTabs().getTitleAt(1));
			assertEquals("Veterinary Hospitals (0)", panel.planSectionTabs().getTitleAt(2));
			javax.swing.table.DefaultTableModel accepted = (javax.swing.table.DefaultTableModel) ((JTable) fieldValue(
					panel, "selectionTable")).getModel();
			accepted.addRow(new Object[accepted.getColumnCount()]);
			assertEquals("Veterinary Hospitals (1)", panel.planSectionTabs().getTitleAt(2));
			accepted.setRowCount(0);
			assertEquals("Veterinary Hospitals (0)", panel.planSectionTabs().getTitleAt(2));
			Component aidAndProcedures = panel.planSectionTabs().getComponentAt(0);
			assertTrue(containsComponent(aidAndProcedures, (javax.swing.JTextArea) fieldValue(panel, "aidStations")));
			assertTrue(containsComponent(aidAndProcedures, (javax.swing.JTextArea) fieldValue(panel, "procedures")));
			assertTrue(containsComponent(aidAndProcedures, (JTextField) fieldValue(panel, "poisonContact")));
			assertTrue(containsComponent(panel.planSectionTabs().getComponentAt(1),
					(javax.swing.JTextArea) fieldValue(panel, "transportServices")));
			javax.swing.JCheckBox aviation = (javax.swing.JCheckBox) fieldValue(panel, "aviationUsed");
			assertTrue(containsComponent(panel.planSectionTabs().getComponentAt(1), aviation));
			assertFalse(containsComponent(aidAndProcedures, aviation));
			@SuppressWarnings("unchecked")
			javax.swing.JComboBox<Object> choices =
					(javax.swing.JComboBox<Object>) fieldValue(panel, "routingBaseLocations");
			choices.setSelectedIndex(1);
		});

		assertEquals(base.getId(), data.getCanineRoutingBaseLocationId());
		assertEquals("Fictional Base", data.getStagingLocation().getLabel());
		assertEquals("1 Fictional Road", data.getStagingLocation().getAddress());
	}

	@Test
	void canineTransportEditorCopiesAmbulanceRecordsFromHumanPlanWithoutDuplicates() throws Exception {
		AppData data = new AppData();
		MedicalPlan.TransportService ambulance = new MedicalPlan.TransportService();
		ambulance.setService("Regional Ambulance");
		ambulance.setLocation("Incident base");
		ambulance.setContactNumbers("555-0100");
		ambulance.setLevelOfService("BLS");
		data.getMedicalPlan().getTransportServices().add(ambulance);
		MedicalPlan.TransportService other = new MedicalPlan.TransportService();
		other.setService("Air Support");
		data.getMedicalPlan().getTransportServices().add(other);
		CanineMedicalPanel panel = new CanineMedicalPanel(IncidentStoreTestFixtures.controller(data), tempDirectory);

		SwingUtilities.invokeAndWait(() -> {
			assertEquals(1, panel.addAmbulanceServicesFromMedicalPlan());
			assertEquals(0, panel.addAmbulanceServicesFromMedicalPlan());
			panel.pushToModel();
		});

		MedicalPlan.TransportService copied = data.getCanineMedicalPlan().getTransportServiceEntries().get(0);
		assertEquals("Regional Ambulance", copied.getService());
		assertEquals("Incident base", copied.getLocation());
		assertEquals("555-0100", copied.getContactNumbers());
		assertEquals("BLS", copied.getLevelOfService());
		assertEquals(1, ((JTable) fieldValue(panel, "transportTable")).getRowCount());
	}

	@Test
	void canineTransportIdsSurviveNoOpFlushesAndRowMutations() throws Exception {
		AppData data = new AppData();
		MedicalPlan.TransportService first = new MedicalPlan.TransportService();
		first.setService("First transport");
		MedicalPlan.TransportService second = new MedicalPlan.TransportService();
		second.setService("Second transport");
		data.getCanineMedicalPlan().getTransportServiceEntries().addAll(List.of(first, second));
		CanineMedicalPanel panel = new CanineMedicalPanel(IncidentStoreTestFixtures.controller(data), tempDirectory);
		String firstId = first.getId();
		String secondId = second.getId();

		SwingUtilities.invokeAndWait(() -> {
			DefaultTableModel model = (DefaultTableModel) fieldValue(panel, "transportModel");
			panel.pushToModel();
			panel.pushToModel();
			assertEquals(List.of(firstId, secondId), data.getCanineMedicalPlan().getTransportServiceEntries().stream()
					.map(MedicalPlan.TransportService::getId).toList());

			model.moveRow(0, 0, 1);
			panel.pushToModel();
			assertEquals(List.of(secondId, firstId), data.getCanineMedicalPlan().getTransportServiceEntries().stream()
					.map(MedicalPlan.TransportService::getId).toList());

			model.addRow(new Object[] {"New transport", "", "", "", "", "", null});
			panel.pushToModel();
			String newId = data.getCanineMedicalPlan().getTransportServiceEntries().get(2).getId();
			assertFalse(List.of(firstId, secondId).contains(newId));
			panel.pushToModel();
			assertEquals(newId, data.getCanineMedicalPlan().getTransportServiceEntries().get(2).getId());

			model.removeRow(1);
			panel.pushToModel();
			assertEquals(List.of(secondId, newId), data.getCanineMedicalPlan().getTransportServiceEntries().stream()
					.map(MedicalPlan.TransportService::getId).toList());
			panel.refreshFromModel();
			panel.pushToModel();
			assertEquals(List.of(secondId, newId), data.getCanineMedicalPlan().getTransportServiceEntries().stream()
					.map(MedicalPlan.TransportService::getId).toList());
		});
	}

	@Test
	void removingFacilityWhileItsDirectoryCellIsBeingEditedDoesNotWriteToDeletedRow() throws Exception {
		AppData data = new AppData();
		data.getVetDirectory().getFacilities().add(new org.sarmanagement.icsforms.model.VetFacility());
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel[] panel = new CanineMedicalPanel[1];

		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new CanineMedicalPanel(controller, tempDirectory);
			JTable table = (JTable) fieldValue(panel[0], "directoryTable");
			assertTrue(table.editCellAt(0, 1));
			((JTextField) table.getEditorComponent()).setText("Incomplete facility");
			table.setRowSelectionInterval(0, 0);

			panel[0].removeDirectoryRows(new int[]{0});
		});

		assertEquals(0, data.getVetDirectory().getFacilities().size());
		assertEquals(0, ((JTable) fieldValue(panel[0], "directoryTable")).getRowCount());
	}

	@Test
	void confirmedFacilityGeocodePersistsForStreetCityStateAndZipAddress() throws Exception {
		AppData data = new AppData();
		VetFacility facility = new VetFacility();
		facility.setName("Fictional Veterinary Hospital");
		facility.setAddress("350 South Huntington Avenue");
		facility.setTown("Boston");
		facility.setState("MA");
		facility.setPostalCode("02130");
		data.getVetDirectory().getFacilities().add(facility);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);
		AddressGeocoder.Candidate candidate = new AddressGeocoder.Candidate(
				"350 South Huntington Avenue, Boston, MA", new GeoPoint(42.3, -71.1), 0.9);
		String address = "350 South Huntington Avenue, Boston, MA, 02130";

		boolean[] applied = new boolean[1];
		SwingUtilities.invokeAndWait(() ->
				applied[0] = panel.applyGeocodedVetCandidate(data, facility.getId(), address, candidate));

		assertTrue(applied[0]);
		assertEquals(42.3, data.getVetDirectory().getFacilities().get(0).getLatitude());
		assertEquals(-71.1, data.getVetDirectory().getFacilities().get(0).getLongitude());
		assertEquals("openrouteservice-geocoder",
				data.getVetDirectory().getFacilities().get(0).getGeocodingProvider());
	}

	@Test
	void routingActionsRequireCoordinatesAndACurrentRoute() throws Exception {
		AppData data = new AppData();
		data.getStagingLocation().setAddress("1 Fictional Base Road");
		data.getStagingLocation().setResolution("Confirmed base", 42.0, -71.0, "manual", "test", null);
		VetFacility facility = new VetFacility();
		facility.setAddress("2 Fictional Vet Road");
		facility.setAvailable24Hours(true);
		facility.setCoordinates(42.1, -71.1, "manual", "test");
		data.getVetDirectory().getFacilities().add(facility);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);

		SwingUtilities.invokeAndWait(() -> {
			JButton calculate = (JButton) fieldValue(panel, "calculateRoutesButton");
			JButton preview = (JButton) fieldValue(panel, "previewSelectionButton");
			assertTrue(calculate.isEnabled());
			assertFalse(preview.isEnabled());
			facility.setDistance(1500, 300, "openrouteservice/driving-car", "test", null,
					data.getStagingLocation().getGeneration());
			panel.refreshFromModel();
			assertTrue(preview.isEnabled());
			facility.setAvailable24Hours(null);
			panel.refreshFromModel();
			assertTrue(preview.isEnabled());
		});
	}

	@Test
	void selectedFacilityGeocodingIsEnabledOnlyForAnAddressWithoutCoordinates() throws Exception {
		AppData data = new AppData();
		VetFacility facility = new VetFacility();
		facility.setAddress("2 Fictional Vet Road");
		data.getVetDirectory().getFacilities().add(facility);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);
		JButton geocode = (JButton) fieldValue(panel, "geocodeVetButton");
		JTable directory = (JTable) fieldValue(panel, "directoryTable");

		SwingUtilities.invokeAndWait(() -> {
			assertFalse(geocode.isEnabled());
			directory.setRowSelectionInterval(0, 0);
			assertTrue(geocode.isEnabled());
			facility.setCoordinates(42.1, -71.1, "manual", "test");
			panel.refreshFromModel();
			assertFalse(geocode.isEnabled());
		});
	}

	@Test
	void routeCalculationIsDisabledUntilBaseAndFacilityCoordinatesExist() throws Exception {
		AppData data = new AppData();
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);

		SwingUtilities.invokeAndWait(() -> {
			assertFalse(((JButton) fieldValue(panel, "calculateRoutesButton")).isEnabled());
			assertFalse(((JButton) fieldValue(panel, "previewSelectionButton")).isEnabled());
			assertTrue(hasText(panel, "1. Load regional JSON/CSV…"));
			assertTrue(hasText(panel, "openrouteservice by HeiGIT | Data from"));
		});
	}

	@Test
	void directoryHidesInternalIdAndSortsByReadableRoadDistanceAndDriveTime() throws Exception {
		AppData data = new AppData();
		VetFacility farther = facility("Farther", 3218.688, 1200);
		VetFacility nearer = facility("Nearer", 1609.344, 360);
		data.getVetDirectory().getFacilities().addAll(List.of(farther, nearer));
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);
		JTable directory = (JTable) fieldValue(panel, "directoryTable");

		SwingUtilities.invokeAndWait(() -> {
			assertEquals(0, directory.getColumnModel().getColumn(0).getWidth());
			assertEquals("Road distance (mi)", directory.getModel().getColumnName(16));
			assertEquals("Drive time (min)", directory.getModel().getColumnName(17));
			directory.getRowSorter().setSortKeys(List.of(
					new javax.swing.RowSorter.SortKey(16, javax.swing.SortOrder.ASCENDING)));
		});

		assertEquals("Nearer", directory.getValueAt(0, 1));
		assertEquals("1.0", directory.getValueAt(0, 16));
		assertEquals("6.0", directory.getValueAt(0, 17));
		assertEquals("Farther", directory.getValueAt(1, 1));
		assertEquals("2.0", directory.getValueAt(1, 16));
		assertEquals("20.0", directory.getValueAt(1, 17));
	}

	@Test
	void addingShortlistFacilitiesPreservesExistingRowsAndSkipsDuplicateIds() throws Exception {
		AppData data = new AppData();
		AppController controller = IncidentStoreTestFixtures.controller(data);
		CanineMedicalPanel panel = new CanineMedicalPanel(controller, tempDirectory);
		VetFacility first = new VetFacility();
		first.setName("First");
		VetFacility second = new VetFacility();
		second.setName("Second");
		int[] added = new int[1];

		SwingUtilities.invokeAndWait(() -> {
			added[0] = panel.addSnapshots(List.of(first, first.copy(), second, first.copy()));
			panel.pushToModel();
		});

		assertEquals(2, added[0]);
		assertEquals(2, data.getCanineMedicalPlan().getSelectedFacilities().size());
		assertEquals("First", data.getCanineMedicalPlan().getSelectedFacilities().get(0).getName());
		assertEquals("Second", data.getCanineMedicalPlan().getSelectedFacilities().get(1).getName());
		VetFacility firstSnapshot = data.getCanineMedicalPlan().getSelectedFacilities().get(0);
		assertNotEquals(first.getId(), firstSnapshot.getId());
		assertEquals(first.getId(), firstSnapshot.getSourceFacilityId());
		assertEquals(first.getId(), first.copy().getId());
		assertEquals("", first.getSourceFacilityId());
	}

	@Test
	void directoryContextMenuOffersLookupEditAndIncludeActions() throws Exception {
		CanineMedicalPanel panel = new CanineMedicalPanel(
				IncidentStoreTestFixtures.controller(new AppData()), tempDirectory);
		javax.swing.JPopupMenu menu = (javax.swing.JPopupMenu) fieldValue(panel, "directoryPopupMenu");

		assertEquals(4, menu.getComponentCount());
		assertEquals("Lookup coordinates from address…",
				((javax.swing.JMenuItem) menu.getComponent(0)).getText());
		assertEquals("Edit details…",
				((javax.swing.JMenuItem) menu.getComponent(1)).getText());
		assertEquals("Include in plan",
				((javax.swing.JMenuItem) menu.getComponent(2)).getText());
		assertEquals("Remove selected",
				((javax.swing.JMenuItem) menu.getComponent(3)).getText());
	}

	@Test
	void selectionTableButtonsFollowSelectionAndHaveContextMenu() throws Exception {
		AppData data = new AppData();
		for (String name : new String[] {"First", "Second"}) {
			VetFacility facility = new VetFacility();
			facility.setName(name);
			data.getCanineMedicalPlan().getSelectedFacilities().add(facility);
		}
		CanineMedicalPanel panel = new CanineMedicalPanel(IncidentStoreTestFixtures.controller(data), tempDirectory);
		JTable table = (JTable) fieldValue(panel, "selectionTable");
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JPopupMenu menu = table.getComponentPopupMenu();
			assertEquals(3, menu.getComponentCount());
			table.clearSelection();
			assertFalse(menu.getComponent(0).isEnabled());
			table.setRowSelectionInterval(0, 0);
			assertTrue(menu.getComponent(0).isEnabled());
			assertFalse(menu.getComponent(1).isEnabled());
			assertTrue(menu.getComponent(2).isEnabled());
		});
	}

	@Test
	void bulkGeocodingButtonEnablesWhenMultipleUnresolvedFacilitiesAreSelected() throws Exception {
		AppData data = new AppData();
		VetFacility first = new VetFacility();
		first.setName("First");
		first.setAddress("1 Fictional Road");
		VetFacility second = new VetFacility();
		second.setName("Second");
		second.setAddress("2 Fictional Road");
		data.getVetDirectory().getFacilities().addAll(List.of(first, second));
		CanineMedicalPanel panel = new CanineMedicalPanel(IncidentStoreTestFixtures.controller(data), tempDirectory);
		JTable directory = (JTable) fieldValue(panel, "directoryTable");
		JButton lookup = (JButton) fieldValue(panel, "geocodeVetButton");

		SwingUtilities.invokeAndWait(() -> {
			directory.setRowSelectionInterval(0, 1);
			assertTrue(lookup.isEnabled());
			assertEquals(2, directory.getSelectedRowCount());
		});
	}

	/**
	 * Creates a facility carrying a current road distance and duration.
	 *
	 * @param name facility display name.
	 * @param distanceMeters road distance in meters.
	 * @param durationSeconds provider-supplied drive duration.
	 * @return routed facility.
	 */
	private static VetFacility facility(String name, double distanceMeters, double durationSeconds) {
		VetFacility facility = new VetFacility();
		facility.setName(name);
		facility.setDistance(distanceMeters, durationSeconds, "openrouteservice/driving-car", "test", null, 0);
		return facility;
	}

	/**
	 * Reads an arbitrary private canine-panel field for focused component tests.
	 *
	 * @param panel canine editor.
	 * @param name field name.
	 * @return requested field value.
	 */
	private static Object fieldValue(CanineMedicalPanel panel, String name) {
		try {
			Field field = CanineMedicalPanel.class.getDeclaredField(name);
			field.setAccessible(true);
			return field.get(panel);
		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/**
	 * Reads a canine-panel text field for focused UI assertions.
	 *
	 * @param panel canine editor.
	 * @param name field name.
	 * @return requested text field.
	 */
	private static JTextField field(CanineMedicalPanel panel, String name) {
		try {
			Field field = CanineMedicalPanel.class.getDeclaredField(name);
			field.setAccessible(true);
			return (JTextField) field.get(panel);
		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/**
	 * Finds whether the component tree contains the requested label.
	 *
	 * @param component root component.
	 * @param label label text.
	 * @return true when a matching label is present.
	 */
	private static boolean hasLabel(Component component, String label) {
		if (component instanceof JLabel candidate && label.equals(candidate.getText())) {
			return true;
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				if (hasLabel(child, label)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Finds text in visible labels and embedded HTML attribution.
	 *
	 * @param component root component.
	 * @param text expected text fragment.
	 * @return true when the fragment appears in the visible component tree.
	 */
	private static boolean hasText(Component component, String text) {
		if (component instanceof JLabel candidate && candidate.getText().contains(text)) {
			return true;
		}
		if (component instanceof AbstractButton candidate && candidate.getText().contains(text)) {
			return true;
		}
		if (component instanceof JEditorPane candidate && candidate.getText().contains(text)) {
			return true;
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				if (hasText(child, text)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Checks whether one component is nested under another.
	 *
	 * @param parent component tree root.
	 * @param target desired child.
	 * @return true if the target appears beneath the root.
	 */
	private static boolean containsComponent(Component parent, Component target) {
		if (parent == target) {
			return true;
		}
		if (parent instanceof Container container) {
			for (Component child : container.getComponents()) {
				if (containsComponent(child, target)) {
					return true;
				}
			}
		}
		return false;
	}
}
