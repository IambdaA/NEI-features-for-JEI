package neiaddon;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IllegalFormatException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The addon's text, from {@code assets/neiaddon/lang/<language>.json}. Every line a player reads goes through here, so
 * a translation only needs a lang file. Arguments are written {@code %s} (or {@code %1$s} to reorder them).
 *
 * <p>A key the game's language doesn't have (a dedicated server, or a lookup before the resources are loaded) falls back
 * to the English file inside the jar, and a key missing there shows as the key itself (logged once as a warning). A translation whose arguments
 * don't fit its {@code %s} marks shows without the arguments filled in instead of throwing.
 */
public final class Lang {

    private static final String ENGLISH = "/assets/neiaddon/lang/en_us.json";
    private static volatile Map<String, String> english;
    /** Keys already reported missing (one warning each). */
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

    private Lang() {}

    /** The text of {@code key} in the game's language, with {@code args} put in for its {@code %s} marks. */
    public static String get(String key, Object... args) {
        String text = raw(key);
        if (args.length == 0) return text.indexOf('%') < 0 ? text : format(text, args);
        return format(text, args);
    }

    /** {@link #get} as a chat component. */
    public static MutableComponent text(String key, Object... args) {
        return Component.literal(get(key, args));
    }

    /**
     * A message the server sends: translated on each player's own client, in the English of this jar for a player
     * without the addon.
     */
    public static MutableComponent sent(String key, Object... args) {
        Object[] plain = new Object[args.length];
        for (int i = 0; i < args.length; i++) plain[i] = args[i] instanceof Component c ? c : String.valueOf(args[i]);
        return Component.translatableWithFallback(key, english(key), plain);
    }

    /** Whether the game's language or the English file has {@code key}. */
    public static boolean has(String key) {
        try {
            if (Language.getInstance().has(key)) return true;
        } catch (RuntimeException | LinkageError ignored) {
        }
        return englishMap().containsKey(key);
    }

    private static String raw(String key) {
        try {
            Language language = Language.getInstance();
            if (language.has(key)) return language.getOrDefault(key);
        } catch (RuntimeException | LinkageError ignored) {
        }
        return english(key);
    }

    private static String english(String key) {
        String s = englishMap().get(key);
        if (s != null) return s;
        if (MISSING.add(key)) NeiAddon.LOGGER.warn("No text for {} in the addon's lang files", key);
        return key;
    }

    private static String format(String text, Object[] args) {
        Object[] plain = new Object[args.length];
        for (int i = 0; i < args.length; i++) plain[i] = args[i] instanceof Component c ? c.getString() : args[i];
        try {
            return String.format(Locale.ROOT, text, plain);
        } catch (IllegalFormatException e) {
            return text;
        }
    }

    private static Map<String, String> englishMap() {
        Map<String, String> m = english;
        if (m != null) return m;
        m = new HashMap<>();
        try (InputStream in = Lang.class.getResourceAsStream(ENGLISH)) {
            if (in != null) parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), m);
        } catch (Exception e) {
            NeiAddon.LOGGER.warn("Could not read the addon's English text: {}", e.toString());
        }
        english = m;
        return m;
    }

    /** Reads a flat JSON object of strings (a lang file) into {@code out}. Package-private for the checks. */
    static void parse(String json, Map<String, String> out) {
        int i = json.indexOf('{') + 1;
        String key = null;
        while (i > 0 && i < json.length()) {
            char c = json.charAt(i);
            if (c == '"') {
                StringBuilder sb = new StringBuilder();
                i++;
                while (i < json.length() && json.charAt(i) != '"') {
                    char d = json.charAt(i++);
                    if (d != '\\' || i >= json.length()) {
                        sb.append(d);
                        continue;
                    }
                    char e = json.charAt(i++);
                    switch (e) {
                        case 'n' -> sb.append('\n');
                        case 't' -> sb.append('\t');
                        case 'r' -> sb.append('\r');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'u' -> {
                            sb.append((char) Integer.parseInt(json.substring(i, i + 4), 16));
                            i += 4;
                        }
                        default -> sb.append(e);
                    }
                }
                if (key == null) {
                    key = sb.toString();
                } else {
                    out.put(key, sb.toString());
                    key = null;
                }
            } else if (c == '}') {
                break;
            }
            i++;
        }
    }
}
