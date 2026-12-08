/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

/**
 * Dialog and picker helpers: resizable confirm, option and message dialogs, filterable selection dialogs,
 * name autocomplete pickers and combo box popup behaviour.
 */
final class DialogSupport {
	/** Prefix marking a bullet line in {@link #multiLineMessage(String)}. */
	static final String BULLET = "\u2022";


	private DialogSupport() {
	}

	/**
	 * Configures a combo box for use inside compact dialogs.
	 *
	 * <p>
	 * The combo is widened to a sensible minimum and left-clicking the field or its
	 * editor opens the popup so editable combos behave consistently with other
	 * pickers in the application.
	 * </p>
	 *
	 * @param comboBox
	 *            combo box to configure.
	 * @param minimumWidth
	 *            preferred minimum width in pixels.
	 */
	static void configureDialogComboBox(JComboBox<?> comboBox, int minimumWidth) {
		if (comboBox == null) {
			return;
		}
		comboBox.setMaximumRowCount(16);
		Dimension preferredSize = comboBox.getPreferredSize();
		comboBox.setPreferredSize(new Dimension(Math.max(preferredSize.width, minimumWidth), preferredSize.height));
		installPopupOpenOnClick(comboBox, comboBox);
		installPopupOpenOnKeys(comboBox, comboBox);
		if (comboBox.getEditor() != null && comboBox.getEditor().getEditorComponent() instanceof JTextComponent editor) {
			installPopupOpenOnClick(comboBox, editor);
			installPopupOpenOnKeys(comboBox, editor);
		}
	}

	/**
	 * Opens a filterable single-selection dialog for a list of string values.
	 *
	 * @param parent
	 *            parent component.
	 * @param title
	 *            dialog title.
	 * @param fieldLabel
	 *            filter field label.
	 * @param options
	 *            available selectable values.
	 * @param selectedValue
	 *            value to pre-select when present.
	 * @return selected value, or {@code null} when cancelled.
	 */
	static String showFilterableSelectionDialog(Component parent, String title, String fieldLabel, List<String> options,
			String selectedValue) {
		JTextField anchorField = new JTextField();
		anchorField.setText(selectedValue == null ? "" : selectedValue);
		final String[] selected = new String[1];
		openSelectionPickerDialog(anchorField, title, fieldLabel, options, selectedValue, choice -> selected[0] = choice);
		return selected[0];
	}

	/**
	 * Builds a readable multi-line dialog message. Each non-blank line becomes its own label; lines starting
	 * with a bullet marker are indented as a list, and a line ending in a question mark is shown larger and
	 * bold.
	 *
	 * @param text message with one sentence or item per line
	 * @return panel holding one label per line
	 */
	static JComponent multiLineMessage(String text) {
		JPanel panel = new JPanel();
		panel.setOpaque(false);
		panel.setLayout(new javax.swing.BoxLayout(panel, javax.swing.BoxLayout.Y_AXIS));
		for (String line : text.split("\\R")) {
			if (line.isBlank()) {
				continue;
			}
			JLabel label = new JLabel(line.strip());
			label.setAlignmentX(Component.LEFT_ALIGNMENT);
			if (line.strip().startsWith(BULLET)) {
				label.setBorder(BorderFactory.createEmptyBorder(2, 18, 0, 0));
			} else if (line.strip().endsWith("?")) {
				label.setFont(label.getFont().deriveFont(java.awt.Font.BOLD, label.getFont().getSize2D() * 1.3f));
				label.setBorder(BorderFactory.createEmptyBorder(10, 0, 4, 0));
			} else {
				label.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
			}
			panel.add(label);
		}
		return panel;
	}

	/**
	 * Shows a Yes/No confirmation with the look-and-feel warning icon and a multi-line message.
	 *
	 * @param parent parent component
	 * @param title dialog title
	 * @param text message with one sentence or item per line
	 * @return {@code true} when Yes was chosen
	 */
	static boolean showWarningConfirm(Component parent, String title, String text) {
		return JOptionPane.showConfirmDialog(parent, multiLineMessage(text), title, JOptionPane.YES_NO_OPTION,
				JOptionPane.WARNING_MESSAGE, javax.swing.UIManager.getIcon("OptionPane.warningIcon")) == JOptionPane.YES_OPTION;
	}

