package org.openzeroday.shell;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;

/**
 * B04 shell configuration.
 *
 * This is infrastructure for the reconstructed shell only.  It is deliberately
 * separate from the reference client's module configuration (F-023/F-024):
 * those features are not implemented by B04.  The file lives under
 * &lt;data-dir&gt;/ZeroDay/shell.properties, mirroring the reference's
 * ZeroDay/ data directory convention.
 */
public final class ShellConfig {
    public static final String DIRECTORY_NAME = "ZeroDay";
    public static final String FILE_NAME = "shell.properties";
    private static final Map<String, String> DEFAULTS = new LinkedHashMap<String, String>();

    static {
        DEFAULTS.put("window.title", "ZeroDay B22.2");
        DEFAULTS.put("window.width", "854");
        DEFAULTS.put("window.height", "480");
        DEFAULTS.put("ui.language", "en_US");
        DEFAULTS.put("ui.scale", "2");
        DEFAULTS.put("shell.showFps", "true");
        DEFAULTS.put("shell.lastScreen", "main");
    }

    private final Path dataDir;
    private final Path file;
    private final Properties values = new Properties();
    private boolean dirty;

    public ShellConfig(Path dataDir) throws IOException {
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.file = this.dataDir.resolve(DIRECTORY_NAME).resolve(FILE_NAME);
        load();
    }

    public static Map<String, String> defaults() {
        return Collections.unmodifiableMap(DEFAULTS);
    }

    public Path dataDir() {
        return dataDir;
    }

    public Path file() {
        return file;
    }

    public void load() throws IOException {
        values.clear();
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                values.load(reader);
            }
        }
        for (Map.Entry<String, String> d : DEFAULTS.entrySet()) {
            if (!values.containsKey(d.getKey())) {
                values.setProperty(d.getKey(), d.getValue());
            }
        }
        dirty = false;
    }

    public String get(String key) {
        String value = values.getProperty(key);
        if (value == null) {
            value = DEFAULTS.get(key);
        }
        return value;
    }

    public int getInt(String key) {
        try {
            return Integer.parseInt(get(key).trim());
        } catch (RuntimeException e) {
            String fallback = DEFAULTS.get(key);
            return fallback == null ? 0 : Integer.parseInt(fallback);
        }
    }

    public boolean getBoolean(String key) {
        return "true".equalsIgnoreCase(get(key).trim());
    }

    public boolean set(String key, String value) {
        if (!DEFAULTS.containsKey(key)) {
            throw new IllegalArgumentException("unknown shell setting: " + key);
        }
        String previous = values.getProperty(key);
        values.setProperty(key, value);
        if (!value.equals(previous)) {
            dirty = true;
            return true;
        }
        return false;
    }

    public void setBoolean(String key, boolean value) {
        set(key, Boolean.toString(value));
    }

    public boolean isDirty() {
        return dirty;
    }

    /**
     * Saves sorted key=value lines through a temporary file in the same
     * directory; an interrupted write must not truncate the previous file.
     */
    public void save() throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
        TreeSet<String> keys = new TreeSet<String>();
        for (String key : DEFAULTS.keySet()) {
            keys.add(key);
        }
        try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            writer.write("# OpenZeroDay B04 shell settings\n");
            for (String key : keys) {
                writer.write(key);
                writer.write("=");
                writer.write(escape(values.getProperty(key, DEFAULTS.get(key))));
                writer.write("\n");
            }
        }
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        dirty = false;
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r");
    }
}
