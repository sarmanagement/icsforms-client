/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Classifies T-card status text into the resource lifecycle (requested, enroute, on scene, demobilized) and applies
 * the lifecycle transitions that the T-card status dialog offers.
 *
 * <p>
 * T-card status is free text, and older incidents use "Ordered" for what the status picker calls "Requested", so
 * classification is tolerant of both.
 * </p>
 */
public final class ResourceLifecycle {
	/** Status of a resource that has been requested but has not left for the incident. */
	public static final String REQUESTED = "Requested";
	/** Status of a resource travelling to the incident. */
	public static final String ENROUTE = ResourceStatus.ENROUTE.getLabel();
	/** Status of a resource that has checked in on scene and is available. */
	public static final String AVAILABLE = ResourceStatus.AVAILABLE.getLabel();
	/** Status of a resource that has been released from the incident. */
	public static final String DEMOBILIZED = ResourceStatus.DEMOBILIZED.getLabel();

	/** Every status the directory offers as a filter, in lifecycle order. */
	public static final List<String> STANDARD_STATUSES = List.of(REQUESTED, ENROUTE, AVAILABLE, "At Staging",
			ResourceStatus.ASSIGNED.getLabel(), ResourceStatus.OUT_OF_SERVICE.getLabel(), DEMOBILIZED);

	private ResourceLifecycle() {
	}

	/**
	 * Lifecycle changes that can be applied to a resource card.
	 */
	public enum Transition {
		/** Mark the resource as requested. */
		REQUEST,
		/** Mark the resource as enroute to the incident. */
		ENROUTE,
		/** Check the resource in on scene, making it available. */
		CHECK_IN,
		/** Release the resource from the incident. */
		DEMOBILIZE
	}

	/**
	 * Returns whether a status means the resource has been requested.
	 *
	 * @param status card status text, possibly null.
	 * @return true for "Requested" or the legacy "Ordered".
	 */
	public static boolean isRequested(String status) {
		String normalized = normalize(status);
		return normalized.equals("requested") || normalized.equals("ordered");
	}

	/**
	 * Returns whether a status means the resource is enroute.
	 *
	 * @param status card status text, possibly null.
	 * @return true for "Enroute".
	 */
	public static boolean isEnroute(String status) {
		return normalize(status).equals("enroute");
	}

	/**
	 * Returns whether the resource has been requested or is enroute, so is not yet on scene.
	 *
	 * @param status card status text, possibly null.
	 * @return true when the resource is still incoming.
	 */
	public static boolean isIncoming(String status) {
		return isRequested(status) || isEnroute(status);
	}

	/**
	 * Returns whether the resource has been demobilized.
	 *
	 * @param status card status text, possibly null.
	 * @return true for "Demobilized".
	 */
	public static boolean isDemobilized(String status) {
		return normalize(status).equals("demobilized");
	}

	/**
	 * Returns whether the resource is on scene: neither incoming nor demobilized.
	 *
	 * @param status card status text, possibly null.
	 * @return true when the resource is on scene.
	 */
	public static boolean isOnScene(String status) {
		return !isIncoming(status) && !isDemobilized(status);
	}

	/**
	 * Returns whether a card is a resource that has a lifecycle, that is, anything but a rack column header.
	 *
	 * @param card card to test, possibly null.
	 * @return true for resource cards.
	 */
	public static boolean isResource(TCard card) {
		return card != null && card.getCardType() != TCardType.HEADER;
	}

	/**
	 * Applies a lifecycle transition to a card.
	 *
	 * <p>
	 * Checking in stamps the check-in time, replacing an earlier one when the resource was incoming or demobilized, so an
	 * arriving or re-activated resource carries its new arrival time. Check-in and check-out events are recorded by the caller,
	 * which can attribute them to the operator.
	 * </p>
	 *
	 * @param card card to change.
	 * @param transition change to apply.
	 * @param nowUtc current time in UTC.
	 * @return true when the change is a check-in or demobilization that the caller should record as an event.
	 */
	public static boolean apply(TCard card, Transition transition, LocalDateTime nowUtc) {
		switch (transition) {
			case REQUEST -> card.setStatus(REQUESTED);
			case ENROUTE -> card.setStatus(ENROUTE);
			case CHECK_IN -> {
				boolean arriving = !isOnScene(card.getStatus());
				card.setStatus(AVAILABLE);
				if (arriving || card.getCheckInDateTime() == null) {
					card.setCheckInDateTime(nowUtc);
				}
				return true;
			}
			case DEMOBILIZE -> {
				card.setStatus(DEMOBILIZED);
				return true;
			}
			default -> throw new IllegalArgumentException("Unknown transition " + transition);
		}
		return false;
	}

	private static String normalize(String status) {
		return status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
	}
}
