package neiaddon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import neiaddon.config.SettingsCode;
import neiaddon.platform.Platform;

/**
 * Copying the settings as a code, applying one from the clipboard, and three profile slots kept in
 * {@code config/neiaddon-profiles.txt} (one {@code <slot> <code>} line each). Every method returns the line the
 * settings screen shows afterwards.
 */
final class SettingsShare {

    static final int SLOTS = 3;
    private static final String FILE = "neiaddon-profiles.txt";

    private SettingsShare() {}

    static String copy() {
        String code = SettingsCode.encode(AddonConfig.settings());
        Minecraft.getInstance().keyboardHandler.setClipboard(code);
        return Lang.get("neiaddon.settings.copied", AddonConfig.settings().size());
    }

    static String paste() {
        return apply(Minecraft.getInstance().keyboardHandler.getClipboard());
    }

    static String save(int slot) {
        Map<Integer, String> all = read();
        all.put(slot, SettingsCode.encode(AddonConfig.settings()));
        write(all);
        return Lang.get("neiaddon.settings.profile_saved", slot);
    }

    static String load(int slot) {
        String code = read().get(slot);
        return code == null ? Lang.get("neiaddon.settings.profile_empty", slot) : apply(code);
    }

    private static String apply(String code) {
        SettingsCode.Decoded d = SettingsCode.decode(code);
        if (!d.ok()) return Lang.get(d.error());
        SettingsCode.Outcome out = SettingsCode.apply(d.values(), AddonConfig.settings());
        AddonConfig.saveAll();
        return Lang.get("neiaddon.settings.applied", out.applied(), out.skipped());
    }

    private static Path file() {
        return Platform.get().configDir().resolve(FILE);
    }

    private static Map<Integer, String> read() {
        Map<Integer, String> out = new TreeMap<>();
        try {
            Path f = file();
            if (!Files.isRegularFile(f)) return out;
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                int sp = line.indexOf(' ');
                if (sp <= 0) continue;
                try {
                    out.put(Integer.parseInt(line.substring(0, sp)), line.substring(sp + 1).trim());
                } catch (NumberFormatException e) {
                    // a line someone edited by hand: skipped
                }
            }
        } catch (IOException e) {
            NeiAddon.LOGGER.warn("Could not read {}", FILE, e);
        }
        return out;
    }

    private static void write(Map<Integer, String> all) {
        StringBuilder sb = new StringBuilder();
        all.forEach((slot, code) -> sb.append(slot).append(' ').append(code).append('\n'));
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            NeiAddon.LOGGER.warn("Could not write {}", FILE, e);
        }
    }
}
