/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import java.awt.Component;
import java.util.List;
import javax.swing.JTable;
import java.awt.Window;

import org.sarmanagement.icsforms.model.AppData;

/**
 * Tracks the independent windows and dialogs that edit or follow an incident,
 * so switching, closing and remote refresh can flush, defer or dispose them.
 * All state is held in this class; it is the single registry for the process.
 */
final class IncidentWindowRegistry {
	private static final java.util.Map<Window, AppData> INCIDENT_WINDOWS = new java.util.WeakHashMap<>();
	private static final java.util.Set<Window> OBSERVING_WINDOWS =
			java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
	private static final java.util.Map<Window, java.util.function.BooleanSupplier> OBSERVING_DRAFT_PROBES =
			new java.util.WeakHashMap<>();
	private static final java.util.Map<Window, java.util.function.BiConsumer<AppData, AppData>> WINDOW_REBINDERS =
			new java.util.WeakHashMap<>();
	private static final java.util.Map<Window, Boolean> INCIDENT_WINDOW_BLOCKING = new java.util.WeakHashMap<>();
	private static final java.util.Map<Window, java.util.function.BooleanSupplier> INCIDENT_WINDOW_FLUSH = new java.util.WeakHashMap<>();

	private IncidentWindowRegistry() {
	}

	/**
	 * Registers an independent editor window for incident-switch protection.
	 *
	 * @param window independent document root.
	 * @param data incident edited by the window.
	 */
	static void registerIncidentWindow(Window window, AppData data) {
		registerIncidentWindow(window, data, true);
	}

	/**
	 * Registers an independent incident window and whether its own visibility blocks
	 * switching. Modal descendants always block switching.
	 *
	 * @param window independent document root.
	 * @param data incident shown or edited by the window.
	 * @param blocksSwitch true when uncommitted editor presentation may exist.
	 */
	static void registerIncidentWindow(Window window, AppData data, boolean blocksSwitch) {
		INCIDENT_WINDOWS.put(window, data);
		INCIDENT_WINDOW_BLOCKING.put(window, blocksSwitch);
	}

	/**
	 * Registers a window that stays open to follow the incident, such as a role panel. It still protects against
	 * switching or closing the incident, but it never delays a refresh from the host: it re-reads the model on
	 * every change.
	 *
	 * @param window independent document root.
	 * @param data incident shown by the window.
	 */
	static void registerObservingWindow(Window window, AppData data) {
		registerIncidentWindow(window, data, true);
		OBSERVING_WINDOWS.add(window);
	}

	/**
	 * Registers an observing window that can hold typed input not yet in the model, and how it follows a document
	 * that replaces its own. Such a window delays a refresh only while the probe reports unsaved input.
	 *
	 * @param window window registered with {@link #registerObservingWindow}.
	 * @param hasUnsavedInput reports whether the window holds input that has not reached the model.
	 * @param rebinder moves the window from the replaced document to its replacement, or closes it when the item
	 *            it edits no longer exists.
	 */
	static void registerObservingEditor(Window window, java.util.function.BooleanSupplier hasUnsavedInput,
			java.util.function.BiConsumer<AppData, AppData> rebinder) {
		OBSERVING_DRAFT_PROBES.put(window, hasUnsavedInput);
		WINDOW_REBINDERS.put(window, rebinder);
	}

	/**
	 * Re-associates windows with a document that replaced theirs after a remote refresh, so switch protection and
	 * reuse still find them, and lets editors rebind to the matching item in the new document.
	 *
	 * @param previous document the windows were registered with.
	 * @param replacement document now shown.
	 */
	static void rebindIncidentWindows(AppData previous, AppData replacement) {
		if (previous == replacement) {
			return;
		}
		List<Window> affected = INCIDENT_WINDOWS.entrySet().stream().filter(entry -> entry.getValue() == previous)
				.map(java.util.Map.Entry::getKey).toList();
		INCIDENT_WINDOWS.replaceAll((window, data) -> data == previous ? replacement : data);
		RolePanelWindows.rebind(previous, replacement);
		for (Window window : affected) {
			java.util.function.BiConsumer<AppData, AppData> rebinder = WINDOW_REBINDERS.get(window);
			if (rebinder != null) {
				rebinder.accept(previous, replacement);
			}
		}
	}

