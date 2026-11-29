/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.persistence.ClientStateReport;

class ClientStateRegistryTest {
	private static ClientStateReport report(String reason) {
		return new ClientStateReport("1", "UTC", "America/New_York", 5, "", "r", "DRAFT_PRESERVED", reason, "", "", 3,
				"SAVED", "", "CONNECTED", "", 0, 0, 0, 0, "");
	}

	@Test
	void heartbeatKeepsKnownKeysAndIgnoresMalformedOnes() {
		ClientStateRegistry registry = new ClientStateRegistry(Clock.systemUTC());
		registry.heartbeat("d1", "outcome=DRAFT_PRESERVED;cursor=396;junk=1");
		registry.heartbeat("d2", "outcome=<script>;cursor=abc");

		assertEquals("DRAFT_PRESERVED", registry.get("d1").orElseThrow().heartbeatOutcome());
		assertEquals(396, registry.get("d1").orElseThrow().heartbeatCursor());
		assertNull(registry.get("d2").orElseThrow().heartbeatOutcome());
		assertEquals(-1, registry.get("d2").orElseThrow().heartbeatCursor());
	}

	@Test
	void reportAndHeartbeatCombineAndReportTextIsBounded() {
		ClientStateRegistry registry = new ClientStateRegistry(Clock.systemUTC());
		registry.heartbeat("d1", "outcome=REFRESHED;cursor=9");
		registry.record("d1", report("x".repeat(1000) + "\nspoof"));

		ClientStateRegistry.Entry entry = registry.get("d1").orElseThrow();
		assertEquals(300, entry.report().refreshReason().length());
		assertTrue(entry.report().deferred());
		assertEquals("REFRESHED", entry.heartbeatOutcome());
		assertEquals(1, registry.all().size());
	}
}
