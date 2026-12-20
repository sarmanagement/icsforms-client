/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.pdf.PdfExportService;
import org.sarmanagement.icsforms.persistence.FileIncidentStore;
import org.sarmanagement.icsforms.validation.IncidentValidator;

import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.MenuElement;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class MainMenuShortcutsTest {
	@TempDir
	Path directory;

	@Test
	void fileMenuHasAcceleratorsAndNoMenuRepeatsAMnemonic() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (FileIncidentStore store = new FileIncidentStore(directory)) {
			AppData data = new AppData();
			var id = store.create(data);
			SwingUtilities.invokeAndWait(() -> {
				MainFrame frame = new MainFrame(data, store, id, new PdfExportService(), new IncidentValidator(),
						directory);
				try {
					JMenuBar bar = frame.getJMenuBar();
					Set<Integer> topLevel = new HashSet<>();
					for (int i = 0; i < bar.getMenuCount(); i++) {
						assertTrue(bar.getMenu(i).getMnemonic() != 0, "No mnemonic: " + bar.getMenu(i).getText());
						assertTrue(topLevel.add(bar.getMenu(i).getMnemonic()), bar.getMenu(i).getText());
						assertNoRepeatedMnemonics(bar.getMenu(i));
					}
					int accelerated = 0;
					for (MenuElement element : bar.getMenu(0).getPopupMenu().getSubElements()) {
						if (element.getComponent() instanceof JMenuItem item && item.getAccelerator() != null) {
							accelerated++;
						}
					}
					assertTrue(accelerated >= 4, "File menu accelerators: " + accelerated);
					assertNotNull(bar.getMenu(0));
					assertNotNull(frame.getRootPane().getActionMap().get("confirmExit"));
				} finally {
					((javax.swing.Timer) Ics205PanelTest.field(Ics205PanelTest.field(frame, "controller"),
							"autosaveTimer")).stop();
					frame.dispose();
				}
			});
		}
	}

	/**
	 * Fails when two items in one menu share a mnemonic.
	 *
	 * @param menu menu to check.
	 */
	private static void assertNoRepeatedMnemonics(JMenu menu) {
		Set<Integer> seen = new HashSet<>();
		for (java.awt.Component component : menu.getMenuComponents()) {
			if (component instanceof JMenuItem item && item.getMnemonic() != 0) {
				assertTrue(seen.add(item.getMnemonic()), menu.getText() + ": " + item.getText());
				if (item instanceof JMenu sub) {
					assertNoRepeatedMnemonics(sub);
				}
			}
		}
	}
}
