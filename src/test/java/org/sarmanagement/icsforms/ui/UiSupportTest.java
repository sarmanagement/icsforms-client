package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.PdfLayoutSettings;
import org.sarmanagement.icsforms.model.SarTaskAssignment;
import org.sarmanagement.icsforms.model.UtcTimestamp;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JComboBox;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiSupportTest {

	@Test
	void formRowsStayTopAlignedWhenPanelIsTallerThanContent() {
		JPanel panel = UiSupport.formPanel();
		UiSupport.addRow(panel, 0, "Field one", UiSupport.textField());
		UiSupport.addRow(panel, 1, "Field two", UiSupport.textField());

		panel.setSize(700, 500);
		panel.doLayout();

		JLabel firstLabel = findLabel(panel, "Field one");
		assertNotNull(firstLabel);
		assertTrue(firstLabel.getY() < 20);
	}

	// -----------------------------------------------------------------------
	// looksLikePhoneNumber
	// -----------------------------------------------------------------------

	@Test
	void phoneNumber10DigitsDashFormatRecognised() {
		assertTrue(AppController.looksLikePhoneNumber("415-555-1234"));
	}

	@Test
	void phoneNumber10DigitsParenFormatRecognised() {
		assertTrue(AppController.looksLikePhoneNumber("(415) 555-1234"));
	}

	@Test
	void phoneNumberInternationalPrefixRecognised() {
		assertTrue(AppController.looksLikePhoneNumber("+1 415 555 1234"));
	}

	@Test
	void phoneNumber7DigitsMinimumRecognised() {
		assertTrue(AppController.looksLikePhoneNumber("555-1234"));
	}

	@Test
	void radioChannelNameRejected() {
		assertFalse(AppController.looksLikePhoneNumber("Tac-1"));
	}

	@Test
	void radioChannelWithLettersRejected() {
		assertFalse(AppController.looksLikePhoneNumber("Ch 5"));
	}

	@Test
	void vhfFrequencyRejected() {
		assertFalse(AppController.looksLikePhoneNumber("155.340"));
	}

	@Test
	void uhfTalkgroupRejected() {
		assertFalse(AppController.looksLikePhoneNumber("UHF-3"));
	}

	@Test
	void blankValueRejected() {
		assertFalse(AppController.looksLikePhoneNumber(""));
		assertFalse(AppController.looksLikePhoneNumber(null));
		assertFalse(AppController.looksLikePhoneNumber("   "));
	}

	@Test
	void sixDigitStringTooShortRejected() {
		assertFalse(AppController.looksLikePhoneNumber("123456"));
	}

	@Test
	void taskLabelIncludesAssignmentNumberResourceLeaderAndAssignmentPreview() {
		SarTaskAssignment task = new SarTaskAssignment();
		task.setAssignmentTeamNumber("A-12");
		task.setResourceIdentifier("K9-3");
		task.setLeader("Sam Lee");
		task.setAssignment("Search creek drainage from bridge to bend");

		String label = UiSupport.taskLabel(task);

		assertTrue(label.contains("A-12"));
		assertTrue(label.contains("K9-3"));
		assertTrue(label.contains("Sam Lee"));
		assertTrue(label.contains("Search creek drainage"));
	}

	@Test
	void detectingTaskLabelAppendsSpecificResourceName() {
		SarTaskAssignment task = new SarTaskAssignment();
		task.setAssignmentTeamNumber("T2");
		task.setResourceIdentifier("Ground-1");
		task.setLeader("Alex");
		task.setAssignment("Sweep north flank");

		assertTrue(UiSupport.detectingTaskLabel(task, "Ranger Kim").contains("Ranger Kim"));
	}

	@Test
	void lifecycleToCardStatusTreatsAllAssignedStatesAsAssigned() {
		assertEquals("Assigned", AppController.lifecycleToCardStatus("assigned - enroute to assignment"));
		assertEquals("Assigned", AppController.lifecycleToCardStatus("assigned - on task"));
		assertEquals("Assigned", AppController.lifecycleToCardStatus("assigned - returning from assignment"));
		assertEquals("", AppController.lifecycleToCardStatus("planned"));
		assertEquals(null, AppController.lifecycleToCardStatus("returned"));
	}

	@Test
	void exportFormDialogLabelsIncludeFormNamesAndPluralSarTaskForms() {
		assertEquals("ICS 201 – Incident Briefing", MainFrame.exportFormDisplayLabel("ICS 201"));
		assertEquals("ICS 205A Communications List", MainFrame.exportFormDisplayLabel("ICS 205A"));
		assertEquals("ICS 214 – Activity Log", MainFrame.exportFormDisplayLabel("ICS 214"));
		assertEquals("ICS 206Canine - Canine Medical Plan", MainFrame.exportFormDisplayLabel("ICS 206CANINE"));
		assertEquals("SAR Task Assignment Forms", MainFrame.exportFormDisplayLabel("SAR Task Assignment"));
	}

	@Test
	void exportFormDialogDefaultsToCombinedIapOutput() {
		MainFrame.ExportModeControls controls = MainFrame.createExportModeControls();

		assertTrue(controls.combined().isSelected());
		assertFalse(controls.individual().isSelected());
		assertEquals(2, controls.panel().getComponentCount());
	}

	@Test
	void pdfLayoutSettingsApplyMarginInchesAndPaperSize() {
		AppData data = new AppData();

		MainFrame.applyPdfLayoutSettings(data, PdfLayoutSettings.PaperSize.A4, 0.5d);

		assertEquals(PdfLayoutSettings.PaperSize.A4, data.getPdfLayoutSettings().getPaperSize());
		assertEquals(36f, data.getPdfLayoutSettings().getPageMarginPoints(), 0.01f);
		assertEquals(0.5d, MainFrame.pointsToInches(data.getPdfLayoutSettings().getPageMarginPoints()));
	}

	@Test
	void directoryViewUsesLargerFontForSmallFilteredResultSets() {
		assertTrue(TCardPanel.useLargeDirectoryFont(1));
		assertTrue(TCardPanel.useLargeDirectoryFont(8));
		assertFalse(TCardPanel.useLargeDirectoryFont(9));
		assertFalse(TCardPanel.useLargeDirectoryFont(0));
	}

	@Test
	void scrollTableToLastRowRequestsLastRowRectangle() throws Exception {
		class TrackingTable extends JTable {
			private Rectangle lastScrolledRect;

			@Override
			public void scrollRectToVisible(Rectangle rectangle) {
				lastScrolledRect = rectangle;
			}
		}

		TrackingTable table = new TrackingTable();
		table.setModel(new javax.swing.table.DefaultTableModel(20, 2));

		UiSupport.scrollTableToLastRow(table);
		javax.swing.SwingUtilities.invokeAndWait(() -> {
		});

		assertEquals(table.getCellRect(table.getRowCount() - 1, 0, true), table.lastScrolledRect);
	}

	@Test
	void humanReadableTimeZoneIncludesIdOffsetAndAbbreviation() {
		String label = MainFrame.humanReadableTimeZone(java.time.ZoneId.of("America/Denver"));

		assertTrue(label.startsWith("America/Denver (UTC-"));
		assertTrue(label.endsWith(")"));
		assertTrue(label.contains("MST") || label.contains("MDT"));
	}

	@Test
	void timestampFormattingAndParsingUseTheConfiguredDisplayZone() {
		ZoneId previousZone = UiSupport.getDateTimeDisplayZone();
		DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
		try {
			UiSupport.setDateTimeDisplayZone(ZoneId.of("America/Los_Angeles"));

			LocalDateTime utc = LocalDateTime.of(2024, 1, 1, 1, 30);
			String displayed = UiSupport.formatDateTime(utc, formatter);

			assertEquals("2023-12-31 17:30", displayed);
			assertEquals(utc, UiSupport.parseDateTime(displayed, formatter));
		} finally {
			UiSupport.setDateTimeDisplayZone(previousZone);
		}
	}

	@Test
	void generatedTimestampsStayUtcAcrossClientAndDaylightSavingTransitions() {
		ZoneId previousZone = UiSupport.getDateTimeDisplayZone();
		TimeZone previousSystemZone = TimeZone.getDefault();
		DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
			UiSupport.setDateTimeDisplayZone(ZoneId.of("America/Los_Angeles"));
			UtcTimestamp.setClock(Clock.fixed(Instant.parse("2024-03-10T09:59:00Z"), ZoneId.systemDefault()));
			LocalDateTime beforeTransition = UtcTimestamp.now();
			assertEquals(Instant.parse("2024-03-10T09:59:00Z"), UtcTimestamp.nowInstant());

			UtcTimestamp.setClock(Clock.fixed(Instant.parse("2024-03-10T10:00:00Z"), ZoneId.systemDefault()));
			LocalDateTime afterTransition = UtcTimestamp.now();

			assertEquals(LocalDateTime.of(2024, 3, 10, 9, 59), beforeTransition);
			assertEquals(LocalDateTime.of(2024, 3, 10, 10, 0), afterTransition);
			assertTrue(afterTransition.isAfter(beforeTransition));
			assertEquals("2024-03-10 01:59", UiSupport.formatDateTime(beforeTransition, formatter));
			assertEquals("2024-03-10 03:00", UiSupport.formatDateTime(afterTransition, formatter));
			assertEquals("2024-03-10 01:59", UiSupport.formatInstant(Instant.parse("2024-03-10T09:59:00Z")));
			assertEquals("2024-03-10T01:59", UiSupport.formatIsoDateTime(beforeTransition));
			assertEquals(beforeTransition, UiSupport.parseIsoDateTime("2024-03-10T01:59"));
			assertEquals(beforeTransition,
					UiSupport.parseDateTime(UiSupport.formatDateTime(beforeTransition, formatter), formatter));
			assertEquals(afterTransition,
					UiSupport.parseDateTime(UiSupport.formatDateTime(afterTransition, formatter), formatter));
		} finally {
			UtcTimestamp.resetClock();
			UiSupport.setDateTimeDisplayZone(previousZone);
			TimeZone.setDefault(previousSystemZone);
		}
	}

	@Test
	void configureDialogComboBoxAddsKeyboardPopupShortcuts() {
		JComboBox<String> comboBox = new JComboBox<>(new String[] {"One", "Two"});
		comboBox.setEditable(true);

		UiSupport.configureDialogComboBox(comboBox, 220);

		assertNotNull(comboBox.getActionForKeyStroke(
				javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK)));
		assertNotNull(((javax.swing.JComponent) comboBox.getEditor().getEditorComponent()).getActionForKeyStroke(
				javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0)));
	}

	private static JLabel findLabel(Component component, String text) {
		if (component instanceof JLabel label && text.equals(label.getText())) {
			return label;
		}
		if (component instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) {
				JLabel label = findLabel(child, text);
				if (label != null) {
					return label;
				}
			}
		}
		return null;
	}

	/** A display zone change must not make an untouched date spinner look like unsaved input. */
	@Test
	void zoneChangeDoesNotLeaveDateSpinnerLookingEdited() {
		ZoneId previous = UiSupport.getDateTimeDisplayZone();
		try {
			UiSupport.setDateTimeDisplayZone(ZoneId.of("UTC"));
			javax.swing.JSpinner spinner = UiSupport.dateTimeSpinner();
			UiSupport.loadDateTime(spinner, LocalDateTime.of(2026, 11, 29, 0, 26));
			UiSupport.setDateTimeDisplayZone(ZoneId.of("America/New_York"));
			UiSupport.applyDateTimeDisplayZone(spinner);
			javax.swing.JFormattedTextField field = ((javax.swing.JSpinner.DefaultEditor) spinner.getEditor())
					.getTextField();
			assertFalse(MainFrame.hasUncommittedFormattedText(field));
			org.junit.jupiter.api.Assertions.assertEquals("2026-11-28 19:26", field.getText());
		} finally {
			UiSupport.setDateTimeDisplayZone(previous);
		}
	}

	@Test
	void namedSetsAccessibleNameAndReturnsSameComponent() {
		JTable table = new JTable();
		assertSame(table, UiSupport.named(table, "Aid stations"));
		assertEquals("Aid stations", table.getAccessibleContext().getAccessibleName());
	}

	@Test
	void onTextChangeFiresForInsertAndRemove() throws Exception {
		JTextField field = new JTextField();
		int[] calls = {0};
		javax.swing.event.DocumentListener listener = UiSupport.onTextChange(field, () -> calls[0]++);
		field.getDocument().insertString(0, "abc", null);
		field.getDocument().remove(0, 1);
		assertEquals(2, calls[0]);
		field.getDocument().removeDocumentListener(listener);
		field.setText("x");
		assertEquals(2, calls[0]);
	}

	@Test
	void labelAssociatesWithTargetAndResolvesScrollPaneView() {
		JTextField field = new JTextField();
		javax.swing.JTextArea area = new javax.swing.JTextArea();
		assertSame(field, UiSupport.label("Name", field).getLabelFor());
		assertSame(area, UiSupport.label("Notes", new javax.swing.JScrollPane(area)).getLabelFor());
	}

	@Test
	void installDialogKeysSetsDefaultButtonAndEscapeCancels() {
		javax.swing.JRootPane rootPane = new javax.swing.JRootPane();
		javax.swing.JButton ok = new javax.swing.JButton("OK");
		javax.swing.JButton cancel = new javax.swing.JButton("Cancel");
		int[] cancelled = {0};
		cancel.addActionListener(event -> cancelled[0]++);
		UiSupport.installDialogKeys(rootPane, ok, cancel);
		assertSame(ok, rootPane.getDefaultButton());
		Object key = rootPane.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
				.get(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
		rootPane.getActionMap().get(key).actionPerformed(null);
		assertEquals(1, cancelled[0]);
		cancel.setEnabled(false);
		rootPane.getActionMap().get(key).actionPerformed(null);
		assertEquals(1, cancelled[0]);
	}

	@Test
	void mnemonicSetsUppercaseKeyAndReturnsButton() {
		javax.swing.JButton button = new javax.swing.JButton("Open");
		assertSame(button, UiSupport.mnemonic(button, 'o'));
		assertEquals(KeyEvent.VK_O, button.getMnemonic());
	}

	@Test
	void cellAndSafeHelpersTolerateNullAndTrimOnRequest() {
		javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(new Object[][]{{null, " x "}},
				new Object[]{"a", "b"});
		assertEquals("", UiSupport.cell(model, 0, 0));
		assertEquals(" x ", UiSupport.cell(model, 0, 1));
		assertEquals("x", UiSupport.trimmedCell(model, 0, 1));
		assertEquals("", UiSupport.safe(null));
		assertEquals("y", UiSupport.safe("y"));
	}

	@Test
	void sectionTitlesAndNamesGroupButKeepsExistingName() {
		JPanel panel = UiSupport.section(new JPanel(), "Group");
		assertEquals("Group", panel.getAccessibleContext().getAccessibleName());
		assertTrue(panel.getBorder() instanceof javax.swing.border.TitledBorder);
		JPanel named = UiSupport.named(new JPanel(), "Custom");
		assertEquals("Custom", UiSupport.section(named, "Group").getAccessibleContext().getAccessibleName());
	}

	@Test
	void buttonBarAddsControlsInOrder() {
		javax.swing.JButton a = new javax.swing.JButton("A");
		javax.swing.JButton b = new javax.swing.JButton("B");
		JPanel bar = UiSupport.buttonBar(java.awt.FlowLayout.RIGHT, a, b);
		assertSame(a, bar.getComponent(0));
		assertSame(b, bar.getComponent(1));
		assertEquals(java.awt.FlowLayout.RIGHT, ((java.awt.FlowLayout) bar.getLayout()).getAlignment());
	}

	@Test
	void valuedBuildersFillAndConfigureControls() {
		JTextField field = UiSupport.textField(null, false, 7);
		assertEquals("", field.getText());
		assertFalse(field.isEditable());
		assertEquals(7, field.getColumns());
		javax.swing.JScrollPane pane = UiSupport.scrollableTextArea("hi", 2, false);
		javax.swing.JTextArea area = (javax.swing.JTextArea) pane.getViewport().getView();
		assertEquals("hi", area.getText());
		assertFalse(area.isEditable());
		javax.swing.JSpinner blank = UiSupport.dateTimeSpinner(null, 132);
		assertEquals("", ((javax.swing.JSpinner.DefaultEditor) blank.getEditor()).getTextField().getText());
		JPanel row = UiSupport.inlineFieldPanel(new UiSupport.LabeledField("A", new JTextField()),
				new UiSupport.LabeledField("B", new JTextField()));
		assertEquals(2, row.getComponentCount());
	}
}
