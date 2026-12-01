package io.xlogistx.jssh.ui;

import io.xlogistx.gui.FontSizeWidget;
import io.xlogistx.gui.UIFontSize;
import io.xlogistx.jssh.config.AppSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JSSHFontSize}: embedded (scoped) it sizes JSSH's registered windows
 * only and leaves the application alone; standalone it drives the application.
 * Headless: plain panels stand in for windows.
 */
public class JSSHFontSizeTest {

    @TempDir
    Path tmp;

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @AfterEach
    void reset() throws Exception {
        SwingUtilities.invokeAndWait(UIFontSize::reset);
    }

    private interface Body {
        void run() throws Exception;
    }

    private static void onEDT(Body body) throws Exception {
        Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                body.run();
            } catch (Throwable t) {
                failure[0] = t;
            }
        });
        if (failure[0] instanceof Error) throw (Error) failure[0];
        if (failure[0] instanceof Exception) throw (Exception) failure[0];
    }

    private static JPanel window(JLabel... labels) {
        JPanel p = new JPanel();
        for (JLabel l : labels) p.add(l);
        return p;
    }

    private static float sizeOf(JLabel l) {
        return l.getFont().getSize2D();
    }

    @Test
    void scopedSizeChangesOnlyJsshWindows() throws Exception {
        onEDT(() -> {
            Path file = tmp.resolve("settings.properties");
            JSSHFontSize fs = new JSSHFontSize(true, new AppSettings(file));
            float base = UIFontSize.getBase();
            float appLabel = UIManager.getFont("Label.font").getSize2D();

            JLabel a = new JLabel("a"), b = new JLabel("b"), host = new JLabel("host"), pinned = new JLabel("term");
            JPanel pinnedPanel = window(pinned);
            pinnedPanel.putClientProperty(UIFontSize.PINNED, Boolean.TRUE);
            JPanel first = window(a), second = window(b), hostWindow = window(host);
            first.add(pinnedPanel);
            float before = sizeOf(a);

            fs.register(first);
            fs.register(second);
            assertEquals(before, sizeOf(a), 0.01f, "registering at the base size changes nothing");

            fs.set(base + 4);
            float expected = before * (base + 4) / base;
            assertEquals(expected, sizeOf(a), 0.01f);
            assertEquals(expected, sizeOf(b), 0.01f, "all JSSH windows share the size");
            assertEquals(before, sizeOf(host), 0.01f, "a host window is untouched");
            assertEquals(before, sizeOf(pinned), 0.01f, "a pinned subtree (the terminal) is skipped");
            assertEquals(base, UIFontSize.get(), 0.01f, "the application's size is untouched");
            assertEquals(appLabel, UIManager.getFont("Label.font").getSize2D(), 0.01f);
            assertEquals(base + 4, fs.get(), 0.01f);
            assertEquals(base + 4, new AppSettings(file).getUIFontSize(-1f), 0.01f, "the size is remembered");

            // A control added later (a new tab) and a window opened later
            JLabel late = new JLabel("late");
            first.add(late);
            fs.refresh(first);
            assertEquals(expected, sizeOf(late), 0.01f);
            assertEquals(expected, sizeOf(a), 0.01f, "refreshing does not scale twice");

            JLabel c = new JLabel("c");
            fs.register(window(c));
            assertEquals(expected, sizeOf(c), 0.01f);

            fs.reset();
            assertEquals(before, sizeOf(a), 0.01f);
            assertEquals(before, sizeOf(b), 0.01f);
            fs.dispose();
        });
    }

    @Test
    void scopedRestoresTheRememberedSizeWithoutTouchingTheApplication() throws Exception {
        onEDT(() -> {
            Path file = tmp.resolve("settings.properties");
            float base = UIFontSize.getBase();
            AppSettings saved = new AppSettings(file);
            saved.setUIFontSize(base + 3);
            saved.save();

            JSSHFontSize fs = new JSSHFontSize(true, new AppSettings(file));
            assertEquals(base, UIFontSize.get(), 0.01f, "nothing is applied to the application at startup");
            assertEquals(base + 3, fs.get(), 0.01f);

            JLabel a = new JLabel("a");
            float before = sizeOf(a);
            fs.register(window(a));
            assertEquals(before * (base + 3) / base, sizeOf(a), 0.01f);
            fs.dispose();
        });
    }

    @Test
    void scopedWidgetCarriesItsChangeToTheOtherWindows() throws Exception {
        onEDT(() -> {
            JSSHFontSize fs = new JSSHFontSize(true, new AppSettings(tmp.resolve("settings.properties")));
            float base = UIFontSize.getBase();
            JLabel a = new JLabel("a"), b = new JLabel("b");
            JPanel first = window(a), second = window(b);
            float before = sizeOf(a);

            FontSizeWidget w1 = fs.newWidget(first), w2 = fs.newWidget(second);
            first.add(w1);
            second.add(w2);
            fs.register(first);
            fs.register(second);

            int target = Math.round(base) + 2;
            w1.getSpinner().setValue(target);
            float expected = before * target / base;
            assertEquals(expected, sizeOf(a), 0.01f);
            assertEquals(expected, sizeOf(b), 0.01f, "the other window follows");
            assertEquals(target, ((Number) w2.getSpinner().getValue()).intValue(), "the other control shows it");
            assertEquals(target, fs.get(), 0.01f);
            assertEquals(base, UIFontSize.get(), 0.01f, "the application's size is untouched");
            fs.dispose();
        });
    }

    @Test
    void applicationWideDrivesTheApplicationAndRemembers() throws Exception {
        onEDT(() -> {
            Path file = tmp.resolve("settings.properties");
            JSSHFontSize fs = new JSSHFontSize(false, new AppSettings(file));
            float base = UIFontSize.getBase();
            assertFalse(fs.isScoped());

            fs.set(base + 2);
            assertEquals(base + 2, UIFontSize.get(), 0.01f);
            assertEquals(base + 2, fs.get(), 0.01f);
            assertEquals(base + 2, new AppSettings(file).getUIFontSize(-1f), 0.01f);

            fs.dispose();
            UIFontSize.apply(base + 5);
            assertEquals(base + 2, new AppSettings(file).getUIFontSize(-1f), 0.01f,
                    "after dispose the application's changes are no longer recorded");
        });
    }
}
