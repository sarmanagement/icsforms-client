/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.Ics208Form;
import org.sarmanagement.icsforms.model.IncidentMode;
import org.sarmanagement.icsforms.model.SafetyAnalysisEntry;
import org.sarmanagement.icsforms.model.SafetyHazardReport;
import org.sarmanagement.icsforms.model.SarTaskAssignment;

import javax.swing.SwingUtilities;
import javax.swing.JTabbedPane;
import java.awt.event.MouseEvent;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import javax.swing.JTable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests basic safety tab persistence and optional site-plan sections.
 */
class SafetyPanelTest {
	@Test
	void buttonRowsBelowTablesAreLeftAligned() throws Exception {
		AppData data = new AppData();
		data.setIncidentMode(IncidentMode.SAR);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SwingUtilities.invokeAndWait(() -> {
			SafetyPanel panel = new SafetyPanel(controller);
			java.util.List<javax.swing.JButton> buttons = new java.util.ArrayList<>();
			collectButtons(panel, buttons);
			int rows = 0;
			for (javax.swing.JButton button : buttons) {
				if (button.getParent().getLayout() instanceof java.awt.FlowLayout flow) {
					rows++;
					assertEquals(java.awt.FlowLayout.LEADING, flow.getAlignment(), button.getText());
				}
			}
			assertTrue(rows > 0);
		});
	}

	/**
	 * Collects every button in a component tree.
	 *
	 * @param component root to search.
	 * @param found receives the buttons.
	 */
	private static void collectButtons(java.awt.Component component, java.util.List<javax.swing.JButton> found) {
		if (component instanceof javax.swing.JButton button && button.getParent() != null) {
			found.add(button);
		}
		if (component instanceof java.awt.Container container) {
			for (java.awt.Component child : container.getComponents()) {
				collectButtons(child, found);
			}
		}
	}

	@Test
	void identicalHazardRowsRetainSelectedIdentityAcrossReorderButNotReplacement() throws Exception {
		AppData data = new AppData();
		data.setIncidentMode(IncidentMode.SAR);
		SafetyHazardReport first = new SafetyHazardReport();
		first.setHazards("Same hazard");
		SafetyHazardReport second = new SafetyHazardReport();
		second.setHazards("Same hazard");
		data.getArchivedSafetyHazardReports().add(first);
		data.getArchivedSafetyHazardReports().add(second);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SwingUtilities.invokeAndWait(() -> {
			SafetyPanel panel = new SafetyPanel(controller);
			panel.refreshFromModel();
			JTable table = (JTable) Ics205PanelTest.field(panel, "reportTable");
			table.setRowSelectionInterval(0, 0);
			java.util.concurrent.atomic.AtomicInteger changes = new java.util.concurrent.atomic.AtomicInteger();
			table.getModel().addTableModelListener(event -> changes.incrementAndGet());
			panel.refreshFromModel();
			assertEquals(0, changes.get());
			java.util.Collections.swap(data.getArchivedSafetyHazardReports(), 0, 1);
			panel.refreshFromModel();
			assertEquals(1, table.getSelectedRow());
			assertTrue(changes.get() > 0);
			int previous = changes.get();
			SafetyHazardReport replacement = new SafetyHazardReport();
			replacement.setHazards("Same hazard");
			data.getArchivedSafetyHazardReports().set(1, replacement);
			panel.refreshFromModel();
			assertEquals(-1, table.getSelectedRow());
			assertTrue(changes.get() > previous);
		});
	}

