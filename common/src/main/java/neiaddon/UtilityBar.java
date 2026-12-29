package neiaddon;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import neiaddon.event.ClientTickEvent;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;
import neiaddon.platform.ClientPlatform;

/**
 * NEI's utility buttons: a row of icon buttons above the bookmark panel (time of day, rain, heal, delete, magnet,
 * game mode, enchanting, potions). They show in Utility Mode (the ones picked in the settings) and in Cheat Mode (all
 * of them), never in Recipe Mode. Each one uses vanilla commands or client-side screens so it works without a server mod.
 *
 * <p>
 * Ported from GTNH NotEnoughItems (LGPL-3.0-or-later); the icons are NEI's {@code nei_sprites.png}.
 */
final class UtilityBar {

    /** NEI's sprite sheet: 12 x 12 icons drawn from a 2x texture, so 24 x 24 pixels each. */
    private static final Identifier SPRITES = Identifier.fromNamespaceAndPath(NeiAddon.MODID, "textures/nei_sprites.png");
    private static final int SHEET = 512;
    private static final int ICON = 24;
    private static final int W = 18;
    private static final int H = 18;
    private static final int GAP = 2;

    enum Kind {

        DELETE(288, 24),
        RAIN(240, 24),
        GAMEMODE(264, 24),
        MAGNET(360, 48),
        DAWN(264, 48),
        NOON(240, 48),
        DUSK(288, 48),
        MIDNIGHT(312, 48),
        HEAL(336, 48),
        ENCHANT(-1, -1),
        POTION(-1, -1);

        final int u;
        final int v;

        Kind(int u, int v) {
            this.u = u;
            this.v = v;
        }
    }

    /** The game mode icons: creative C and adventure A. */
    static final int[] CREATIVE_ICON = { 264, 24 };
    static final int[] ADVENTURE_ICON = { 336, 24 };
    private static final int[] MAGNET_ON_ICON = { 360, 72 };

    private record Button(Kind kind, int x, int y) {}

    private static final List<Button> buttons = new ArrayList<>();
    private static boolean deleteMode;
    private static boolean magnetMode;
    private static int magnetTicks;
    private static Screen lastScreen;

    private UtilityBar() {}

    static void clearScreenCache() {
        lastScreen = null;
        deleteMode = false;
    }

    private static boolean wanted(Kind kind) {
        int mode = AddonConfig.CHEAT_MODE.get();
        if (mode == 0) return false;
        boolean all = mode == 2;
        return switch (kind) {
            case RAIN -> all || AddonConfig.UTIL_RAIN.get();
            case HEAL -> all || AddonConfig.UTIL_HEAL.get();
            case DELETE -> all || AddonConfig.UTIL_DELETE.get();
            case MAGNET -> all || AddonConfig.UTIL_MAGNET.get();
            case ENCHANT -> all || AddonConfig.UTIL_ENCHANT.get();
            case POTION -> all || AddonConfig.UTIL_POTION.get();
            case GAMEMODE -> (all || AddonConfig.UTIL_GAMEMODE.get()) && cycle().size() > 1;
            default -> all || AddonConfig.UTIL_TIME.get();
        };
    }

    /** Bottom edge (y + height) of any utility bar button overlapping horizontal range [x, x + w), or 0. */
    static int bottomUnder(int x, int w) {
        int bottom = 0;
        for (Button b : buttons) {
            if (b.x() < x + w && x < b.x() + W) {
                bottom = Math.max(bottom, b.y() + H + 2);
            }
        }
        return bottom;
    }

    /** Lays the buttons out in rows inside {@code width} pixels from (x, y). Returns the height they take, 0 for none. */
    static int layout(int x, int y, int width) {
        buttons.clear();
        int perRow = (width + GAP) / (W + GAP);
        if (perRow < 1) return 0;
        int n = 0;
        for (Kind kind : Kind.values()) {
            if (!wanted(kind)) continue;
            buttons.add(new Button(kind, x + (n % perRow) * (W + GAP), y + (n / perRow) * (H + GAP)));
            n++;
        }
        return n == 0 ? 0 : ((n - 1) / perRow + 1) * (H + GAP);
    }

    // ---------------------------------------------------------------- game mode

    private static String current() {
        Player player = Minecraft.getInstance().player;
        if (player == null) return "survival";
        if (player.isCreative()) return "creative";
        if (player.isSpectator()) return "spectator";
        return player.getAbilities().mayBuild ? "survival" : "adventure";
    }

