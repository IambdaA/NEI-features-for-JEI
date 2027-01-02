package neiaddon;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;

/**
 * GTNH NEI-style Enchanting container panel: top-left level selector, recessed item slot, and Locked/Unlocked button;
 * top-right parchment-tan scrollable enchantment list with Roman numeral levels; bottom 3x9 + 1x9 player inventory.
 */
public final class UtilityEnchantScreen extends Screen {

    private static final int PANEL_W = 176;
    private static final int PANEL_H = 166;
    private static final int LIST_X = 60;
    private static final int LIST_Y = 14;
    private static final int LIST_W = 109;
    private static final int LIST_H = 64;
    private static final int ROW_H = 21;
    private static final int BAR_W = 6;
    private static final int INV_X = 7;
    private static final int INV_Y = 84;
    private static final int HOTBAR_Y = 142;

    private final Screen parent;
    private int selectedSlot;
    private int level = 5;
    private boolean unlocked;
    private int scroll;
    private boolean draggingBar;
    private double dragGrab;
    private List<Entry> entries = List.of();

    private record Entry(Identifier id, String name, Holder<Enchantment> enchantment) {}

    private UtilityEnchantScreen(Screen parent) {
        super(Lang.text("neiaddon.enchant_screen.title"));
        this.parent = parent;
        Minecraft mc = Minecraft.getInstance();
        this.selectedSlot = mc.player != null ? mc.player.getInventory().getSelectedSlot() : 0;
        rebuildEntries();
    }

    static void open(Screen parent) {
        McCompat.setScreen(new UtilityEnchantScreen(parent));
    }

