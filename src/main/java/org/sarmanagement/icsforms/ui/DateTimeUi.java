/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.Component;
import java.awt.Dimension;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import javax.swing.JSpinner;
import javax.swing.SpinnerDateModel;

import org.sarmanagement.icsforms.model.UtcTimestamp;

/**
 * Date and time presentation for the UI: the active display time zone, formatting and parsing between UTC
 * storage and displayed values, and date/time spinners that follow the display zone.
 */
final class DateTimeUi {
	private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static ZoneId dateTimeDisplayZone = ZoneId.systemDefault();

	private DateTimeUi() {
	}

	/**
	 * Returns the time zone in which timestamps are displayed and entered.
	 *
	 * @return active display zone.
	 */
	static ZoneId getDateTimeDisplayZone() {
		return dateTimeDisplayZone;
	}

	/**
	 * Sets the time zone used to display and enter timestamps; null restores the system default.
	 *
	 * @param zoneId new display zone, or null for the system default.
	 */
	static void setDateTimeDisplayZone(ZoneId zoneId) {
		dateTimeDisplayZone = zoneId == null ? ZoneId.systemDefault() : zoneId;
	}

	/**
	 * Formats a UTC timestamp in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @param formatter timestamp formatter.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatDateTime(LocalDateTime value, DateTimeFormatter formatter) {
		return value == null ? ""
				: value.atOffset(ZoneOffset.UTC).atZoneSameInstant(dateTimeDisplayZone).format(formatter);
	}

	/**
	 * Formats a UTC timestamp in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatDateTime(LocalDateTime value) {
		return formatDateTime(value, DATE_TIME_FORMATTER);
	}

	/**
	 * Formats an instant in the active display timezone.
	 *
	 * @param value instant.
	 * @return formatted timestamp, or an empty string when the value is null.
	 */
	static String formatInstant(Instant value) {
		return value == null ? "" : DATE_TIME_FORMATTER.withZone(dateTimeDisplayZone).format(value);
	}

	/**
	 * Formats a UTC timestamp as ISO local date/time in the active display timezone.
	 *
	 * @param value UTC timestamp.
	 * @return ISO timestamp, or an empty string when the value is null.
	 */
	static String formatIsoDateTime(LocalDateTime value) {
		return value == null ? ""
				: value.atOffset(ZoneOffset.UTC).atZoneSameInstant(dateTimeDisplayZone).toLocalDateTime().toString();
	}

	/**
	 * Parses a timestamp entered in the active display timezone into UTC.
	 *
	 * @param value displayed timestamp.
	 * @param formatter timestamp formatter.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseDateTime(String value, DateTimeFormatter formatter) {
		if (value == null || value.isBlank()) {
			return null;
		}
		LocalDateTime displayed = LocalDateTime.parse(value.trim(), formatter);
		return displayed.atZone(dateTimeDisplayZone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

	/**
	 * Parses a timestamp entered in the active display timezone into UTC.
	 *
	 * @param value displayed timestamp.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseDateTime(String value) {
		return parseDateTime(value, DATE_TIME_FORMATTER);
	}

	/**
	 * Parses an ISO date/time entered in the active display timezone into UTC.
	 *
	 * @param value displayed ISO timestamp.
	 * @return UTC timestamp, or null when the value is blank.
	 */
	static LocalDateTime parseIsoDateTime(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		LocalDateTime displayed = LocalDateTime.parse(value.trim());
		return displayed.atZone(dateTimeDisplayZone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}

	/**
	 * Applies the active display zone to every date/time spinner below a component, re-rendering committed text.
	 *
	 * @param root component tree to update; null is ignored.
	 */
	static void applyDateTimeDisplayZone(Component root) {
		if (root == null) {
			return;
		}
		if (root instanceof JSpinner spinner) {
			if (spinner.getEditor() instanceof JSpinner.DateEditor editor) {
				boolean uncommitted = MainFrame.hasUncommittedFormattedText(editor.getTextField());
				editor.getFormat().setTimeZone(java.util.TimeZone.getTimeZone(dateTimeDisplayZone));
				if (!uncommitted) {
					// The text keeps the old zone until re-rendered, and would then look like unsaved input.
					editor.getTextField().setValue(spinner.getValue());
				}
			}
			spinner.setToolTipText("Displayed in " + dateTimeDisplayZone + "; stored in UTC");
		}
		if (root instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) {
				applyDateTimeDisplayZone(child);
			}
		}
	}

	/**
	 * Creates a standard date/time spinner.
	 *
	 * @return configured date/time spinner.
	 */
	static JSpinner dateTimeSpinner() {
		JSpinner spinner = new JSpinner(new SpinnerDateModel());
		spinner.setEditor(new JSpinner.DateEditor(spinner, "yyyy-MM-dd HH:mm"));
		if (spinner.getEditor() instanceof JSpinner.DateEditor editor) {
			editor.getFormat().setTimeZone(java.util.TimeZone.getTimeZone(dateTimeDisplayZone));
		}
		spinner.setToolTipText("Displayed in " + dateTimeDisplayZone + "; stored in UTC");
		spinner.setValue(Date.from(UtcTimestamp.nowInstant()));
		spinner.setPreferredSize(new Dimension(180, spinner.getPreferredSize().height));
		return spinner;
	}

	/**
	 * Creates a standard date/time spinner showing a value, or blank when null.
	 *
	 * @param value
	 *            initial local date/time, or null for a blank display.
	 * @param width
	 *            preferred width in pixels, or zero to keep the default.
	 * @return configured date/time spinner.
	 */
	static JSpinner dateTimeSpinner(LocalDateTime value, int width) {
		JSpinner spinner = dateTimeSpinner();
		if (width > 0) {
			spinner.setPreferredSize(new Dimension(width, spinner.getPreferredSize().height));
		}
		if (value == null) {
			((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setText("");
		} else {
			spinner.setValue(Date.from(value.atOffset(ZoneOffset.UTC).toInstant()));
		}
		return spinner;
	}

	/**
	 * Loads a nullable timestamp while retaining the original value until edited.
	 *
	 * @param spinner timestamp editor.
	 * @param value original UTC value, possibly null.
	 */
	static void loadDateTime(JSpinner spinner, java.time.LocalDateTime value) {
		spinner.setValue(AppController.toDate(value));
		spinner.putClientProperty("icsforms.dateTimeBaseline", spinner.getValue());
		spinner.putClientProperty("icsforms.dateTimeOriginal", value);
	}

	/**
	 * Returns whether a timestamp spinner still shows its loaded value.
	 *
	 * @param spinner timestamp editor.
	 * @return true when unchanged since loading.
	 */
	static boolean dateTimeUnchanged(JSpinner spinner) {
		return java.util.Objects.equals(spinner.getValue(), spinner.getClientProperty("icsforms.dateTimeBaseline"));
	}

	/**
	 * Reads a timestamp without turning an untouched null into the spinner's default.
	 *
	 * @param spinner timestamp editor.
	 * @return original or edited UTC timestamp.
	 */
	static java.time.LocalDateTime readDateTime(JSpinner spinner) {
		return dateTimeUnchanged(spinner)
				? (java.time.LocalDateTime) spinner.getClientProperty("icsforms.dateTimeOriginal")
				: AppController.toLocalDateTime((Date) spinner.getValue());
	}
}
