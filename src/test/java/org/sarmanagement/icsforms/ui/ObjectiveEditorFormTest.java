/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JTextArea;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.ObjectiveAssessment;

class ObjectiveEditorFormTest {

	@Test
	void assessmentSectionStartsClosedAndWindowGrowsAndShrinksWithIt() throws Exception {
		Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			ObjectiveEditorForm form = new ObjectiveEditorForm(new JTextArea("text"), null, java.util.List.of("Team 1 \u2013 Search"),
					new JComboBox<>(ObjectiveAssessment.values()), new JTextArea());
			assertFalse(form.isAssessmentOpen());
			JDialog dialog = new JDialog();
			dialog.add(form);
			dialog.pack();
			dialog.setVisible(true);
			try {
				Dimension closed = dialog.getSize();
				form.setAssessmentOpen(true);
				assertTrue(form.isAssessmentOpen());
				assertTrue(dialog.getHeight() > closed.height);
				form.setAssessmentOpen(false);
				assertEquals(closed.height, dialog.getHeight());
			} finally {
				dialog.dispose();
			}
		});
	}

	@Test
	void linkedAssignmentsShowCountAndCappedList() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			java.util.List<String> labels = java.util.List.of("A", "B", "C", "D", "E", "F", "G");
			ObjectiveEditorForm form = new ObjectiveEditorForm(new JTextArea(), null, labels, null, null);
			java.util.List<String> texts = new java.util.ArrayList<>();
			collect(form, texts);
			assertTrue(texts.contains("Linked assignments (7)"));
			assertTrue(texts.contains("\u2022 A") && texts.contains("\u2022 E"));
			assertFalse(texts.contains("\u2022 F"));
			assertTrue(texts.contains("\u2026 and 2 more"));
			texts.clear();
			collect(new ObjectiveEditorForm(new JTextArea(), null, java.util.List.of(), null, null), texts);
			assertTrue(texts.contains("Linked assignments (0)") && texts.contains("None"));
		});
	}

	private static void collect(java.awt.Container parent, java.util.List<String> texts) {
		for (java.awt.Component child : parent.getComponents()) {
			if (child instanceof javax.swing.JLabel label) {
				texts.add(label.getText());
			}
			if (child instanceof java.awt.Container container) {
				collect(container, texts);
			}
		}
	}

	@Test
	void formWithoutAssessmentControlsOmitsTheSection() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			ObjectiveEditorForm form = new ObjectiveEditorForm(new JTextArea(), null, java.util.List.of(), null, null);
			form.setAssessmentOpen(true);
			assertFalse(form.isAssessmentOpen());
			for (java.awt.Component child : form.getComponents()) {
				assertFalse(child instanceof javax.swing.JToggleButton);
			}
		});
	}
}
