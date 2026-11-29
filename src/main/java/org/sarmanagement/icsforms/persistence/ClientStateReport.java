/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.persistence;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A client's own account of its state, sent to the host so an operator can see why a device is out of step. It
 * carries metadata only and never incident content. Instants are ISO-8601 text so the document stays readable and
 * tolerant of older and newer builds, which ignore fields they do not know.
 *
 * @param build client version reported by the build, or empty
 * @param systemZone time zone of the client's operating system
 * @param displayZone time zone the client uses to display incident times
 * @param cacheCursor committed host cursor held in the client's local cache
 * @param cacheRevision revision token of the cached snapshot
 * @param loadedRevision revision token of the document shown on screen
 * @param refreshOutcome what the client last did with an offered snapshot
 * @param refreshReason why the last snapshot was not applied, or empty
 * @param refreshAt when a snapshot was last offered
 * @param refreshSince when the current run of identical refresh results began
 * @param refreshRepeats how many consecutive offers gave the same result
 * @param durability local save durability
 * @param lastError last save or connection error, or empty
 * @param monitorState connection state as the client sees it
 * @param lastConfirmed last successful poll of the host
 * @param outboxPending queued operations not yet accepted
 * @param outboxConflicted queued operations in conflict
 * @param outboxRejected queued operations the host rejected
 * @param outboxReview queued operations requiring review
 * @param reportedAt when the client built this report
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClientStateReport(String build, String systemZone, String displayZone, long cacheCursor,
		String cacheRevision, String loadedRevision, String refreshOutcome, String refreshReason, String refreshAt,
		String refreshSince, long refreshRepeats, String durability, String lastError, String monitorState,
		String lastConfirmed, int outboxPending, int outboxConflicted, int outboxRejected, int outboxReview,
		String reportedAt) {

	/**
	 * Returns whether the client says it is holding back newer host data.
	 *
	 * @return true when the last refresh kept local work instead of applying the host's snapshot
	 */
	public boolean deferred() {
		return "DRAFT_PRESERVED".equals(refreshOutcome) || "RETRY".equals(refreshOutcome);
	}
}
