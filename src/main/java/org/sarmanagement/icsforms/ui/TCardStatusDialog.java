/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import org.sarmanagement.icsforms.model.ResourceLifecycle;
import org.sarmanagement.icsforms.model.ResourceLifecycle.Transition;
import org.sarmanagement.icsforms.model.TCard;

/**
 * Dialog for moving resources through their incident lifecycle: marking requested resources enroute, checking them in
 * on scene, demobilizing resources on scene, and returning demobilized resources to the incident.
 *
 * <p>
 * Each lifecycle stage has its own list, with the actions that apply to it in a button row below the table and in the
 * table's context menu. Actions apply to every selected row and are enabled only while a row is selected.
 * </p>
 */
final class TCardStatusDialog {
	private static final String[] COLUMNS = {"Resource", "Type", "Agency", "Status", "Checked in", "Location"};

	private final Supplier<List<TCard>> cards;
	private final BiConsumer<List<TCard>, Transition> applier;
	private final boolean sarMode;
	private final BiConsumer<java.awt.Component, String> resourceAdder;
	private java.util.function.Function<TCard, String> assignmentLabel = card -> "";
	private final JTabbedPane tabs = new JTabbedPane();
	private final List<Stage> stages = new ArrayList<>();

	/**
	 * Creates the dialog content.
	 *
	 * @param cards supplies the current resource cards each time the lists are refreshed.
	 * @param applier applies a lifecycle transition to the given cards and persists the change.
	 * @param sarMode whether card types are labelled for SAR incidents.
	 */
	TCardStatusDialog(Supplier<List<TCard>> cards, BiConsumer<List<TCard>, Transition> applier, boolean sarMode) {
		this(cards, applier, sarMode, null);
	}

	/**
	 * Creates the dialog content with buttons that add new resources through the T-card editor.
	 *
	 * @param cards supplies the current resource cards each time the lists are refreshed.
	 * @param applier applies a lifecycle transition to the given cards and persists the change.
	 * @param sarMode whether card types are labelled for SAR incidents.
	 * @param resourceAdder opens the T-card editor for a new resource, given the owning component and the initial
	 *            status ({@link ResourceLifecycle#REQUESTED} or {@link ResourceLifecycle#AVAILABLE}); null omits the
	 *            add buttons.
	 */
	TCardStatusDialog(Supplier<List<TCard>> cards, BiConsumer<List<TCard>, Transition> applier, boolean sarMode,
			BiConsumer<java.awt.Component, String> resourceAdder) {
		this.cards = cards;
		this.applier = applier;
		this.sarMode = sarMode;
		this.resourceAdder = resourceAdder;
		stages.add(new Stage("Requested / enroute", ResourceLifecycle::isIncoming, false,
				new Action("Mark enroute", Transition.ENROUTE), new Action("Check in on scene", Transition.CHECK_IN),
				new Action("Mark requested", Transition.REQUEST)).withAdd("Add requested resource…",
						ResourceLifecycle.REQUESTED));
		stages.add(new Stage("On scene", ResourceLifecycle::isOnScene, true, new Action("Demobilize", Transition.DEMOBILIZE))
				.withAdd("Add resource…", ResourceLifecycle.AVAILABLE));
		stages.add(new Stage("Demobilized", ResourceLifecycle::isDemobilized, false,
				new Action("Return to scene (check in)", Transition.CHECK_IN)));
		for (Stage stage : stages) {
			tabs.addTab(stage.title, stage.panel());
		}
		refresh();
	}

	/**
	 * Shows the dialog over a component and returns when it is closed.
	 *
	 * @param parent component the dialog is shown over.
	 */
	void show(java.awt.Component parent) {
		UiSupport.showResizableOptionDialog(parent, "Resource check-in and demobilization", tabs,
				new Dimension(780, 420), new Object[] {"Close"}, "Close");
	}

	/**
	 * Returns the dialog content, for embedding or tests.
	 *
	 * @return tabbed content showing each lifecycle stage.
	 */
	JComponent content() {
		return tabs;
	}

	/** Rebuilds every list from the current cards and refreshes the tab titles. */
	private void refresh() {
		List<TCard> all = cards.get();
		for (int i = 0; i < stages.size(); i++) {
			Stage stage = stages.get(i);
			stage.load(all);
			tabs.setTitleAt(i, stage.title + " (" + stage.rows.size() + ")");
		}
	}

