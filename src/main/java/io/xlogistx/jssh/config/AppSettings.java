package io.xlogistx.jssh.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Application-wide preferences that are not part of a connection profile,
 * kept in {@code ~/.jssh/settings.properties}. A missing or unreadable file
 * means defaults; a malformed value falls back to the caller's default instead
 * of failing. {@link #save()} writes the file (creating {@code ~/.jssh}) and
 * swallows I/O errors — the values stay in memory for this run.
 */
public class AppSettings {

    /** Key of the control text size in points (see {@code io.xlogistx.jssh.ui.UIFontSize}). */
    public static final String UI_FONT_SIZE = "ui.font.size";

    private final Path file;
    private final Properties props = new Properties();

    /** Settings in {@code ~/.jssh/settings.properties}. */
    public AppSettings() {
        this(Paths.get(System.getProperty("user.home"), JSSHConst.CONFIG_DIR, JSSHConst.SETTINGS_FILE));
    }

    /**
     * Settings in the given file; tests point this at a temporary file.
     *
     * @param file the properties file, read now if it exists
     */
    public AppSettings(Path file) {
        this.file = file;
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                props.load(in);
            } catch (IOException | IllegalArgumentException e) {
                // unreadable or malformed: start from defaults
                props.clear();
            }
        }
    }

    /** @return the file the settings are read from and written to */
    public Path getFile() {
        return file;
    }

    /**
     * @param fallback returned when the size is unset or not a number
     * @return the control text size in points
     */
    public float getUIFontSize(float fallback) {
        return getFloat(UI_FONT_SIZE, fallback);
    }

    public void setUIFontSize(float size) {
        props.setProperty(UI_FONT_SIZE, Float.toString(size));
    }

    /**
     * @param key      a property name
     * @param fallback returned when the key is unset or its value is not a number
     * @return the value as a float
     */
    public float getFloat(String key, float fallback) {
        String v = props.getProperty(key);
        if (v == null)
            return fallback;
        try {
            float f = Float.parseFloat(v.trim());
            return Float.isFinite(f) ? f : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** @return the raw value, or null when unset */
    public String get(String key) {
        return props.getProperty(key);
    }

    public void set(String key, String value) {
        if (value == null)
            props.remove(key);
        else
            props.setProperty(key, value);
    }

    /**
     * Writes the settings to the file, creating its directory. Failures are
     * ignored: the values stay in memory and the next run starts from what was
     * last written.
     *
     * @return whether the file was written
     */
    public boolean save() {
        try {
            Path dir = file.toAbsolutePath().getParent();
            if (dir != null)
                Files.createDirectories(dir);
            try (OutputStream out = Files.newOutputStream(file)) {
                props.store(out, "JSSH settings");
            }
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }
}
