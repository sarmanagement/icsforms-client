/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.ResourceLifecycle.Transition;

class ResourceLifecycleTest {
	private static final LocalDateTime NOW = LocalDateTime.of(2026, 5, 1, 9, 30);

	@Test
	void classifiesLegacyAndCurrentStatusText() {
		assertTrue(ResourceLifecycle.isRequested("Ordered"));
		assertTrue(ResourceLifecycle.isRequested(" requested "));
		assertTrue(ResourceLifecycle.isIncoming("Enroute"));
		assertTrue(ResourceLifecycle.isDemobilized("DEMOBILIZED"));
		assertTrue(ResourceLifecycle.isOnScene(""));
		assertTrue(ResourceLifecycle.isOnScene(null));
		assertTrue(ResourceLifecycle.isOnScene("Assigned"));
		assertFalse(ResourceLifecycle.isOnScene("Enroute"));
		assertFalse(ResourceLifecycle.isOnScene("Demobilized"));
	}

	@Test
	void checkInStampsArrivalForIncomingAndDemobilizedResources() {
		TCard enroute = card("Enroute");
		enroute.setCheckInDateTime(LocalDateTime.of(2020, 1, 1, 0, 0));
		assertTrue(ResourceLifecycle.apply(enroute, Transition.CHECK_IN, NOW));
		assertEquals("Available", enroute.getStatus());
		assertEquals(NOW, enroute.getCheckInDateTime());

		TCard demobilized = card("Demobilized");
		assertTrue(ResourceLifecycle.apply(demobilized, Transition.CHECK_IN, NOW));
		assertEquals(NOW, demobilized.getCheckInDateTime());

		TCard onScene = card("Assigned");
		onScene.setCheckInDateTime(LocalDateTime.of(2026, 5, 1, 6, 0));
		ResourceLifecycle.apply(onScene, Transition.CHECK_IN, NOW);
		assertEquals(LocalDateTime.of(2026, 5, 1, 6, 0), onScene.getCheckInDateTime());
	}

	@Test
	void requestEnrouteAndDemobilizeSetStatus() {
		TCard card = card("");
		assertFalse(ResourceLifecycle.apply(card, Transition.REQUEST, NOW));
		assertEquals("Requested", card.getStatus());
		assertFalse(ResourceLifecycle.apply(card, Transition.ENROUTE, NOW));
		assertEquals("Enroute", card.getStatus());
		assertTrue(ResourceLifecycle.apply(card, Transition.DEMOBILIZE, NOW));
		assertEquals("Demobilized", card.getStatus());
	}

	@Test
	void allResourcesDirectoryListsEveryStatusAndNonPersonnelResources() {
		TCard requested = card("Requested");
		requested.setCardType(TCardType.ENGINE);
		requested.setPersonName("");
		requested.setResourceIdentifier("Engine 5");
		TCard demobilized = card("Demobilized");
		demobilized.setPersonName("Dana Demob");
		TCard header = new TCard();
		header.setCardType(TCardType.HEADER);
		header.setResourceIdentifier("Available");
		List<TCard> cards = List.of(requested, demobilized, header);

		assertEquals(1, ResourceDirectorySource.build(new AppData(), cards).size());
		List<ResourceDirectoryEntry> all = ResourceDirectorySource.buildAllResources(new AppData(), cards);
		assertEquals(List.of("Engine 5", "Dana Demob"), all.stream().map(ResourceDirectoryEntry::name).toList());
		assertEquals(List.of("Requested", "Demobilized"), all.stream().map(ResourceDirectoryEntry::status).toList());
	}

	private static TCard card(String status) {
		TCard card = new TCard();
		card.setCardType(TCardType.PERSONNEL);
		card.setPersonName("Pat Person");
		card.setStatus(status);
		return card;
	}
}
