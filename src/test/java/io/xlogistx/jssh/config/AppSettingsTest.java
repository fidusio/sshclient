package io.xlogistx.jssh.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link AppSettings}: defaults for a missing file, round trip through
 * {@code save()} (creating the directory), and tolerance of malformed values.
 */
public class AppSettingsTest {

    @TempDir
    Path tmp;

    @Test
    void missingFileMeansDefaults() {
        AppSettings s = new AppSettings(tmp.resolve("nope").resolve("settings.properties"));
        assertEquals(-1f, s.getUIFontSize(-1f), 0.01);
        assertNull(s.get(AppSettings.UI_FONT_SIZE));
    }

    @Test
    void roundTripCreatesDirectoryAndSurvivesReload() {
        Path file = tmp.resolve(".jssh").resolve(JSSHConst.SETTINGS_FILE);
        AppSettings s = new AppSettings(file);
        s.setUIFontSize(15.5f);
        assertTrue(s.save());
        assertTrue(Files.isRegularFile(file), "file written, directory created");

        AppSettings again = new AppSettings(file);
        assertEquals(15.5f, again.getUIFontSize(-1f), 0.001);
        assertEquals(file, again.getFile());

        // unset by null, then the fallback comes back
        again.set(AppSettings.UI_FONT_SIZE, null);
        assertTrue(again.save());
        assertEquals(12f, new AppSettings(file).getUIFontSize(12f), 0.001);
    }

    @Test
    void malformedValuesFallBack() throws Exception {
        Path file = tmp.resolve("settings.properties");
        Files.write(file, List.of(AppSettings.UI_FONT_SIZE + "=big", "other=NaN"));
        AppSettings s = new AppSettings(file);
        assertEquals(13f, s.getUIFontSize(13f), 0.001, "non-numeric");
        assertEquals(7f, s.getFloat("other", 7f), 0.001, "NaN is not a usable size");
        assertEquals("big", s.get(AppSettings.UI_FONT_SIZE), "the raw value is still readable");
    }

    @Test
    void saveFailureIsReportedNotThrown() throws Exception {
        // a directory where the file should be: the write fails, nothing is thrown
        Path asDir = tmp.resolve("settings.properties");
        Files.createDirectories(asDir);
        AppSettings s = new AppSettings(asDir);
        s.setUIFontSize(14f);
        assertFalse(s.save());
        assertEquals(14f, s.getUIFontSize(-1f), 0.001, "the value stays in memory");
    }
}
