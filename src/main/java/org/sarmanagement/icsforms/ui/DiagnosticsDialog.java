/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.function.Function;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/**
 * Non-modal window showing what this device believes about the host and the incident, refreshed every few seconds,
 * with a button to copy the text for a support message. The text is built off the event thread because gathering it
 * may wait for the outbox or the host.
 */
final class DiagnosticsDialog extends JDialog {
	private static final long serialVersionUID = 1L;
	private static final int REFRESH_MILLIS = 3000;

	private final transient Function<Boolean, String> source;
	private final JCheckBox showRevoked = new JCheckBox("Show revoked devices");
	private final JTextArea area = new JTextArea(24, 80);
	private final Timer timer;
	private boolean loading;

	/**
	 * Creates the dialog and starts refreshing.
	 *
	 * @param owner owning window
	 * @param title window title
	 * @param offerRevokedToggle true to offer the check box that reveals revoked devices (hidden by default)
	 * @param source builds the text from whether revoked devices are shown; called off the event thread
	 */
	DiagnosticsDialog(Frame owner, String title, boolean offerRevokedToggle, Function<Boolean, String> source) {
		super(owner, title, false);
		this.source = source;
		area.setEditable(false);
		area.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
		JButton copy = new JButton("Copy");
		copy.addActionListener(event -> Toolkit.getDefaultToolkit().getSystemClipboard()
				.setContents(new StringSelection(area.getText()), null));
		JButton refresh = new JButton("Refresh");
		refresh.addActionListener(event -> reload());
		JButton close = new JButton("Close");
		close.addActionListener(event -> dispose());
		JPanel buttons = new JPanel();
		if (offerRevokedToggle) {
			showRevoked.addActionListener(event -> reload());
			buttons.add(showRevoked);
		}
		buttons.add(copy);
		buttons.add(refresh);
		buttons.add(close);
		UiSupport.mnemonic(copy, 'C');
		UiSupport.mnemonic(refresh, 'R');
		UiSupport.installDialogKeys(this, close, close);
		add(new JScrollPane(area), BorderLayout.CENTER);
		add(buttons, BorderLayout.SOUTH);
		setMinimumSize(new Dimension(420, 300));
		pack();
		ScreenFit.fit(this);
		setLocationRelativeTo(owner);
		timer = new Timer(REFRESH_MILLIS, event -> reload());
		reload();
		timer.start();
	}

	/** {@inheritDoc} */
	@Override
	public void dispose() {
		timer.stop();
		super.dispose();
	}

	/**
	 * Rebuilds the text in the background unless a rebuild is already running.
	 */
	private void reload() {
		if (loading) {
			return;
		}
		loading = true;
		boolean includeRevoked = showRevoked.isSelected();
		new SwingWorker<String, Void>() {
			/** {@inheritDoc} */
			@Override
			protected String doInBackground() {
				try {
					return source.apply(includeRevoked);
				} catch (RuntimeException failure) {
					return "Diagnostics unavailable: " + failure;
				}
			}

			/** {@inheritDoc} */
			@Override
			protected void done() {
				loading = false;
				try {
					int caret = Math.min(area.getCaretPosition(), get().length());
					area.setText(get());
					area.setCaretPosition(caret);
				} catch (InterruptedException | java.util.concurrent.ExecutionException failure) {
					area.setText("Diagnostics unavailable: " + failure);
				}
			}
		}.execute();
	}
}
