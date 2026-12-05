/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.Ics203Form;
import org.sarmanagement.icsforms.model.Ics214Form;
import org.sarmanagement.icsforms.model.ObjectiveApprovalStatus;
import org.sarmanagement.icsforms.model.OrganizationalChart;
import org.sarmanagement.icsforms.model.PlanReviewArea;
import org.sarmanagement.icsforms.model.PlanReviewStatus;

/**
 * Reports, for each form that can be attached to the incident action plan, whether it has content and, for forms
 * with an approval or review concept, whether that approval is current.
 */
final class IapAttachmentStatus {
	/** Approval state of an attachable form. */
	enum Approval {
		/** The form has no approval or review concept, or has no content to approve. */
		NONE,
		/** The recorded approval or review matches the current content. */
		APPROVED,
		/** Content exists but is not approved, or changed after approval. */
		PENDING
	}

	/** Prevents instantiation. */
	private IapAttachmentStatus() {
	}

	/**
	 * Tells whether a form has entered content in the incident.
	 *
	 * @param data incident to inspect.
	 * @param formKey form key such as {@code ICS 204}.
	 * @return true when the form has content; false for forms whose content cannot be detected.
	 */
	static boolean hasContent(AppData data, String formKey) {
		return switch (formKey) {
			case "ICS 201" -> MainFrame.hasBriefingContent(data.getForm201());
			case "ICS 202" -> data.getForm202().getStructuredObjectives().stream()
					.anyMatch(objective -> !objective.getText().isBlank());
			case "ICS 203" -> hasOrganization(data.getOrganizationalChart());
			case "ICS 204" -> !data.getForm204().getResourcesAssigned().isEmpty()
					|| data.getAdditionalForms204().stream().anyMatch(form -> !form.getResourcesAssigned().isEmpty());
			case "SAR Task Assignment" -> !data.getSarTaskAssignments().isEmpty();
			case "ICS 205" -> data.isIcs205Enabled() && !data.getForm205().getChannels().isEmpty();
			case "ICS 206" -> data.getMedicalPlan().isActive();
			case "ICS 206CANINE" -> data.getCanineMedicalPlan().isActive();
			case "ICS 208" -> !data.getForm208().getHazardBlocks().isEmpty();
			case "ICS 214" -> data.getActivityLogs().stream().anyMatch(IapAttachmentStatus::hasEntries);
			case "ICS 215" -> data.isIcs215Enabled() && !data.getForm215().getWorkRows().isEmpty();
			case "ICS 215A" -> !data.getForm215a().getEntries().isEmpty();
			case "Clue Log" -> !data.getClueLogEntries().isEmpty();
			default -> false;
		};
	}

	/**
	 * Reports the approval state of a form.
	 *
	 * @param data incident to inspect.
	 * @param formKey form key such as {@code ICS 208}.
	 * @return approval state; {@link Approval#NONE} for forms without an approval concept or content.
	 */
	static Approval approval(AppData data, String formKey) {
		if (!hasContent(data, formKey)) {
			return Approval.NONE;
		}
		return switch (formKey) {
			case "ICS 202" -> data.getForm202().getObjectiveApprovalStatus() == ObjectiveApprovalStatus.APPROVED_CURRENT
					? Approval.APPROVED
					: Approval.PENDING;
			case "ICS 205" -> review(data, PlanReviewArea.COMMUNICATIONS);
			case "ICS 206" -> review(data, PlanReviewArea.HUMAN_MEDICAL);
			case "ICS 206CANINE" -> review(data, PlanReviewArea.CANINE_MEDICAL);
			case "ICS 208" -> review(data, PlanReviewArea.SAFETY);
			default -> Approval.NONE;
		};
	}

	/**
	 * Maps a plan review status to an approval state.
	 *
	 * @param data incident to inspect.
	 * @param area review area.
	 * @return approved when the review is current, otherwise pending.
	 */
	private static Approval review(AppData data, PlanReviewArea area) {
		return data.getPlanReviewStatus(area) == PlanReviewStatus.REVIEWED_APPROVED ? Approval.APPROVED
				: Approval.PENDING;
	}

	/**
	 * Tells whether an activity log holds at least one entry.
	 *
	 * @param log activity log.
	 * @return true when the log has entries.
	 */
	private static boolean hasEntries(Ics214Form log) {
		return !log.getActivityLog().isEmpty();
	}

	/**
	 * Tells whether the organizational chart has any assignment.
	 *
	 * @param chart organizational chart.
	 * @return true when positions, branches or representatives are entered.
	 */
	private static boolean hasOrganization(OrganizationalChart chart) {
		Ics203Form list = chart.getAssignmentList();
		return list.getPositions().values().stream().anyMatch(value -> value != null && !value.isBlank())
				|| !list.getBranches().isEmpty() || !list.getAgencyRepresentatives().isEmpty()
				|| !chart.getIncidentCommanders().isEmpty();
	}
}
