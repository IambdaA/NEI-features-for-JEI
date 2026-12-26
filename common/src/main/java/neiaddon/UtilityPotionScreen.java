package neiaddon;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;

/**
 * GTNH NEI-style Potion container panel: Favourite Potions row at top, Duration box + Level selector + clickable
 * potion preview slot on the left, scrollable effect list on the right (parchment-tan / pink-magenta when selected),
 * and classic 3x9 + 1x9 player inventory below.
 */
public final class UtilityPotionScreen extends Screen {

    private static final int PANEL_W = 176;
    private static final int PANEL_H = 204;
    private static final int LIST_X = 60;
    private static final int LIST_Y = 38;
    private static final int LIST_W = 109;
    private static final int LIST_H = 82;
    private static final int ROW_H = 20;
    private static final int BAR_W = 6;
    private static final int INV_X = 7;
    private static final int INV_Y = 124;
    private static final int HOTBAR_Y = 182;
    private static final int[] DURATIONS_TICKS = { 600, 1200, 3600, 9600, 18000 };
    private static final String[] DURATIONS_LABEL = { "0:30", "1:00", "3:00", "8:00", "15:00" };
    private static final String[] TYPE_KEYS = { "neiaddon.potion_screen.type_normal", "neiaddon.potion_screen.type_splash", "neiaddon.potion_screen.type_lingering" };
    private static final String[] TYPE_ITEMS = { "minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion" };

    /** Made when needed: on 26.x an item has no components before a world is loaded, and this class is first used on the title screen. */
    private static ItemStack typeStack(int type) {
        return new ItemStack(type == 1 ? Items.SPLASH_POTION : type == 2 ? Items.LINGERING_POTION : Items.POTION);
    }

    private record SavedPotion(Set<Identifier> effects, int level, int durationIdx, int typeIdx) {}

    private static final SavedPotion[] FAVOURITES = new SavedPotion[9];

    private final Screen parent;
    private final Set<Identifier> selected = new LinkedHashSet<>();
    private int level = 1;
    private int durationIdx = 1;
    private int typeIdx;
    private int scroll;
    private List<Entry> entries = List.of();

    private record Entry(Identifier id, String name, MobEffect effect, boolean harmful) {}

    private UtilityPotionScreen(Screen parent) {
        super(Lang.text("neiaddon.potion_screen.title"));
        this.parent = parent;
        rebuildEntries();
    }

    static void open(Screen parent) {
        McCompat.setScreen(new UtilityPotionScreen(parent));
    }

    private void rebuildEntries() {
        List<Entry> out = new ArrayList<>();
        for (MobEffect effect : BuiltInRegistries.MOB_EFFECT) {
            Identifier id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
            if (id == null) continue;
            String name = Lang.get("effect." + id.getNamespace() + "." + id.getPath());
            out.add(new Entry(id, name, effect, effect.getCategory() == MobEffectCategory.HARMFUL));
        }
        this.entries = out;
    }

