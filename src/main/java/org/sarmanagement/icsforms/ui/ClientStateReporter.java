/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.sarmanagement.icsforms.host.HostProtocol;
import org.sarmanagement.icsforms.persistence.ClientStateReport;
import org.sarmanagement.icsforms.persistence.ConnectionMonitor;
import org.sarmanagement.icsforms.persistence.RemoteIncidentStore;

/**
 * Builds a client's metadata-only account of its own state and sends it to the host so the host's diagnostics view
 * can show why a device is out of step. A compact summary rides on every change poll; the full report is posted
 * when the refresh result changes and otherwise at a slow interval. Sending is best effort and never affects the
 * incident.
 */
final class ClientStateReporter {
	private static final Logger LOGGER = Logger.getLogger(ClientStateReporter.class.getName());
	/** How often an unchanged report is re-sent. */
	static final Duration REFRESH_INTERVAL = Duration.ofSeconds(60);

	private final AppController controller;
	private final RemoteIncidentStore remote;
	private final Supplier<ConnectionMonitor.Status> status;
	private final Supplier<ZoneId> displayZone;
	private String lastSentKey = "";
	private Instant lastSentAt = Instant.MIN;

	/**
	 * Creates a reporter for one remote incident.
	 *
	 * @param controller controller whose refresh state is described
	 * @param remote remote store the controller is bound to
	 * @param status supplies the monitor's current status, or null before it exists
	 * @param displayZone supplies the zone used to display incident times
	 */
	ClientStateReporter(AppController controller, RemoteIncidentStore remote,
			Supplier<ConnectionMonitor.Status> status, Supplier<ZoneId> displayZone) {
		this.controller = Objects.requireNonNull(controller);
		this.remote = Objects.requireNonNull(remote);
		this.status = Objects.requireNonNull(status);
		this.displayZone = Objects.requireNonNull(displayZone);
	}

	/**
	 * Builds the compact state sent with each poll.
	 *
	 * @return {@code key=value} pairs separated by semicolons
	 */
	String heartbeat() {
		AppController.RefreshReport refresh = controller.lastRefreshReport();
		var revision = controller.getPersistenceStatus().revision();
		long cursor = revision == null ? -1 : RemoteIncidentStore.cursorOf(revision).orElse(-1);
		return (refresh == null ? "" : "outcome=" + refresh.outcome() + ";") + "cursor=" + Math.max(cursor, 0);
	}

	/**
	 * Builds the full report from the controller, store and monitor. Safe off the event thread.
	 *
	 * @return the report
	 */
	ClientStateReport build() {
		AppController.RefreshReport refresh = controller.lastRefreshReport();
		var persistence = controller.getPersistenceStatus();
		var loaded = persistence.revision();
		long loadedCursor = loaded == null ? -1 : RemoteIncidentStore.cursorOf(loaded).orElse(-1);
		List<RemoteIncidentStore.PendingOperation> queue = remote.pendingOperations();
		ConnectionMonitor.Status monitor = status.get();
		String error = persistence.failure() != null ? persistence.failure().getClass().getSimpleName() + ": "
				+ persistence.failure().getMessage() : monitor != null && monitor.reason() != null
						? String.valueOf(monitor.reason()) : "";
		return new ClientStateReport(HostProtocol.clientVersion(), ZoneId.systemDefault().getId(),
				displayZone.get().getId(), Math.max(loadedCursor, 0), "",
				loaded == null ? "" : loaded.value(), refresh == null ? "" : refresh.outcome().name(),
				refresh == null ? "" : refresh.reason(), refresh == null ? "" : refresh.at().toString(),
				refresh == null ? "" : refresh.since().toString(), refresh == null ? 0 : refresh.repeats(),
				persistence.durability().name(), error, monitor == null ? "" : monitor.state().name(),
				monitor == null || monitor.lastConfirmed() == null ? "" : monitor.lastConfirmed().toString(),
				count(queue, RemoteIncidentStore.PendingStatus.PENDING),
				count(queue, RemoteIncidentStore.PendingStatus.CONFLICT),
				count(queue, RemoteIncidentStore.PendingStatus.REJECTED),
				count(queue, RemoteIncidentStore.PendingStatus.REVIEW_REQUIRED), Instant.now().toString());
	}

	/**
	 * Counts queued operations in a status.
	 *
	 * @param queue queued operations
	 * @param wanted status to count
	 * @return number of operations in that status
	 */
	private static int count(List<RemoteIncidentStore.PendingOperation> queue, RemoteIncidentStore.PendingStatus wanted) {
		return (int) queue.stream().filter(item -> item.status() == wanted).count();
	}

	/**
	 * Sends the full report when the refresh result changed since the last send, or the refresh interval elapsed.
	 * Runs on the monitor thread after each successful contact; failures are logged and never propagate.
	 */
	void tick() {
		try {
			AppController.RefreshReport refresh = controller.lastRefreshReport();
			String key = refresh == null ? "" : refresh.outcome() + "|" + refresh.reason();
			Instant now = Instant.now();
			if (key.equals(lastSentKey) && Duration.between(lastSentAt, now).compareTo(REFRESH_INTERVAL) < 0) {
				return;
			}
			remote.gateway().reportState(remote.incident(), build());
			lastSentKey = key;
			lastSentAt = now;
		} catch (RuntimeException failure) {
			LOGGER.log(Level.FINE, "Could not report client state to the host", failure);
			lastSentAt = Instant.now();
		}
	}
}