	/**
	 * Applies a transition to the selected rows of a stage, after confirming when a resource that is assigned to a
	 * task would be demobilized.
	 *
	 * @param stage stage whose selection is changed.
	 * @param action action chosen.
	 */
	private void run(Stage stage, Action action) {
		List<TCard> selected = stage.selectedCards();
		if (selected.isEmpty()) {
			return;
		}
		if (action.transition == Transition.DEMOBILIZE && selected.stream()
				.anyMatch(card -> "assigned".equalsIgnoreCase(card.getStatus() == null ? "" : card.getStatus().trim()))) {
			int choice = ActivityEntryDialog.showDocumentConfirm(stage.table,
					"At least one selected resource is assigned to a task. Demobilize it anyway?", "Demobilize",
					JOptionPane.YES_NO_OPTION);
			if (choice != JOptionPane.YES_OPTION) {
				return;
			}
		}
		applier.accept(selected, action.transition);
		refresh();
	}

	/**
	 * Chooses the Alt-key mnemonic for a lifecycle action button.
	 *
	 * @param label button text.
	 * @return mnemonic character.
	 */
	private static char mnemonicFor(String label) {
		return switch (label) {
			case "Mark enroute" -> 'E';
			case "Check in on scene" -> 'C';
			case "Mark requested" -> 'R';
			case "Demobilize" -> 'D';
			default -> label.charAt(0);
		};
	}

	/**
	 * A button and the lifecycle transition it applies.
	 *
	 * @param label button text.
	 * @param transition lifecycle change applied to the selected rows.
	 */
	private record Action(String label, Transition transition) {
	}

	/** One lifecycle stage: a table of its resources with the actions that move them on. */
	private final class Stage {
		private final String title;
		private final java.util.function.Predicate<String> includes;
		private final Action[] actions;
		private final List<TCard> rows = new ArrayList<>();
		private String addLabel;
		private String addStatus;
		private final boolean assignmentColumn;
		private final DefaultTableModel model;
		private final JTable table;
		private final javax.swing.table.TableRowSorter<DefaultTableModel> sorter;
		private final javax.swing.JTextField filterField = UiSupport.textField();
		private final javax.swing.JComboBox<String> sortColumn = new javax.swing.JComboBox<>();
		private final javax.swing.JCheckBox descending = new javax.swing.JCheckBox("Descending");

		Stage(String title, java.util.function.Predicate<String> includes, boolean assignmentColumn,
				Action... actions) {
			this.assignmentColumn = assignmentColumn;
			String[] columns = assignmentColumn ? java.util.stream.Stream
					.concat(java.util.Arrays.stream(COLUMNS), java.util.stream.Stream.of("Assignment"))
					.toArray(String[]::new) : COLUMNS;
			model = new DefaultTableModel(columns, 0) {
				private static final long serialVersionUID = 1L;

				@Override
				public boolean isCellEditable(int row, int column) {
					return false;
				}
			};
			table = UiSupport.named(new JTable(model), "Resources");
			sorter = new javax.swing.table.TableRowSorter<>(model);
			this.title = title;
			this.includes = includes;
			this.actions = actions;
			table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
			table.setRowSorter(sorter);
			table.setFillsViewportHeight(true);
			table.getAccessibleContext().setAccessibleName(title);
		}

		/** Adds a button that opens the T-card editor for a new resource with the given initial status. */
		Stage withAdd(String label, String status) {
			addLabel = label;
			addStatus = status;
			return this;
		}