    private void give() {
        if (selected.isEmpty()) return;
        int amp = Math.max(0, level - 1);
        int dur = DURATIONS_TICKS[durationIdx];
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.isCreative() && mc.gameMode != null) {
            int empty = -1;
            for (int i = 0; i < 36; i++) {
                if (mc.player.getInventory().getItem(i).isEmpty()) {
                    empty = i;
                    break;
                }
            }
            if (empty >= 0) {
                ItemStack stack = typeStack(typeIdx);
                List<MobEffectInstance> list = new ArrayList<>();
                for (Identifier id : selected) {
                    MobEffect eff = BuiltInRegistries.MOB_EFFECT.getValue(id);
                    if (eff == null) continue;
                    list.add(new MobEffectInstance(BuiltInRegistries.MOB_EFFECT.wrapAsHolder(eff), dur, amp));
                }
                stack.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.empty(), list, Optional.empty()));
                int menuSlot = empty < 9 ? 36 + empty : empty;
                mc.gameMode.handleCreativeModeItemAdd(stack, menuSlot);
                mc.player.getInventory().setItem(empty, stack);
                return;
            }
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Identifier id : selected) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{id:\"").append(id).append("\",amplifier:").append(amp).append(",duration:").append(dur).append('}');
        }
        String cmd = "give @s " + TYPE_ITEMS[typeIdx] + "[minecraft:potion_contents={custom_effects:[" + sb + "]}] 1";
        UtilityCommands.run(cmd);
    }

    private int px() {
        return (width - PANEL_W) / 2;
    }

    private int py() {
        return (height - PANEL_H) / 2;
    }

    private int maxScroll() {
        return Math.max(0, entries.size() * ROW_H - (LIST_H - 2));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        extractRenderState(g, g.mouseX(), g.mouseY(), McCompat.partialTick());
    }

    private void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g);
        Font font = Minecraft.getInstance().font;
        Minecraft mc = Minecraft.getInstance();
        int ox = px();
        int oy = py();
        g.fill(0, 0, width, height, 0x80000000);
        UtilityEnchantScreen.drawPanel(g, ox, oy, PANEL_W, PANEL_H);

        String favLabel = Lang.get("neiaddon.potion_screen.favourites");
        g.text(font, favLabel, ox + (PANEL_W - font.width(favLabel)) / 2, oy + 5, 0xFF404040, false);
        for (int i = 0; i < 9; i++) {
            int sx = ox + INV_X + i * 18;
            int sy = oy + 15;
            UtilityEnchantScreen.drawSlot(g, sx, sy, false);
            if (FAVOURITES[i] != null) {
                FluidStacks.item(g, typeStack(FAVOURITES[i].typeIdx()), sx + 1, sy + 1);
            }
        }

        String durLabel = Lang.get("neiaddon.potion_screen.duration_label");
        g.text(font, durLabel, ox + 10 + (44 - font.width(durLabel)) / 2, oy + 40, 0xFF404040, false);
        int dx = ox + 12, dy = oy + 50, dw = 40, dh = 13;
        g.fill(dx, dy, dx + dw, dy + dh, 0xFF555555);
        g.fill(dx + 1, dy + 1, dx + dw - 1, dy + dh - 1, 0xFF000000);
        String durVal = DURATIONS_LABEL[durationIdx];
        g.text(font, durVal, dx + (dw - font.width(durVal)) / 2, dy + 3, 0xFFFFFFFF, false);

        String lvlLabel = Lang.get("neiaddon.enchant_screen.level_label");
        g.text(font, lvlLabel, ox + 10 + (44 - font.width(lvlLabel)) / 2, oy + 67, 0xFF404040, false);
        int byLvl = oy + 77;
        boolean canDec = level > 1, canInc = level < 4;
        BookmarkPanel.button(g, font, ox + 10, byLvl, 12, 12, "<", canDec && mouseX >= ox + 10 && mouseX < ox + 22 && mouseY >= byLvl && mouseY < byLvl + 12, canDec);
        String rom = UtilityEnchantScreen.roman(level);
        g.text(font, rom, ox + 32 - font.width(rom) / 2, byLvl + 2, 0xFF404040, false);
        BookmarkPanel.button(g, font, ox + 42, byLvl, 12, 12, ">", canInc && mouseX >= ox + 42 && mouseX < ox + 54 && mouseY >= byLvl && mouseY < byLvl + 12, canInc);

        int psx = ox + 23, psy = oy + 92;
        UtilityEnchantScreen.drawSlot(g, psx, psy, false);
        FluidStacks.item(g, typeStack(typeIdx), psx + 1, psy + 1);
        if (mouseX >= psx && mouseX < psx + 18 && mouseY >= psy && mouseY < psy + 18) {
            g.setTooltipForNextFrame(font, List.of(
                Lang.text("neiaddon.potion_screen.give").getVisualOrderText(),
                Lang.text(TYPE_KEYS[typeIdx]).getVisualOrderText(),
                Lang.text("neiaddon.potion_screen.cycle_type").getVisualOrderText()
            ), mouseX, mouseY);
        }

        int lx = ox + LIST_X, ly = oy + LIST_Y;
        g.fill(lx, ly, lx + LIST_W, ly + LIST_H, 0xFF000000);
        g.fill(lx + 1, ly + 1, lx + LIST_W - 1, ly + LIST_H - 1, 0xFF202020);
        int maxS = maxScroll();
        scroll = Math.max(0, Math.min(scroll, maxS));
        int rowW = LIST_W - BAR_W - 2;
        g.enableScissor(lx + 1, ly + 1, lx + 1 + rowW, ly + LIST_H - 1);
        try {
            for (int i = 0; i < entries.size(); i++) {
                int y = ly + 1 + i * ROW_H - scroll;
                if (y + ROW_H <= ly + 1 || y >= ly + LIST_H - 1) continue;
                Entry e = entries.get(i);
                boolean on = selected.contains(e.id());
                boolean hover = mouseX >= lx + 1 && mouseX < lx + 1 + rowW && mouseY >= y && mouseY < y + ROW_H
                    && mouseY >= ly + 1 && mouseY < ly + LIST_H - 1;
                int rx = lx + 1;
                int bg = on ? 0xFFC97CC2 : hover ? 0xFFA99473 : 0xFF5A4E3C;
                int topBevel = on ? 0xFFE6A5E0 : hover ? 0xFFD6C3A3 : 0xFF756750;
                int botBevel = on ? 0xFF7B4376 : hover ? 0xFF6B593F : 0xFF3B3226;
                g.fill(rx, y, rx + rowW, y + ROW_H, bg);
                g.fill(rx, y, rx + rowW, y + 1, topBevel);
                g.fill(rx, y + ROW_H - 1, rx + rowW, y + ROW_H, botBevel);
                g.blitSprite(GuiPipeline.TEXTURED, Identifier.fromNamespaceAndPath(e.id().getNamespace(), "mob_effect/" + e.id().getPath()), rx + 2, y + 2, 16, 16);
                String nameLine = on && level > 1 ? e.name() + " " + rom : e.name();
                int nameColor = on ? 0xFFFFFF55 : 0xFF40AA10;
                boolean nameShadow = true;
                int tw = font.width(nameLine);
                float maxW = rowW - 22f;
                if (tw > maxW && tw > 0) {
                    float scale = maxW / tw;
                    Pose p = Pose.of(g);
                    p.pushMatrix();
                    p.translate(rx + 20, y + 2);
                    p.scale(scale, scale);
                    g.text(font, nameLine, 0, 0, nameColor, nameShadow);
                    p.popMatrix();
                } else {
                    g.text(font, nameLine, rx + 20, y + 2, nameColor, nameShadow);
                }
                g.text(font, durVal, rx + 20, y + 11, on ? 0xFFEEEEEE : e.harmful() ? 0xFFCCCCCC : 0xFFDDDDDD, true);
            }
        } finally {
            g.disableScissor();
        }
        int sbx = lx + LIST_W - BAR_W - 1;
        g.fill(sbx, ly + 1, sbx + BAR_W, ly + LIST_H - 1, 0xFF101010);
        int trackH = LIST_H - 2;
        int thumbH = maxS <= 0 ? trackH : Math.max(8, trackH * trackH / (trackH + maxS));
        int thumbY = ly + 1 + (maxS <= 0 ? 0 : (trackH - thumbH) * scroll / maxS);
        g.fill(sbx, thumbY, sbx + BAR_W, thumbY + thumbH, 0xFF808080);
        g.fill(sbx, thumbY, sbx + BAR_W - 1, thumbY + thumbH - 1, 0xFFC0C0C0);

        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int sx = ox + INV_X + c * 18;
                int sy = oy + INV_Y + r * 18;
                UtilityEnchantScreen.drawSlot(g, sx, sy, false);
                if (mc.player != null) {
                    ItemStack s = mc.player.getInventory().getItem(9 + r * 9 + c);
                    if (!s.isEmpty()) {
                        FluidStacks.item(g, s, sx + 1, sy + 1);
                        g.itemDecorations(font, s, sx + 1, sy + 1, null);
                    }
                }
            }
        }
        for (int c = 0; c < 9; c++) {
            int sx = ox + INV_X + c * 18;
            int sy = oy + HOTBAR_Y;
            UtilityEnchantScreen.drawSlot(g, sx, sy, false);
            if (mc.player != null) {
                ItemStack s = mc.player.getInventory().getItem(c);
                if (!s.isEmpty()) {
                    FluidStacks.item(g, s, sx + 1, sy + 1);
                    g.itemDecorations(font, s, sx + 1, sy + 1, null);
                }
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof UtilityPotionScreen s)) return;
        double mx = event.getMouseX();
        double my = event.getMouseY();
        int ox = s.px();
        int oy = s.py();
        event.setCanceled(true);

        if (my >= oy + 15 && my < oy + 33 && mx >= ox + INV_X && mx < ox + INV_X + 9 * 18) {
            int idx = (int) ((mx - (ox + INV_X)) / 18);
            if (idx >= 0 && idx < 9) {
                ConfigButton.clickSound();
                if (event.getButton() == 1) {
                    FAVOURITES[idx] = null;
                } else if (FAVOURITES[idx] != null) {
                    s.selected.clear();
                    s.selected.addAll(FAVOURITES[idx].effects());
                    s.level = FAVOURITES[idx].level();
                    s.durationIdx = FAVOURITES[idx].durationIdx();
                    s.typeIdx = FAVOURITES[idx].typeIdx();
                } else if (!s.selected.isEmpty()) {
                    FAVOURITES[idx] = new SavedPotion(new LinkedHashSet<>(s.selected), s.level, s.durationIdx, s.typeIdx);
                }
            }
            return;
        }

        if (mx >= ox + 12 && mx < ox + 52 && my >= oy + 50 && my < oy + 63) {
            ConfigButton.clickSound();
            s.durationIdx = (s.durationIdx + 1) % DURATIONS_TICKS.length;
            return;
        }

        int byLvl = oy + 77;
        if (my >= byLvl && my < byLvl + 12) {
            if (mx >= ox + 10 && mx < ox + 22) {
                ConfigButton.clickSound();
                s.level = Math.max(1, s.level - 1);
                return;
            }
            if (mx >= ox + 42 && mx < ox + 54) {
                if (s.level < 4) {
                    ConfigButton.clickSound();
                    s.level++;
                }
                return;
            }
        }

        if (mx >= ox + 23 && mx < ox + 41 && my >= oy + 92 && my < oy + 110) {
            ConfigButton.clickSound();
            if (event.getButton() == 1) {
                s.typeIdx = (s.typeIdx + 1) % TYPE_KEYS.length;
            } else {
                s.give();
            }
            return;
        }

        int lx = ox + LIST_X + 1;
        int ly = oy + LIST_Y + 1;
        int rowW = LIST_W - BAR_W - 2;
        if (mx >= lx && mx < lx + rowW && my >= ly && my < ly + LIST_H - 2) {
            int idx = (int) ((my - ly + s.scroll) / ROW_H);
            if (idx >= 0 && idx < s.entries.size()) {
                ConfigButton.clickSound();
                Identifier id = s.entries.get(idx).id();
                if (!s.selected.remove(id)) s.selected.add(id);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!(event.getScreen() instanceof UtilityPotionScreen s)) return;
        s.scroll = Math.max(0, Math.min(s.scroll - (int) (event.getScrollDeltaY() * ROW_H), s.maxScroll()));
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!(event.getScreen() instanceof UtilityPotionScreen s)) return;
        if (event.getKeyCode() == Keys.ESCAPE) {
            McCompat.setScreen(s.parent);
            event.setCanceled(true);
        }
    }
}
