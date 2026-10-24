package io.xlogistx.jssh.terminal;

import io.xlogistx.jssh.config.JSSHConst;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Terminal font zoom (Ctrl+Plus / Ctrl+Minus / Ctrl+0): clamping, chord
 * decoding, and the re-fit of cols/rows after a size change. All headless.
 */
public class TerminalZoomTest {

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    private static KeyEvent pressed(TerminalPanel src, int modifiers, int keyCode) {
        return new KeyEvent(src, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), modifiers, keyCode, KeyEvent.CHAR_UNDEFINED);
    }

    // ---- pure arithmetic ----

    @Test
    public void clampKeepsSizeInsideSupportedRange() {
        assertEquals(JSSHConst.MIN_FONT_SIZE, TerminalPanel.clampFontSize(1));
        assertEquals(JSSHConst.MIN_FONT_SIZE, TerminalPanel.clampFontSize(JSSHConst.MIN_FONT_SIZE));
        assertEquals(JSSHConst.MAX_FONT_SIZE, TerminalPanel.clampFontSize(999));
        assertEquals(JSSHConst.MAX_FONT_SIZE, TerminalPanel.clampFontSize(JSSHConst.MAX_FONT_SIZE));
        assertEquals(JSSHConst.DEFAULT_FONT_SIZE, TerminalPanel.clampFontSize(JSSHConst.DEFAULT_FONT_SIZE));
    }

    @Test
    public void zoomStepsMoveBySizeStepAndStopAtBounds() {
        int d = JSSHConst.DEFAULT_FONT_SIZE;
        assertEquals(d + JSSHConst.FONT_SIZE_STEP, TerminalPanel.zoomedFontSize(d, 1));
        assertEquals(d - JSSHConst.FONT_SIZE_STEP, TerminalPanel.zoomedFontSize(d, -1));
        assertEquals(d, TerminalPanel.zoomedFontSize(d, 0));
        assertEquals(JSSHConst.MAX_FONT_SIZE, TerminalPanel.zoomedFontSize(JSSHConst.MAX_FONT_SIZE, 1));
        assertEquals(JSSHConst.MIN_FONT_SIZE, TerminalPanel.zoomedFontSize(JSSHConst.MIN_FONT_SIZE, -1));
    }

    // ---- chord decoding ----

    @Test
    public void ctrlPlusMinusZeroAreZoomChords() {
        TerminalPanel term = new TerminalPanel(80, 24);
        int ctrl = KeyEvent.CTRL_DOWN_MASK;
        int ctrlShift = KeyEvent.CTRL_DOWN_MASK | KeyEvent.SHIFT_DOWN_MASK;

        assertEquals(1, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_EQUALS)));
        assertEquals(1, TerminalPanel.zoomSteps(pressed(term, ctrlShift, KeyEvent.VK_EQUALS)), "Ctrl+Shift+= is '+' on US layouts");
        assertEquals(1, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_PLUS)));
        assertEquals(1, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_ADD)));

        assertEquals(-1, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_MINUS)));
        assertEquals(-1, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_SUBTRACT)));

        assertEquals(0, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_0)));
        assertEquals(0, TerminalPanel.zoomSteps(pressed(term, ctrl, KeyEvent.VK_NUMPAD0)));
    }

    @Test
    public void nonZoomChordsAreIgnored() {
        TerminalPanel term = new TerminalPanel(80, 24);
        // No Ctrl: plain '=' / '-' / '0' must still be typed
        assertNull(TerminalPanel.zoomSteps(pressed(term, 0, KeyEvent.VK_EQUALS)));
        assertNull(TerminalPanel.zoomSteps(pressed(term, 0, KeyEvent.VK_MINUS)));
        assertNull(TerminalPanel.zoomSteps(pressed(term, 0, KeyEvent.VK_0)));
        // AltGr (Ctrl+Alt on Windows, ALT_GRAPH elsewhere) types characters on non-US layouts
        assertNull(TerminalPanel.zoomSteps(pressed(term, KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_DOWN_MASK, KeyEvent.VK_0)));
        assertNull(TerminalPanel.zoomSteps(pressed(term, KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_GRAPH_DOWN_MASK, KeyEvent.VK_MINUS)));
        // Other Ctrl chords are not zoom
        assertNull(TerminalPanel.zoomSteps(pressed(term, KeyEvent.CTRL_DOWN_MASK, KeyEvent.VK_C)));
        assertNull(TerminalPanel.zoomSteps(pressed(term, KeyEvent.CTRL_DOWN_MASK, KeyEvent.VK_1)));
    }

    // ---- behaviour on the panel ----

    @Test
    public void setFontSizeChangesFontAndCellMetrics() {
        TerminalPanel term = new TerminalPanel(80, 24);
        assertEquals(JSSHConst.DEFAULT_FONT_SIZE, term.getFontSize());
        int w0 = term.getCharWidth();
        int h0 = term.getCharHeight();

        term.setFontSize(JSSHConst.DEFAULT_FONT_SIZE + 10);
        assertEquals(JSSHConst.DEFAULT_FONT_SIZE + 10, term.getFontSize());
        assertEquals(JSSHConst.DEFAULT_FONT_SIZE + 10, term.getFont().getSize());
        assertTrue(term.getCharWidth() > w0, "cell width grows with the font");
        assertTrue(term.getCharHeight() > h0, "cell height grows with the font");
        // Not laid out yet (0x0), so the grid is untouched and the preferred size follows the cells
        assertEquals(80, term.getCols());
        assertEquals(24, term.getRows());
        assertEquals(80 * term.getCharWidth(), term.getPreferredSize().width);
        assertEquals(24 * term.getCharHeight(), term.getPreferredSize().height);

        term.resetFontSize();
        assertEquals(JSSHConst.DEFAULT_FONT_SIZE, term.getFontSize());
        assertEquals(w0, term.getCharWidth());
        assertEquals(h0, term.getCharHeight());
    }

    @Test
    public void increaseDecreaseAreClampedAndSetIsIdempotent() {
        TerminalPanel term = new TerminalPanel(80, 24);
        for (int i = 0; i < 200; i++) term.increaseFontSize();
        assertEquals(JSSHConst.MAX_FONT_SIZE, term.getFontSize());
        for (int i = 0; i < 200; i++) term.decreaseFontSize();
        assertEquals(JSSHConst.MIN_FONT_SIZE, term.getFontSize());
        term.setFontSize(-5);
        assertEquals(JSSHConst.MIN_FONT_SIZE, term.getFontSize());
        term.setFontSize(10_000);
        assertEquals(JSSHConst.MAX_FONT_SIZE, term.getFontSize());
    }

    @Test
    public void zoomRefitsGridToCurrentBoundsAndNotifiesListener() {
        TerminalPanel term = new TerminalPanel(80, 24);
        AtomicInteger notifiedCols = new AtomicInteger(-1);
        AtomicInteger notifiedRows = new AtomicInteger(-1);
        term.setTerminalListener(new TerminalPanel.TerminalListener() {
            @Override public void onTitleChange(String title) { }
            @Override public void onBell() { }
            @Override public void onResize(int cols, int rows) {
                notifiedCols.set(cols);
                notifiedRows.set(rows);
            }
        });

        // Simulate the layout manager having given the panel its pixel size
        int w = 80 * term.getCharWidth();
        int h = 24 * term.getCharHeight();
        term.setBounds(0, 0, w, h);

        term.setFontSize(JSSHConst.DEFAULT_FONT_SIZE * 2);
        int expectCols = w / term.getCharWidth();
        int expectRows = h / term.getCharHeight();
        assertTrue(expectCols < 80 && expectRows < 24, "bigger font => fewer cells in the same pixels");
        assertEquals(expectCols, term.getCols());
        assertEquals(expectRows, term.getRows());
        assertEquals(expectCols, notifiedCols.get(), "remote must be told the new size");
        assertEquals(expectRows, notifiedRows.get());

        // Zoom back: the grid grows again to fill the same pixels
        term.resetFontSize();
        assertEquals(80, term.getCols());
        assertEquals(24, term.getRows());
        assertEquals(80, notifiedCols.get());
        assertEquals(24, notifiedRows.get());
    }

    @Test
    public void keyPressedZoomChordIsConsumedAndApplied() {
        TerminalPanel term = new TerminalPanel(80, 24);
        int start = term.getFontSize();

        KeyEvent in = pressed(term, KeyEvent.CTRL_DOWN_MASK, KeyEvent.VK_EQUALS);
        term.keyPressed(in);
        assertTrue(in.isConsumed());
        assertEquals(start + JSSHConst.FONT_SIZE_STEP, term.getFontSize());

        KeyEvent out = pressed(term, KeyEvent.CTRL_DOWN_MASK, KeyEvent.VK_MINUS);
        term.keyPressed(out);
        term.keyPressed(pressed(term, KeyEvent.CTRL_DOWN_MASK, KeyEvent.VK_MINUS));
        assertTrue(out.isConsumed());
        assertEquals(start - JSSHConst.FONT_SIZE_STEP, term.getFontSize());

        KeyEvent reset = pressed(term, KeyEvent.CTRL_DOWN_MASK, KeyEvent.VK_0);
        term.keyPressed(reset);
        assertTrue(reset.isConsumed());
        assertEquals(JSSHConst.DEFAULT_FONT_SIZE, term.getFontSize());
    }
}
