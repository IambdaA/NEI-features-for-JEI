import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import neiaddon.config.SettingsCode;

/**
 * The settings share code must never break across releases. For every release, a code made by that release is kept
 * below; every one of them has to decode, produce the very same text when encoded again, and name only settings that
 * still exist (a renamed or removed setting would silently drop out of codes people already shared).
 * Run by the build in every tree (shared/gradle/checks.gradle; on its own: ./gradlew neiChecks).
 */
public class SettingsCodeCheck {

    /** Release -> the code that release made from its default settings. Add a line for each release that adds or changes settings. */
    static final Map<String, String> SAVED = new LinkedHashMap<>();

    // (without emiNote: that setting exists only in the 1.20.1 and 1.21.1 trees, where it is built in)
    static {
        SAVED.put("1.4.1", "NEIA1-aHVkRW5hYmxlZD1mYWxzZQpodWRYPTUwMDAKaHVkWT0xMDAKaHVkU2hvd01vZD1mYWxzZQpodWRTaG93SWQ9ZmFsc2UKaXRlbVF1YW50aXR5PTAKdHJlZVpvb21XaXRob3V0Q3RybD10cnVlCmNyYWZ0YWJsZXNFbmFibGVkPWZhbHNlCmNyYWZ0YWJsZXNSb3dzPTIKY3JhZnRhYmxlc0Zhdm9yaXRlc09ubHk9ZmFsc2UKaGlzdG9yeU1hdGNoZXNMaXN0V2lkdGg9dHJ1ZQpzaG93SXRlbVF1YW50aXR5V2lkZ2V0PXRydWUKaG90a2V5c0hlbHBUZXh0PXRydWUKYXV0b2NyYWZ0aW5nPXRydWUKYXV0b2NyYWZ0aW5nQ3JhZnRzUGVyVGljaz0wCmF1dG9jcmFmdGluZ1Jlc3RvcmVMYXlvdXQ9ZmFsc2UKY29sbGFwc2libGVJdGVtcz1mYWxzZQpzdWJzZXRzPXRydWUKc3Vic2V0c1Bvc2l0aW9uPTAKaGVhcnRTY3JvbGxSZXN1bHQ9dHJ1ZQpjb21wYWN0Rmx1aWRBbW91bnRzPXRydWUKZ2VuZXJhdGVTaW5nbGVSZWNpcGVGYXZvcml0ZXM9ZmFsc2UKZmF2b3JpdGVzRGVwdGg9OQpyZWNpcGVUb29sdGlwSW5MaXN0PWZhbHNlCnJlY2lwZVRvb2x0aXBJblJlY2lwZVNjcmVlbj1mYWxzZQpoaWdobGlnaHRQcmVzZW50SXRlbXM9ZmFsc2UKaGlnaGxpZ2h0Q2hhaW5JdGVtcz10cnVlCmJvb2ttYXJrVG9vbHRpcFJvd3M9NQprZXlEZWZhdWx0c0RvbmU9MApyZWxlYXNlTm90ZT10cnVlCndhcm5KZWlQbHVzUGx1cz10cnVlCmplaUJvb2ttYXJrc1RvUGFuZWw9dHJ1ZQpib29rbWFya01hcmdpblRvcD0wCmJvb2ttYXJrU2NhbGU9MTAwCmJvb2ttYXJrTWFyZ2luTGVmdD0wCmJvb2ttYXJrQW5pbWF0aW9uPWZhbHNlCnNob3dIb3RrZXlzPXRydWUKY2hlYXRNb2RlPTAKZ2l2ZU1heFN0YWNrcz0xMDAwCnV0aWxpdHlUaW1lPXRydWUKdXRpbGl0eVJhaW49dHJ1ZQp1dGlsaXR5SGVhbD10cnVlCnV0aWxpdHlHYW1lbW9kZT10cnVlCmdhbWVtb2RlQ3JlYXRpdmU9dHJ1ZQpnYW1lbW9kZUFkdmVudHVyZT10cnVlCml0ZW1VbnRyYW5zbGF0b3I9ZmFsc2UKcmVjaXBlU2VhcmNoPXRydWUKaXRlbVpvb21FbmFibGVkPXRydWUKaXRlbVpvb21PdmVybGF5c09ubHk9ZmFsc2UKaXRlbVpvb21Pbmx5U29saWQ9ZmFsc2UKaXRlbVpvb21TaWRlPTAKaXRlbVpvb21IZWxwVGV4dD10cnVlCml0ZW1ab29tQW1vdW50PTUwMAppdGVtWm9vbVNob3dOYW1lPXRydWUKaXRlbVpvb21OYW1lQ29sb3I9MTY3NzcyMTUKYm9va21hcmtSZWNpcGVUb29sdGlwcz0xCmJvb2ttYXJrUmVjaXBlTWFya2VyPTAKYm9va21hcmtNYXJrZXJDb2xvcj0xMTM4MjE4OQpib29rbWFya0hhbmRsZXJJY29uPWZhbHNlCmJvb2ttYXJrSGFuZGxlckljb25TY2FsZT0xMDAKYm9va21hcmtzV29ybGRTcGVjaWZpYz1mYWxzZQpib29rbWFya3NWaXNpYmxlPXRydWUKYm9va21hcmtJdGVtc1dpdGhSZWNpcGU9dHJ1ZQpib29rbWFya1JlY2lwZVdpdGhDb3VudD10cnVlCg-5c288804");
    }

