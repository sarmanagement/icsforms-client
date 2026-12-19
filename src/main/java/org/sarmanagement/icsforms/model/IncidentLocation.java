/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/**
 * Incident-owned location shared by operational workspaces.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IncidentLocation implements Identified {
	@com.fasterxml.jackson.annotation.JsonProperty("id")
	private String id = UUID.randomUUID().toString();
	private String type = "Other";
	private String name = "";
	private String address = "";
	@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
	private Double latitude;
	@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
	private Double longitude;

	/**
	 * Creates an empty incident location.
	 */
	public IncidentLocation() {
	}

	/**
	 * Creates an incident location with an identity from an existing table row.
	 *
	 * @param id table-row identity; null or blank creates a fresh identity
	 */
	public IncidentLocation(String id) {
		this.id = id == null || id.isBlank() ? UUID.randomUUID().toString() : id;
	}

	/**
	 * Returns the stable location identifier.
	 *
	 * @return location identifier.
	 */
	public String getId() {
		return id;
	}

	/**
	 * Sets the stable location identifier.
	 *
	 * @param id location identifier; blank values are replaced with a generated identifier.
	 */
	@com.fasterxml.jackson.annotation.JsonIgnore
	public void setId(String id) {
		IdentityGuard.check(this.id, id);
		this.id = id;
	}

	/**
	 * Returns the operational location category.
	 *
	 * @return location category.
	 */
	public String getType() {
		return type;
	}

	/**
	 * Sets the operational location category.
	 *
	 * @param type location category.
	 */
	public void setType(String type) {
		this.type = safe(type);
	}

	/**
	 * Returns the location name.
	 *
	 * @return location name.
	 */
	public String getName() {
		return name;
	}

	/**
	 * Sets the location name.
	 *
	 * @param name location name.
	 */
	public void setName(String name) {
		this.name = safe(name);
	}

	/**
	 * Returns the street or descriptive address.
	 *
	 * @return location address.
	 */
	public String getAddress() {
		return address;
	}

	/**
	 * Sets the location address.
	 *
	 * @param address location address.
	 */
	public void setAddress(String address) {
		this.address = safe(address);
	}

	/**
	 * Returns the optional latitude in decimal degrees.
	 *
	 * @return latitude, or null when no coordinates are recorded.
	 */
	public Double getLatitude() {
		return latitude;
	}

	/**
	 * Returns the optional longitude in decimal degrees.
	 *
	 * @return longitude, or null when no coordinates are recorded.
	 */
	public Double getLongitude() {
		return longitude;
	}

	/**
	 * Records or clears the location's coordinates.
	 *
	 * @param latitude latitude in decimal degrees, or null to clear.
	 * @param longitude longitude in decimal degrees, or null to clear.
	 * @throws IllegalArgumentException when only one value is given or a value is out of range.
	 */
	public void setCoordinates(Double latitude, Double longitude) {
		if (latitude == null && longitude == null) {
			this.latitude = null;
			this.longitude = null;
			return;
		}
		if (latitude == null || longitude == null) {
			throw new IllegalArgumentException("Latitude and longitude must be given together");
		}
		StagingLocation.validateCoordinates(latitude, longitude);
		this.latitude = latitude;
		this.longitude = longitude;
	}

	/**
	 * Returns whether valid coordinates are recorded.
	 *
	 * @return true when both coordinates are present.
	 */
	@com.fasterxml.jackson.annotation.JsonIgnore
	public boolean hasCoordinates() {
		return latitude != null && longitude != null;
	}

	/**
	 * Replaces null values with empty text.
	 *
	 * @param value input text.
	 * @return non-null text.
	 */
	private static String safe(String value) {
		return value == null ? "" : value;
	}
}
