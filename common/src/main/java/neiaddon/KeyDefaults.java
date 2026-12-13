package neiaddon;

import neiaddon.event.ClientTickEvent;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import neiaddon.event.SubscribeEvent;

/**
 * Once, the first time this version runs: puts the addon's keys that have a default but are unbound back on that default. A
 * key can be left unbound in the game's options file by an older build or a reset (Add Bookmark, A, showed as "Not bound" on
 * a Fabric instance, so A did nothing over a bookmark). After this one pass the keys are never touched again, so a key
 * unbound on purpose stays unbound.
 *
 * <p>
 * Also, once per game session, logs the addon's keys that share their key with another mod's (big packs bind the same
 * letters several times), so a player who finds a key doing nothing can look it up in the log.
 */
public final class KeyDefaults {

    private static final int VERSION = 1;

    private static boolean conflictsLogged;

    private KeyDefaults() {}

    private static void logConflicts(Minecraft mc) {
        conflictsLogged = true;
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (KeyMapping ours : CalcKeys.all()) {
            if (ours.isUnbound()) continue;
            StringBuilder others = new StringBuilder();
            for (KeyMapping other : mc.options.keyMappings) {
                if (other == ours || other.isUnbound() || !ours.same(other)) continue;
                others.append(others.length() == 0 ? "" : ", ").append(other.getName());
            }
            if (others.length() == 0) continue;
            count++;
            out.append("\n  ").append(ours.getName()).append(" (").append(ours.getTranslatedKeyMessage().getString())
                .append(") shares its key with ").append(others);
        }
        if (count > 0) {
            NeiAddon.LOGGER.warn("{} NEI Features keys share their key with other keys (Options > Controls changes them):{}", count, out);
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return;
        if (!conflictsLogged && AddonConfig.KEY_DEFAULTS.get() >= VERSION) logConflicts(mc);
        if (AddonConfig.KEY_DEFAULTS.get() >= VERSION) return;
        boolean changed = false;
        for (KeyMapping key : CalcKeys.all()) {
            if (key.isUnbound() && !key.getDefaultKey()
                .equals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN)) {
                NeiAddon.LOGGER.info("Key {} was unbound, set back to its default {}", key.getName(), key.getDefaultKey()
                    .getName());
                key.setKey(key.getDefaultKey());
                changed = true;
            }
        }
        if (changed) {
            KeyMapping.resetMapping();
            mc.options.save();
        }
        AddonConfig.KEY_DEFAULTS.set(VERSION);
        AddonConfig.KEY_DEFAULTS.save();
    }
}
