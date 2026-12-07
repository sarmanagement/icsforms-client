/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.sarmanagement.icsforms.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sarmanagement.icsforms.model.AppData;
import org.sarmanagement.icsforms.model.IncidentMode;
import org.sarmanagement.icsforms.pdf.PdfExportService;
import org.sarmanagement.icsforms.persistence.FileIncidentStore;
import org.sarmanagement.icsforms.validation.IncidentValidator;

/**
 * Checks every workspace page, including nested tabs, at a short and at the default window size: short windows must
 * scroll rather than collapse or clip content, and default-size windows must not need scrolling.
 */
class ScrollAvailabilityAuditTest {
	@TempDir
	Path directory;

	@Test
	void shortWindowNeverCollapsesContent() throws Exception {
		audit(1100, 420, false);
	}

	@Test
	void defaultWindowNeedsNoScrollingOnWorkspacePages() throws Exception {
		audit(1120, 820, true);
	}

	private void audit(int width, int height, boolean requireNoScrolling) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		try (FileIncidentStore store = new FileIncidentStore(directory)) {
			AppData data = new AppData();
			data.setIncidentMode(IncidentMode.SAR);
			data.setIcs205Enabled(true);
			data.setOpenActionTrackerEnabled(true);
			var id = store.create(data);
			List<String> problems = new ArrayList<>();
			SwingUtilities.invokeAndWait(() -> {
				MainFrame frame = new MainFrame(data, store, id, new PdfExportService(), new IncidentValidator(),
						directory);
				try {
					frame.setSize(width, height);
					frame.setVisible(true);
					frame.validate();
					JTabbedPane tabs = field(frame, "tabs");
					walk(tabs, "", problems, requireNoScrolling);
				} finally {
					frame.dispose();
				}
			});
			problems.forEach(System.out::println);
			assertTrue(problems.isEmpty(), problems.toString());
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> T field(Object target, String name) {
		try {
			Field f = target.getClass().getDeclaredField(name);
			f.setAccessible(true);
			return (T) f.get(target);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void walk(JTabbedPane tabs, String path, List<String> problems, boolean requireNoScrolling) {
		for (int i = 0; i < tabs.getTabCount(); i++) {
			tabs.setSelectedIndex(i);
			Component page = tabs.getComponentAt(i);
			String name = path + "/" + tabs.getTitleAt(i);
			page.getParent().validate();
			if (requireNoScrolling) {
				scrollBars(page, name, problems);
			} else {
				check(page, name, problems);
			}
			for (JTabbedPane nested : nested(page)) {
				walk(nested, name, problems, requireNoScrolling);
			}
		}
	}

	private static List<JTabbedPane> nested(Component root) {
		List<JTabbedPane> out = new ArrayList<>();
		collectNested(root, out);
		return out;
	}

	private static void collectNested(Component c, List<JTabbedPane> out) {
		if (c instanceof JTabbedPane t) {
			out.add(t);
			return;
		}
		if (c instanceof Container k) {
			for (Component child : k.getComponents()) {
				collectNested(child, out);
			}
		}
	}

	private static void scrollBars(Component page, String name, List<String> problems) {
		if (page instanceof JScrollPane scroll && scroll.getViewport().getView() instanceof Container
				&& scroll.getViewport().getView().getClass().getSimpleName().equals("ViewportTrackingPanel")) {
			if (scroll.getVerticalScrollBar().isVisible()) {
				problems.add(name + ": vertical scroll bar needed at default size, wants "
						+ scroll.getViewport().getView().getPreferredSize().height + " has " + scroll.getViewport().getHeight());
			}
			if (scroll.getHorizontalScrollBar().isVisible()) {
				problems.add(name + ": horizontal scroll bar at default size");
			}
		}
	}

	private static String ancestors(Component c) {
		StringBuilder sb = new StringBuilder();
		for (Component p = c.getParent(); p != null && sb.length() < 600; p = p.getParent()) {
			sb.append(p.getClass().getSimpleName()).append(p.getSize().height).append('/')
					.append(p.getPreferredSize().height).append(' ');
		}
		return sb.toString();
	}

	private static void check(Component page, String name, List<String> problems) {
		squeezed(page, name, problems, false);
	}

	private static void squeezed(Component c, String name, List<String> problems, boolean insideNestedTabs) {
		if (!c.isShowing() || c instanceof JTabbedPane) {
			return;
		}
		if (c instanceof JScrollPane scroll) {
			Component view = scroll.getViewport().getView();
			boolean tableLike = view instanceof javax.swing.JTable || view instanceof JTextComponent
					|| view instanceof javax.swing.JList || view instanceof javax.swing.JTree;
			if (tableLike && scroll.getViewport().getHeight() < (view instanceof JTextComponent ? 30 : 45)) {
				problems.add(name + ": collapsed " + view.getClass().getSimpleName() + " viewport "
						+ scroll.getViewport().getHeight() + " (scroll preferred " + scroll.getPreferredSize()
						+ ", minimum " + scroll.getMinimumSize() + ", font height "
						+ view.getFontMetrics(view.getFont()).getHeight() + ", ancestors " + ancestors(scroll) + ")");
			}
			if (!tableLike && view instanceof Container k) {
				// scrolled container: children get full preferred size, nothing is squeezed
			}
			if (scroll.getHorizontalScrollBar().isVisible() && !tableLike) {
				problems.add(name + ": horizontal scroll bar on panel scroll pane " + view.getClass().getSimpleName() + " "
						+ view.getPreferredSize() + " vs " + scroll.getViewport().getSize());
			}
			if (view instanceof Container k && !tableLike) {
				for (Component child : k.getComponents()) {
					squeezed(child, name, problems, insideNestedTabs);
				}
			}
			return;
		}
		if (c.getClass().getSimpleName().equals("BasicArrowButton")) {
			return;
		}
		if ((c instanceof AbstractButton || c instanceof JTextField || c instanceof JComboBox
				|| c instanceof JLabel) && c.getHeight() > 0 && c.getHeight() < c.getPreferredSize().height - 2) {
			problems.add(name + ": squeezed " + c.getClass().getSimpleName() + " " + c.getHeight() + "<"
					+ c.getPreferredSize().height + " " + describe(c));
		}
		if (c instanceof Container k) {
			for (Component child : k.getComponents()) {
				squeezed(child, name, problems, insideNestedTabs);
			}
		}
	}

	private static String describe(Component c) {
		if (c instanceof AbstractButton b) {
			return b.getText();
		}
		if (c instanceof JLabel l) {
			return l.getText();
		}
		return c.getName() == null ? "" : c.getName();
	}
}
