/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.IncidentLocation;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies staging/base locations are recorded as incident locations. */
class CanineMedicalFacilityToolsTest {
	private static AppData stagedIncident() {
		AppData data = new AppData();
		data.getStagingLocation().setLabel("Camp Alpha");
		data.getStagingLocation().setAddress("1 Main St");
		data.getStagingLocation().setResolution("1 Main St", 40.5, -105.1, "manual", "test", Instant.now());
		return data;
	}

	@Test
	void stagingCanBeSavedAsNewIncidentLocationWithCoordinates() {
		AppData data = stagedIncident();
		IncidentLocation saved = CanineMedicalFacilityTools.saveStagingAsIncidentLocation(data, "");
		assertEquals(1, data.getIncidentLocations().size());
		assertEquals("Camp Alpha", saved.getName());
		assertEquals("Staging Area", saved.getType());
		assertEquals(40.5, saved.getLatitude());
		assertEquals(saved.getId(), data.getCanineRoutingBaseLocationId());
	}

	@Test
	void stagingCanUpdateExistingLocationAndLaterResolutionsSync() {
		AppData data = stagedIncident();
		IncidentLocation existing = new IncidentLocation();
		existing.setName("Old name");
		data.setIncidentLocations(java.util.List.of(existing));
		IncidentLocation saved = CanineMedicalFacilityTools.saveStagingAsIncidentLocation(data, existing.getId());
		assertSame(existing, saved);
		assertEquals("1 Main St", existing.getAddress());
		assertTrue(existing.hasCoordinates());
		data.getStagingLocation().setResolution("1 Main St", 41.0, -106.0, "manual", "test", Instant.now());
		CanineMedicalFacilityTools.syncLinkedLocation(data);
		assertEquals(41.0, existing.getLatitude());
	}
}