	@Test
	void safetyOfficerAndIncidentNumberComeFromSharedSources() throws Exception {
		AppData data = new AppData();
		data.getOrganizationalChart().setSafetyOfficerName("Sam Safety");
		data.getForm201().setIncidentNumber("2026-0042");
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SwingUtilities.invokeAndWait(() -> {
			try {
				SafetyPanel panel = new SafetyPanel(controller);
				panel.refreshFromModel();
				javax.swing.JTextField officer = (javax.swing.JTextField) field(panel, "safetyOfficerField");
				javax.swing.JTextField number = (javax.swing.JTextField) field(panel, "incidentNumberField");
				assertEquals("Sam Safety", officer.getText());
				assertEquals("2026-0042", number.getText());
				org.junit.jupiter.api.Assertions.assertFalse(officer.isEditable());
				org.junit.jupiter.api.Assertions.assertFalse(number.isEditable());
				org.junit.jupiter.api.Assertions.assertFalse(controller.isDirty());
				panel.pushToModel();
				assertEquals("Sam Safety", data.getForm215a().getSafetyOfficerName());
				assertEquals("2026-0042", data.getForm215a().getIncidentNumber());
				data.getOrganizationalChart().setSafetyOfficerName("Pat Replacement");
				panel.refreshFromModel();
				assertEquals("Pat Replacement", officer.getText());
			} catch (ReflectiveOperationException exception) {
				throw new IllegalStateException(exception);
			}
		});
	}

	@Test
	void typingInMessageAndPreparedFieldsMarksDirtyButLoadingDoesNot() throws Exception {
		AppController controller = IncidentStoreTestFixtures.controller(new AppData());
		SwingUtilities.invokeAndWait(() -> {
			try {
				SafetyPanel panel = new SafetyPanel(controller);
				panel.refreshFromModel();
				org.junit.jupiter.api.Assertions.assertFalse(controller.isDirty());
				((javax.swing.JTextArea) field(panel, "freeText")).setText("Watch for heat stress");
				assertTrue(controller.isDirty());
				assertEquals("Watch for heat stress", controller.getData().getForm208().getFreeText());
				((javax.swing.JTextField) field(panel, "preparedDateTime")).setText("2026-10-10T07:30");
				org.junit.jupiter.api.Assertions
						.assertNotNull(controller.getData().getForm208().getPreparedDateTime());
			} catch (ReflectiveOperationException exception) {
				throw new IllegalStateException(exception);
			}
		});
	}

	@Test
	void analysisRowButtonsFollowTableSelection() throws Exception {
		AppData data = new AppData();
		for (String hazard : new String[] {"Flooding", "Heat"}) {
			SafetyAnalysisEntry entry = new SafetyAnalysisEntry();
			entry.setHazardsRisks(hazard);
			data.getForm215a().getEntries().add(entry);
		}
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SwingUtilities.invokeAndWait(() -> {
			try {
				SafetyPanel panel = new SafetyPanel(controller);
				panel.refreshFromModel();
				JTable table = (JTable) field(panel, "analysisTable");
				java.util.Map<String, javax.swing.JButton> buttons = new java.util.HashMap<>();
				collectButtons(panel, buttons);
				String[] rowActions = {"Edit selected", "Move up", "Move down", "Remove selected"};
				table.clearSelection();
				for (String name : rowActions) {
					org.junit.jupiter.api.Assertions.assertFalse(buttons.get(name).isEnabled(), name);
				}
				table.setRowSelectionInterval(0, 0);
				assertTrue(buttons.get("Edit selected").isEnabled());
				assertTrue(buttons.get("Remove selected").isEnabled());
				org.junit.jupiter.api.Assertions.assertFalse(buttons.get("Move up").isEnabled());
				assertTrue(buttons.get("Move down").isEnabled());
			} catch (ReflectiveOperationException exception) {
				throw new IllegalStateException(exception);
			}
		});
	}

	/**
	 * Collects every button under a container by its text.
	 *
	 * @param container root to search.
	 * @param buttons receives buttons keyed by text.
	 */
	private static void collectButtons(java.awt.Container container, java.util.Map<String, javax.swing.JButton> buttons) {
		for (java.awt.Component component : container.getComponents()) {
			if (component instanceof javax.swing.JButton button) {
				buttons.put(button.getText(), button);
			}
			if (component instanceof java.awt.Container child) {
				collectButtons(child, buttons);
			}
		}
	}

