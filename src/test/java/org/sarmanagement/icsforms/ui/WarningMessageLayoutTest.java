/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JLabel;
import org.junit.jupiter.api.Test;

class WarningMessageLayoutTest {

	private static List<JLabel> labels(JComponent panel) {
		List<JLabel> result = new ArrayList<>();
		for (Component child : panel.getComponents()) {
			result.add((JLabel) child);
		}
		return result;
	}

	@Test
	void sharingCloseMessageIsHeadlineBulletsThenLargerQuestion() {
		String message = MainFrame.closeWhileSharingMessage(3);
		List<JLabel> lines = labels(DialogSupport.multiLineMessage(message));
		assertEquals(4, lines.size());
		assertEquals("This window is sharing an incident (3 devices connected)", lines.get(0).getText());
		assertTrue(lines.get(1).getText().startsWith(DialogSupport.BULLET + " Closing it stops sharing"));
		assertTrue(lines.get(2).getText().startsWith(DialogSupport.BULLET + " Pending edits are"));
		assertEquals("Stop sharing and close?", lines.get(3).getText());
		assertTrue(lines.get(1).getBorder().getBorderInsets(lines.get(1)).left > 0);
		assertTrue(lines.get(3).getFont().getSize2D() > lines.get(0).getFont().getSize2D());
		assertTrue(message.contains("not discarded"));
		assertTrue(MainFrame.closeWhileSharingMessage(1).contains("(1 device connected)"));
	}

	@Test
	void outOfSequenceWarningUsesOneLinePerSentence() {
		String text = "Requested SAR task status transition from 'a' to 'b' is out of sequence.\n"
				+ "Review the task history to confirm the requested status.";
		assertEquals(2, labels(DialogSupport.multiLineMessage(text)).size());
	}
}
