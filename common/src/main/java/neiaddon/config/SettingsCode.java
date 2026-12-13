package neiaddon.config;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * The text a player copies to share their settings: {@code NEIA1-<base64url of "key=value" lines>-<crc32 in hex>}.
 * Settings travel by name, so a code from an older or newer version still works: a key this version doesn't know is
 * skipped, a value that doesn't parse is skipped, a number outside its range is clamped. Only a code with a format
 * number newer than this version's is refused, since its payload may mean something else. Nothing here touches the
 * game, so a check can run it.
 */
public final class SettingsCode {

    /** Bump only when the payload stops being {@code key=value} lines. A saved code of every release is in a check. */
    public static final int FORMAT = 1;

    private static final String PREFIX = "NEIA";

    private SettingsCode() {}

    /** One setting as the code sees it: its name, its text, and a way to take a text (false when it is no good). */
    public interface Setting {

        String key();

        String text();

        /** Sets the value from {@code text}, clamped to the setting's range; false and no change when it can't parse. */
        boolean accept(String text);
    }

    /** What {@link #apply} did. */
    public record Outcome(int applied, int skipped) {}

    /** The decoded code, or {@code error} (a language key) when it isn't usable. */
    public record Decoded(Map<String, String> values, String error) {

        public boolean ok() {
            return error == null;
        }
    }

    public static String encode(List<? extends Setting> settings) {
        StringBuilder payload = new StringBuilder();
        for (Setting s : settings) payload.append(s.key()).append('=').append(s.text()).append('\n');
        return encode(payload.toString());
    }

    static String encode(String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return PREFIX + FORMAT + "-" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) + "-"
            + Long.toHexString(crc.getValue());
    }

    /** Reads a code. Spaces and line breaks around and inside it (a pasted wrapped line) are ignored. */
    public static Decoded decode(String code) {
        if (code == null) return fail("neiaddon.settings.code.bad");
        String c = code.replaceAll("\\s+", "");
        int first = c.indexOf('-');
        int last = c.lastIndexOf('-');
        if (!c.startsWith(PREFIX) || first < 0 || last <= first) return fail("neiaddon.settings.code.bad");
        int format;
        try {
            format = Integer.parseInt(c.substring(PREFIX.length(), first));
        } catch (NumberFormatException e) {
            return fail("neiaddon.settings.code.bad");
        }
        if (format > FORMAT) return fail("neiaddon.settings.code.newer");
        if (format < 1) return fail("neiaddon.settings.code.bad");
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(c.substring(first + 1, last));
        } catch (IllegalArgumentException e) {
            return fail("neiaddon.settings.code.bad");
        }
        CRC32 crc = new CRC32();
        crc.update(bytes);
        if (!Long.toHexString(crc.getValue()).equalsIgnoreCase(c.substring(last + 1))) {
            return fail("neiaddon.settings.code.damaged");
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : new String(bytes, StandardCharsets.UTF_8).split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return new Decoded(out, null);
    }

    /** Puts the decoded values into the settings this version has; the rest is counted as skipped. */
    public static Outcome apply(Map<String, String> values, List<? extends Setting> settings) {
        Map<String, Setting> byKey = new LinkedHashMap<>();
        for (Setting s : settings) byKey.put(s.key(), s);
        int applied = 0;
        int skipped = 0;
        for (Map.Entry<String, String> e : values.entrySet()) {
            Setting s = byKey.get(e.getKey());
            boolean ok;
            try {
                ok = s != null && s.accept(e.getValue());
            } catch (RuntimeException ex) {
                ok = false;
            }
            if (ok) applied++;
            else skipped++;
        }
        return new Outcome(applied, skipped);
    }

    private static Decoded fail(String key) {
        return new Decoded(Map.of(), key);
    }
}
