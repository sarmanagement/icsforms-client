/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.sarmanagement.icsforms.model.ObjectiveAssessment;
import org.sarmanagement.icsforms.model.ResourceAssignment;

/**
 * Shared editor content for one incident objective, used by the IC panel and the ICS 202 so both offer the
 * same layout: objective text, SMART guidance, and a closed-by-default Assessment section. The dialog grows
 * when the Assessment section is opened and shrinks back when it is closed.
 */
final class ObjectiveEditorForm extends JPanel {
	private static final int TEXT_HEIGHT = 150;
	private static final int MAX_LISTED = 5;
	private final JToggleButton assessmentToggle = new JToggleButton();
	private final JPanel assessmentPanel = new JPanel(new GridBagLayout());

	/**
	 * Builds the editor around caller-owned controls so callers can read or validate them directly.
	 *
	 * @param text objective text area
	 * @param warning label showing export guidance for the text, or null for none
	 * @param linkedAssignments labels of assignments linked to the objective, shown above the Assessment section
	 * @param assessment assessment selector, or null to omit the Assessment section
	 * @param assessmentNote assessment note area, or null to omit the Assessment section
	 */
	ObjectiveEditorForm(JTextArea text, JLabel warning, List<String> linkedAssignments,
			JComboBox<ObjectiveAssessment> assessment, JTextArea assessmentNote) {
		super(new GridBagLayout());
		text.setLineWrap(true);
		text.setWrapStyleWord(true);
		text.getAccessibleContext().setAccessibleName("Objective text");
		JLabel textLabel = new JLabel("Objective text");
		textLabel.setLabelFor(text);
		add(textLabel, row(0, 0));
		JScrollPane textScroll = new JScrollPane(text);
		textScroll.setPreferredSize(new Dimension(600, TEXT_HEIGHT));
		textScroll.setMinimumSize(new Dimension(200, TEXT_HEIGHT / 2));
		GridBagConstraints textRow = row(1, 1);
		textRow.fill = GridBagConstraints.BOTH;
		add(textScroll, textRow);
		int next = 2;
		if (warning != null) {
			add(warning, row(next++, 0));
		}
		JLabel guidance = new JLabel("<html><body style='width: 560px'>Phrase as SMART objectives: Specific, "
				+ "Measurable, Actionable/Achievable, Realistic, Time-bound. For example: "
				+ "<i>complete {some action} by {time}</i>.</body></html>");
		guidance.setFont(guidance.getFont().deriveFont(Font.PLAIN));
		add(guidance, row(next++, 0));
		add(linkedAssignmentsPanel(linkedAssignments), row(next++, 0));
		if (assessment != null && assessmentNote != null) {
			assessment.getAccessibleContext().setAccessibleName("Objective assessment");
			assessmentNote.setLineWrap(true);
			assessmentNote.setWrapStyleWord(true);
			assessmentNote.getAccessibleContext().setAccessibleName("Objective assessment note");
			addLabelled(assessmentPanel, 0, "Assessment", assessment, assessment, 0);
			addLabelled(assessmentPanel, 1, "Assessment note", assessmentNote, new JScrollPane(assessmentNote),
					1.0);
			assessmentPanel.setVisible(false);
			assessmentToggle.setHorizontalAlignment(JToggleButton.LEFT);
			assessmentToggle.setFocusPainted(true);
			assessmentToggle.setBorderPainted(false);
			assessmentToggle.setContentAreaFilled(false);
			assessmentToggle.getAccessibleContext().setAccessibleName("Assessment section");
			updateToggle();
			assessmentToggle.addActionListener(event -> setAssessmentOpen(assessmentToggle.isSelected()));
			add(assessmentToggle, row(next++, 0));
			GridBagConstraints panelRow = row(next, 0);
			panelRow.fill = GridBagConstraints.BOTH;
			add(assessmentPanel, panelRow);
		}
	}

