/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.persistence.FileIncidentStore;
import org.sarmanagement.icsforms.persistence.IncidentId;
import org.sarmanagement.icsforms.persistence.IncidentSummary;
import org.sarmanagement.icsforms.persistence.RevisionToken;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Management actions use injected prompts and never require a desktop chooser. */
class IncidentManagerDialogTest {
	@TempDir
	Path directory;

	@Test
	void noSelectionAndCancelledPromptsLeaveSelectionAndStoreUnchanged() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		ZoneId previousZone = UiSupport.getDateTimeDisplayZone();
		try {
			UiSupport.setDateTimeDisplayZone(ZoneOffset.UTC);
			noSelectionAndCancelledPromptsLeaveSelectionAndStoreUnchangedInUtc();
		} finally {
			UiSupport.setDateTimeDisplayZone(previousZone);
		}
	}

	/**
	 * Checks incident-manager behavior with an explicitly selected UTC display zone.
	 *
	 * @throws Exception if dialog interaction or store access fails.
	 */
	private void noSelectionAndCancelledPromptsLeaveSelectionAndStoreUnchangedInUtc() throws Exception {
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId id = store.create(named());
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, null, prompts);
				try {
					assertFalse(button(dialog, "Backup JSON…").isEnabled());
					assertFalse(button(dialog, "Delete…").isEnabled());
					assertFalse(button(dialog, "Open").isEnabled());
					JTable table = component(dialog, JTable.class);
					assertTrue(table.getValueAt(0, 0).toString().contains("Ridge search"));
					assertEquals(id.value(), table.getValueAt(0, 1));
					assertTrue(table.getValueAt(0, 2).toString().contains("2026-10-27T09:00"));
					assertNotNull(table.getValueAt(0, 3));
					assertEquals(store.list().get(0).storeLocation(), table.getValueAt(0, 4));
					assertFalse(table.isCellEditable(0, 0));
					assertTrue(table.getComponentPopupMenu() != null
							&& table.getComponentPopupMenu().getComponentCount() >= 4);
					table.setRowSelectionInterval(0, 0);
					assertTrue(button(dialog, "Backup JSON…").isEnabled());
					button(dialog, "Backup JSON…").doClick();
					button(dialog, "Delete…").doClick();
					assertEquals(0, store.backups);
					assertEquals(0, store.deletions);
					assertEquals(0, table.getSelectedRow());
					assertTrue(prompts.question.contains("Ridge search"));
					assertTrue(prompts.question.contains(id.value()));
					assertTrue(prompts.question.contains("back up first"));
					assertTrue(prompts.question.contains("Retained backups are not erased"));
					assertTrue(prompts.question.contains("not secure erasure"));
					assertTrue(prompts.messages.isEmpty());
					assertEquals(1, store.list().size());
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void backupDeleteErrorsAndSuccessPreserveSelectionUntilDeletion() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId id = store.create(named());
			Path target = directory.resolve("backup.json");
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				prompts.target = target;
				prompts.approve = true;
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, null, prompts);
				try {
					JTable table = component(dialog, JTable.class);
					table.setRowSelectionInterval(0, 0);
					button(dialog, "Backup JSON…").doClick();
					assertTrue(Files.exists(target));
					assertFalse(prompts.lastError);
					button(dialog, "Backup JSON…").doClick();
					assertTrue(prompts.lastError);
					assertTrue(prompts.messages.get(prompts.messages.size() - 1).contains("choose a new filename"));
					assertEquals(0, table.getSelectedRow());
					store.failDelete = true;
					button(dialog, "Delete…").doClick();
					assertTrue(prompts.lastError);
					assertEquals(0, table.getSelectedRow());
					assertEquals(id.value(), table.getValueAt(0, 1));
					store.failDelete = false;
					button(dialog, "Delete…").doClick();
					assertEquals(0, table.getRowCount());
					assertTrue(store.list().isEmpty());
					assertFalse(button(dialog, "Backup JSON…").isEnabled());
					assertFalse(button(dialog, "Delete…").isEnabled());
					assertTrue(labels(dialog).stream().anyMatch(label -> label.startsWith("No saved incidents.")));
					assertTrue(Files.exists(target));
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void deletionRejectsChangesSinceTheDisplayedListing() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId id = store.create(named());
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				prompts.approve = true;
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, null, prompts);
				try {
					JTable table = component(dialog, JTable.class);
					table.setRowSelectionInterval(0, 0);
					var updated = store.loadSnapshot(id);
					updated.data().getIncidentContext().setIncidentName("Changed after listing");
					store.save(id, updated.data(), updated.revision());
					store.unlock(id);
					button(dialog, "Delete…").doClick();
					assertTrue(prompts.lastError);
					assertEquals(0, table.getSelectedRow());
					assertEquals(1, table.getRowCount());
					assertEquals("Changed after listing",
							store.load(id).getIncidentContext().getIncidentName());
					button(dialog, "Refresh").doClick();
					button(dialog, "Delete…").doClick();
					assertEquals(0, table.getRowCount());
					assertTrue(store.list().isEmpty());
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void refreshKeepsSelectionAndRowsOnFailureAndReconcilesExternalChanges() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId id = store.create(named());
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, null, prompts);
				try {
					JTable table = component(dialog, JTable.class);
					table.setRowSelectionInterval(0, 0);
					store.failList = true;
					button(dialog, "Refresh").doClick();
					assertTrue(prompts.lastError);
					assertEquals(1, table.getRowCount());
					assertEquals(0, table.getSelectedRow());
					store.failList = false;
					store.create(named());
					button(dialog, "Refresh").doClick();
					assertEquals(2, table.getRowCount());
					assertEquals(id.value(), table.getValueAt(table.getSelectedRow(), 1));
					store.delete(id);
					button(dialog, "Refresh").doClick();
					assertEquals(1, table.getRowCount());
					assertEquals(-1, table.getSelectedRow());
					assertFalse(button(dialog, "Delete…").isEnabled());
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void activeIncidentIsRejectedBeforeConfirmationAndUnsupportedBackupsAreDisabled() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId id = store.create(named());
			store.backupSupported = false;
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				prompts.approve = true;
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, id, prompts);
				try {
					component(dialog, JTable.class).setRowSelectionInterval(0, 0);
					assertFalse(button(dialog, "Backup JSON…").isEnabled());
					assertFalse(button(dialog, "Delete…").isEnabled());
					assertFalse(button(dialog, "Open").isEnabled());
					button(dialog, "Delete…").doClick();
					assertNull(prompts.question);
					assertEquals(0, store.deletions, "Active guard must not rely on backend locks");
					assertTrue(prompts.messages.isEmpty());
					assertEquals(1, store.list().size());
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void openingSelectionReturnsIncidentIdentityToCaller() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId first = store.create(named());
			IncidentId second = store.create(named());
			SwingUtilities.invokeAndWait(() -> {
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, first, new Prompts());
				try {
					JTable table = component(dialog, JTable.class);
					int selectedRow = -1;
					for (int row = 0; row < table.getRowCount(); row++) {
						if (second.value().equals(table.getValueAt(row, 1))) {
							selectedRow = row;
							break;
						}
					}
					assertTrue(selectedRow >= 0);
					table.setRowSelectionInterval(selectedRow, selectedRow);
					button(dialog, "Open").doClick();
					assertEquals(StartupDialog.StartupAction.OPEN_EXISTING, dialog.getChosenAction());
					assertEquals(second, dialog.getChosenIncidentId());
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void importingJsonReturnsNewIncidentForOpening() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId original = store.create(named());
			Path source = directory.resolve("external.json");
			store.exportFile(original, source);
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				prompts.importSource = source;
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, original, prompts);
				Timer closeReport = new Timer(150, event -> {
					for (Window window : Window.getWindows()) {
						if (window instanceof JDialog report && report.isVisible()
								&& "Incident import report".equals(report.getTitle())) {
							report.dispose();
						}
					}
				});
				try {
					closeReport.start();
					button(dialog, "Load JSON…").doClick();
					assertEquals(StartupDialog.StartupAction.OPEN_EXISTING, dialog.getChosenAction());
					assertNotNull(dialog.getChosenIncidentId());
					assertNotEquals(original, dialog.getChosenIncidentId());
				} finally {
					closeReport.stop();
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void newActionReturnsSelectedPhaseAndIncidentMode() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			store.create(named());
			SwingUtilities.invokeAndWait(() -> {
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, null, new Prompts());
				Timer chooseNewAction = new Timer(150, event -> {
					for (Window window : Window.getWindows()) {
						if (window instanceof StartupDialog startup && startup.isVisible()) {
							button(startup, "New incident — Initial Incident Response").doClick();
						}
					}
				});
				chooseNewAction.setRepeats(false);
				try {
					chooseNewAction.start();
					button(dialog, "New…").doClick();
					assertEquals(StartupDialog.StartupAction.NEW_INITIAL_RESPONSE, dialog.getChosenAction());
					assertEquals(org.sarmanagement.icsforms.model.IncidentMode.SAR, dialog.getChosenMode());
				} finally {
					chooseNewAction.stop();
					dialog.dispose();
				}
			});
		}
	}

	@Test
	void pickerManagerRespectsLocalLockAndRefreshesItsSummaryMappingOnClose() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("store"))) {
			IncidentId active = store.create(named());
			store.lock(active);
			AtomicReference<Throwable> failure = new AtomicReference<>();
			SwingUtilities.invokeAndWait(() -> {
				IncidentPickerDialog picker = new IncidentPickerDialog(null, store);
				Timer closeManager = new Timer(150, event -> {
					for (Window window : Window.getWindows()) {
						if (window instanceof IncidentManagerDialog manager && manager.isVisible()) {
							try {
								assertThrows(RuntimeException.class, () -> store.delete(active));
								store.unlock(active);
								store.delete(active);
								store.create(named());
							} catch (Throwable problem) {
								failure.set(problem);
							} finally {
								manager.dispose();
							}
						}
					}
				});
				try {
					component(picker, JList.class).setSelectedIndex(0);
					closeManager.start();
					button(picker, "Manage Incidents…").doClick();
					assertEquals(1, component(picker, JList.class).getModel().getSize());
					assertEquals(-1, component(picker, JList.class).getSelectedIndex());
					assertFalse(button(picker, "Open").isEnabled());
					component(picker, JList.class).setSelectedIndex(0);
					button(picker, "Open").doClick();
					assertEquals(store.list().get(0).incidentId(), picker.getChosenIncidentId());
					assertNotEquals(active, picker.getChosenIncidentId());
				} finally {
					closeManager.stop();
					picker.dispose();
				}
			});
			if (failure.get() != null) {
				throw new AssertionError(failure.get());
			}
		}
	}

	/**
	 * Creates a named incident with an identifiable operational period.
	 *
	 * @return test document.
	 */
	private static AppData named() {
		AppData data = new AppData();
		data.getIncidentContext().setIncidentName("Ridge search");
		data.getIncidentContext().setOperationalPeriodStart(LocalDateTime.of(2026, 10, 27, 9, 0));
		return data;
	}

	/**
	 * Finds the first component of a type in a dialog.
	 *
	 * @param parent container to inspect.
	 * @param type expected type.
	 * @param <T> component type.
	 * @return matching component.
	 */
	private static <T extends Component> T component(Container parent, Class<T> type) {
		return descendants(parent).stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
	}

	/**
	 * Finds a labeled action button.
	 *
	 * @param parent dialog container.
	 * @param text button text.
	 * @return matching button.
	 */
	private static JButton button(Container parent, String text) {
		return descendants(parent).stream().filter(JButton.class::isInstance).map(JButton.class::cast)
				.filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
	}

	/**
	 * Collects label texts for empty-state assertions.
	 *
	 * @param parent dialog container.
	 * @return label texts.
	 */
	private static List<String> labels(Container parent) {
		return descendants(parent).stream().filter(JLabel.class::isInstance).map(JLabel.class::cast)
				.map(JLabel::getText).toList();
	}

	/**
	 * Traverses nested Swing components.
	 *
	 * @param parent container to traverse.
	 * @return descendants in traversal order.
	 */
	private static List<Component> descendants(Container parent) {
		List<Component> result = new ArrayList<>();
		for (Component child : parent.getComponents()) {
			result.add(child);
			if (child instanceof Container container) {
				result.addAll(descendants(container));
			}
		}
		return result;
	}

	@Test
	void openingWithNewOperationalPeriodRequiresConfirmation() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (TestStore store = new TestStore(directory.resolve("period-store"))) {
			IncidentId id = store.create(named());
			SwingUtilities.invokeAndWait(() -> {
				Prompts prompts = new Prompts();
				IncidentManagerDialog dialog = new IncidentManagerDialog(null, store, null, prompts);
				try {
					assertFalse(button(dialog, "Open and add new operational period…").isEnabled());
					component(dialog, JTable.class).setRowSelectionInterval(0, 0);
					button(dialog, "Open and add new operational period…").doClick();
					assertNotNull(prompts.newPeriodQuestion);
					assertNull(dialog.getChosenAction());
					prompts.approveNewPeriod = true;
					button(dialog, "Open and add new operational period…").doClick();
					assertEquals(StartupDialog.StartupAction.OPEN_NEW_PERIOD, dialog.getChosenAction());
					assertEquals(id, dialog.getChosenIncidentId());
				} finally {
					dialog.dispose();
				}
			});
		}
	}

	/** Scripted chooser, confirmations and feedback without native windows. */
	private static final class Prompts implements IncidentManagerDialog.Dialogs {
		private Path importSource;

		/** {@inheritDoc} */
		@Override
		public Path chooseImport(Window owner) {
			return importSource;
		}

		private Path target;
		private boolean approve;
		private boolean approveNewPeriod;
		private String newPeriodQuestion;
		private String question;
		private boolean lastError;
		private final List<String> messages = new ArrayList<>();

		/** Creates cancelled prompts by default. */
		private Prompts() {
		}

		/** {@inheritDoc} */
		@Override
		public Path chooseBackup(Window owner, IncidentSummary summary) {
			return target;
		}

		/** {@inheritDoc} */
		@Override
		public boolean confirmDelete(Window owner, String question) {
			this.question = question;
			return approve;
		}

		/** {@inheritDoc} */
		@Override
		public boolean confirmNewPeriod(Window owner, String question, javax.swing.JCheckBox promoteOption) {
			newPeriodQuestion = question;
			return approveNewPeriod;
		}

		/** {@inheritDoc} */
		@Override
		public void message(Window owner, String message, boolean error) {
			messages.add(message);
			lastError = error;
		}
	}

	/** File store with deterministic backend errors and management call counters. */
	private static final class TestStore extends FileIncidentStore {
		private boolean failDelete;
		private boolean failList;
		private boolean backupSupported = true;
		private int backups;
		private int deletions;

		/**
		 * Opens an isolated test store.
		 *
		 * @param root test store directory.
		 */
		private TestStore(Path root) {
			super(root);
		}

		/** {@inheritDoc} */
		@Override
		public boolean supportsBackup() {
			return backupSupported;
		}

		/** {@inheritDoc} */
		@Override
		public void backupFile(IncidentId id, Path target) {
			backups++;
			super.backupFile(id, target);
		}

		/** {@inheritDoc} */
		@Override
		public void delete(IncidentId id, RevisionToken expected) {
			deletions++;
			if (failDelete) {
				throw new IllegalStateException("Backend deletion failed");
			}
			super.delete(id, expected);
		}

		/** {@inheritDoc} */
		@Override
		public List<IncidentSummary> list() {
			if (failList) {
				throw new IllegalStateException("Backend listing failed");
			}
			return super.list();
		}
	}
}
