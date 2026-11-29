/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DiagnosticLogTest {
	@Test
	void recordsFromApplicationLoggersReachTheRollingFile(@TempDir Path directory) throws Exception {
		try {
			assertNotNull(DiagnosticLog.install(directory));
			Logger.getLogger("org.sarmanagement.icsforms.ui.Example").warning("refresh deferred: test marker");
			DiagnosticLog.uninstall();

			try (var files = Files.list(directory)) {
				String content = files.filter(file -> file.getFileName().toString().endsWith(".log"))
						.map(file -> {
							try {
								return Files.readString(file);
							} catch (java.io.IOException failure) {
								throw new java.io.UncheckedIOException(failure);
							}
						}).reduce("", String::concat);
				assertTrue(content.contains("refresh deferred: test marker"));
			}
		} finally {
			DiagnosticLog.uninstall();
		}
	}
}