	/**
	 * Builds the linked-assignment count and a short list, capped at {@value #MAX_LISTED} entries.
	 *
	 * @param labels assignment labels
	 * @return panel with a count heading and one line per listed assignment
	 */
	private static JPanel linkedAssignmentsPanel(List<String> labels) {
		JPanel panel = new JPanel(new GridBagLayout());
		panel.setOpaque(false);
		panel.getAccessibleContext().setAccessibleName("Linked assignments");
		JLabel heading = new JLabel("Linked assignments (" + labels.size() + ")");
		heading.setFont(heading.getFont().deriveFont(Font.BOLD));
		GridBagConstraints constraints = row(0, 0);
		constraints.insets = new Insets(4, 0, 1, 0);
		panel.add(heading, constraints);
		int line = 1;
		if (labels.isEmpty()) {
			JLabel none = new JLabel("None");
			none.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 14, 0, 0));
			constraints = row(line++, 0);
			constraints.insets = new Insets(0, 0, 0, 0);
			panel.add(none, constraints);
		}
		for (int index = 0; index < Math.min(labels.size(), MAX_LISTED); index++) {
			JLabel entry = new JLabel("\u2022 " + labels.get(index));
			entry.setFont(entry.getFont().deriveFont(Font.PLAIN));
			entry.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 14, 0, 0));
			constraints = row(line++, 0);
			constraints.insets = new Insets(0, 0, 0, 0);
			panel.add(entry, constraints);
		}
		if (labels.size() > MAX_LISTED) {
			JLabel more = new JLabel("\u2026 and " + (labels.size() - MAX_LISTED) + " more");
			more.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 14, 0, 0));
			constraints = row(line, 0);
			constraints.insets = new Insets(0, 0, 0, 0);
			panel.add(more, constraints);
		}
		return panel;
	}

	/**
	 * Describes assignments briefly for the linked-assignment list: team, resource and a shortened task.
	 *
	 * @param assignments linked assignments
	 * @return one label per assignment
	 */
	static List<String> assignmentLabels(List<ResourceAssignment> assignments) {
		List<String> labels = new ArrayList<>();
		for (ResourceAssignment assignment : assignments) {
			List<String> parts = new ArrayList<>();
			for (String part : new String[]{assignment.getAssignmentTeamNumber(), assignment.getResourceType(),
					assignment.getResourceIdentifier()}) {
				if (part != null && !part.isBlank()) {
					parts.add(part.strip());
				}
			}
			String task = assignment.getAssignment() == null ? "" : assignment.getAssignment().strip().replaceAll("\\s+", " ");
			if (!task.isEmpty()) {
				parts.add(task.length() > 60 ? task.substring(0, 57) + "..." : task);
			}
			labels.add(parts.isEmpty() ? "Unnamed assignment" : String.join(" \u2013 ", parts));
		}
		return labels;
	}

	/**
	 * Returns whether the Assessment section is currently open.
	 *
	 * @return true when the section is expanded
	 */
	boolean isAssessmentOpen() {
		return assessmentPanel.getParent() != null && assessmentPanel.isVisible();
	}

	/**
	 * Opens or closes the Assessment section and resizes the enclosing window by the section's height so the
	 * objective text keeps its size.
	 *
	 * @param open true to expand the section
	 */
	void setAssessmentOpen(boolean open) {
		if (assessmentPanel.getParent() == null || open == assessmentPanel.isVisible()) {
			return;
		}
		int delta = assessmentPanel.getPreferredSize().height + 6;
		assessmentPanel.setVisible(open);
		assessmentToggle.setSelected(open);
		updateToggle();
		Window window = SwingUtilities.getWindowAncestor(this);
		if (window != null && window.isShowing()) {
			Dimension screen = window.getToolkit().getScreenSize();
			int height = window.getHeight() + (open ? delta : -delta);
			window.setSize(window.getWidth(), Math.max(200, Math.min(height, screen.height - 40)));
		}
		revalidate();
		repaint();
	}

	/** Refreshes the toggle caption and its expanded description. */
	private void updateToggle() {
		boolean open = assessmentPanel.isVisible();
		assessmentToggle.setText((open ? "\u25BC " : "\u25B6 ") + "Assessment");
		assessmentToggle.getAccessibleContext().setAccessibleDescription(open ? "Expanded" : "Collapsed");
	}

	/**
	 * Shows the editor in the shared resizable Save/Cancel dialog.
	 *
	 * @param parent parent component
	 * @param title dialog title
	 * @return index of the chosen option: 0 for Save, 1 for Cancel, or -1 when dismissed
	 */
	int showDialog(Component parent, String title) {
		return UiSupport.showResizableOptionDialog(parent, title, this, null, new Object[]{"Save", "Cancel"},
				"Save");
	}

	/**
	 * Builds full-width constraints for a row.
	 *
	 * @param row grid row
	 * @param weightY vertical weight
	 * @return constraints
	 */
	private static GridBagConstraints row(int row, double weightY) {
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = row;
		constraints.weightx = 1;
		constraints.weighty = weightY;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		constraints.anchor = GridBagConstraints.WEST;
		constraints.insets = new Insets(2, 3, 2, 3);
		return constraints;
	}

	/**
	 * Adds a labelled row to a two-column grid-bag panel; rows with a weight stretch to fill spare height.
	 *
	 * @param panel grid-bag panel
	 * @param row grid row
	 * @param label label text
	 * @param labelTarget component the label describes
	 * @param component component to place, possibly a scroll pane around the target
	 * @param weight vertical weight, or 0 for a fixed-height row
	 */
	private static void addLabelled(JPanel panel, int row, String label, JComponent labelTarget,
			JComponent component, double weight) {
		JLabel fieldLabel = new JLabel(label);
		fieldLabel.setLabelFor(labelTarget);
		GridBagConstraints left = new GridBagConstraints();
		left.gridy = row;
		left.anchor = GridBagConstraints.NORTHWEST;
		left.insets = new Insets(3, 3, 3, 8);
		panel.add(fieldLabel, left);
		GridBagConstraints right = new GridBagConstraints();
		right.gridx = 1;
		right.gridy = row;
		right.weightx = 1;
		right.weighty = weight;
		right.fill = weight > 0 ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
		right.insets = new Insets(3, 0, 3, 3);
		panel.add(component, right);
	}
}
