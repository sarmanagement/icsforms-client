/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.ConsoleHandler;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Adds a rolling log file under the application's data directory so a field problem can be diagnosed after the
 * fact. The console is limited to warnings and errors so it stays readable; ongoing activity (refreshes, pairing,
 * reads) goes to the file at INFO. A failure to create the file is reported once on the console and otherwise
 * ignored, because logging must never stop the application.
 */
public final class DiagnosticLog {
	/** Largest size of one log file in bytes. */
	static final int FILE_LIMIT = 2 * 1024 * 1024;
	/** Number of rolled files kept. */
	static final int FILE_COUNT = 5;

	/** Lowest severity that reaches the console. */
	static final Level CONSOLE_LEVEL = Level.WARNING;

	private static Handler installed;
	private static final Map<ConsoleHandler, Level> CONSOLE_LEVELS = new WeakHashMap<>();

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
			quietConsole();
			installed = handler;
			return handler;
		} catch (IOException | SecurityException failure) {
			Logger.getLogger(DiagnosticLog.class.getName()).log(Level.WARNING,
					"Could not open the diagnostic log file in " + directory, failure);
			return null;
		}
	}

	/** Raises the root console handlers' threshold so routine activity is written only to the file. */
	private static void quietConsole() {
		for (Handler existing : Logger.getLogger("").getHandlers()) {
			if (existing instanceof ConsoleHandler console) {
				CONSOLE_LEVELS.put(console, console.getLevel());
				console.setLevel(CONSOLE_LEVEL);
			}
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
			CONSOLE_LEVELS.forEach(ConsoleHandler::setLevel);
			CONSOLE_LEVELS.clear();
		}
	}
}
