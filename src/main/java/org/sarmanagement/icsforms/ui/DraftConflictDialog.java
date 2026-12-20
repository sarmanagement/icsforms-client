/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

/**
 * Lets the operator resolve fields whose in-progress draft conflicts with a newer shared value: for each field
 * the draft and shared values are shown side by side and the operator keeps the draft, takes the shared value or
 * enters a new one.
 */
final class DraftConflictDialog extends JPanel {

	/**
	 * One field whose draft differs from the value that changed underneath it.
	 *
	 * @param field operator-facing description of the field
	 * @param draft the operator's unsaved text
	 * @param shared the current shared value
	 */
	record Conflict(String field, String draft, String shared) {
	}

	/**
	 * Controls for one conflicting field.
	 *
	 * @param keepDraft radio choosing the operator's draft
	 * @param useShared radio choosing the shared value
	 * @param useCustom radio choosing the custom value
	 * @param custom editable area holding the custom value
	 * @param conflict the conflict these controls resolve
	 */
	private record Choice(JRadioButton keepDraft, JRadioButton useShared, JRadioButton useCustom, JTextArea custom,
			Conflict conflict) {
	}

	private final List<Choice> choices = new ArrayList<>();

	/**
	 * Builds the resolution form.
	 *
	 * @param conflicts fields to resolve, in display order
	 */
	DraftConflictDialog(List<Conflict> conflicts) {
		super(new BorderLayout(0, 8));
		JLabel intro = new JLabel("<html><body style='width: 520px'>A shared value changed while you were editing."
				+ " Choose which value to keep for each field below, or enter a new one.</body></html>");
		intro.setIcon(javax.swing.UIManager.getIcon("OptionPane.warningIcon"));
		add(intro, BorderLayout.NORTH);
		JPanel list = new JPanel(new GridBagLayout());
		int row = 0;
		for (Conflict conflict : conflicts) {
			list.add(conflictPanel(conflict), constraints(row++));
		}
		GridBagConstraints filler = constraints(row);
		filler.weighty = 1;
		list.add(new JPanel(), filler);
		JScrollPane scroll = new JScrollPane(list);
		scroll.setPreferredSize(new Dimension(620, Math.min(420, 150 + 170 * Math.max(0, conflicts.size() - 1))));
		add(scroll, BorderLayout.CENTER);
	}

	/**
	 * Builds the grid constraints for a full-width row.
	 *
	 * @param row grid row
	 * @return constraints
	 */
	private static GridBagConstraints constraints(int row) {
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = row;
		constraints.weightx = 1;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		constraints.insets = new Insets(0, 0, 8, 0);
		return constraints;
	}

	/**
	 * Builds the panel for one conflicting field.
	 *
	 * @param conflict the field and its two values
	 * @return panel with the values and the choice controls
	 */
	private JPanel conflictPanel(Conflict conflict) {
		JPanel panel = new JPanel(new GridBagLayout());
		panel.setBorder(BorderFactory.createTitledBorder(conflict.field()));
		JTextArea draft = readOnly(conflict.draft(), "Your draft");
		JTextArea shared = readOnly(conflict.shared(), "Shared value");
		JTextArea custom = new JTextArea(conflict.draft(), 2, 24);
		custom.setLineWrap(true);
		custom.setWrapStyleWord(true);
		custom.getAccessibleContext().setAccessibleName("New value for " + conflict.field());
		JRadioButton keepDraft = new JRadioButton("Keep my draft", true);
		JRadioButton useShared = new JRadioButton("Use the shared value");
		JRadioButton useCustom = new JRadioButton("Use this value:");
		ButtonGroup group = new ButtonGroup();
		group.add(keepDraft);
		group.add(useShared);
		group.add(useCustom);
		UiSupport.onTextChange(custom, () -> {
			if (custom.hasFocus()) {
				useCustom.setSelected(true);
			}
		});
		addCell(panel, 0, 0, label("Your draft"), 0);
		addCell(panel, 1, 0, label("Shared value"), 0);
		addCell(panel, 0, 1, new JScrollPane(draft), 1);
		addCell(panel, 1, 1, new JScrollPane(shared), 1);
		addCell(panel, 0, 2, keepDraft, 0);
		addCell(panel, 1, 2, useShared, 0);
		GridBagConstraints customRow = new GridBagConstraints();
		customRow.gridy = 3;
		customRow.gridwidth = 2;
		customRow.weightx = 1;
		customRow.fill = GridBagConstraints.HORIZONTAL;
		customRow.anchor = GridBagConstraints.WEST;
		JPanel customPanel = new JPanel(new BorderLayout(6, 0));
		customPanel.add(useCustom, BorderLayout.WEST);
		customPanel.add(new JScrollPane(custom), BorderLayout.CENTER);
		panel.add(customPanel, customRow);
		choices.add(new Choice(keepDraft, useShared, useCustom, custom, conflict));
		return panel;
	}

	/**
	 * Creates a bold column heading.
	 *
	 * @param text heading text
	 * @return label
	 */
	private static JLabel label(String text) {
		JLabel label = new JLabel(text);
		label.setFont(label.getFont().deriveFont(Font.BOLD));
		return label;
	}

	/**
	 * Creates a read-only wrapped text area.
	 *
	 * @param text displayed value
	 * @param name accessible name
	 * @return text area
	 */
	private static JTextArea readOnly(String text, String name) {
		JTextArea area = new JTextArea(text, 2, 24);
		area.setEditable(false);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.getAccessibleContext().setAccessibleName(name);
		return area;
	}

	/**
	 * Adds a cell to a conflict panel's two-column grid.
	 *
	 * @param panel target panel
	 * @param column grid column
	 * @param row grid row
	 * @param component cell content
	 * @param weightY vertical weight
	 */
	private static void addCell(JPanel panel, int column, int row, Component component, double weightY) {
		GridBagConstraints cell = new GridBagConstraints();
		cell.gridx = column;
		cell.gridy = row;
		cell.weightx = 1;
		cell.weighty = weightY;
		cell.fill = weightY > 0 ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
		cell.anchor = GridBagConstraints.WEST;
		cell.insets = new Insets(2, 4, 2, 4);
		panel.add(component, cell);
	}

	/**
	 * Returns the value chosen for each conflict, in the order given to the constructor.
	 *
	 * @return chosen text per field
	 */
	List<String> chosenValues() {
		List<String> values = new ArrayList<>();
		for (Choice choice : choices) {
			values.add(choice.useShared().isSelected() ? choice.conflict().shared()
					: choice.useCustom().isSelected() ? choice.custom().getText() : choice.conflict().draft());
		}
		return values;
	}

	/**
	 * Shows the resolution dialog.
	 *
	 * @param parent parent component
	 * @param conflicts fields to resolve
	 * @return chosen text per field, or null when the operator decides later
	 */
	static List<String> show(Component parent, List<Conflict> conflicts) {
		DraftConflictDialog form = new DraftConflictDialog(conflicts);
		int choice = UiSupport.showResizableOptionDialog(parent, "Resolve conflicting edits", form, null,
				new Object[]{"Apply", "Decide later"}, "Apply");
		return choice == 0 ? form.chosenValues() : null;
	}
}