    /** The game modes the button goes through: survival, then the ones picked in the settings. */
    private static List<String> cycle() {
        List<String> modes = new ArrayList<>();
        modes.add("survival");
        if (AddonConfig.GM_CREATIVE.get()) modes.add("creative");
        if (AddonConfig.GM_ADVENTURE.get()) modes.add("adventure");
        return modes;
    }

    private static String next() {
        List<String> modes = cycle();
        return modes.get((modes.indexOf(current()) + 1) % modes.size());
    }

    // ---------------------------------------------------------------- state and actions

    private static boolean raining() {
        return Minecraft.getInstance().level != null && Minecraft.getInstance().level.isRaining();
    }

    /** NEI draws a button of an active state (raining, delete, magnet, not in survival) like a hovered one. */
    private static boolean active(Kind kind) {
        return switch (kind) {
            case RAIN -> raining();
            case DELETE -> deleteMode;
            case MAGNET -> magnetMode;
            case GAMEMODE -> !current().equals("survival");
            default -> false;
        };
    }

    private static void press(Screen screen, Kind kind, int button) {
        switch (kind) {
            case RAIN -> UtilityCommands.run(raining() ? "weather clear" : "weather rain");
            case GAMEMODE -> UtilityCommands.run("gamemode " + next());
            case DELETE -> {
                Minecraft mc = Minecraft.getInstance();
                AbstractContainerMenu menu = screen instanceof AbstractContainerScreen<?> c ? c.getMenu()
                    : mc.player != null ? mc.player.containerMenu : null;
                if (menu != null && !menu.getCarried().isEmpty()) {
                    ItemStack carried = menu.getCarried();
                    if (McCompat.shift()) {
                        String id = BuiltInRegistries.ITEM.getKey(carried.getItem()).toString();
                        HeldItemDelete.deleteHeld(screen, menu, 0);
                        UtilityCommands.run("clear @s " + id);
                    } else {
                        HeldItemDelete.deleteHeld(screen, menu, button == 1 ? 1 : 0);
                    }
                } else if (McCompat.shift()) {
                    UtilityCommands.run("clear @s");
                } else if (button == 0 && !(screen instanceof CreativeModeInventoryScreen)) {
                    deleteMode = !deleteMode;
                }
            }
            case MAGNET -> {
                magnetMode = !magnetMode;
                magnetTicks = 0;
            }
            case DAWN -> UtilityCommands.run("time set 0");
            case NOON -> UtilityCommands.run("time set 6000");
            case DUSK -> UtilityCommands.run("time set 12000");
            case MIDNIGHT -> UtilityCommands.run("time set 18000");
            case HEAL -> {
                UtilityCommands.run("effect give @s minecraft:instant_health 1 10 true");
                UtilityCommands.run("effect give @s minecraft:saturation 1 10 true");
            }
            case ENCHANT -> UtilityEnchantScreen.open(screen);
            case POTION -> UtilityPotionScreen.open(screen);
        }
    }

    private static String slotName(Player player, Slot slot) {
        if (slot.container != player.getInventory()) return null;
        int i = slot.getContainerSlot();
        if (i >= 0 && i < 9) return "hotbar." + i;
        if (i >= 9 && i < 36) return "inventory." + (i - 9);
        if (i == 36) return "armor.feet";
        if (i == 37) return "armor.legs";
        if (i == 38) return "armor.chest";
        if (i == 39) return "armor.head";
        if (i == 40) return "weapon.offhand";
        return null;
    }

    /** A game mode's name as a player reads it ({@code mode} is the command's word). */
    private static String modeName(String mode) {
        String k = "neiaddon.utilitybar.mode_" + mode;
        return Lang.get(k);
    }