    static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> Integer.toString(n);
        };
    }

    static void drawPanel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 3, y + h - 2, 0xFFFFFFFF);
        g.fill(x + 2, y + h - 3, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 2, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + 1, y + h - 3, x + 3, y + h - 1, 0xFFC6C6C6);
        g.fill(x + w - 3, y + 1, x + w - 1, y + 3, 0xFFC6C6C6);
    }

    static void drawSlot(GuiGraphicsExtractor g, int x, int y, boolean selected) {
        g.fill(x, y, x + 18, y + 18, selected ? 0xFF55FF55 : 0xFF373737);
        g.fill(x + 1, y + 1, x + 18, y + 18, selected ? 0xFF55FF55 : 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
    }

    private void rebuildEntries() {
        List<Entry> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            var reg = mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            for (var ref : reg.listElements().toList()) {
                Identifier id = ref.key().identifier();
                String name = Lang.get("enchantment." + id.getNamespace() + "." + id.getPath());
                out.add(new Entry(id, name, ref));
            }
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        this.entries = out;
    }

    private boolean canList(Entry e, ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (unlocked) return true;
        if (levelOf(e, stack) > 0) return true;
        if (stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)) return true;
        return e.enchantment().value().canEnchant(stack);
    }

    private boolean conflicts(Entry e, ItemStack stack) {
        if (unlocked || stack.isEmpty() || levelOf(e, stack) > 0) return false;
        ItemEnchantments existing = stack.getOrDefault(enchComponent(stack), ItemEnchantments.EMPTY);
        for (Holder<Enchantment> other : existing.keySet()) {
            if (!Enchantment.areCompatible(e.enchantment(), other)) return true;
        }
        return false;
    }

    private static net.minecraft.core.component.DataComponentType<ItemEnchantments> enchComponent(ItemStack stack) {
        return stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK) ? DataComponents.STORED_ENCHANTMENTS : DataComponents.ENCHANTMENTS;
    }

    private static int levelOf(Entry e, ItemStack stack) {
        if (stack.isEmpty()) return 0;
        return stack.getOrDefault(enchComponent(stack), ItemEnchantments.EMPTY).getLevel(e.enchantment());
    }

    private static ItemStack toggleEnchantment(ItemStack stack, Entry e, int lvl) {
        ItemStack copy = stack.copy();
        var comp = enchComponent(copy);
        ItemEnchantments.Mutable mut = new ItemEnchantments.Mutable(copy.getOrDefault(comp, ItemEnchantments.EMPTY));
        if (mut.getLevel(e.enchantment()) > 0) mut.set(e.enchantment(), 0);
        else mut.set(e.enchantment(), lvl);
        copy.set(comp, mut.toImmutable());
        return copy;
    }

    static boolean hasCheatPerm(Minecraft mc) {
        if (mc.player == null) return false;
        return mc.player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    static void drawItemTooltip(GuiGraphicsExtractor g, Font font, ItemStack stack, int mx, int my) {
        if (stack.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        List<Component> lines = Screen.getTooltipFromItem(mc, stack);
        if (lines.isEmpty()) return;
        List<net.minecraft.util.FormattedCharSequence> seq = new ArrayList<>(lines.size());
        for (Component line : lines) seq.add(line.getVisualOrderText());
        g.setTooltipForNextFrame(font, seq, mx, my);
    }

    private void apply(Entry e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ItemStack stack = mc.player.getInventory().getItem(selectedSlot);
        if (stack.isEmpty()) return;
        if (mc.player.isCreative() && mc.gameMode != null) {
            ItemStack copy = toggleEnchantment(stack, e, level);
            int menuSlot = selectedSlot < 9 ? 36 + selectedSlot : selectedSlot;
            mc.gameMode.handleCreativeModeItemAdd(copy, menuSlot);
            mc.player.getInventory().setItem(selectedSlot, copy);
        } else if (mc.getSingleplayerServer() != null && hasCheatPerm(mc)) {
            int slot = selectedSlot;
            int lvl = level;
            java.util.UUID uuid = mc.player.getUUID();
            ItemStack clientCopy = toggleEnchantment(stack, e, lvl);
            mc.player.getInventory().setItem(slot, clientCopy);
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) return;
                ItemStack srvStack = sp.getInventory().getItem(slot);
                if (srvStack.isEmpty()) return;
                var reg = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                var srvHolder = reg.get(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT, e.id())).orElse(null);
                if (srvHolder == null) return;
                Entry srvEntry = new Entry(e.id(), e.name(), srvHolder);
                sp.getInventory().setItem(slot, toggleEnchantment(srvStack, srvEntry, lvl));
                sp.inventoryMenu.broadcastChanges();
            });
        } else {
            // the command refuses a level above the enchantment's own maximum
            int max = e.enchantment().value().getMaxLevel();
            commandEnchant(selectedSlot, e.id().toString(), Math.min(level, max));
        }
    }

    /**
     * Enchants the item of an inventory slot through {@code /enchant}, for a server this side cannot write to. The command
     * only reaches the held item: a hotbar slot is selected for it, an item of the inventory rows is swapped into the held
     * slot and back again. The server handles the swap, the command and the swap back in the order they are sent.
     */
    static void commandEnchant(int slot, String enchantment, int level) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null || mc.getConnection() == null) return;
        String command = "enchant @s " + enchantment + " " + level;
        if (slot < 9) {
            mc.player.getInventory().setSelectedSlot(slot);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
            UtilityCommands.run(command);
            return;
        }
        // no right to use the command: nothing is moved for it
        if (!hasCheatPerm(mc)) return;
        AbstractContainerMenu menu = mc.player.containerMenu;
        int index = -1;
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (s.container == mc.player.getInventory() && s.getContainerSlot() == slot) index = i;
        }
        if (index < 0) return;
        int held = mc.player.getInventory().getSelectedSlot();
        ItemStack wanted = mc.player.getInventory().getItem(slot).copy();
        ItemStack before = mc.player.getInventory().getItem(held).copy();
        mc.gameMode.handleContainerInput(menu.containerId, index, held, ContainerInput.SWAP, mc.player);
        // a menu that refused the swap moved nothing: the command would hit whatever is held
        boolean swapped = ItemStack.matches(mc.player.getInventory().getItem(held), wanted);
        if (swapped) UtilityCommands.run(command);
        if (swapped || !ItemStack.matches(mc.player.getInventory().getItem(held), before)) {
            mc.gameMode.handleContainerInput(menu.containerId, index, held, ContainerInput.SWAP, mc.player);
        }
    }

    private int px() {
        return (width - PANEL_W) / 2;
    }

    private int py() {
        return (height - PANEL_H) / 2;
    }

    private int maxScroll(List<Entry> visible) {
        return Math.max(0, visible.size() * ROW_H - (LIST_H - 2));
    }

    private List<Entry> visibleEntries() {
        Minecraft mc = Minecraft.getInstance();
        ItemStack stack = mc.player != null ? mc.player.getInventory().getItem(selectedSlot) : ItemStack.EMPTY;
        if (unlocked || stack.isEmpty()) return entries;
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (canList(e, stack)) out.add(e);
        }
        return out;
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
        drawPanel(g, ox, oy, PANEL_W, PANEL_H);

        String head = Lang.get("neiaddon.enchant_screen.short_title");
        g.text(font, head, ox + 12 + (40 - font.width(head)) / 2, oy + 6, 0xFF404040, false);
        String lvlLabel = Lang.get("neiaddon.enchant_screen.level_label");
        g.text(font, lvlLabel, ox + 12 + (40 - font.width(lvlLabel)) / 2, oy + 19, 0xFF404040, false);

        int bxL = ox + 10, bxR = ox + 42, byLvl = oy + 30;
        boolean canDec = level > 1, canInc = level < 10;
        BookmarkPanel.button(g, font, bxL, byLvl, 12, 12, "<", canDec && mouseX >= bxL && mouseX < bxL + 12 && mouseY >= byLvl && mouseY < byLvl + 12, canDec);
        String num = Integer.toString(level);
        g.text(font, num, ox + 32 - font.width(num) / 2, byLvl + 2, 0xFF404040, false);
        BookmarkPanel.button(g, font, bxR, byLvl, 12, 12, ">", canInc && mouseX >= bxR && mouseX < bxR + 12 && mouseY >= byLvl && mouseY < byLvl + 12, canInc);

        drawSlot(g, ox + 23, oy + 45, false);
        if (mc.player != null) {
            ItemStack sel = mc.player.getInventory().getItem(selectedSlot);
            if (!sel.isEmpty()) FluidStacks.item(g, sel, ox + 24, oy + 46);
        }

        int lockX = ox + 8, lockY = oy + 65, lockW = 48, lockH = 14;
        String lockText = Lang.get(unlocked ? "neiaddon.enchant_screen.unlocked" : "neiaddon.enchant_screen.locked");
        BookmarkPanel.button(g, font, lockX, lockY, lockW, lockH, lockText,
            mouseX >= lockX && mouseX < lockX + lockW && mouseY >= lockY && mouseY < lockY + lockH);

        int lx = ox + LIST_X, ly = oy + LIST_Y;
        g.fill(lx, ly, lx + LIST_W, ly + LIST_H, 0xFF000000);
        g.fill(lx + 1, ly + 1, lx + LIST_W - 1, ly + LIST_H - 1, 0xFF202020);
        List<Entry> vis = visibleEntries();
        ItemStack selStack = mc.player != null ? mc.player.getInventory().getItem(selectedSlot) : ItemStack.EMPTY;
        int maxS = maxScroll(vis);
        scroll = Math.max(0, Math.min(scroll, maxS));
        int rowW = LIST_W - BAR_W - 2;
        g.enableScissor(lx + 1, ly + 1, lx + 1 + rowW, ly + LIST_H - 1);
        try {
            for (int i = 0; i < vis.size(); i++) {
                int y = ly + 1 + i * ROW_H - scroll;
                if (y + ROW_H <= ly + 1 || y >= ly + LIST_H - 1) continue;
                Entry e = vis.get(i);
                int existingLvl = levelOf(e, selStack);
                boolean active = existingLvl > 0;
                boolean disabled = !active && conflicts(e, selStack);
                boolean hover = !disabled && mouseX >= lx + 1 && mouseX < lx + 1 + rowW && mouseY >= y && mouseY < y + ROW_H
                    && mouseY >= ly + 1 && mouseY < ly + LIST_H - 1;
                int rx = lx + 1;
                int bg = active ? 0xFFC97CC2 : disabled ? 0xFF5A4E3C : hover ? 0xFFC2AB82 : 0xFFA99473;
                int topBevel = active ? 0xFFE6A5E0 : disabled ? 0xFF756750 : 0xFFD6C3A3;
                int botBevel = active ? 0xFF7B4376 : disabled ? 0xFF3B3226 : 0xFF6B593F;
                g.fill(rx, y, rx + rowW, y + ROW_H, bg);
                g.fill(rx, y, rx + rowW, y + 1, topBevel);
                g.fill(rx, y + ROW_H - 1, rx + rowW, y + ROW_H, botBevel);
                String label = e.name() + " " + roman(active ? existingLvl : level);
                int tw = font.width(label);
                float maxW = rowW - 6f;
                int color = active || hover ? 0xFFFFFF80 : disabled ? 0xFF407F10 : 0xFF685E4A;
                boolean shadow = active;
                if (tw > maxW && tw > 0) {
                    float scale = maxW / tw;
                    Pose p = Pose.of(g);
                    p.pushMatrix();
                    p.translate(rx + 3, y + (ROW_H - 8 * scale) / 2f);
                    p.scale(scale, scale);
                    g.text(font, label, 0, 0, color, shadow);
                    p.popMatrix();
                } else {
                    g.text(font, label, rx + 3, y + (ROW_H - 8) / 2, color, shadow);
                }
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

        ItemStack hoveredStack = ItemStack.EMPTY;
        if (!selStack.isEmpty() && mouseX >= ox + 23 && mouseX < ox + 41 && mouseY >= oy + 45 && mouseY < oy + 63) {
            hoveredStack = selStack;
        }

        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int slotIdx = 9 + r * 9 + c;
                int sx = ox + INV_X + c * 18;
                int sy = oy + INV_Y + r * 18;
                drawSlot(g, sx, sy, slotIdx == selectedSlot);
                if (mc.player != null) {
                    ItemStack s = mc.player.getInventory().getItem(slotIdx);
                    if (!s.isEmpty()) {
                        FluidStacks.item(g, s, sx + 1, sy + 1);
                        g.itemDecorations(font, s, sx + 1, sy + 1, null);
                        if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) hoveredStack = s;
                    }
                }
            }
        }
        for (int c = 0; c < 9; c++) {
            int sx = ox + INV_X + c * 18;
            int sy = oy + HOTBAR_Y;
            drawSlot(g, sx, sy, c == selectedSlot);
            if (mc.player != null) {
                ItemStack s = mc.player.getInventory().getItem(c);
                if (!s.isEmpty()) {
                    FluidStacks.item(g, s, sx + 1, sy + 1);
                    g.itemDecorations(font, s, sx + 1, sy + 1, null);
                    if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) hoveredStack = s;
                }
            }
        }
        drawItemTooltip(g, font, hoveredStack, mouseX, mouseY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof UtilityEnchantScreen s) || event.getButton() != 0) return;
        double mx = event.getMouseX();
        double my = event.getMouseY();
        int ox = s.px();
        int oy = s.py();
        event.setCanceled(true);

        int byLvl = oy + 30;
        if (my >= byLvl && my < byLvl + 12) {
            if (mx >= ox + 10 && mx < ox + 22) {
                ConfigButton.clickSound();
                s.level = Math.max(1, s.level - 1);
                return;
            }
            if (mx >= ox + 42 && mx < ox + 54) {
                ConfigButton.clickSound();
                s.level = Math.min(10, s.level + 1);
                return;
            }
        }

        if (mx >= ox + 8 && mx < ox + 56 && my >= oy + 65 && my < oy + 79) {
            ConfigButton.clickSound();
            s.unlocked = !s.unlocked;
            s.scroll = 0;
            return;
        }

        int lx = ox + LIST_X + 1;
        int ly = oy + LIST_Y + 1;
        int rowW = LIST_W - BAR_W - 2;
        int sbx = ox + LIST_X + LIST_W - BAR_W - 1;
        if (mx >= sbx && mx < sbx + BAR_W && my >= ly && my < ly + LIST_H - 2) {
            int maxS = s.maxScroll(s.visibleEntries());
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
            List<Entry> vis = s.visibleEntries();
            if (idx >= 0 && idx < vis.size()) {
                Entry clicked = vis.get(idx);
                Minecraft mc = Minecraft.getInstance();
                ItemStack selStack = mc.player != null ? mc.player.getInventory().getItem(s.selectedSlot) : ItemStack.EMPTY;
                if (s.conflicts(clicked, selStack)) return;
                ConfigButton.clickSound();
                s.apply(clicked);
            }
            return;
        }

        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                int sx = ox + INV_X + c * 18;
                int sy = oy + INV_Y + r * 18;
                if (mx >= sx && mx < sx + 18 && my >= sy && my < sy + 18) {
                    ConfigButton.clickSound();
                    s.selectedSlot = 9 + r * 9 + c;
                    s.scroll = 0;
                    return;
                }
            }
        }
        for (int c = 0; c < 9; c++) {
            int sx = ox + INV_X + c * 18;
            int sy = oy + HOTBAR_Y;
            if (mx >= sx && mx < sx + 18 && my >= sy && my < sy + 18) {
                ConfigButton.clickSound();
                s.selectedSlot = c;
                s.scroll = 0;
                return;
            }
        }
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
        int maxS = maxScroll(visibleEntries());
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
        if (!(event.getScreen() instanceof UtilityEnchantScreen s) || !s.draggingBar) return;
        event.setCanceled(true);
        s.dragTo(event.getMouseY());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!(event.getScreen() instanceof UtilityEnchantScreen s)) return;
        s.draggingBar = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!(event.getScreen() instanceof UtilityEnchantScreen s)) return;
        s.scroll = Math.max(0, Math.min(s.scroll - (int) (event.getScrollDeltaY() * ROW_H), s.maxScroll(s.visibleEntries())));
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!(event.getScreen() instanceof UtilityEnchantScreen s)) return;
        if (event.getKeyCode() == Keys.ESCAPE) {
            McCompat.setScreen(s.parent);
            event.setCanceled(true);
        }
    }
}
