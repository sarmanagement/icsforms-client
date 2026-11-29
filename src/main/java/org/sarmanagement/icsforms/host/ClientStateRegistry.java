/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.host;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.sarmanagement.icsforms.persistence.ClientStateReport;

/**
 * Keeps the latest state each device reported about itself since the host started. Reports are diagnostic
 * only: they are transient, never persisted, never trusted for authorization, and bounded in size.
 */
public final class ClientStateRegistry {
	/** Longest text kept for any reported field. */
	private static final int MAX_TEXT = 300;

	private final Clock clock;
	private final Map<String, Entry> entries = new ConcurrentHashMap<>();

	/**
	 * What the host last heard from one device.
	 *
	 * @param deviceId device identifier
	 * @param report last full report, or null when only a heartbeat arrived
	 * @param reportReceivedAt when the full report arrived, or null
	 * @param heartbeatOutcome refresh outcome sent with the last poll, or null
	 * @param heartbeatCursor cursor the client said it holds when it last polled, or -1 when unknown
	 * @param heartbeatAt when that poll arrived, or null
	 */
	public record Entry(String deviceId, ClientStateReport report, Instant reportReceivedAt,
			String heartbeatOutcome, long heartbeatCursor, Instant heartbeatAt) {
	}

	/**
	 * Creates an empty registry.
	 *
	 * @param clock clock used to stamp arrivals
	 */
	public ClientStateRegistry(Clock clock) {
		this.clock = clock;
	}

	/**
	 * Stores a full report from a device after bounding every text field.
	 *
	 * @param deviceId device identifier
	 * @param report report as received
	 */
	public void record(String deviceId, ClientStateReport report) {
		ClientStateReport bounded = bound(report);
		entries.merge(deviceId, new Entry(deviceId, bounded, clock.instant(), null, -1, null),
				(old, fresh) -> new Entry(deviceId, bounded, fresh.reportReceivedAt(), old.heartbeatOutcome(),
						old.heartbeatCursor(), old.heartbeatAt()));
	}

	/**
	 * Stores the compact state a device sent with a poll, from a header of {@code key=value} pairs separated by
	 * semicolons. Unknown keys and malformed values are ignored.
	 *
	 * @param deviceId device identifier
	 * @param header header text, possibly null
	 */
	public void heartbeat(String deviceId, String header) {
		if (header == null || header.isBlank() || header.length() > 200) {
			return;
		}
		String outcome = null;
		long cursor = -1;
		for (String pair : header.split(";")) {
			String[] parts = pair.strip().split("=", 2);
			if (parts.length != 2) {
				continue;
			}
			if ("outcome".equals(parts[0]) && parts[1].matches("[A-Z_]{1,20}")) {
				outcome = parts[1];
			} else if ("cursor".equals(parts[0]) && parts[1].matches("[0-9]{1,18}")) {
				cursor = Long.parseLong(parts[1]);
			}
		}
		String heardOutcome = outcome;
		long heardCursor = cursor;
		Instant now = clock.instant();
		entries.merge(deviceId, new Entry(deviceId, null, null, heardOutcome, heardCursor, now),
				(old, fresh) -> new Entry(deviceId, old.report(), old.reportReceivedAt(), heardOutcome, heardCursor,
						now));
	}

	/**
	 * Looks up what a device last reported.
	 *
	 * @param deviceId device identifier
	 * @return the entry, if the device reported since the host started
	 */
	public Optional<Entry> get(String deviceId) {
		return Optional.ofNullable(entries.get(deviceId));
	}

	/**
	 * Lists everything reported since the host started.
	 *
	 * @return a snapshot of the entries
	 */
	public List<Entry> all() {
		return List.copyOf(entries.values());
	}

	/**
	 * Truncates reported text and removes control characters so a report cannot flood or spoof the host's display.
	 *
	 * @param report report as received
	 * @return the bounded copy
	 */
	static ClientStateReport bound(ClientStateReport report) {
		return new ClientStateReport(text(report.build()), text(report.systemZone()), text(report.displayZone()),
				report.cacheCursor(), text(report.cacheRevision()), text(report.loadedRevision()),
				text(report.refreshOutcome()), text(report.refreshReason()), text(report.refreshAt()),
				text(report.refreshSince()), report.refreshRepeats(), text(report.durability()),
				text(report.lastError()), text(report.monitorState()), text(report.lastConfirmed()),
				report.outboxPending(), report.outboxConflicted(), report.outboxRejected(), report.outboxReview(),
				text(report.reportedAt()));
	}

	/**
	 * Bounds one text value.
	 *
	 * @param value text, possibly null
	 * @return text without control characters, cut to the limit; empty when null
	 */
	private static String text(String value) {
		if (value == null) {
			return "";
		}
		String clean = value.replaceAll("\\p{Cntrl}", " ");
		return clean.length() > MAX_TEXT ? clean.substring(0, MAX_TEXT) : clean;
	}
}
