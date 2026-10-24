package io.xlogistx.jssh.ui;

import io.xlogistx.gui.FontSizeWidget;
import io.xlogistx.gui.UIFontSize;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JSSH's wiring of the shared control text size ({@code io.xlogistx.gui.UIFontSize},
 * tested in its own module): the View menu items drive it without accelerators,
 * and the application-scoped spinner both follows and drives it. Headless.
 */
public class UIFontSizeTest {

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @AfterEach
    void reset() throws Exception {
        onEDT(UIFontSize::reset);
    }

    @Test
    void viewMenuItemsDriveTheSizeAndCarryNoAccelerators() throws Exception {
        float base = UIFontSize.getBase();
        JMenu view = onEDT(() -> {
            JMenu m = new JMenu("View");
            MainFrame.addTextSizeItems(m);
            return m;
        });
        JMenu sub = (JMenu) view.getMenuComponent(0);
        assertEquals("Control Text Size", sub.getText());
        assertEquals(3, sub.getMenuComponentCount());
        JMenuItem larger = (JMenuItem) sub.getMenuComponent(0);
        JMenuItem smaller = (JMenuItem) sub.getMenuComponent(1);
        JMenuItem resetItem = (JMenuItem) sub.getMenuComponent(2);
        for (JMenuItem i : new JMenuItem[] {larger, smaller, resetItem})
            assertNull(i.getAccelerator(), i.getText() + ": Ctrl+Alt chords are AltGr on Windows, so no accelerator");

        onEDT(() -> { larger.doClick(0); return null; });
        assertEquals(base + UIFontSize.STEP, UIFontSize.get(), 0.01);
        onEDT(() -> { larger.doClick(0); return null; });
        onEDT(() -> { smaller.doClick(0); return null; });
        assertEquals(base + UIFontSize.STEP, UIFontSize.get(), 0.01);
        onEDT(() -> { resetItem.doClick(0); return null; });
        assertEquals(base, UIFontSize.get(), 0.01);
    }

    @Test
    void applicationWidgetFollowsAndDrivesTheSize() throws Exception {
        float base = UIFontSize.getBase();
        FontSizeWidget w = onEDT(FontSizeWidget::new);
        assertNull(w.getScope(), "the toolbar / status bar widget drives the whole application");
        assertEquals(Math.round(base), ((Number) w.getSpinner().getValue()).intValue());
        onEDT(() -> UIFontSize.apply(base + 3));
        assertEquals(Math.round(base + 3), ((Number) w.getSpinner().getValue()).intValue(), "the spinner follows a menu change");
        onEDT(() -> {
            w.getSpinner().setValue(Math.round(base + 6));
            return null;
        });
        assertEquals(Math.round(base + 6), Math.round(UIFontSize.get()), "the spinner drives");
    }

    private static <T> T onEDT(Callable<T> call) throws Exception {
        if (SwingUtilities.isEventDispatchThread())
            return call.call();
        Object[] result = new Object[1];
        Exception[] error = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                result[0] = call.call();
            } catch (Exception e) {
                error[0] = e;
            }
        });
        if (error[0] != null)
            throw error[0];
        @SuppressWarnings("unchecked")
        T t = (T) result[0];
        return t;
    }
}
