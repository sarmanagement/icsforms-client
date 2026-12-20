/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import java.awt.Color;

/** Compact, accessible presentation shared by focused role and reference panels. */
final class RolePanelSupport {
	static final Color MISSING = new Color(255, 170, 170);
	static final Color PENDING = new Color(255, 230, 140);
	static final Color CURRENT = new Color(165, 225, 165);
	static final Color OPTIONAL = new Color(225, 230, 235);

	/** Prevents utility construction. */
	private RolePanelSupport() {
	}

	/**
	 * Builds the read-only incident identification shown in role banners.
	 *
	 * @param data incident supplying the shared name and ICS 201 incident number.
	 * @return incident name followed by the incident number when one is recorded.
	 */
	static String incidentLabel(org.sarmanagement.icsforms.model.AppData data) {
		String name = data.getIncidentContext().getIncidentName();
		String number = data.getForm201().getIncidentNumber();
		String base = name == null ? "" : name.trim();
		String suffix = number == null ? "" : number.trim();
		return suffix.isEmpty() ? base : (base + " " + suffix).trim();
	}

	/**
	 * Separates banner context into readable lines without allowing an unbounded
	 * incident name to displace controls. Full incident text remains accessible.
	 *
	 * @param label banner label.
	 * @param title role or reference title.
	 * @param incident full incident name.
	 * @param context contextual caveat or operational period.
	 */
	static void banner(JLabel label, String title, String incident, String context) {
		String name = incident == null ? "" : incident;
		String compact = name.length() > 72 ? name.substring(0, 69) + "…" : name;
		String text = "<html><b>" + htmlText(title) + "</b><br>Incident: " + htmlText(compact)
				+ "<br>" + htmlText(context).replace(" | ", "<br>") + "</html>";
		if (!text.equals(label.getText())) {
			label.setText(text);
		}
		label.setToolTipText(name);
		label.getAccessibleContext().setAccessibleDescription(title + "; Incident: " + name + "; " + context);
	}

	/**
	 * Gives a textual status an opaque, high-contrast color badge.
	 *
	 * @param label status label retaining its textual meaning.
	 * @param color background state color.
	 */
	static void color(JLabel label, Color color) {
		label.setOpaque(true);
		label.setForeground(Color.BLACK);
		label.setBackground(color);
		if (label.getBorder() == null) {
			label.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		}
	}

	/**
	 * Escapes plain text for compact HTML labels.
	 *
	 * @param text plain text.
	 * @return escaped text.
	 */
	static String htmlText(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