    static int failures;

    static void fail(String what) {
        failures++;
        System.out.println("FAIL " + what);
    }

    /** A setting that remembers what it was given, clamped to 0..100 like an IntValue. */
    static class Num implements SettingsCode.Setting {
        final String key;
        int value;

        Num(String key, int value) {
            this.key = key;
            this.value = value;
        }

        public String key() {
            return key;
        }

        public String text() {
            return String.valueOf(value);
        }

        public boolean accept(String text) {
            value = Math.max(0, Math.min(100, Integer.parseInt(text)));
            return true;
        }
    }

    public static void main(String[] args) throws IOException {
        String config = Files.readString(Path.of(System.getProperty("neif.src"), "neiaddon", "AddonConfig.java"));
        Matcher m = Pattern.compile("\\.define(?:InRange)?\\(\\s*\"([A-Za-z0-9_]+)\"").matcher(config);
        List<String> keys = new ArrayList<>();
        while (m.find()) keys.add(m.group(1));
        if (keys.size() < 50) fail("found only " + keys.size() + " settings in AddonConfig.java");

        for (Map.Entry<String, String> e : SAVED.entrySet()) {
            SettingsCode.Decoded d = SettingsCode.decode(e.getValue());
            if (!d.ok()) {
                fail("the " + e.getKey() + " code no longer decodes: " + d.error());
                continue;
            }
            for (String key : d.values().keySet()) {
                if (!keys.contains(key)) fail("setting " + key + " of release " + e.getKey() + " is gone from AddonConfig (renamed or removed?)");
            }
            // format stability: encoding the same lines gives the same text
            List<SettingsCode.Setting> same = new ArrayList<>();
            for (Map.Entry<String, String> kv : d.values().entrySet()) {
                same.add(new SettingsCode.Setting() {
                    public String key() {
                        return kv.getKey();
                    }

                    public String text() {
                        return kv.getValue();
                    }

                    public boolean accept(String text) {
                        return true;
                    }
                });
            }
            if (!SettingsCode.encode(same).equals(e.getValue())) fail("encoding the " + e.getKey() + " settings gives another code than the saved one");
        }

        // the rules: unknown keys skipped, bad values skipped, numbers clamped, newer format refused, damage caught
        List<Num> mine = List.of(new Num("a", 5), new Num("b", 5));
        String code = SettingsCode.encode(List.of(new Num("a", 7), new Num("b", 250), new Num("gone", 1), new Num("c", 1)));
        SettingsCode.Decoded d = SettingsCode.decode("  " + code.substring(0, 20) + "\n" + code.substring(20) + " ");
        if (!d.ok()) fail("a wrapped code does not decode: " + d.error());
        SettingsCode.Outcome out = SettingsCode.apply(d.values(), new ArrayList<>(mine) {
            {
                add(new Num("c", 0) {
                    public boolean accept(String text) {
                        throw new NumberFormatException(text);
                    }
                });
            }
        });
        if (mine.get(0).value != 7) fail("a was not applied");
        if (mine.get(1).value != 100) fail("b was not clamped to 100, is " + mine.get(1).value);
        if (out.applied() != 2 || out.skipped() != 2) fail("applied/skipped wrong: " + out);
        if (SettingsCode.decode("NEIA2-" + code.substring(code.indexOf('-') + 1)).error() == null) fail("a newer format was accepted");
        if (!"neiaddon.settings.code.newer".equals(SettingsCode.decode("NEIA9-AAAA-0").error())) fail("a newer format must say so");
        String cut = code.substring(0, code.length() - 3);
        if (SettingsCode.decode(cut).ok()) fail("a cut-short code was accepted");
        String flipped = code.substring(0, code.indexOf('-') + 3) + (code.charAt(code.indexOf('-') + 3) == 'A' ? 'B' : 'A') + code.substring(code.indexOf('-') + 4);
        if (SettingsCode.decode(flipped).ok()) fail("a damaged code was accepted");
        for (String junk : new String[] { "", "hello", "NEIA-", "NEIA1--", "NEIA1-!!!-0", null }) {
            if (SettingsCode.decode(junk).ok()) fail("junk accepted: " + junk);
        }
        System.out.println(failures == 0 ? "ALL OK" : failures + " failures");
        if (failures != 0) System.exit(1);
    }
}
