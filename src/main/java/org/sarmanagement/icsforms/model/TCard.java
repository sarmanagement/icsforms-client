/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * ICS 219 Resource Status (T-Card) record.
 *
 * <p>
 * The minimal implementation focuses on the 219-5 Personnel card. All other
 * card types are scaffolded with a common set of fields and a {@link TCardType}
 * discriminator. Special mappings: canine resources are stored as
 * {@link TCardType#EQUIPMENT} (219-7, yellow — canines are treated as working
 * assets/equipment in ICS); drone/fixed-wing resources are stored as
 * {@link TCardType#FIXED_WING} (219-6).
 * </p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TCard implements Identified {

	/**
	 * Stable UUID assigned once at creation and never changed. Used by
	 * {@link SarTaskResource#getResourceId()} to reference this card without
	 * relying on mutable display-name strings.
	 */
	@JsonProperty("id")
	@JsonAlias("resourceId")
	private String resourceId = UUID.randomUUID().toString();

	private TCardType cardType = TCardType.PERSONNEL;

	// 219-5 Personnel fields (used when cardType == PERSONNEL)
	/** Person's full name. */
	private String personName = "";
	/** Home agency or organization. */
	private String homeAgency = "";
	/** Home state two-letter abbreviation (e.g. "CA"). */
	private String homeState = "";
	/** Contact phone number. */
	private String phoneNumber = "";
	/** Assigned radio channel or talkgroup for the operational period. */
	private String radioChannel = "";
	/** Optional stable ICS 205 channel reference; blank for free-text assignments. */
	private String radioChannelId = "";
	/** Date and time of check-in at the incident. */
	private LocalDateTime checkInDateTime;
	private List<CheckInOutEvent> checkInOutEvents = new ArrayList<>();
	/** Duplicate cards merged into this card; their records are retained in incident history. */
	private List<MergedCard> mergedCards = new ArrayList<>();

	// Common fields used across card types
	/** Resource or unit identifier. */
	private String resourceIdentifier = "";
	/** Current location (e.g. "ICP"). */
	private String location = "";
	/** Current status (Enroute, At Staging, Assigned, Out of Service). */
	private String status = "";
	/** Optional notes or description. */
	private String notes = "";

	/**
	 * Opaque reference identifying the source object that generated this card.
	 *
	 * <p>
	 * Format conventions:
	 * <ul>
	 * <li>{@code "org:<fieldKey>"} — org chart staff position, e.g.
	 * {@code "org:safetyOfficer"}</li>
	 * <li>{@code "sar:<assignmentId>:<resourceIndex>"} — SAR task resource, index 0
	 * being the task leader</li>
	 * </ul>
	 * Blank when the card was created manually or imported from CSV.
	 * </p>
	 */
	private String sourceRef = "";

	/**
	 * True when the org chart or task synchronisation created this card, so it may
	 * be removed again when its source is cleared. Cards created by an operator and
	 * merely adopted by the synchronisation are never removed by it.
	 */
	private boolean syncCreated;

	/**
	 * For canine (and other resource) T-cards: the name of the handler or operator
	 * who manages this resource. When set, the rack view groups this card below the
	 * handler's personnel card. A handler may be linked to more than one canine
	 * card. Blank when not applicable.
	 */
	private String handlerName = "";

	/**
	 * Explicit canine marker because ICS 219 represents canines and ordinary
	 * equipment with the same EQUIPMENT card type.
	 */
	@JsonProperty("canineResource")
	private boolean canineResource;

	/**
	 * Number of persons represented by this T-card. Meaningful for CREW cards (a
	 * crew of N people) and PERSONNEL cards (always 1). Zero means unspecified.
	 */
	private int numberOfPersons = 0;

	/**
	 * Returns the duplicate cards that were merged into this one, oldest first.
	 *
	 * @return merge history, never {@code null}.
	 */
	@JsonInclude(JsonInclude.Include.NON_EMPTY)
	public List<MergedCard> getMergedCards() {
		if (mergedCards == null) {
			mergedCards = new ArrayList<>();
		}
		return mergedCards;
	}

	/**
	 * Sets the merge history during deserialization, migration or copying.
	 *
	 * @param mergedCards merge history; null becomes empty.
	 */
	public void setMergedCards(List<MergedCard> mergedCards) {
		this.mergedCards = mergedCards == null ? new ArrayList<>() : new ArrayList<>(mergedCards);
	}

	/**
	 * Appends a merge record unless one for the same removed card is already present.
	 *
	 * @param merged record of the card that was merged into this one.
	 */
	public void recordMerge(MergedCard merged) {
		if (getMergedCards().stream().noneMatch(existing -> existing.id().equals(merged.id()))) {
			mergedCards.add(merged);
		}
	}

	/**
	 * Returns check-in and check-out events in recorded order.
	 *
	 * @return event history, never {@code null}.
	 */
	@JsonInclude(JsonInclude.Include.NON_EMPTY)
	public List<CheckInOutEvent> getCheckInOutEvents() {
		if (checkInOutEvents == null) {
			checkInOutEvents = new ArrayList<>();
		}
		return checkInOutEvents;
	}

	/**
	 * Sets check-in and check-out history during deserialization or migration.
	 *
	 * @param checkInOutEvents event history; null becomes empty.
	 */
	public void setCheckInOutEvents(List<CheckInOutEvent> checkInOutEvents) {
		this.checkInOutEvents = checkInOutEvents == null
				? new ArrayList<>() : new ArrayList<>(checkInOutEvents);
	}

	/**
	 * Appends a check-in event.
	 *
	 * @param eventAt UTC instant of the check-in event.
	 * @param provenance optional attribution for the event.
	 */
	public void recordCheckIn(Instant eventAt, Provenance provenance) {
		getCheckInOutEvents().add(new CheckInOutEvent(CheckInOutAction.CHECK_IN, eventAt, provenance));
	}

	/**
	 * Appends a check-out event.
	 *
	 * @param eventAt UTC instant of the check-out event.
	 * @param provenance optional attribution for the event.
	 */
	public void recordCheckOut(Instant eventAt, Provenance provenance) {
		getCheckInOutEvents().add(new CheckInOutEvent(CheckInOutAction.CHECK_OUT, eventAt, provenance));
	}

	/**
	 * Identifies a T-card check-in or check-out event.
	 */
	public enum CheckInOutAction {
		CHECK_IN, CHECK_OUT
	}

	/**
	 * Immutable record that a duplicate T-card was merged into this card.
	 *
	 * @param id identity of the card that was merged away; links to it now point at this card.
	 * @param name display name of the merged-away card at the time of the merge.
	 * @param provenance who merged the cards and when, if known.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record MergedCard(String id, String name, Provenance provenance) implements Identified {
		/**
		 * Requires the merged-away card identity and normalizes the name.
		 */
		public MergedCard {
			Objects.requireNonNull(id, "id");
			name = name == null ? "" : name;
		}

		/** {@inheritDoc} */
		@Override
		public String getId() {
			return id;
		}

		/** {@inheritDoc} */
		@Override
		public void setId(String id) {
			throw new UnsupportedOperationException("History record identities are immutable.");
		}
	}

	/**
	 * Immutable record of a T-card check-in or check-out.
	 *
	 * @param action check-in or check-out action.
	 * @param eventAt UTC instant when the event occurred.
	 * @param provenance optional attribution for the event.
	 * @param id stable identity for this occurrence, absent on legacy events.
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record CheckInOutEvent(CheckInOutAction action, Instant eventAt, Provenance provenance,
			@JsonAlias("eventId") String id)
			implements Identified {
		/**
		 * Requires an event type and timestamp and normalizes an optional event identity.
		 */
		public CheckInOutEvent {
			Objects.requireNonNull(action, "action");
			Objects.requireNonNull(eventAt, "eventAt");
			id = id == null || id.isBlank() ? null : id;
		}

		/**
		 * Creates a new event occurrence with a stable identity.
		 *
		 * @param action check-in or check-out action.
		 * @param eventAt UTC instant when the event occurred.
		 * @param provenance optional attribution for the event.
		 */
		public CheckInOutEvent(CheckInOutAction action, Instant eventAt, Provenance provenance) {
			this(action, eventAt, provenance, UUID.randomUUID().toString());
		}

		/** {@inheritDoc} */
		@Override
		public String getId() {
			return id;
		}

		/** {@inheritDoc} */
		@Override
		public void setId(String id) {
			throw new UnsupportedOperationException("History record identities are immutable.");
		}

		/**
		 * Returns the event identity under its legacy accessor name.
		 *
		 * @return event identity
		 */
		public String eventId() {
			return id;
		}
	}

	/**
	 * Creates an empty T-card defaulting to a Personnel card.
	 */
	public TCard() {
	}

	/**
	 * Creates a T-card with its resource identity assigned at construction.
	 *
	 * @param resourceId resource identity; null or blank creates a fresh identity
	 */
	public TCard(String resourceId) {
		this.resourceId = resourceId == null || resourceId.isBlank()
				? UUID.randomUUID().toString() : resourceId;
	}

	/**
	 * Restores a radio assignment and its optional identity together so JSON
	 * property ordering cannot accidentally discard a persisted reference.
	 * @param radioChannel persisted fallback label; null becomes empty
	 * @param radioChannelId persisted channel identity; null becomes empty
	 * @param resourceId persisted resource identity; null when missing from legacy JSON
	 */
	@JsonCreator
	public TCard(@JsonProperty("radioChannel") String radioChannel,
			@JsonProperty("radioChannelId") String radioChannelId,
			@JsonProperty("id") @JsonAlias("resourceId") String resourceId) {
		this.radioChannel = radioChannel == null ? "" : radioChannel;
		setRadioChannelId(radioChannelId);
		this.resourceId = resourceId;
	}

	/**
	 * Returns the card type.
	 *
	 * @return card type.
	 */
	public TCardType getCardType() {
		return cardType;
	}

	/**
	 * Sets the card type.
	 *
	 * @param cardType
	 *            card type.
	 */
	public void setCardType(TCardType cardType) {
		this.cardType = cardType == null ? TCardType.PERSONNEL : cardType;
	}

	/**
	 * Returns the stored resource identifier for this card.
	 *
	 * @return resource UUID, or null until migration assigns one
	 */
	@JsonIgnore
	public String getResourceId() {
		return resourceId;
	}

	/** {@inheritDoc} */
	@Override
	public String getId() {
		return resourceId;
	}

	/** {@inheritDoc} */
	@Override
	@JsonIgnore
	public void setId(String id) {
		IdentityGuard.check(resourceId, id);
		resourceId = id;
	}

	/**
	 * Returns the stored resource identity without assigning one to a legacy card.
	 * @return existing resource identity, or null when not yet assigned
	 */
	@JsonIgnore
	public String peekResourceId() {
		return resourceId;
	}

	/**
	 * Sets the stable resource identifier. Should only be called during
	 * deserialization.
	 *
	 * @param resourceId
	 *            resource UUID string; blank/null clears the identity until migration.
	 */
	@JsonIgnore
	public void setResourceId(String resourceId) {
		setId(resourceId);
	}

	/**
	 * Returns the person's name (219-5).
	 *
	 * @return person name.
	 */
	public String getPersonName() {
		return personName;
	}

	/**
	 * Sets the person's name (219-5).
	 *
	 * @param personName
	 *            person name.
	 */
	public void setPersonName(String personName) {
		this.personName = personName == null ? "" : personName;
	}

	/**
	 * Returns the home agency.
	 *
	 * @return home agency.
	 */
	public String getHomeAgency() {
		return homeAgency;
	}

	/**
	 * Sets the home agency.
	 *
	 * @param homeAgency
	 *            home agency.
	 */
	public void setHomeAgency(String homeAgency) {
		this.homeAgency = homeAgency == null ? "" : homeAgency;
	}

	/**
	 * Returns the home state two-letter abbreviation.
	 *
	 * @return home state.
	 */
	public String getHomeState() {
		return homeState;
	}

	/**
	 * Sets the home state two-letter abbreviation.
	 *
	 * @param homeState
	 *            home state (two-letter abbreviation).
	 */
	public void setHomeState(String homeState) {
		this.homeState = homeState == null ? "" : homeState.toUpperCase().trim();
	}

	/**
	 * Returns the contact phone number.
	 *
	 * @return phone number.
	 */
	public String getPhoneNumber() {
		return phoneNumber;
	}

	/**
	 * Sets the contact phone number.
	 *
	 * @param phoneNumber
	 *            phone number.
	 */
	public void setPhoneNumber(String phoneNumber) {
		this.phoneNumber = phoneNumber == null ? "" : phoneNumber;
	}

	/**
	 * Returns the assigned radio channel or talkgroup for the operational period.
	 *
	 * @return radio channel.
	 */
	public String getRadioChannel() {
		return radioChannel == null ? "" : radioChannel;
	}

	/**
	 * Sets the assigned radio channel or talkgroup for the operational period.
	 * Changing the label clears its optional plan reference; an identical label
	 * preserves the reference.
	 *
	 * @param radioChannel
	 *            radio channel or talkgroup; null becomes empty.
	 */
	public void setRadioChannel(String radioChannel) {
		String value = radioChannel == null ? "" : radioChannel;
		if (!getRadioChannel().equals(value)) {
			radioChannelId = "";
		}
		this.radioChannel = value;
	}

	/**
	 * Returns the optional stable ICS 205 channel reference.
	 * @return channel identity, or empty for a free-text assignment
	 */
	public String getRadioChannelId() {
		return radioChannelId;
	}

	/**
	 * Sets an optional plan reference without changing the fallback label.
	 * Assign the label before the identity when selecting a different channel.
	 * @param radioChannelId stable channel identity; null becomes empty
	 */
	public void setRadioChannelId(String radioChannelId) {
		this.radioChannelId = radioChannelId == null ? "" : radioChannelId;
	}

	/**
	 * Returns the check-in date and time at the incident.
	 *
	 * @return check-in date/time.
	 */
	public LocalDateTime getCheckInDateTime() {
		return checkInDateTime;
	}

	/**
	 * Sets the check-in date and time at the incident.
	 *
	 * @param checkInDateTime
	 *            check-in date/time.
	 */
	public void setCheckInDateTime(LocalDateTime checkInDateTime) {
		this.checkInDateTime = checkInDateTime;
	}

	/**
	 * Returns the resource or unit identifier.
	 *
	 * @return resource identifier.
	 */
	public String getResourceIdentifier() {
		return resourceIdentifier;
	}

	/**
	 * Sets the resource or unit identifier.
	 *
	 * @param resourceIdentifier
	 *            resource identifier.
	 */
	public void setResourceIdentifier(String resourceIdentifier) {
		this.resourceIdentifier = resourceIdentifier == null ? "" : resourceIdentifier;
	}

	/**
	 * Returns the current location (e.g. "ICP").
	 *
	 * @return location.
	 */
	public String getLocation() {
		return location;
	}

	/**
	 * Sets the current location.
	 *
	 * @param location
	 *            location.
	 */
	public void setLocation(String location) {
		this.location = location == null ? "" : location;
	}

	/**
	 * Returns the current status (Enroute, At Staging, Assigned, Out of Service).
	 *
	 * @return status.
	 */
	public String getStatus() {
		return status;
	}

	/**
	 * Sets the current status.
	 *
	 * @param status
	 *            status.
	 */
	public void setStatus(String status) {
		this.status = status == null ? "" : status;
	}

	/**
	 * Returns optional notes.
	 *
	 * @return notes.
	 */
	public String getNotes() {
		return notes;
	}

	/**
	 * Sets optional notes.
	 *
	 * @param notes
	 *            notes.
	 */
	public void setNotes(String notes) {
		this.notes = notes == null ? "" : notes;
	}

	/**
	 * Returns the source reference identifying the incident object (org chart
	 * position or SAR task resource) that generated this T-card, or blank for
	 * manually created cards.
	 *
	 * @return source reference string, never {@code null}.
	 */
	public String getSourceRef() {
		return sourceRef == null ? "" : sourceRef;
	}

	/**
	 * Sets the source reference.
	 *
	 * @param sourceRef
	 *            source reference; {@code null} is treated as blank.
	 */
	public void setSourceRef(String sourceRef) {
		this.sourceRef = sourceRef == null ? "" : sourceRef;
	}

	/**
	 * Returns whether synchronisation created this card.
	 *
	 * @return {@code true} when the card may be removed with its source.
	 */
	public boolean isSyncCreated() {
		return syncCreated;
	}

	/**
	 * Sets whether synchronisation created this card.
	 *
	 * @param syncCreated
	 *            {@code true} when the card is owned by its source.
	 */
	public void setSyncCreated(boolean syncCreated) {
		this.syncCreated = syncCreated;
	}

	/**
	 * Returns the name of the handler or operator who manages this resource.
	 *
	 * <p>
	 * Used to group canine (and other resource) cards below their handler's
	 * personnel card in the rack view. Blank when not applicable.
	 * </p>
	 *
	 * @return handler name, never {@code null}.
	 */
	public String getHandlerName() {
		return handlerName == null ? "" : handlerName;
	}

	/**
	 * Sets the name of the handler or operator who manages this resource.
	 *
	 * @param handlerName
	 *            handler name; {@code null} is treated as blank.
	 */
	public void setHandlerName(String handlerName) {
		this.handlerName = handlerName == null ? "" : handlerName;
	}

	/**
	 * Returns whether this card explicitly identifies a canine resource.
	 *
	 * <p>
	 * The explicit marker is authoritative. Handler-linked equipment and legacy
	 * canine labels are also recognized because earlier documents had no dedicated
	 * canine discriminator.
	 * </p>
	 *
	 * @return true when this is a canine resource T-card.
	 */
	public boolean isCanineResourceCard() {
		if (canineResource) {
			return true;
		}
		if (cardType != TCardType.EQUIPMENT) {
			return false;
		}
		String identifier = getResourceIdentifier().toLowerCase();
		return !getHandlerName().isBlank() || identifier.contains("canine") || identifier.contains("k9")
				|| identifier.contains("dog");
	}

	/**
	 * Sets the explicit canine marker independently of the ICS 219 card category.
	 *
	 * @param canineResource true when the equipment card represents a canine.
	 */
	public void setCanineResource(boolean canineResource) {
		this.canineResource = canineResource;
	}

	/**
	 * Returns the stored number of persons for this card. Zero means unspecified.
	 * For PERSONNEL cards the effective count is always 1; use
	 * {@link #personCount()} when computing headcounts.
	 *
	 * @return stored number of persons (&ge; 0).
	 */
	public int getNumberOfPersons() {
		return numberOfPersons;
	}

	/**
	 * Sets the number of persons for this card. Values below zero are clamped to
	 * zero.
	 *
	 * @param numberOfPersons
	 *            number of persons (&ge; 0).
	 */
	public void setNumberOfPersons(int numberOfPersons) {
		this.numberOfPersons = Math.max(0, numberOfPersons);
	}

	/**
	 * Returns the number of people contributed by this card to an assignment
	 * headcount.
	 *
	 * <ul>
	 * <li>PERSONNEL — always 1.</li>
	 * <li>CREW — {@code numberOfPersons} when set (&gt; 0), otherwise 1.</li>
	 * <li>All other types (equipment, canine, aircraft, …) — 0.</li>
	 * </ul>
	 *
	 * @return person count contribution.
	 */
	public int personCount() {
		if (cardType == TCardType.PERSONNEL) {
			return 1;
		}
		if (cardType == TCardType.CREW) {
			return numberOfPersons > 0 ? numberOfPersons : 1;
		}
		return 0;
	}

	/**
	 * Returns a display label for this card.
	 *
	 * <p>
	 * For PERSONNEL cards, the person's name ({@code personName}) is used. For all
	 * other card types (equipment, canines, aircraft, etc.),
	 * {@code resourceIdentifier} is the primary display name — that is the
	 * generalised identifier: dog call sign, apparatus name, tail number, etc.
	 * </p>
	 *
	 * @return display label.
	 */
	public String getDisplayLabel() {
		if (cardType == TCardType.PERSONNEL) {
			String name = personName.isBlank() ? resourceIdentifier : personName;
			return name.isBlank() ? cardType.getLabel() : name;
		} else {
			String name = resourceIdentifier.isBlank() ? personName : resourceIdentifier;
			return name.isBlank() ? cardType.getLabel() : name;
		}
	}
}
