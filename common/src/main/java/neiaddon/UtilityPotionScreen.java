package neiaddon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;

/**
 * GTNH NEI-style Potion container panel ({@code GuiPotionCreator}): Favourite Potions row at top, typable M:SS
 * Duration box + Level I-IV selector + clickable potion preview slot on the left, 3-state scrollable effect list
 * on the right (pink = selected, tan = active on potion, dark brown / green text = inactive), and 3x9 + 1x9 player
 * inventory below. Each effect keeps its own duration and amplifier; left-click selects/adds, right-click removes.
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
    private static final int DEFAULT_DURATION = 1200;
    private static final String[] TYPE_ITEMS = { "minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion" };

    /** Made when needed: on 26.x an item has no components before a world is loaded, and this class is first used on the title screen. */
    private static ItemStack typeStack(int type) {
        return new ItemStack(type == 1 ? Items.SPLASH_POTION : type == 2 ? Items.LINGERING_POTION : Items.POTION);
    }

    private record EffectSpec(int durationTicks, int amplifier) {}

    private record SavedPotion(Map<Identifier, EffectSpec> effects, int typeIdx) {}

    private static final SavedPotion[] FAVOURITES = new SavedPotion[9];

    private final Screen parent;
    private final Map<Identifier, EffectSpec> activeEffects = new LinkedHashMap<>();
    private int selectedRow = -1;
    private int amplifier;
    private String durationDigits = "100";
    private String durationBase = "100";
    private boolean durationFocused;
    private int typeIdx;
    private int scroll;
    private boolean draggingBar;
    private double dragGrab;
    private List<Entry> entries = List.of();

    private record Entry(Identifier id, String name, MobEffect effect) {}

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
            out.add(new Entry(id, name, effect));
        }
        this.entries = out;
    }

    private static String ticksToDigits(int ticks) {
        int totalSec = Math.max(1, ticks / 20);
        int min = Math.min(60, totalSec / 60);
        int sec = totalSec % 60;
        return (min > 0 ? Integer.toString(min) : "") + (sec < 10 ? "0" + sec : Integer.toString(sec));
    }

    private static String formatTicks(int ticks) {
        int totalSec = Math.max(0, ticks / 20);
        int min = totalSec / 60;
        int sec = totalSec % 60;
        return min + ":" + (sec < 10 ? "0" + sec : Integer.toString(sec));
    }

    private static int parseDigitsToTicks(String digits) {
        if (digits == null || digits.isEmpty()) return -1;
        try {
            int i = Integer.parseInt(digits);
            int min = i / 100;
            int sec = i % 100;
            int ticks = (min * 60 + sec) * 20;
            if (i > 1 && ticks < Short.MAX_VALUE && min <= 60 && sec < 60) return ticks;
            return -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void selectRow(int row) {
        if (row < 0 || row >= entries.size()) {
            deselect();
            return;
        }
        selectedRow = row;
        EffectSpec existing = activeEffects.get(entries.get(row).id());
        if (existing == null) existing = new EffectSpec(DEFAULT_DURATION, 0);
        durationDigits = ticksToDigits(existing.durationTicks());
        durationBase = durationDigits;
        amplifier = Math.max(0, Math.min(3, existing.amplifier()));
    }

    private void deselect() {
        selectedRow = -1;
        durationFocused = false;
        durationDigits = "100";
        durationBase = "100";
        amplifier = 0;
    }

    private void applySelectedEffect() {
        if (selectedRow < 0 || selectedRow >= entries.size()) return;
        int ticks = parseDigitsToTicks(durationDigits);
        if (ticks < 0) ticks = DEFAULT_DURATION;
        activeEffects.put(entries.get(selectedRow).id(), new EffectSpec(ticks, amplifier));
    }

    private void commitDuration() {
        if (!durationFocused) return;
        durationFocused = false;
        if (parseDigitsToTicks(durationDigits) < 0) {
            durationDigits = durationBase;
        } else {
            durationBase = durationDigits;
            applySelectedEffect();
        }
    }

    private static ItemStack buildPotionStack(Map<Identifier, EffectSpec> effects, int type) {
        ItemStack stack = typeStack(type);
        if (effects.isEmpty()) return stack;
        List<MobEffectInstance> list = new ArrayList<>();
        for (Map.Entry<Identifier, EffectSpec> me : effects.entrySet()) {
            MobEffect eff = BuiltInRegistries.MOB_EFFECT.getValue(me.getKey());
            if (eff == null) continue;
            EffectSpec spec = me.getValue();
            list.add(new MobEffectInstance(BuiltInRegistries.MOB_EFFECT.wrapAsHolder(eff), Math.max(20, spec.durationTicks()), Math.max(0, spec.amplifier())));
        }
        stack.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.empty(), list, Optional.empty()));
        return stack;
    }

    private void give() {
        commitDuration();
        if (activeEffects.isEmpty()) return;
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
                ItemStack stack = buildPotionStack(activeEffects, typeIdx);
                int menuSlot = empty < 9 ? 36 + empty : empty;
                mc.gameMode.handleCreativeModeItemAdd(stack, menuSlot);
                mc.player.getInventory().setItem(empty, stack);
                return;
            }
        } else if (mc.player != null && mc.getSingleplayerServer() != null && UtilityEnchantScreen.hasCheatPerm(mc)) {
            ItemStack stack = buildPotionStack(activeEffects, typeIdx);
            java.util.UUID uuid = mc.player.getUUID();
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) return;
                sp.getInventory().add(stack.copy());
                sp.inventoryMenu.broadcastChanges();
            });
            return;
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<Identifier, EffectSpec> me : activeEffects.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            EffectSpec spec = me.getValue();
            sb.append("{id:\"").append(me.getKey()).append("\",amplifier:").append(spec.amplifier()).append(",duration:").append(spec.durationTicks()).append('}');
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
        ItemStack hoveredStack = ItemStack.EMPTY;
        for (int i = 0; i < 9; i++) {
            int sx = ox + INV_X + i * 18;
            int sy = oy + 15;
            UtilityEnchantScreen.drawSlot(g, sx, sy, false);
            if (FAVOURITES[i] != null) {
                ItemStack fav = buildPotionStack(FAVOURITES[i].effects(), FAVOURITES[i].typeIdx());
                FluidStacks.item(g, fav, sx + 1, sy + 1);
                if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) hoveredStack = fav;
            }
        }

        String durLabel = Lang.get("neiaddon.potion_screen.duration_label");
        g.text(font, durLabel, ox + 10 + (44 - font.width(durLabel)) / 2, oy + 40, 0xFF404040, false);
        int dx = ox + 12, dy = oy + 50, dw = 40, dh = 13;
        g.fill(dx, dy, dx + dw, dy + dh, durationFocused ? 0xFFA0A0A0 : 0xFF555555);
        g.fill(dx + 1, dy + 1, dx + dw - 1, dy + dh - 1, 0xFF000000);
        String s = durationDigits;
        String secStr = s.substring(Math.max(0, s.length() - 2));
        String minStr = s.length() < 3 ? "" : s.substring(0, s.length() - 2);
        int dColor = durationFocused ? 0xFFCCCCCC : 0xFF909090;
        int colonX = dx + dw / 2;
        g.text(font, ":", colonX - font.width(":") / 2, dy + 3, dColor, false);
        g.text(font, minStr, colonX - 2 - font.width(minStr), dy + 3, dColor, false);
        g.text(font, secStr, dx + dw - 3 - font.width(secStr), dy + 3, dColor, false);

        String lvlLabel = Lang.get("neiaddon.enchant_screen.level_label");
        g.text(font, lvlLabel, ox + 10 + (44 - font.width(lvlLabel)) / 2, oy + 67, 0xFF404040, false);
        int byLvl = oy + 77;
        boolean hasSel = selectedRow >= 0;
        boolean canDec = hasSel && amplifier > 0;
        boolean canInc = hasSel && amplifier < 3;
        BookmarkPanel.button(g, font, ox + 10, byLvl, 12, 12, "<", canDec && mouseX >= ox + 10 && mouseX < ox + 22 && mouseY >= byLvl && mouseY < byLvl + 12, canDec);
        String rom = UtilityEnchantScreen.roman(amplifier + 1);
        g.text(font, rom, ox + 32 - font.width(rom) / 2, byLvl + 2, 0xFF404040, false);
        BookmarkPanel.button(g, font, ox + 42, byLvl, 12, 12, ">", canInc && mouseX >= ox + 42 && mouseX < ox + 54 && mouseY >= byLvl && mouseY < byLvl + 12, canInc);

        int psx = ox + 23, psy = oy + 92;
        UtilityEnchantScreen.drawSlot(g, psx, psy, false);
        ItemStack preview = buildPotionStack(activeEffects, typeIdx);
        FluidStacks.item(g, preview, psx + 1, psy + 1);
        boolean hoverPreview = mouseX >= psx && mouseX < psx + 18 && mouseY >= psy && mouseY < psy + 18;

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
                EffectSpec spec = activeEffects.get(e.id());
                boolean isSel = selectedRow == i;
                int shade = isSel ? 2 : spec == null ? 1 : 0;
                int rx = lx + 1;
                int bg = shade == 2 ? 0xFFC97CC2 : shade == 0 ? 0xFFA99473 : 0xFF5A4E3C;
                int topBevel = shade == 2 ? 0xFFE6A5E0 : shade == 0 ? 0xFFD6C3A3 : 0xFF756750;
                int botBevel = shade == 2 ? 0xFF7B4376 : shade == 0 ? 0xFF6B593F : 0xFF3B3226;
                g.fill(rx, y, rx + rowW, y + ROW_H, bg);
                g.fill(rx, y, rx + rowW, y + 1, topBevel);
                g.fill(rx, y + ROW_H - 1, rx + rowW, y + ROW_H, botBevel);
                g.blitSprite(GuiPipeline.TEXTURED, Identifier.fromNamespaceAndPath(e.id().getNamespace(), "mob_effect/" + e.id().getPath()), rx + 2, y + 2, 16, 16);
                int rowAmp = spec != null ? spec.amplifier() : 0;
                int rowDur = spec != null ? spec.durationTicks() : DEFAULT_DURATION;
                String nameLine = rowAmp > 0 ? e.name() + " " + UtilityEnchantScreen.roman(rowAmp + 1) : e.name();
                int nameColor = shade == 2 ? 0xFFFFFF80 : shade == 0 ? 0xFF685E4A : 0xFF407F10;
                boolean nameShadow = shade == 2;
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
                int durColor = shade == 2 ? 0xFFCCCCCC : shade == 0 ? 0xFFA0A0A0 : 0xFF808080;
                g.text(font, formatTicks(rowDur), rx + 20, y + 11, durColor, true);
            }
        } finally {
            g.disableScissor();
        }
        int sbx = lx + LIST_W - BAR_W - 1;
        g.fill(sbx, ly + 1, sbx + BAR_W, ly + LIST_H - 1, 0xFF101010);
        if (draggingBar && !Keys.mouseDown(Keys.MOUSE_LEFT)) draggingBar = false;
        int thumbH = thumbH(maxS);
        int thumbY = thumbY(oy, maxS);
        boolean hotBar = draggingBar || (maxS > 0 && mouseX >= sbx && mouseX < sbx + BAR_W && mouseY >= ly + 1 && mouseY < ly + LIST_H - 1);
        g.fill(sbx, thumbY, sbx + BAR_W, thumbY + thumbH, hotBar ? 0xFFA0A0A0 : 0xFF808080);
        g.fill(sbx, thumbY, sbx + BAR_W - 1, thumbY + thumbH - 1, hotBar ? 0xFFE0E0E0 : 0xFFC0C0C0);

        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int sx = ox + INV_X + c * 18;
                int sy = oy + INV_Y + r * 18;
                UtilityEnchantScreen.drawSlot(g, sx, sy, false);
                if (mc.player != null) {
                    ItemStack st = mc.player.getInventory().getItem(9 + r * 9 + c);
                    if (!st.isEmpty()) {
                        FluidStacks.item(g, st, sx + 1, sy + 1);
                        g.itemDecorations(font, st, sx + 1, sy + 1, null);
                        if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) hoveredStack = st;
                    }
                }
            }
        }
        for (int c = 0; c < 9; c++) {
            int sx = ox + INV_X + c * 18;
            int sy = oy + HOTBAR_Y;
            UtilityEnchantScreen.drawSlot(g, sx, sy, false);
            if (mc.player != null) {
                ItemStack st = mc.player.getInventory().getItem(c);
                if (!st.isEmpty()) {
                    FluidStacks.item(g, st, sx + 1, sy + 1);
                    g.itemDecorations(font, st, sx + 1, sy + 1, null);
                    if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) hoveredStack = st;
                }
            }
        }
        if (hoverPreview) {
            List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(mc, preview));
            lines.add(Lang.text("neiaddon.potion_screen.give").withStyle(net.minecraft.ChatFormatting.GRAY));
            lines.add(Lang.text("neiaddon.potion_screen.cycle_type").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            List<net.minecraft.util.FormattedCharSequence> seq = new ArrayList<>(lines.size());
            for (Component line : lines) seq.add(line.getVisualOrderText());
            g.setTooltipForNextFrame(font, seq, mouseX, mouseY);
        } else {
            UtilityEnchantScreen.drawItemTooltip(g, font, hoveredStack, mouseX, mouseY);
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

        boolean inDur = mx >= ox + 12 && mx < ox + 52 && my >= oy + 50 && my < oy + 63;
        if (!inDur && s.durationFocused) s.commitDuration();

        if (my >= oy + 15 && my < oy + 33 && mx >= ox + INV_X && mx < ox + INV_X + 9 * 18) {
            int idx = (int) ((mx - (ox + INV_X)) / 18);
            if (idx >= 0 && idx < 9) {
                ConfigButton.clickSound();
                if (event.getButton() == 1) {
                    FAVOURITES[idx] = null;
                } else if (FAVOURITES[idx] != null) {
                    s.activeEffects.clear();
                    s.activeEffects.putAll(FAVOURITES[idx].effects());
                    s.typeIdx = FAVOURITES[idx].typeIdx();
                    s.selectFirstActive();
                } else if (!s.activeEffects.isEmpty()) {
                    FAVOURITES[idx] = new SavedPotion(new LinkedHashMap<>(s.activeEffects), s.typeIdx);
                }
            }
            return;
        }

        if (inDur) {
            if (s.selectedRow >= 0) {
                ConfigButton.clickSound();
                if (!s.durationFocused) {
                    s.durationBase = s.durationDigits;
                    s.durationFocused = true;
                }
            }
            return;
        }

        int byLvl = oy + 77;
        if (my >= byLvl && my < byLvl + 12 && s.selectedRow >= 0) {
            if (mx >= ox + 10 && mx < ox + 22 && s.amplifier > 0) {
                ConfigButton.clickSound();
                s.amplifier--;
                s.applySelectedEffect();
                return;
            }
            if (mx >= ox + 42 && mx < ox + 54 && s.amplifier < 3) {
                ConfigButton.clickSound();
                s.amplifier++;
                s.applySelectedEffect();
                return;
            }
        }

        if (mx >= ox + 23 && mx < ox + 41 && my >= oy + 92 && my < oy + 110) {
            ConfigButton.clickSound();
            if (event.getButton() == 1) {
                s.typeIdx = (s.typeIdx + 1) % TYPE_ITEMS.length;
            } else {
                s.give();
            }
            return;
        }

        int lx = ox + LIST_X + 1;
        int ly = oy + LIST_Y + 1;
        int rowW = LIST_W - BAR_W - 2;
        int sbx = ox + LIST_X + LIST_W - BAR_W - 1;
        if (event.getButton() == 0 && mx >= sbx && mx < sbx + BAR_W && my >= ly && my < ly + LIST_H - 2) {
            int maxS = s.maxScroll();
            if (maxS > 0) {
                int ty = s.thumbY(oy, maxS);
                int th = s.thumbH(maxS);
                s.dragGrab = my >= ty && my < ty + th ? my - ty : th / 2.0;
                s.draggingBar = true;
                s.dragTo(my);
            }
            return;
        }
        if (mx >= lx && mx < lx + rowW && my >= ly && my < ly + LIST_H - 2) {
            int idx = (int) ((my - ly + s.scroll) / ROW_H);
            if (idx >= 0 && idx < s.entries.size()) {
                ConfigButton.clickSound();
                if (event.getButton() == 1) {
                    s.activeEffects.remove(s.entries.get(idx).id());
                    if (s.selectedRow == idx) s.deselect();
                } else {
                    s.selectRow(idx);
                    s.applySelectedEffect();
                }
            }
            return;
        }

        // Clicking an existing potion in player inventory loads its type and per-effect durations/levels
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int clickedSlot = -1;
        for (int r = 0; r < 3 && clickedSlot < 0; r++) {
            for (int c = 0; c < 9; c++) {
                int sx = ox + INV_X + c * 18;
                int sy = oy + INV_Y + r * 18;
                if (mx >= sx && mx < sx + 18 && my >= sy && my < sy + 18) {
                    clickedSlot = 9 + r * 9 + c;
                    break;
                }
            }
        }
        if (clickedSlot < 0) {
            for (int c = 0; c < 9; c++) {
                int sx = ox + INV_X + c * 18;
                int sy = oy + HOTBAR_Y;
                if (mx >= sx && mx < sx + 18 && my >= sy && my < sy + 18) {
                    clickedSlot = c;
                    break;
                }
            }
        }
        if (clickedSlot >= 0) {
            ItemStack clicked = mc.player.getInventory().getItem(clickedSlot);
            if (clicked.is(Items.POTION) || clicked.is(Items.SPLASH_POTION) || clicked.is(Items.LINGERING_POTION)) {
                ConfigButton.clickSound();
                s.loadFromPotion(clicked);
            }
        }
    }

    private void selectFirstActive() {
        if (activeEffects.isEmpty()) {
            deselect();
            return;
        }
        Identifier firstId = activeEffects.keySet().iterator().next();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(firstId)) {
                selectRow(i);
                return;
            }
        }
        deselect();
    }

    private void loadFromPotion(ItemStack stack) {
        typeIdx = stack.is(Items.LINGERING_POTION) ? 2 : stack.is(Items.SPLASH_POTION) ? 1 : 0;
        activeEffects.clear();
        List<MobEffectInstance> insts = new ArrayList<>();
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents != null) contents.getAllEffects().forEach(insts::add);
        for (var inst : insts) {
            Identifier id = BuiltInRegistries.MOB_EFFECT.getKey(inst.getEffect().value());
            if (id != null) {
                activeEffects.put(id, new EffectSpec(Math.max(20, inst.getDuration()), Math.max(0, Math.min(3, inst.getAmplifier()))));
            }
        }
        selectFirstActive();
    }

    private int thumbH(int maxS) {
        int trackH = LIST_H - 2;
        return maxS <= 0 ? trackH : Math.max(8, trackH * trackH / (trackH + maxS));
    }

    private int thumbY(int oy, int maxS) {
        int trackH = LIST_H - 2;
        int th = thumbH(maxS);
        return oy + LIST_Y + 1 + (maxS <= 0 ? 0 : (trackH - th) * scroll / maxS);
    }

    private void dragTo(double my) {
        int maxS = maxScroll();
        int span = (LIST_H - 2) - thumbH(maxS);
        if (maxS <= 0 || span <= 0) {
            scroll = 0;
            return;
        }
        double frac = Math.max(0.0, Math.min(1.0, (my - dragGrab - (py() + LIST_Y + 1)) / span));
        scroll = Math.max(0, Math.min(maxS, (int) Math.round(frac * maxS)));
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (!(event.getScreen() instanceof UtilityPotionScreen s) || !s.draggingBar) return;
        event.setCanceled(true);
        s.dragTo(event.getMouseY());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!(event.getScreen() instanceof UtilityPotionScreen s)) return;
        s.draggingBar = false;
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
        int code = event.getKeyCode();
        if (s.durationFocused) {
            event.setCanceled(true);
            if (code == Keys.ENTER || code == Keys.KP_ENTER || code == Keys.ESCAPE) {
                s.commitDuration();
            } else if (code == Keys.BACKSPACE) {
                if (!s.durationDigits.isEmpty()) s.durationDigits = s.durationDigits.substring(0, s.durationDigits.length() - 1);
            }
            return;
        }
        if (code == Keys.ESCAPE) {
            McCompat.setScreen(s.parent);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onCharTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (!(event.getScreen() instanceof UtilityPotionScreen s) || !s.durationFocused) return;
        event.setCanceled(true);
        int c = event.getCodePoint();
        if (c >= '0' && c <= '9' && s.durationDigits.length() < 4) {
            s.durationDigits = s.durationDigits + (char) c;
        }
    }
}