	/**
	 * Shows an OK warning with the look-and-feel warning icon and a multi-line message.
	 *
	 * @param parent parent component
	 * @param title dialog title
	 * @param text message with one sentence per line
	 */
	static void showWarningMessage(Component parent, String title, String text) {
		showDocumentMessage(parent, multiLineMessage(text), title, JOptionPane.WARNING_MESSAGE);
	}

	/**
	 * Shows a resizable OK/cancel dialog for richer editors.
	 *
	 * @param parent
	 *            parent component.
	 * @param title
	 *            dialog title.
	 * @param component
	 *            dialog content.
	 * @param preferredSize
	 *            preferred minimum content size.
	 * @return {@code true} when OK was selected.
	 */
	static boolean showResizableConfirmDialog(Component parent, String title, JComponent component,
			Dimension preferredSize) {
		if (preferredSize != null) {
			component.setPreferredSize(preferredSize);
		}
		JOptionPane optionPane = new JOptionPane(ScreenFit.bounded(component, parent), JOptionPane.PLAIN_MESSAGE,
				JOptionPane.OK_CANCEL_OPTION);
		JDialog dialog = optionPane.createDialog(parent, title);
		dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		dialog.setResizable(true);
		dialog.pack();
		if (preferredSize != null) {
			dialog.setSize(new Dimension(Math.max(dialog.getWidth(), preferredSize.width),
					Math.max(dialog.getHeight(), preferredSize.height)));
		}
		ScreenFit.fit(dialog);
		dialog.setVisible(true);
		Object value = optionPane.getValue();
		dialog.dispose();
		return Integer.valueOf(JOptionPane.OK_OPTION).equals(value);
	}

	/**
	 * Shows operational feedback without blocking independent incident windows.
	 *
	 * @param parent initiating component or editor.
	 * @param message feedback content.
	 * @param title dialog title.
	 * @param messageType JOptionPane message severity.
	 */
	static void showDocumentMessage(Component parent, Object message, String title, int messageType) {
		JOptionPane pane = new JOptionPane(message, messageType, JOptionPane.DEFAULT_OPTION);
		JDialog dialog = pane.createDialog(parent, title);
		dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		try {
			dialog.setVisible(true);
		} finally {
			dialog.dispose();
		}
	}

