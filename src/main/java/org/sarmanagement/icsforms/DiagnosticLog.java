/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Adds a rolling log file under the application's data directory so a field problem can be diagnosed after the
 * fact. Console logging is unchanged. A failure to create the file is reported once on the console and otherwise
 * ignored, because logging must never stop the application.
 */
public final class DiagnosticLog {
	/** Largest size of one log file in bytes. */
	static final int FILE_LIMIT = 2 * 1024 * 1024;
	/** Number of rolled files kept. */
	static final int FILE_COUNT = 5;

	private static Handler installed;

	private DiagnosticLog() {
	}

	/**
	 * Installs the rolling file handler on the application's logger tree once.
	 *
	 * @param directory directory that receives {@code icsforms-N.log}
	 * @return the handler, or null when the file could not be opened
	 */
	public static synchronized Handler install(Path directory) {
		if (installed != null) {
			return installed;
		}
		try {
			Files.createDirectories(directory);
			FileHandler handler = new FileHandler(directory.resolve("icsforms-%g.log").toString(), FILE_LIMIT,
					FILE_COUNT, true);
			handler.setFormatter(new SimpleFormatter());
			handler.setLevel(Level.INFO);
			Logger.getLogger("org.sarmanagement.icsforms").addHandler(handler);
			installed = handler;
			return handler;
		} catch (IOException | SecurityException failure) {
			Logger.getLogger(DiagnosticLog.class.getName()).log(Level.WARNING,
					"Could not open the diagnostic log file in " + directory, failure);
			return null;
		}
	}

	/**
	 * Removes the installed handler, for tests.
	 */
	static synchronized void uninstall() {
		if (installed != null) {
			Logger.getLogger("org.sarmanagement.icsforms").removeHandler(installed);
			installed.close();
			installed = null;
		}
	}
}