    private static List<String> tip(Kind kind) {
        return switch (kind) {
            case RAIN -> List.of(Lang.get(raining() ? "neiaddon.utilitybar.rain_off" : "neiaddon.utilitybar.rain_on"));
            case GAMEMODE -> List.of(Lang.get("neiaddon.utilitybar.gamemode_current", modeName(current())),
                "§7" + Lang.get("neiaddon.utilitybar.gamemode_next", modeName(next())));
            case DELETE -> {
                Minecraft mc = Minecraft.getInstance();
                Screen s = McCompat.screen();
                AbstractContainerMenu menu = s instanceof AbstractContainerScreen<?> c ? c.getMenu()
                    : mc.player != null ? mc.player.containerMenu : null;
                if (menu != null && !menu.getCarried().isEmpty()) {
                    String name = menu.getCarried().getHoverName().getString();
                    yield List.of(Lang.get(McCompat.shift() ? "neiaddon.utilitybar.delete_all_item" : "neiaddon.utilitybar.delete_item", name));
                }
                if (McCompat.shift()) yield List.of(Lang.get("neiaddon.utilitybar.delete_clear_all"));
                yield List.of(Lang.get(deleteMode ? "neiaddon.utilitybar.delete_on" : "neiaddon.utilitybar.delete_off"),
                    "§7" + Lang.get("neiaddon.utilitybar.delete_hint"));
            }
            case MAGNET -> List.of(Lang.get(magnetMode ? "neiaddon.utilitybar.magnet_on" : "neiaddon.utilitybar.magnet_off"));
            case DAWN -> List.of(Lang.get("neiaddon.utilitybar.time_dawn"));
            case NOON -> List.of(Lang.get("neiaddon.utilitybar.time_noon"));
            case DUSK -> List.of(Lang.get("neiaddon.utilitybar.time_dusk"));
            case MIDNIGHT -> List.of(Lang.get("neiaddon.utilitybar.time_midnight"));
            case HEAL -> List.of(Lang.get("neiaddon.utilitybar.heal"));
            case ENCHANT -> List.of(Lang.get("neiaddon.utilitybar.enchant"));
            case POTION -> List.of(Lang.get("neiaddon.utilitybar.potion"));
        };
    }

    private static int[] iconOf(Kind kind) {
        if (kind == Kind.GAMEMODE) {
            String shown = current().equals("survival") ? next() : current();
            return shown.equals("adventure") ? ADVENTURE_ICON : CREATIVE_ICON;
        }
        if (kind == Kind.MAGNET && magnetMode) return MAGNET_ON_ICON;
        return new int[] { kind.u, kind.v };
    }

    // ---------------------------------------------------------------- events

