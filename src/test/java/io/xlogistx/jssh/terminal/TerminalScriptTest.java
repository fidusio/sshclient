package io.xlogistx.jssh.terminal;

import io.xlogistx.jssh.terminal.TerminalPanel.LineEnding;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link TerminalPanel#encodeScript}: a script injected by a host application
 * is sent as typed keys - one Enter per line, including the last.
 */
public class TerminalScriptTest {

    private static final char CR = (char) 13;
    private static final char LF = (char) 10;
    private static final char ESC = (char) 27;

    private static String sent(String script, LineEnding le) {
        return new String(TerminalPanel.encodeScript(script, le), StandardCharsets.UTF_8);
    }

    @Test
    void singleCommandGetsItsEnter() {
        assertEquals("df -h" + LF, sent("df -h", LineEnding.LF));
        assertEquals("df -h" + CR, sent("df -h", LineEnding.CR));
    }

    @Test
    void anExistingFinalLineBreakIsNotDoubled() {
        assertEquals("df -h" + LF, sent("df -h" + LF, LineEnding.LF));
        assertEquals("df -h" + LF, sent("df -h" + CR + LF, LineEnding.LF));
        assertEquals("df -h" + CR, sent("df -h" + LF, LineEnding.CR));
    }

    @Test
    void everyLineBreakStyleBecomesTheSessionsEnter() {
        String script = "one" + CR + LF + "two" + LF + "three" + CR + "four";
        assertEquals("one" + LF + "two" + LF + "three" + LF + "four" + LF, sent(script, LineEnding.LF));
        assertEquals("one" + CR + "two" + CR + "three" + CR + "four" + CR, sent(script, LineEnding.CR));
    }

    @Test
    void neverWrappedAsABracketedPaste() {
        String keys = sent("echo hi", LineEnding.LF);
        assertEquals(-1, keys.indexOf(ESC), "no escape sequences around the script");
    }

    @Test
    void nonAsciiGoesOutAsUtf8() {
        String script = "echo caf" + (char) 0xE9;
        byte[] keys = TerminalPanel.encodeScript(script, LineEnding.LF);
        assertEquals(script.length() + 2, keys.length, "e-acute takes two bytes, plus the Enter");
    }
}