	@Test
	void commonHazardChoicesResolveByIdentityEvenWhenLabelsMatch() {
		SafetyAnalysisEntry first = new SafetyAnalysisEntry();
		first.setIncidentArea("North");
		first.setHazardsRisks("Flooding");
		SafetyAnalysisEntry second = new SafetyAnalysisEntry();
		second.setIncidentArea("North");
		second.setHazardsRisks("Flooding");
		second.setMitigations("Maintain an escape route.");

		assertSame(second, SafetyPanel.resolveCommonHazard(java.util.List.of(first, second), second.getEntryId()));
		assertNull(SafetyPanel.resolveCommonHazard(java.util.List.of(first, second), "missing"));
	}

	@Test
	void refreshAndPushPreserveAnalysisAndSitePlanFields() throws Exception {
		AppData data = new AppData();
		SafetyAnalysisEntry entry = new SafetyAnalysisEntry();
		entry.setHazardsRisks("Flooding");
		entry.setMitigations("Maintain an escape route.");
		data.getForm215a().getEntries().add(entry);
		data.getForm215a().setPreparedDateTime(LocalDateTime.of(2026, 10, 10, 7, 30));
		data.getForm208().setSiteSafetyPlanRequired(Boolean.FALSE);
		data.getForm208().getSiteSafetyPlan().setTextSections(Map.of("Red zone controls", "Access monitored."));
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SafetyPanel[] panel = new SafetyPanel[1];

		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new SafetyPanel(controller);
			panel[0].refreshFromModel();
			panel[0].pushToModel();
		});

		assertEquals("Flooding", data.getForm215a().getEntries().get(0).getHazardsRisks());
		assertEquals(LocalDateTime.of(2026, 10, 10, 7, 30), data.getForm215a().getPreparedDateTime());
		assertEquals(Boolean.FALSE, data.getForm208().getSiteSafetyPlanRequired());
		assertEquals("Access monitored.", data.getForm208().getSiteSafetyPlan().getTextSections().get("Red zone controls"));
		assertNull(data.getForm208().getPreparedDateTime());
	}

	@Test
	void sarHazardReportsRemainReadOnlySourceDataWhenPanelRefreshes() throws Exception {
		AppData data = new AppData();
		data.setIncidentMode(IncidentMode.SAR);
		org.sarmanagement.icsforms.model.SarTaskAssignment task = new org.sarmanagement.icsforms.model.SarTaskAssignment();
		task.setAssignmentTeamNumber("K9-1");
		task.setHazardsObserved("Loose rocks near ridge.");
		task.setDebriefingCompleted(false);
		data.getSarTaskAssignments().add(task);
		AppController controller = IncidentStoreTestFixtures.controller(data);

		SwingUtilities.invokeAndWait(() -> {
			SafetyPanel panel = new SafetyPanel(controller);
			panel.refreshFromModel();
		});

		assertEquals("Loose rocks near ridge.", task.getHazardsObserved());
		assertEquals(Ics208Form.MessageMode.HAZARD_PRECAUTIONS, data.getForm208().getMessageMode());
	}

	@Test
	void safetyTabsFollowAnalysisReviewMessageOrderAndHideReportsOutsideSar() throws Exception {
		AppData data = new AppData();
		data.setIncidentMode(IncidentMode.GENERIC);
		AppController controller = IncidentStoreTestFixtures.controller(data);
		SafetyPanel[] panel = new SafetyPanel[1];
		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new SafetyPanel(controller);
			panel[0].refreshFromModel();
		});
		JTabbedPane tabs = (JTabbedPane) field(panel[0], "sections");
		assertEquals(2, tabs.getTabCount());
		assertEquals("ICS 215A Analysis", tabs.getTitleAt(0));
		assertEquals("ICS 208 Message / Plan", tabs.getTitleAt(1));

		data.setIncidentMode(IncidentMode.SAR);
		SarTaskAssignment task = new SarTaskAssignment();
		task.setHazardsObserved("Flooded trail");
		data.getSarTaskAssignments().add(task);
		SwingUtilities.invokeAndWait(() -> panel[0].refreshFromModel());
		assertEquals(3, tabs.getTabCount());
		assertEquals("ICS 215A Analysis", tabs.getTitleAt(0));
		assertEquals("Reported SAR Hazards", tabs.getTitleAt(1));
		assertEquals("ICS 208 Message / Plan", tabs.getTitleAt(2));

		SafetyAnalysisEntry entry = new SafetyAnalysisEntry();
		entry.setHazardsRisks("Flooded trail");
		data.getForm215a().getEntries().add(entry);
		task.setSafetyHazardAnalysisEntryId(entry.getEntryId());
		SwingUtilities.invokeAndWait(() -> panel[0].refreshFromModel());
		assertTrue(((javax.swing.JLabel) field(panel[0], "hazardReportCoverage")).getText()
				.startsWith("All SAR-reported hazards accounted for"));
	}

	@Test
	void tableDoubleClickSelectsAndEditsTheClickedRowOnly() throws Exception {
		javax.swing.JTable table = new javax.swing.JTable(new Object[][] {{"first"}, {"second"}},
				new Object[] {"Hazard"});
		table.setSize(200, table.getRowHeight() * 2);
		java.util.List<Integer> editedRows = new java.util.ArrayList<>();
		var listener = SafetyPanel.installDoubleClickEditor(table, editedRows::add);

		SwingUtilities.invokeAndWait(() -> listener.mouseClicked(new MouseEvent(table, MouseEvent.MOUSE_CLICKED,
				System.currentTimeMillis(), 0, 5, table.getRowHeight() + 2, 2, false, MouseEvent.BUTTON1)));

		assertEquals(java.util.List.of(1), editedRows);
		assertEquals(1, table.getSelectedRow());
		SwingUtilities.invokeAndWait(() -> listener.mouseClicked(new MouseEvent(table, MouseEvent.MOUSE_CLICKED,
				System.currentTimeMillis(), 0, 5, table.getHeight() + 2, 2, false, MouseEvent.BUTTON1)));
		SwingUtilities.invokeAndWait(() -> listener.mouseClicked(new MouseEvent(table, MouseEvent.MOUSE_CLICKED,
				System.currentTimeMillis(), 0, 5, 2, 2, false, MouseEvent.BUTTON3)));
		assertEquals(java.util.List.of(1), editedRows);
	}

	@Test
	void safetyPanelShowsArchivedAndCurrentReportsWithCoverageStatus() throws Exception {
		ZoneId previousZone = UiSupport.getDateTimeDisplayZone();
		try {
			UiSupport.setDateTimeDisplayZone(ZoneOffset.UTC);
			assertSafetyPanelShowsArchivedAndCurrentReportsWithCoverageStatusInUtc();
		} finally {
			UiSupport.setDateTimeDisplayZone(previousZone);
		}
	}

	/**
	 * Checks archived and current safety report formatting and promotion in UTC.
	 *
	 * @throws Exception if Swing setup or reflective access fails.
	 */
	private void assertSafetyPanelShowsArchivedAndCurrentReportsWithCoverageStatusInUtc() throws Exception {
		AppData data = new AppData();
		data.setIncidentMode(IncidentMode.SAR);
		data.getForm215a().getEntries().add(new SafetyAnalysisEntry());
		SafetyHazardReport archived = new SafetyHazardReport();
		archived.setTaskLabel("K9-old");
		archived.setIncidentArea("Division A");
		archived.setHazards("Loose rocks");
		archived.setPeriodStart(LocalDateTime.of(2026, 10, 1, 8, 0));
		archived.setPeriodEnd(LocalDateTime.of(2026, 10, 1, 20, 0));
		archived.setNotedBySafetyOfficer("A. Safety");
		data.getArchivedSafetyHazardReports().add(archived);
		SarTaskAssignment current = new SarTaskAssignment();
		current.setAssignmentTeamNumber("K9-current");
		current.setHazardsObserved("Falling branches");
		AppController controller = IncidentStoreTestFixtures.controller(data);
		data.getSarTaskAssignments().add(current);
		SafetyPanel[] panel = new SafetyPanel[1];

		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new SafetyPanel(controller);
			panel[0].refreshFromModel();
		});

		var reportField = SafetyPanel.class.getDeclaredField("reportTable");
		reportField.setAccessible(true);
		JTable table = (JTable) reportField.get(panel[0]);
		assertEquals(2, table.getRowCount());
		assertEquals("2026-10-01T08:00 – 2026-10-01T20:00", table.getValueAt(0, 0));
		assertEquals("Noted by A. Safety", table.getValueAt(0, 4));
		assertEquals("Not yet reviewed", table.getValueAt(1, 4));

		SwingUtilities.invokeAndWait(() -> {
			table.setRowSelectionInterval(0, 0);
			try {
				var promote = SafetyPanel.class.getDeclaredMethod("promoteHazardReport");
				promote.setAccessible(true);
				promote.invoke(panel[0]);
			} catch (ReflectiveOperationException exception) {
				throw new AssertionError(exception);
			}
		});

		assertEquals("Loose rocks", data.getForm215a().getEntries().get(1).getHazardsRisks());
		assertEquals(data.getForm215a().getEntries().get(1).getEntryId(), archived.getAnalysisEntryId());
		SwingUtilities.invokeAndWait(() -> {
			try {
				var timerField = AppController.class.getDeclaredField("autosaveTimer");
				timerField.setAccessible(true);
				((javax.swing.Timer) timerField.get(controller)).stop();
			} catch (ReflectiveOperationException exception) {
				throw new AssertionError(exception);
			}
		});
	}

	@Test
	void operationalPeriodAdvanceArchivesNonblankHazardsAndReviewState() {
		AppData data = new AppData();
		SarTaskAssignment task = new SarTaskAssignment();
		task.setAssignmentId("task-1");
		task.setAssignmentTeamNumber("K9-1");
		task.setHazardsObserved("Steep terrain");
		task.setDebriefingCompleted(true);
		task.setSafetyHazardAnalysisEntryId("analysis-1");
		task.setSafetyHazardNotedBy("A. Safety");
		task.setSafetyHazardNotedDateTime(LocalDateTime.of(2026, 10, 1, 19, 0));
		data.getSarTaskAssignments().add(task);
		data.getIncidentContext().setOperationalPeriodStart(LocalDateTime.of(2026, 10, 1, 8, 0));
		data.getIncidentContext().setOperationalPeriodEnd(LocalDateTime.of(2026, 10, 1, 20, 0));

		data.advanceToNewOperationalPeriod();

		assertEquals(1, data.getArchivedSafetyHazardReports().size());
		SafetyHazardReport report = data.getArchivedSafetyHazardReports().get(0);
		assertEquals("Steep terrain", report.getHazards());
		assertEquals("task-1", report.getTaskId());
		assertEquals(LocalDateTime.of(2026, 10, 1, 8, 0), report.getPeriodStart());
		assertEquals("analysis-1", report.getAnalysisEntryId());
		assertEquals("A. Safety", report.getNotedBySafetyOfficer());
		assertTrue(report.isDebriefingCompleted());
		assertEquals(0, data.getSarTaskAssignments().size());
	}

	@Test
	void reportAndMessageTablesHaveSelectionGatedButtonsAndContextMenus() throws Exception {
		AppController controller = IncidentStoreTestFixtures.controller(new AppData());
		SwingUtilities.invokeAndWait(() -> {
			try {
				SafetyPanel panel = new SafetyPanel(controller);
				java.util.Map<String, javax.swing.JButton> buttons = new java.util.HashMap<>();
				collectButtons(panel, buttons);
				for (String tableName : new String[] {"analysisTable", "messageTable", "reportTable"}) {
					JTable table = (JTable) field(panel, tableName);
					assertTrue(table.getComponentPopupMenu() != null, tableName);
				}
				JTable reports = (JTable) field(panel, "reportTable");
				assertTrue(!buttons.get("Mark noted by Safety Officer").isEnabled());
				assertTrue(!buttons.get("Edit block").isEnabled());
				assertTrue(reports.getComponentPopupMenu().getComponentCount() >= 2);
				assertTrue(((JTable) field(panel, "analysisTable")).getComponentPopupMenu().getComponentCount() >= 4);
			} catch (ReflectiveOperationException exception) {
				throw new IllegalStateException(exception);
			}
		});
	}

	private static Object field(Object target, String name) throws ReflectiveOperationException {
		var field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(target);
	}
}
