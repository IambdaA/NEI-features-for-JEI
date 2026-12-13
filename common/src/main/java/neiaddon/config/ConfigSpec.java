package neiaddon.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import neiaddon.NeiAddon;
import neiaddon.platform.Platform;

/**
 * A small settings file the same on every loader: {@code config/neiaddon-client.toml}, one {@code key = value} line per
 * setting with its comment above (the file NeoForge wrote before, so existing settings carry over). The values are
 * read on first use, {@code set} changes them in memory and {@code save} writes the file. {@code build(String)} makes
 * a spec for another file in the same folder (the server's {@code neiaddon-server.toml}).
 */
public final class ConfigSpec {

    private static final String FILE = "neiaddon-client.toml";

    /** How often {@link #reloadIfChanged} looks at the file. */
    private static final long CHECK_NANOS = 1_000_000_000L;

    private final List<ConfigValue<?>> values;
    private final String fileName;
    private boolean loaded;
    /** Set once the first read has finished (written last, so a reader that sees it also sees the values). */
    private volatile boolean ready;
    /** The file's last-modified time (ms) at the last read, {@code Long.MIN_VALUE} when unknown. */
    private long stamp = Long.MIN_VALUE;
    /** {@link System#nanoTime} of the last check of the file. */
    private long lastCheck;

    private ConfigSpec(List<ConfigValue<?>> values, String fileName) {
        this.values = values;
        this.fileName = fileName;
        for (ConfigValue<?> v : values) v.spec = this;
    }

    public static final class Builder {

        private final List<ConfigValue<?>> values = new ArrayList<>();
        private String comment = "";

        public Builder comment(String text) {
            comment = text;
            return this;
        }

        public BooleanValue define(String key, boolean def) {
            BooleanValue v = new BooleanValue(key, comment, def);
            comment = "";
            values.add(v);
            return v;
        }

        public IntValue defineInRange(String key, int def, int min, int max) {
            IntValue v = new IntValue(key, comment, def, min, max);
            comment = "";
            values.add(v);
            return v;
        }

        public ConfigSpec build() {
            return new ConfigSpec(values, FILE);
        }

        /** Builds a spec that reads and writes another file in the config folder. */
        public ConfigSpec build(String file) {
            return new ConfigSpec(values, file);
        }
    }

    public abstract static class ConfigValue<T> implements SettingsCode.Setting {

        final String key;
        final String comment;
        final T def;
        T value;
        ConfigSpec spec;

        ConfigValue(String key, String comment, T def) {
            this.key = key;
            this.comment = comment;
            this.def = def;
            this.value = def;
        }

        abstract T parse(String text);

        abstract T clamp(T v);

        String range() {
            return null;
        }

        public T get() {
            spec.ensureLoaded();
            return value;
        }

        public void set(T v) {
            spec.ensureLoaded();
            value = clamp(v);
        }

        public void save() {
            spec.save();
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public String text() {
            return String.valueOf(get());
        }

        @Override
        public boolean accept(String text) {
            try {
                set(parse(text));
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }
    }

    public static final class BooleanValue extends ConfigValue<Boolean> {

        BooleanValue(String key, String comment, boolean def) {
            super(key, comment, def);
        }

        @Override
        Boolean parse(String text) {
            if (text.equals("true")) return true;
            if (text.equals("false")) return false;
            throw new IllegalArgumentException(text);
        }

        @Override
        Boolean clamp(Boolean v) {
            return v;
        }
    }

    public static final class IntValue extends ConfigValue<Integer> {

        final int min;
        final int max;

        IntValue(String key, String comment, int def, int min, int max) {
            super(key, comment, def);
            this.min = min;
            this.max = max;
        }

        @Override
        Integer parse(String text) {
            return clamp(Integer.parseInt(text));
        }

        @Override
        Integer clamp(Integer v) {
            return Math.max(min, Math.min(max, v));
        }

        @Override
        String range() {
            return "Range: " + min + " ~ " + max;
        }
    }

    /** Every setting of this file, in file order, for {@link SettingsCode}. */
    public List<SettingsCode.Setting> settings() {
        return new ArrayList<>(values);
    }

    private Path file() {
        return Platform.get().configDir().resolve(fileName);
    }

    /** Every setting read goes through here (hundreds a frame): after the first read it is one volatile read, no lock. */
    void ensureLoaded() {
        if (!ready) load();
    }

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        try {
            lastCheck = System.nanoTime();
            Path file = file();
            if (!Files.isRegularFile(file)) {
                save();
                stamp = lastModified(file);
                return;
            }
            // a file from an older version gets the new settings written in, with their comments
            if (readFile(file)) {
                save();
                stamp = lastModified(file);
            }
        } finally {
            ready = true;
        }
    }

    /**
     * Re-reads the file when it changed since the last read. The file is looked at most once a second, so this is
     * cheap to call on every request. A new file that doesn't parse keeps the old values (see {@link #readFile}).
     */
    public synchronized void reloadIfChanged() {
        ensureLoaded();
        long now = System.nanoTime();
        if (now - lastCheck < CHECK_NANOS) return;
        lastCheck = now;
        Path file = file();
        long mtime = lastModified(file);
        if (mtime == Long.MIN_VALUE || mtime == stamp) return;
        readFile(file);
    }

    private static long lastModified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return Long.MIN_VALUE;
        }
    }

    /**
     * Reads the file into the values. A value that doesn't parse keeps its current value. True when the file was read
     * and lacks a setting.
     */
    private boolean readFile(Path file) {
        stamp = lastModified(file);
        Map<String, String> read = new HashMap<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String t = line.trim();
                int eq = t.indexOf('=');
                if (t.isEmpty() || t.startsWith("#") || t.startsWith("[") || eq < 0) continue;
                read.put(t.substring(0, eq).trim(), t.substring(eq + 1).trim());
            }
        } catch (IOException e) {
            NeiAddon.LOGGER.warn("Could not read {}; keeping the current values", file, e);
            return false;
        }
        boolean missing = false;
        for (ConfigValue<?> v : values) {
            String text = read.get(v.key);
            if (text == null) {
                // a removed line goes back to its default, as on a fresh start
                v.value = cast(v.def);
                missing = true;
                continue;
            }
            try {
                v.value = cast(v.parse(text));
            } catch (RuntimeException e) {
                NeiAddon.LOGGER.warn("Setting {} = {} is not valid; keeping {}", v.key, text, v.value);
            }
        }
        return missing;
    }

    @SuppressWarnings("unchecked")
    private static <T> T cast(Object o) {
        return (T) o;
    }

    public synchronized void save() {
        ensureLoadedForSave();
        StringBuilder out = new StringBuilder();
        for (ConfigValue<?> v : values) {
            for (String line : v.comment.split("\n")) {
                if (!line.isEmpty()) out.append('#').append(line).append('\n');
            }
            if (v.range() != null) out.append('#').append(v.range()).append('\n');
            out.append(v.key).append(" = ").append(v.value).append("\n\n");
        }
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(fileName + ".tmp");
            Files.writeString(tmp, out.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            NeiAddon.LOGGER.warn("Could not write {}", file, e);
        }
    }

    /** A save before any read must not overwrite the file with defaults. */
    private void ensureLoadedForSave() {
        if (!loaded) ensureLoaded();
    }
}