	/**
	 * Shows a resizable option dialog with a custom shared button row.
	 *
	 * @param parent initiating component or editor.
	 * @param title dialog title.
	 * @param component dialog content.
	 * @param preferredSize minimum dialog size.
	 * @param options available actions.
	 * @param initialValue initially selected action.
	 * @return selected option index, or -1 when dismissed.
	 */
	static int showResizableOptionDialog(Component parent, String title, JComponent component, Dimension preferredSize,
			Object[] options, Object initialValue) {
		if (preferredSize != null) {
			component.setPreferredSize(preferredSize);
		}
		JOptionPane optionPane = new JOptionPane(ScreenFit.bounded(component, parent), JOptionPane.PLAIN_MESSAGE,
				JOptionPane.DEFAULT_OPTION);
		optionPane.setOptions(options);
		optionPane.setInitialValue(initialValue);
		JDialog dialog = optionPane.createDialog(parent, title);
		dialog.setModalityType(java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		dialog.setResizable(true);
		dialog.pack();
		if (preferredSize != null) {
			dialog.setSize(new Dimension(Math.max(dialog.getWidth(), preferredSize.width),
					Math.max(dialog.getHeight(), preferredSize.height)));
		}
		ScreenFit.fit(dialog);
		dialog.setVisible(true);
		Object value = optionPane.getValue();
		dialog.dispose();
		if (value == null || options == null) {
			return -1;
		}
		for (int i = 0; i < options.length; i++) {
			if (value.equals(options[i])) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * Installs a name picker on a text field.
	 *
	 * <p>
	 * The field remains fully editable for free-form input. Clicking the field when
	 * the suggestion list is non-empty opens a modal pick-list dialog: a filter
	 * text box narrows the list in real time, and double-clicking (or pressing
	 * Enter on) an entry fills the field and fires the optional {@code onSelected}
	 * callback to auto-fill adjacent fields. This avoids focus-stealing and flicker
	 * problems associated with pop-up menu approaches.
	 * </p>
	 *
	 * @param nameField
	 *            target text field.
	 * @param suggestions
	 *            lazy supplier of the current suggestion list (queried at
	 *            dialog-open time).
	 * @param onSelected
	 *            optional callback fired when a suggestion is chosen; receives the
	 *            selected name string. May be {@code null}.
	 */
	static void installNameAutocomplete(JTextField nameField, Supplier<List<String>> suggestions,
			Consumer<String> onSelected) {
		installNameAutocomplete(nameField, suggestions, onSelected, null);
	}

	/**
	 * Installs a name picker on a text field: a dialog listing suggestions that can be filtered, selected or extended
	 * with a new name.
	 *
	 * @param nameField field edited by the picker.
	 * @param suggestions supplies the current candidate names.
	 * @param onSelected receives the chosen name.
	 * @param onCreate creates a name from typed text when none matches, or null to disallow new names.
	 */
	static void installNameAutocomplete(JTextField nameField, Supplier<List<String>> suggestions,
			Consumer<String> onSelected, java.util.function.Function<String, String> onCreate) {
		java.util.function.Consumer<String> openPicker = initialFilter -> openNamePicker(nameField, suggestions,
				onSelected, onCreate, initialFilter);
		nameField.putClientProperty("uiSupport.namePicker.open", openPicker);
		nameField.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getButton() != MouseEvent.BUTTON1)
					return;
				openPicker.accept(nameField.getText().trim());
			}
		});
		nameField.addKeyListener(new KeyAdapter() {
			@Override
			public void keyTyped(KeyEvent e) {
				char ch = e.getKeyChar();
				if (Character.isISOControl(ch) || e.isAltDown() || e.isControlDown() || e.isMetaDown()) {
					return;
				}
				openPicker.accept(String.valueOf(ch));
				e.consume();
			}
		});
	}

	/**
	 * Opens the picker installed on a field, seeded with the field's current text; does nothing when none is
	 * installed.
	 *
	 * @param nameField field that may have a picker installed.
	 */
	@SuppressWarnings("unchecked")
	static void openInstalledNamePicker(JTextField nameField) {
		Object opener = nameField.getClientProperty("uiSupport.namePicker.open");
		if (opener instanceof java.util.function.Consumer<?> consumer) {
			((java.util.function.Consumer<String>) consumer).accept(nameField.getText().trim());
		}
	}

	/**
	 * Opens the name picker dialog for a field.
	 *
	 * @param nameField field the dialog is anchored to.
	 * @param suggestions supplies the current candidate names.
	 * @param onSelected receives the chosen name.
	 * @param onCreate creates a name from typed text when none matches, or null to disallow new names.
	 * @param initialFilter text initially entered in the filter box.
	 */
	static void openNamePicker(JTextField nameField, Supplier<List<String>> suggestions, Consumer<String> onSelected,
			java.util.function.Function<String, String> onCreate, String initialFilter) {
		if (Boolean.TRUE.equals(nameField.getClientProperty("uiSupport.namePicker.opening"))) {
			return;
		}
		nameField.putClientProperty("uiSupport.namePicker.opening", Boolean.TRUE);
		try {
			List<String> all = suggestions.get();
			openPickerDialog(nameField, all, onSelected, onCreate, initialFilter);
		} finally {
			nameField.putClientProperty("uiSupport.namePicker.opening", Boolean.FALSE);
		}
	}

	/**
	 * Opens the modal name-picker dialog anchored to {@code anchor}.
	 *
	 * <p>
	 * The dialog contains a filter field and a scrollable list. Typing in the
	 * filter field narrows the list to prefix-matching entries. Double-clicking an
	 * item (or pressing Enter when one is selected) fills {@code nameField} and
	 * fires {@code onSelected}.
	 * </p>
	 *
	 * @param nameField initiating name field.
	 * @param allNames available personnel names.
	 * @param onSelected selected-name callback.
	 * @param onCreate optional personnel creation callback.
	 * @param initialFilter initial search text.
	 */
	static void openPickerDialog(JTextField nameField, List<String> allNames, Consumer<String> onSelected,
			java.util.function.Function<String, String> onCreate, String initialFilter) {
		Window owner = nameField.isShowing() ? (Window) javax.swing.SwingUtilities.getWindowAncestor(nameField) : null;
		JDialog dialog = new JDialog(owner, "Select person", java.awt.Dialog.ModalityType.DOCUMENT_MODAL);

		// Filter field
		JTextField filterField = new JTextField(initialFilter == null ? "" : initialFilter.trim(), 20);

		// List model + list
		DefaultListModel<String> listModel = new DefaultListModel<>();
		JList<String> list = new JList<>(listModel);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setVisibleRowCount(10);

		// Populate list according to current filter text
		JButton createButton = A11ySupport.mnemonic(new JButton("Create"), 'R');
		createButton.setVisible(onCreate != null);

		Runnable applyFilter = () -> {
			String filter = filterField.getText().trim().toLowerCase(Locale.ROOT);
			listModel.clear();
			allNames.stream().filter(s -> filter.isEmpty() || s.trim().toLowerCase(Locale.ROOT).contains(filter))
					.forEach(listModel::addElement);
			if (!listModel.isEmpty()) {
				list.setSelectedIndex(0);
			}
			createButton.setEnabled(onCreate != null && listModel.isEmpty() && !filterField.getText().trim().isBlank());
		};
		applyFilter.run();

		filterField.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				applyFilter.run();
			}
			@Override
			public void removeUpdate(DocumentEvent e) {
				applyFilter.run();
			}
			@Override
			public void changedUpdate(DocumentEvent e) {
			}
		});

		// Accept selection and close
		Runnable accept = () -> {
			String selected = list.getSelectedValue();
			if (selected != null) {
				nameField.setText(selected);
				dialog.dispose();
				if (onSelected != null) {
					onSelected.accept(selected);
				}
			}
		};

		// Double-click on list item
		list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() >= 2)
					accept.run();
			}
		});

		// Enter key in filter field or list triggers acceptance
		filterField.addActionListener(ev -> accept.run());
		list.addKeyListener(new java.awt.event.KeyAdapter() {
			@Override
			public void keyPressed(java.awt.event.KeyEvent e) {
				if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER)
					accept.run();
			}
		});

		// Buttons
		JButton okButton = A11ySupport.mnemonic(new JButton("Select"), 'S');
		okButton.addActionListener(ev -> accept.run());
		createButton.addActionListener(ev -> {
			if (onCreate == null) {
				return;
			}
			String createdName = onCreate.apply(filterField.getText().trim());
			if (createdName != null && !createdName.isBlank()) {
				nameField.setText(createdName.trim());
				dialog.dispose();
				if (onSelected != null) {
					onSelected.accept(createdName.trim());
				}
			}
		});
		JButton cancelButton = A11ySupport.mnemonic(new JButton("Cancel"), 'C');
		cancelButton.addActionListener(ev -> dialog.dispose());

		JPanel buttonPanel = new JPanel();
		buttonPanel.add(okButton);
		buttonPanel.add(createButton);
		buttonPanel.add(cancelButton);

		JPanel top = new JPanel(new BorderLayout(4, 4));
		top.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4));
		top.add(new JLabel("Name / filter (or new name):"), BorderLayout.WEST);
		top.add(filterField, BorderLayout.CENTER);

		JPanel center = new JPanel(new BorderLayout());
		center.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		center.add(new JScrollPane(list), BorderLayout.CENTER);

		dialog.getContentPane().setLayout(new BorderLayout());
		dialog.getContentPane().add(top, BorderLayout.NORTH);
		dialog.getContentPane().add(center, BorderLayout.CENTER);
		dialog.getContentPane().add(buttonPanel, BorderLayout.SOUTH);
		dialog.pack();
		dialog.setMinimumSize(new Dimension(260, 280));
		dialog.setLocationRelativeTo(nameField);
		filterField.requestFocusInWindow();
		dialog.setVisible(true);
	}

	/**
	 * Opens a generic filterable selection dialog.
	 *
	 * @param anchor
	 *            anchor field used for dialog placement.
	 * @param title
	 *            dialog title.
	 * @param fieldLabel
	 *            filter field label.
	 * @param allOptions
	 *            available options.
	 * @param selectedValue
	 *            option to pre-select when present.
	 * @param onSelected
	 *            callback receiving the chosen option.
	 */
	static void openSelectionPickerDialog(JTextField anchor, String title, String fieldLabel, List<String> allOptions,
			String selectedValue, Consumer<String> onSelected) {
		Window owner = anchor.isShowing() ? (Window) javax.swing.SwingUtilities.getWindowAncestor(anchor) : null;
		JDialog dialog = new JDialog(owner, title, java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		JTextField filterField = new JTextField(selectedValue == null ? "" : selectedValue.trim(), 24);
		DefaultListModel<String> listModel = new DefaultListModel<>();
		JList<String> list = new JList<>(listModel);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setVisibleRowCount(12);

		Runnable applyFilter = () -> {
			String filter = filterField.getText().trim().toLowerCase(Locale.ROOT);
			listModel.clear();
			allOptions.stream().filter(option -> filter.isEmpty() || option.toLowerCase(Locale.ROOT).contains(filter))
					.forEach(listModel::addElement);
			if (!listModel.isEmpty()) {
				int selectedIndex = 0;
				if (selectedValue != null && !selectedValue.isBlank()) {
					for (int i = 0; i < listModel.size(); i++) {
						if (selectedValue.equals(listModel.get(i))) {
							selectedIndex = i;
							break;
						}
					}
				}
				list.setSelectedIndex(selectedIndex);
				list.ensureIndexIsVisible(selectedIndex);
			}
		};
		applyFilter.run();
		filterField.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent event) {
				applyFilter.run();
			}

			@Override
			public void removeUpdate(DocumentEvent event) {
				applyFilter.run();
			}

			@Override
			public void changedUpdate(DocumentEvent event) {
			}
		});

		Runnable accept = () -> {
			String choice = list.getSelectedValue();
			if (choice != null) {
				dialog.dispose();
				onSelected.accept(choice);
			}
		};
		filterField.addActionListener(event -> accept.run());
		list.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent event) {
				if (event.getClickCount() >= 2) {
					accept.run();
				}
			}
		});
		list.addKeyListener(new KeyAdapter() {
			@Override
			public void keyPressed(KeyEvent event) {
				if (event.getKeyCode() == KeyEvent.VK_ENTER) {
					accept.run();
				}
			}
		});

		JButton selectButton = A11ySupport.mnemonic(new JButton("Select"), 'S');
		selectButton.addActionListener(event -> accept.run());
		JButton cancelButton = A11ySupport.mnemonic(new JButton("Cancel"), 'C');
		cancelButton.addActionListener(event -> dialog.dispose());

		JPanel top = new JPanel(new BorderLayout(4, 4));
		top.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4));
		top.add(new JLabel(fieldLabel), BorderLayout.WEST);
		top.add(filterField, BorderLayout.CENTER);

		JPanel center = new JPanel(new BorderLayout());
		center.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		center.add(new JScrollPane(list), BorderLayout.CENTER);

		JPanel buttons = new JPanel();
		buttons.add(selectButton);
		buttons.add(cancelButton);

		dialog.getContentPane().setLayout(new BorderLayout());
		dialog.getContentPane().add(top, BorderLayout.NORTH);
		dialog.getContentPane().add(center, BorderLayout.CENTER);
		dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
		dialog.pack();
		dialog.setMinimumSize(new Dimension(320, 320));
		dialog.setLocationRelativeTo(parentFor(anchor));
		filterField.requestFocusInWindow();
		dialog.setVisible(true);
	}

	/**
	 * Returns the best parent component for positioning child dialogs.
	 *
	 * @param component
	 *            anchor component.
	 * @return parent window or the component itself.
	 */
	static Component parentFor(Component component) {
		Window owner = component == null ? null : javax.swing.SwingUtilities.getWindowAncestor(component);
		return owner == null ? component : owner;
	}

	/**
	 * Installs left-click popup-open behavior on a combo box or its editor.
	 *
	 * @param comboBox
	 *            combo box to open.
	 * @param target
	 *            component receiving the click.
	 */
	static void installPopupOpenOnClick(JComboBox<?> comboBox, Component target) {
		if (target == null) {
			return;
		}
		target.addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent event) {
				if (event.getButton() == MouseEvent.BUTTON1 && comboBox.isEnabled() && !comboBox.isPopupVisible()) {
					javax.swing.SwingUtilities.invokeLater(comboBox::showPopup);
				}
			}
		});
	}

	/**
	 * Installs keyboard shortcuts that open a combo box popup from the focused
	 * field or editor.
	 *
	 * @param comboBox
	 *            combo box to open.
	 * @param target
	 *            focused component that should respond to the shortcut.
	 */
	static void installPopupOpenOnKeys(JComboBox<?> comboBox, Component target) {
		if (!(target instanceof JComponent component)) {
			return;
		}
		component.registerKeyboardAction(event -> showPopup(comboBox),
				javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK),
				JComponent.WHEN_FOCUSED);
		component.registerKeyboardAction(event -> showPopup(comboBox), javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_F4, 0),
				JComponent.WHEN_FOCUSED);
	}

	/**
	 * Opens a combo box popup when the control is enabled.
	 *
	 * @param comboBox
	 *            combo box to open.
	 */
	static void showPopup(JComboBox<?> comboBox) {
		if (comboBox != null && comboBox.isEnabled()) {
			javax.swing.SwingUtilities.invokeLater(comboBox::showPopup);
		}
	}
}
