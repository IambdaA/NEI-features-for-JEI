import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The lang files and the code agree, so a translator only needs a lang file and a typo can't ship:
 * <ul>
 * <li>every key the code looks up with {@code Lang.get/text/sent/has("...")}, {@code Component.translatable("neiaddon...")}
 * or the tree screen's {@code tr("...")} is in en_us.json;</li>
 * <li>every lang file is a flat JSON object of strings, has no key en_us.json lacks, uses only {@code %s},
 * {@code %N$s} and {@code %%}, and asks for no argument the English text doesn't have;</li>
 * <li>no player-facing English is written straight into the code with {@code Component.literal("Text...")}, outside the
 * few places listed in {@link #LITERAL_OK}.</li>
 * </ul>
 * Plain Java; the build passes the expanded common sources (neif.src) and the lang folder (neif.lang).
 *
 * Run by the build in every tree (shared/gradle/checks.gradle; on its own: ./gradlew neiChecks).
 */
public class LangCheck {

    /** Files allowed a {@code Component.literal("<letter>...")}: proper nouns and data, not sentences. */
    static final List<String> LITERAL_OK = List.of(
        "ReleaseNote.java", // the word "GitHub" in the link
        "EmiNote.java"      // the same link
    );

    static int failures;

    static void fail(String what) {
        failures++;
        System.out.println("FAIL " + what);
    }

    public static void main(String[] args) throws IOException {
        Path src = Path.of(System.getProperty("neif.src"));
        Path langDir = Path.of(System.getProperty("neif.lang"));
        Map<String, String> en = read(langDir.resolve("en_us.json"));
        System.out.println("en_us.json: " + en.size() + " keys");

        Pattern lang = Pattern.compile("Lang\\.(?:get|text|sent|has)\\(\\s*\"([^\"]+)\"");
        Pattern translatable = Pattern.compile("Component\\.translatable(?:WithFallback)?\\(\\s*\"(neiaddon\\.[^\"]+)\"");
        Pattern treeTr = Pattern.compile("\\btr\\(\\s*\"([a-z0-9_.]+)\"");
        // any other whole key written in the code (a key kept in a field or map and looked up later)
        Pattern quoted = Pattern.compile("\"(neiaddon\\.[a-z0-9_]+(?:\\.[a-z0-9_]+)+)\"");
        Pattern literal = Pattern.compile("Component\\.literal\\(\\s*\"(?:§.)*[A-Za-z]");
        TreeSet<String> used = new TreeSet<>();
        List<Path> files;
        try (Stream<Path> s = Files.walk(src)) {
            files = s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        for (Path f : files) {
            String text = Files.readString(f, StandardCharsets.UTF_8);
            String name = f.getFileName().toString();
            List<String> keys = new ArrayList<>();
            for (Matcher m = lang.matcher(text); m.find(); ) if (!prefix(text, m.end(1) + 1)) keys.add(m.group(1));
            for (Matcher m = translatable.matcher(text); m.find(); ) if (!prefix(text, m.end(1) + 1)) keys.add(m.group(1));
            for (Matcher m = quoted.matcher(text); m.find(); ) if (!prefix(text, m.end(1) + 1)) keys.add(m.group(1));
            if (name.equals("CraftingTreeScreen.java")) {
                for (Matcher m = treeTr.matcher(text); m.find(); ) if (!prefix(text, m.end(1) + 1)) keys.add("neiaddon.tree." + m.group(1));
            }
            for (String k : keys) {
                used.add(k);
                if (!en.containsKey(k)) fail(name + " looks up " + k + ", which en_us.json does not have");
            }
            if (!LITERAL_OK.contains(name)) {
                for (Matcher m = literal.matcher(text); m.find(); ) {
                    int line = 1 + (int) text.substring(0, m.start()).chars().filter(c -> c == '\n').count();
                    fail(name + ":" + line + " writes English into the code; put it in en_us.json and use Lang");
                }
            }
        }
        System.out.println(files.size() + " source files, " + used.size() + " literal keys looked up");

        for (Map.Entry<String, String> e : en.entrySet()) marks("en_us.json", e.getKey(), e.getValue(), Integer.MAX_VALUE);
        List<Path> langs;
        try (Stream<Path> s = Files.list(langDir)) {
            langs = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        for (Path p : langs) {
            String name = p.getFileName().toString();
            if (name.equals("en_us.json")) continue;
            Map<String, String> tr = read(p);
            for (Map.Entry<String, String> e : tr.entrySet()) {
                String english = en.get(e.getKey());
                if (english == null) {
                    fail(name + " has " + e.getKey() + ", which en_us.json does not have (renamed or a typo?)");
                    continue;
                }
                marks(name, e.getKey(), e.getValue(), marks(null, e.getKey(), english, Integer.MAX_VALUE));
            }
            System.out.println(name + ": " + tr.size() + " of " + en.size() + " keys translated");
        }
        if (failures > 0) {
            System.out.println("FAIL " + failures + " problem(s)");
            System.exit(1);
        }
        System.out.println("OK " + langs.size() + " lang file(s)");
    }

    /** Whether the string literal ending before {@code at} is the start of a key the code adds to ({@code "a.b." + x}). */
    static boolean prefix(String text, int at) {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
        return at < text.length() && text.charAt(at) == '+';
    }

    /**
     * Checks the % marks of one value: only %s, %N$s and %%, no argument past {@code max}. Returns how many arguments
     * the value asks for. {@code file} null: count only.
     */
    static int marks(String file, String key, String value, int max) {
        Matcher m = Pattern.compile("%(?:(\\d+)\\$)?(.?)").matcher(value);
        int next = 0;
        int most = 0;
        while (m.find()) {
            String conv = m.group(2);
            if (conv.equals("%") && m.group(1) == null) continue;
            if (!conv.equals("s")) {
                if (file != null) fail(file + " " + key + ": only %s, %1$s and %% are allowed, found \"" + m.group() + "\"");
                continue;
            }
            int arg = m.group(1) != null ? Integer.parseInt(m.group(1)) : ++next;
            most = Math.max(most, arg);
            if (file != null && arg > max) fail(file + " " + key + ": uses argument " + arg + " but the English text has only " + max);
        }
        return most;
    }

    /** A flat JSON object of strings, in file order; anything else fails the check. */
    static Map<String, String> read(Path p) throws IOException {
        String s = Files.readString(p, StandardCharsets.UTF_8);
        Map<String, String> out = new LinkedHashMap<>();
        int[] i = {skip(s, 0)};
        if (i[0] >= s.length() || s.charAt(i[0]) != '{') {
            fail(p.getFileName() + ": not a JSON object");
            return out;
        }
        i[0] = skip(s, i[0] + 1);
        while (i[0] < s.length() && s.charAt(i[0]) != '}') {
            String key = string(s, i, p);
            if (key == null) return out;
            i[0] = skip(s, i[0]);
            if (i[0] >= s.length() || s.charAt(i[0]) != ':') {
                fail(p.getFileName() + ": ':' expected after \"" + key + "\"");
                return out;
            }
            i[0] = skip(s, i[0] + 1);
            String value = string(s, i, p);
            if (value == null) return out;
            if (out.put(key, value) != null) fail(p.getFileName() + ": " + key + " is in the file twice");
            i[0] = skip(s, i[0]);
            if (i[0] < s.length() && s.charAt(i[0]) == ',') i[0] = skip(s, i[0] + 1);
            else if (i[0] < s.length() && s.charAt(i[0]) != '}') {
                fail(p.getFileName() + ": ',' or '}' expected after \"" + key + "\"");
                return out;
            }
        }
        return out;
    }

    static int skip(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    static String string(String s, int[] i, Path p) {
        if (i[0] >= s.length() || s.charAt(i[0]) != '"') {
            fail(p.getFileName() + ": a \"string\" expected at character " + i[0] + " (values must be text)");
            return null;
        }
        StringBuilder b = new StringBuilder();
        int j = i[0] + 1;
        while (j < s.length() && s.charAt(j) != '"') {
            char c = s.charAt(j++);
            if (c != '\\') {
                b.append(c);
                continue;
            }
            if (j >= s.length()) break;
            char e = s.charAt(j++);
            switch (e) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'u' -> {
                    b.append((char) Integer.parseInt(s.substring(j, j + 4), 16));
                    j += 4;
                }
                default -> b.append(e);
            }
        }
        if (j >= s.length()) {
            fail(p.getFileName() + ": a string is not closed");
            return null;
        }
        i[0] = j + 1;
        return b.toString();
    }
}