    private static Button at(double mx, double my) {
        for (Button b : buttons) {
            if (mx >= b.x() && mx < b.x() + W && my >= b.y() && my < b.y() + H) return b;
        }
        return null;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Screen currentScreen = McCompat.screen();
        if (currentScreen != lastScreen) {
            lastScreen = currentScreen;
            deleteMode = false;
        }
        if (currentScreen instanceof CreativeModeInventoryScreen) deleteMode = false;
        if (AddonConfig.CHEAT_MODE.get() == 0 || mc.player == null || mc.level == null) {
            deleteMode = false;
            magnetMode = false;
            return;
        }
        if (!magnetMode || mc.isPaused()) return;
        magnetTicks++;
        if (magnetTicks < 10) return;
        magnetTicks = 0;
        // without the right to use /tp every try is an error in chat, and after about ten seconds a kick for spam
        if (!mc.player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
            magnetMode = false;
            return;
        }
        boolean hasNearby = false;
        for (ItemEntity item : mc.level.getEntitiesOfClass(ItemEntity.class, mc.player.getBoundingBox().inflate(16.0, 8.0, 16.0))) {
            // the same range as the command's selector: the box reaches further in its corners
            double d = item.distanceToSqr(mc.player);
            if (d >= 2.25 && d <= 256.0) {
                hasNearby = true;
                break;
            }
        }
        if (hasNearby) {
            UtilityCommands.run("tp @e[type=minecraft:item,distance=1.5..16] @s");
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onForeground(ScreenEvent.Render.Foreground event) {
        Screen screen = event.getScreen();
        if (!BookmarkPanel.supports(screen)) return;
        BookmarkPanel.layout(screen);
        if (buttons.isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        GuiGraphicsExtractor g = event.getGuiGraphics();
        Pose.front(g);
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.identity();
        try {
            Button hover = Subsets.contains(event.getMouseX(), event.getMouseY()) ? null : at(event.getMouseX(), event.getMouseY());
            for (Button b : buttons) {
                BookmarkPanel.button(g, font, b.x(), b.y(), W, H, "", b == hover || active(b.kind()));
                if (b.kind() == Kind.ENCHANT || b.kind() == Kind.POTION) {
                    ItemStack iconStack = new ItemStack(b.kind() == Kind.ENCHANT
                        ? net.minecraft.world.item.Items.ENCHANTING_TABLE
                        : net.minecraft.world.item.Items.POTION);
                    FluidStacks.item(g, iconStack, b.x() + 1, b.y() + 1);
                } else {
                    int[] icon = iconOf(b.kind());
                    pose.pushMatrix();
                    pose.translate(b.x() + (W - ICON / 2) / 2, b.y() + (H - ICON / 2) / 2);
                    pose.scale(0.5f, 0.5f);
                    g.blit(RenderPipelines.GUI_TEXTURED, SPRITES, 0, 0, (float) icon[0], (float) icon[1], ICON, ICON, SHEET, SHEET);
                    pose.popMatrix();
                }
            }
            if (hover != null) {
                List<FormattedCharSequence> lines = new ArrayList<>();
                for (String line : tip(hover.kind())) {
                    lines.add(Component.literal(line)
                        .getVisualOrderText());
                }
                g.setTooltipForNextFrame(font, lines, event.getMouseX(), event.getMouseY());
            }
        } finally {
            pose.popMatrix();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!BookmarkPanel.supports(screen)) return;
        if (Subsets.contains(event.getMouseX(), event.getMouseY())) return;
        BookmarkPanel.layout(screen);
        Button hit = at(event.getMouseX(), event.getMouseY());
        if (hit != null) {
            event.setCanceled(true);
            if (event.getButton() == 0 || (hit.kind() == Kind.DELETE && event.getButton() == 1)) {
                ConfigButton.clickSound();
                press(screen, hit.kind(), event.getButton());
            }
            return;
        }
        if (!deleteMode || event.getButton() != 0 || !(screen instanceof AbstractContainerScreen<?> container)) return;
        Slot slot = ClientPlatform.get().hoveredSlot(container);
        if (slot == null || !slot.hasItem()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (slot.container != mc.player.getInventory()) {
            // with something on the cursor, or without the right to delete, the click stays the game's own. Without that right
            // the server would keep the item on the cursor while this side shows it gone
            if (!container.getMenu().getCarried().isEmpty()
                || !mc.player.isCreative() && !UtilityEnchantScreen.hasCheatPerm(mc)) return;
            event.setCanceled(true);
            deleteFromContainer(container, slot, McCompat.shift());
            return;
        }
        ItemStack stack = slot.getItem();
        if (McCompat.shift()) {
            UtilityCommands.run("clear @s " + BuiltInRegistries.ITEM.getKey(stack.getItem()));
            event.setCanceled(true);
        } else if (mc.player.isCreative() && mc.gameMode != null) {
            if (slot.container != mc.player.getInventory()) return;
            int c = slot.getContainerSlot();
            int menuSlot = c >= 0 && c < 9 ? 36 + c : c >= 9 && c < 36 ? c : c == 36 ? 8 : c == 37 ? 7 : c == 38 ? 6 : c == 39 ? 5 : c == 40 ? 45 : -1;
            if (menuSlot < 0) return;
            mc.gameMode.handleCreativeModeItemAdd(ItemStack.EMPTY, menuSlot);
            slot.set(ItemStack.EMPTY);
            event.setCanceled(true);
        } else {
            String named = slotName(mc.player, slot);
            if (named == null) return;
            UtilityCommands.run("item replace entity @s " + named + " with minecraft:air");
            event.setCanceled(true);
        }
    }

    /**
     * Delete mode on a chest, machine or crafting slot ({@code all}: every identical stack, whatever its count, outside the
     * player's inventory): the stack is picked up and deleted off the cursor the way a held item is (see {@link HeldItemDelete}).
     * Only from a slot that could take it back: picking up a crafting result would craft it, and an output or a slot
     * that only shows an item keeps what it has.
     */
    private static void deleteFromContainer(AbstractContainerScreen<?> screen, Slot clicked, boolean all) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null) return;
        AbstractContainerMenu menu = screen.getMenu();
        // a copy: the clicked slot empties. Same item and same data, so an enchanted or renamed one is left alone
        ItemStack wanted = clicked.getItem()
            .copy();
        List<Slot> targets = !all ? List.of(clicked)
            : menu.slots.stream()
                .filter(s -> s.container != mc.player.getInventory() && ItemStack.isSameItemSameComponents(s.getItem(), wanted))
                .toList();
        for (Slot slot : targets) {
            int index = menu.slots.indexOf(slot);
            if (index < 0 || !slot.hasItem() || CraftSlots.isResult(slot) || !slot.mayPickup(mc.player)
                || !slot.mayPlace(slot.getItem())) continue;
            mc.gameMode.handleContainerInput(menu.containerId, index, 0, ContainerInput.PICKUP, mc.player);
            if (menu.getCarried()
                .isEmpty()) continue;
            if (!HeldItemDelete.deleteHeld(screen, menu, 0)) {
                // no JEI on the server: the stack goes back where it was
                mc.gameMode.handleContainerInput(menu.containerId, index, 0, ContainerInput.PICKUP, mc.player);
                return;
            }
        }
    }
}
