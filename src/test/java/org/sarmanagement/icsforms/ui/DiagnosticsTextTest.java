/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.host.ClientStateRegistry;
import org.sarmanagement.icsforms.host.CredentialState;
import org.sarmanagement.icsforms.host.DeviceInfo;
import org.sarmanagement.icsforms.persistence.ClientStateReport;

class DiagnosticsTextTest {
	private static final Instant NOW = Instant.parse("2026-11-29T00:00:00Z");

	private static DeviceInfo device(String id) {
		return new DeviceInfo(id, "toughbook", NOW, NOW.plusSeconds(3600), CredentialState.ACTIVE, NOW, true);
	}

	@Test
	void deferringDeviceBehindTheHostIsFlaggedStuckWithItsReason() {
		ClientStateRegistry registry = new ClientStateRegistry(Clock.fixed(NOW, java.time.ZoneOffset.UTC));
		registry.record("d1", new ClientStateReport("1", "UTC", "America/New_York", 390, "", "r", "DRAFT_PRESERVED",
				"uncommitted formatted text", "", "", 12, "SAVED", "", "CONNECTED", "", 0, 0, 0, 0, ""));
		registry.heartbeat("d1", "outcome=DRAFT_PRESERVED;cursor=390");

		String text = DiagnosticsText.devices(List.of(device("d1")), registry.all(), 396, NOW);

		assertTrue(text.contains("behind by 6"));
		assertTrue(text.contains("STUCK"));
		assertTrue(text.contains("uncommitted formatted text"));
	}

	@Test
	void currentDeviceIsNotFlaggedAndSilentDeviceIsExplained() {
		ClientStateRegistry registry = new ClientStateRegistry(Clock.fixed(NOW, java.time.ZoneOffset.UTC));
		registry.heartbeat("d1", "outcome=UNCHANGED;cursor=396");

		String text = DiagnosticsText.devices(List.of(device("d1"), device("d2")), registry.all(), 396, NOW);

		assertFalse(text.contains("STUCK"));
		assertTrue(text.contains("no state reported yet"));
	}

	@Test
	void revokedDevicesCanBeHiddenAndAreCounted() {
		DeviceInfo revoked = new DeviceInfo("d2", "old-laptop", NOW, NOW.plusSeconds(3600), CredentialState.REVOKED,
				NOW, true);
		List<DeviceInfo> devices = List.of(device("d1"), revoked);

		String hidden = DiagnosticsText.devices(devices, List.of(), 396, NOW, false, "0.1.0");
		String shown = DiagnosticsText.devices(devices, List.of(), 396, NOW, true, "0.1.0");

		assertFalse(hidden.contains("old-laptop"));
		assertTrue(hidden.contains("1 revoked device(s) hidden"));
		assertTrue(shown.contains("old-laptop"));
		assertTrue(shown.contains("Minimum client version: 0.1.0"));
	}
}
