/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.sarmanagement.icsforms.host.ClientStateRegistry;
import org.sarmanagement.icsforms.host.CredentialState;
import org.sarmanagement.icsforms.host.DeviceInfo;
import org.sarmanagement.icsforms.persistence.ClientStateReport;

/**
 * Formats diagnostic state as plain text for the diagnostics dialog and for copying into a support message. The
 * text holds metadata only, never incident content.
 */
final class DiagnosticsText {
	/** How long a device may hold back newer host data before it is flagged as stuck. */
	static final Duration STUCK_AFTER = Duration.ofSeconds(30);

	private DiagnosticsText() {
	}

	/**
	 * Describes one client's state.
	 *
	 * @param report the client's report
	 * @return multi-line text
	 */
	static String client(ClientStateReport report) {
		StringBuilder text = new StringBuilder();
		line(text, "Build", report.build());
		line(text, "Time zones", "system " + report.systemZone() + ", display " + report.displayZone());
		line(text, "Connection", report.monitorState() + ", last confirmed " + orNone(report.lastConfirmed()));
		line(text, "Cursor / revision", report.cacheCursor() + " / " + orNone(report.loadedRevision()));
		line(text, "Last refresh", orNone(report.refreshOutcome()) + (report.refreshReason().isEmpty() ? ""
				: " - " + report.refreshReason()));
		line(text, "Refresh seen", report.refreshRepeats() + " time(s) since " + orNone(report.refreshSince())
				+ ", last at " + orNone(report.refreshAt()));
		line(text, "Durability", report.durability());
		line(text, "Outbox", "pending " + report.outboxPending() + ", conflicted " + report.outboxConflicted()
				+ ", rejected " + report.outboxRejected() + ", review " + report.outboxReview());
		line(text, "Last error", orNone(report.lastError()));
		return text.toString();
	}

	/**
	 * Describes every device with the host's view and the device's own report, flagging stuck devices.
	 *
	 * @param devices admitted devices
	 * @param states what devices reported
	 * @param hostCursor the host's current cursor
	 * @param now current time
	 * @return multi-line text
	 */
	static String devices(List<DeviceInfo> devices, List<ClientStateRegistry.Entry> states, long hostCursor,
			Instant now) {
		return devices(devices, states, hostCursor, now, true, "");
	}

	/**
	 * Describes devices with the host's view and the device's own report, flagging stuck devices.
	 *
	 * @param devices admitted devices
	 * @param states what devices reported
	 * @param hostCursor the host's current cursor
	 * @param now current time
	 * @param includeRevoked true to list revoked devices; false to leave them out and say how many were left out
	 * @param minimumClientVersion lowest client version the host accepts, or empty when unknown
	 * @return multi-line text
	 */
	static String devices(List<DeviceInfo> devices, List<ClientStateRegistry.Entry> states, long hostCursor,
			Instant now, boolean includeRevoked, String minimumClientVersion) {
		Map<String, ClientStateRegistry.Entry> byDevice = states.stream()
				.collect(Collectors.toMap(ClientStateRegistry.Entry::deviceId, Function.identity(), (a, b) -> a));
		StringBuilder text = new StringBuilder("Devices (host cursor " + hostCursor + ")\n");
		if (!minimumClientVersion.isEmpty()) {
			text.append("Minimum client version: ").append(minimumClientVersion).append('\n');
		}
		int hidden = 0;
		for (DeviceInfo device : devices) {
			if (!includeRevoked && device.state() == CredentialState.REVOKED) {
				hidden++;
				continue;
			}
			ClientStateRegistry.Entry entry = byDevice.get(device.deviceId());
			text.append("\n").append(device.name()).append(" [").append(device.state()).append("] last contact ")
					.append(device.lastContact() == null ? "none" : device.lastContact().toString()).append('\n');
			if (entry == null) {
				text.append("    no state reported yet (older client, or not connected since the host started)\n");
				continue;
			}
			long cursor = entry.report() != null ? entry.report().cacheCursor() : entry.heartbeatCursor();
			String outcome = entry.heartbeatOutcome() != null ? entry.heartbeatOutcome()
					: entry.report() == null ? "" : entry.report().refreshOutcome();
			long lag = cursor < 0 ? -1 : Math.max(0, hostCursor - cursor);
			text.append("    cursor ").append(cursor < 0 ? "unknown" : cursor).append(lag > 0 ? " (behind by " + lag + ")"
					: "").append(", last refresh ").append(orNone(outcome)).append('\n');
			if (entry.report() != null) {
				for (String row : client(entry.report()).split("\n")) {
					text.append("    ").append(row).append('\n');
				}
			}
			if (stuck(entry, lag, now)) {
				text.append("    ** STUCK: holding back newer host data **\n");
			}
		}
		if (hidden > 0) {
			text.append("\n").append(hidden).append(" revoked device(s) hidden.\n");
		}
		return text.toString();
	}

	/**
	 * Decides whether a device is holding back newer data.
	 *
	 * @param entry what the device reported
	 * @param lag how many changes the device is behind the host, or -1 when unknown
	 * @param now current time
	 * @return true when the device is behind and says it is deferring, or has been behind a long while
	 */
	static boolean stuck(ClientStateRegistry.Entry entry, long lag, Instant now) {
		if (lag <= 0) {
			return false;
		}
		String outcome = entry.heartbeatOutcome() != null ? entry.heartbeatOutcome()
				: entry.report() == null ? "" : entry.report().refreshOutcome();
		boolean deferring = "DRAFT_PRESERVED".equals(outcome) || "RETRY".equals(outcome);
		Instant heard = entry.heartbeatAt() != null ? entry.heartbeatAt() : entry.reportReceivedAt();
		return deferring && heard != null && Duration.between(heard, now).compareTo(STUCK_AFTER.multipliedBy(4)) < 0;
	}

	/**
	 * Appends a labelled line.
	 *
	 * @param text target
	 * @param label field name
	 * @param value field value
	 */
	private static void line(StringBuilder text, String label, String value) {
		text.append(String.format("%-18s %s%n", label + ":", value));
	}

	/**
	 * Substitutes a word for empty text.
	 *
	 * @param value text, possibly empty
	 * @return the text, or "none"
	 */
	private static String orNone(String value) {
		return value == null || value.isEmpty() ? "none" : value;
	}
}