		/** Builds the stage's panel: the table above its action buttons. */
		JPanel panel() {
			JPanel panel = new JPanel(new BorderLayout(0, 4));
			panel.add(buildFilterBar(), BorderLayout.NORTH);
			panel.add(new JScrollPane(table), BorderLayout.CENTER);
			JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 2));
			List<JButton> buttonList = new ArrayList<>();
			for (Action action : actions) {
				JButton button = new JButton(action.label);
				UiSupport.mnemonic(button, mnemonicFor(action.label));
				button.addActionListener(event -> run(this, action));
				buttons.add(button);
				buttonList.add(button);
			}
			TableActions.enableOnSelection(table, buttonList.toArray(new JButton[0]));
			TableActions.installContextMenu(table, buttonList.toArray(new JButton[0]));
			if (resourceAdder != null && addLabel != null) {
				JButton add = UiSupport.mnemonic(new JButton(addLabel), 'A');
				add.addActionListener(event -> {
					resourceAdder.accept(table, addStatus);
					refresh();
				});
				buttons.add(add);
			}
			panel.add(buttons, BorderLayout.SOUTH);
			return panel;
		}

		/** Builds the filter text box and the keyboard-friendly sort controls above the table. */
		private JPanel buildFilterBar() {
			JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 2));
			filterField.setColumns(18);
			filterField.setToolTipText("Show only resources whose name, type or agency contains this text");
			filterField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
				@Override
				public void insertUpdate(javax.swing.event.DocumentEvent event) {
					applyFilter();
				}

				@Override
				public void removeUpdate(javax.swing.event.DocumentEvent event) {
					applyFilter();
				}

				@Override
				public void changedUpdate(javax.swing.event.DocumentEvent event) {
					applyFilter();
				}
			});
			sortColumn.addItem("(unsorted)");
			for (int column = 0; column < model.getColumnCount(); column++) {
				sortColumn.addItem(model.getColumnName(column));
			}
			sortColumn.addActionListener(event -> applySort());
			descending.addActionListener(event -> applySort());
			bar.add(UiSupport.label("Filter", filterField));
			bar.add(filterField);
			bar.add(UiSupport.label("Sort by", sortColumn));
			bar.add(sortColumn);
			bar.add(descending);
			return bar;
		}

		/** Shows only the rows whose resource name, type or agency contains the filter text, ignoring case. */
		void applyFilter() {
			String text = filterField.getText().trim();
			sorter.setRowFilter(text.isEmpty() ? null
					: javax.swing.RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(text), 0, 1, 2));
		}

		/** Sorts by the column chosen in the sort control, or clears the sort. */
		void applySort() {
			int column = sortColumn.getSelectedIndex() - 1;
			sorter.setSortKeys(column < 0 ? List.of()
					: List.of(new javax.swing.RowSorter.SortKey(column,
							descending.isSelected() ? javax.swing.SortOrder.DESCENDING
									: javax.swing.SortOrder.ASCENDING)));
		}

		/** Reloads the table with the resources in this stage, keeping the selection by card identity. */
		void load(List<TCard> all) {
			rows.clear();
			model.setRowCount(0);
			for (TCard card : all) {
				if (ResourceLifecycle.isResource(card) && includes.test(card.getStatus())) {
					rows.add(card);
					List<Object> values = new ArrayList<>(List.of(card.getDisplayLabel(),
							card.getCardType().getLabel(sarMode), card.getHomeAgency(),
							card.getStatus() == null || card.getStatus().isBlank() ? ResourceLifecycle.AVAILABLE
									: card.getStatus(),
							card.getCheckInDateTime() == null ? "" : UiSupport.formatDateTime(card.getCheckInDateTime()),
							card.getLocation()));
					if (assignmentColumn) {
						values.add(assignmentLabel.apply(card));
					}
					model.addRow(values.toArray());
				}
			}
		}

		/** Returns the cards behind the selected rows. */
		List<TCard> selectedCards() {
			List<TCard> selected = new ArrayList<>();
			for (int viewRow : table.getSelectedRows()) {
				selected.add(rows.get(table.convertRowIndexToModel(viewRow)));
			}
			return selected;
		}
	}

	/**
	 * Supplies the text shown in the On scene "Assignment" column and reloads the tables.
	 *
	 * @param lookup maps a resource card to its current assignment text, or blank when unassigned.
	 * @return this dialog.
	 */
	TCardStatusDialog withAssignments(java.util.function.Function<TCard, String> lookup) {
		this.assignmentLabel = lookup;
		refresh();
		return this;
	}

	/**
	 * Returns the table of a stage, for tests.
	 *
	 * @param index stage index: 0 incoming, 1 on scene, 2 demobilized.
	 * @return the stage's table.
	 */
	JTable tableAt(int index) {
		return stages.get(index).table;
	}
}
