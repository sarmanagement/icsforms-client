/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.event.KeyEvent;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JScrollPane;

/**
 * Accessibility and keyboard helpers: accessible names, label associations, mnemonics and standard dialog
 * Enter/Escape handling.
 */
final class A11ySupport {
	/** Client property naming the component a label or required marker should target instead of the wrapper. */
	static final String LABEL_TARGET_PROPERTY = "icsforms.labelTarget";

	private A11ySupport() {
	}

	/**
	 * Sets the accessible name (and description when given) that assistive technology announces for a component.
	 *
	 * @param <T> component type, returned unchanged so the call can wrap a field initializer.
	 * @param component component to name.
	 * @param name accessible name, such as the visible title of a table's section.
	 * @return the same component.
	 */
	static <T extends JComponent> T named(T component, String name) {
		component.getAccessibleContext().setAccessibleName(name);
		return component;
	}

	/**
	 * Sets the keyboard mnemonic (Alt+key) of a button, underlining the first matching letter of its text.
	 *
	 * @param <T> button type, returned unchanged so the call can wrap a constructor.
	 * @param button button to configure.
	 * @param key mnemonic character, which should appear in the button text.
	 * @return the same button.
	 */
	static <T extends javax.swing.AbstractButton> T mnemonic(T button, char key) {
		button.setMnemonic(Character.toUpperCase(key));
		return button;
	}

	/**
	 * Installs standard keyboard behavior on a dialog: Enter activates the default button and Escape activates the
	 * cancel button, unless a focused component such as a cell editor or open combo popup consumes the key first.
	 *
	 * @param dialog dialog to configure.
	 * @param defaultButton button activated by Enter, or null to leave the default unchanged.
	 * @param cancelButton button activated by Escape, or null to leave Escape unbound.
	 */
	static void installDialogKeys(JDialog dialog, JButton defaultButton, JButton cancelButton) {
		installDialogKeys(dialog.getRootPane(), defaultButton, cancelButton);
	}

	/**
	 * Installs standard keyboard behavior on a root pane; see
	 * {@link #installDialogKeys(JDialog, JButton, JButton)}.
	 *
	 * @param rootPane root pane of the dialog.
	 * @param defaultButton button activated by Enter, or null to leave the default unchanged.
	 * @param cancelButton button activated by Escape, or null to leave Escape unbound.
	 */
	static void installDialogKeys(javax.swing.JRootPane rootPane, JButton defaultButton, JButton cancelButton) {
		if (defaultButton != null) {
			rootPane.setDefaultButton(defaultButton);
		}
		if (cancelButton != null) {
			String actionKey = "icsforms.dialogCancel";
			rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
					.put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), actionKey);
			rootPane.getActionMap().put(actionKey, new javax.swing.AbstractAction() {
				private static final long serialVersionUID = 1L;

				/** {@inheritDoc} */
				@Override
				public void actionPerformed(java.awt.event.ActionEvent event) {
					if (cancelButton.isEnabled()) {
						cancelButton.doClick();
					}
				}
			});
		}
	}

	/**
	 * Creates a label associated with the component it describes, so assistive technology announces the label as
	 * the component's name and the label's mnemonic (if any) focuses the component.
	 *
	 * @param text visible label text.
	 * @param target component the label describes; a scroll pane is resolved to the view it wraps.
	 * @return label whose {@code labelFor} is the target.
	 */
	static JLabel label(String text, JComponent target) {
		JLabel label = new JLabel(text);
		label.setLabelFor(labelTarget(target));
		return label;
	}

	static JComponent labelTarget(JComponent component) {
		if (component.getClientProperty(LABEL_TARGET_PROPERTY) instanceof JComponent target) {
			return target;
		}
		if (component instanceof JScrollPane scrollPane
				&& scrollPane.getViewport().getView() instanceof JComponent child) {
			return child;
		}
		return component;
	}
}