	/**
	 * Lists the windows that must delay a remote refresh because they hold input that would be lost: dialogs and
	 * unit-edit windows, and observing windows only while they report unsaved typed input.
	 *
	 * @param mainWindow main incident document root.
	 * @param data active incident.
	 * @return windows that defer a remote refresh.
	 */
	static List<Window> windowsDeferringRefresh(Window mainWindow, AppData data) {
		return outstandingIncidentWindows(mainWindow, data).stream().filter(window -> {
			if (!OBSERVING_WINDOWS.contains(window)) {
				return true;
			}
			java.util.function.BooleanSupplier probe = OBSERVING_DRAFT_PROBES.get(window);
			return probe != null && probe.getAsBoolean();
		}).toList();
	}

	/**
	 * Registers how an independent incident window saves its pending edits without user input.
	 *
	 * @param window independent document root registered for the incident.
	 * @param flush saves pending edits and returns true only when nothing is left unsaved.
	 */
	static void registerIncidentWindowFlush(Window window, java.util.function.BooleanSupplier flush) {
		INCIDENT_WINDOW_FLUSH.put(window, flush);
	}

	/**
	 * Saves a window's pending edits so it can be closed without asking. Modal dialogs cannot be flushed.
	 * Windows without a registered flush have their in-progress table cells committed.
	 *
	 * @param window outstanding incident window.
	 * @return true when the window holds no unsaved edit afterwards.
	 */
	static boolean flushIncidentWindow(Window window) {
		if (window instanceof java.awt.Dialog dialog && dialog.isModal()) {
			return false;
		}
		try {
			java.util.function.BooleanSupplier flush = INCIDENT_WINDOW_FLUSH.get(window);
			if (flush != null) {
				return flush.getAsBoolean();
			}
			for (JTable table : descendantTables(window)) {
				UiSupport.commitTableEdits(table);
			}
			return true;
		} catch (RuntimeException exception) {
			return false;
		}
	}

	/**
	 * Collects every table below a container.
	 *
	 * @param container root to search.
	 * @return tables found, in component order.
	 */
	private static List<JTable> descendantTables(java.awt.Container container) {
		List<JTable> tables = new java.util.ArrayList<>();
		for (Component child : container.getComponents()) {
			if (child instanceof JTable table) {
				tables.add(table);
			}
			if (child instanceof java.awt.Container nested) {
				tables.addAll(descendantTables(nested));
			}
		}
		return tables;
	}

	/**
	 * Lists visible detached roots and operational dialogs editing an incident.
	 *
	 * @param mainWindow main incident document root.
	 * @param data active incident.
	 * @return windows which must be resolved before switching or closing.
	 */
	static List<Window> outstandingIncidentWindows(Window mainWindow, AppData data) {
		return java.util.Arrays.stream(Window.getWindows())
				.filter(Window::isShowing)
				.filter(window -> window != mainWindow)
				.filter(window -> INCIDENT_WINDOWS.get(window) == data
						&& INCIDENT_WINDOW_BLOCKING.getOrDefault(window, true)
						|| window instanceof java.awt.Dialog dialog
						&& dialog.getModalityType() == java.awt.Dialog.ModalityType.DOCUMENT_MODAL
						&& (documentRoot(window) == mainWindow
								|| INCIDENT_WINDOWS.get(documentRoot(window)) == data))
				.toList();
	}

	/**
	 * Resolves the ownership-tree root used by Swing document modality.
	 *
	 * @param window window to inspect.
	 * @return independent document root.
	 */
	static Window documentRoot(Window window) {
		Window root = window;
		while (root != null && root.getOwner() != null) {
			root = root.getOwner();
		}
		return root;
	}

	/**
	 * Disposes an incident's independent windows after explicit discard or close.
	 *
	 * @param data incident whose windows must no longer accept edits.
	 */
	static void disposeIncidentWindows(AppData data) {
		for (Window window : new java.util.ArrayList<>(INCIDENT_WINDOWS.keySet())) {
			if (INCIDENT_WINDOWS.get(window) == data) {
				window.dispose();
				INCIDENT_WINDOWS.remove(window);
				INCIDENT_WINDOW_BLOCKING.remove(window);
			}
		}
	}
}
