package neiaddon.smoketest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * The checks of the test driver: {@code expect <value> <op> <expected>} and {@code call <path>}.
 *
 * <p>A value is either a game probe or a path into the addon's own classes (their names are never obfuscated):
 * <ul>
 * <li>{@code carried} / {@code carriedcount}: the stack on the cursor ({@code minecraft:stone} or {@code empty}) / its size</li>
 * <li>{@code menuslot<n>} / {@code menucount<n>}: one slot of the open menu by its raw menu index (a crafting table: result 0,
 * grid 1..9) as {@code minecraft:stone x3 damage=0} or {@code empty} / its count (0 when empty). The menu is the player's own
 * {@code containerMenu}: the open container's, or the inventory menu when no container is open</li>
 * <li>{@code inv:<item id>}: how many of the item the player has (main inventory and hotbar)</li>
 * <li>{@code screen}: the open screen's class name ({@code none}); {@code screenkind}: creative, inventory, chest, merchant,
 * crafting, container, other or none</li>
 * <li>{@code chat}: the chat and command lines logged since the last {@code chatmark}</li>
 * <li>{@code file:<path>}: whether that file exists (relative to the game directory)</li>
 * <li>{@code bookmarks} (the active page's bookmark item ids, comma-separated), {@code bookmarkcount}, {@code bookmarkgroups},
 * {@code emifavorites} (EMI's favorite item ids, empty without EMI), {@code tmrv} ({@code EmiCompat.tmrv()})</li>
 * <li>{@code clipboard}, {@code raining}, {@code gamemode}, {@code health}, {@code daytime} (0 - 23999), {@code fps} (frames in
 * the last second)</li>
 * <li>a path such as {@code Bookmarks.pages.size()}: dot-separated fields and methods
 * (with literal arguments) starting at a class of {@code neiaddon} or its sub-packages; private members are read too</li>
 * </ul>
 * Ops: {@code ==}, {@code !=}, {@code contains}, {@code !contains}, {@code >}, {@code <}, {@code >=}, {@code <=} (numbers).
 */
final class Expect {

    private static final String[] PACKAGES = { "neiaddon.", "neiaddon.chain.", "neiaddon.config.", "neiaddon.event.",
            "neiaddon.search.", "neiaddon.platform.", "neiaddon.smoketest.", "neiaddon.autocraft." };

    private final Supplier<Screen> screen;
    private long chatMark;

    Expect(Supplier<Screen> screen) {
        this.screen = screen;
    }

    /** Remembers where the game log ends: {@code chat} reads what was logged after this. */
    void chatMark() throws Exception {
        final Path log = Path.of("logs", "latest.log");
        chatMark = Files.exists(log) ? Files.size(log) : 0;
    }

    /** The value of a probe or path, as text ("null" for null). */
    String value(String what) throws Exception {
        final Minecraft mc = Minecraft.getInstance();
        switch (what) {
            case "carried" -> {
                final ItemStack c = carried(mc);
                return c.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(c.getItem()).toString();
            }
            case "carriedcount" -> {
                return String.valueOf(carried(mc).getCount());
            }
            case "screen" -> {
                final Screen s = screen.get();
                return s == null ? "none" : s.getClass().getName();
            }
            case "screenkind" -> { // the screen's kind, the same on every version and loader (class names are obfuscated on some)
                final Screen s = screen.get();
                if (s == null) return "none";
                if (s instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen) return "creative";
                if (s instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) return "inventory";
                if (s instanceof net.minecraft.client.gui.screens.inventory.MerchantScreen) return "merchant";
                if (s instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen) return "chest";
                if (s instanceof net.minecraft.client.gui.screens.inventory.CraftingScreen) return "crafting";
                if (s instanceof AbstractContainerScreen<?>) return "container";
                return "other";
            }
            case "fps" -> { // frames in the last second
                return String.valueOf(mc.getFps());
            }
            case "chat" -> {
                return chat();
            }
            case "clipboard" -> {
                return mc.keyboardHandler.getClipboard();
            }
            case "raining" -> {
                return String.valueOf(mc.level != null && mc.level.isRaining());
            }
            case "gamemode" -> {
                return mc.gameMode == null ? "none" : mc.gameMode.getPlayerMode().getName();
            }
            case "health" -> {
                return String.valueOf((int) mc.player.getHealth());
            }
            case "daytime" -> {
                return String.valueOf(Math.floorMod(SmokeVersion.dayTime(mc), 24000L));
            }
            case "bookmarks" -> { // the active page's bookmark item ids, in order
                return Setup.bookmarks();
            }
            case "bookmarkcount" -> {
                return Setup.bookmarkCount();
            }
            case "bookmarkgroups" -> {
                return Setup.bookmarkGroups();
            }
            case "emifavorites" -> { // EMI's favorite item ids, empty without EMI
                return Setup.emiFavorites();
            }
            case "tmrv" -> {
                return Setup.tmrv();
            }
            default -> {
                if (what.startsWith("inv:")) return String.valueOf(count(mc, what.substring(4)));
                if (what.startsWith("file:")) return String.valueOf(Files.exists(Path.of(what.substring(5))));
                if (what.startsWith("menuslot") || what.startsWith("menucount")) return menuSlot(mc, what);
                return String.valueOf(path(what));
            }
        }
    }

    /**
     * The name of an item id (its registry id or its name), or "" for an id that is not an item. Used so that
     * {@code scrolluntil} also matches an item by its name.
     */
    static String nameOf(String id) {
        final ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return "";
        return BuiltInRegistries.ITEM.getOptional(rl).map(item -> item.getDescription().getString()).orElse("");
    }

    /** {@code <value> <op> <expected...>}: null if it holds, else what was found. */
    String check(String value, String op, String expected) {
        final boolean ok = switch (op) {
            case "==" -> value.equals(expected);
            case "!=" -> !value.equals(expected);
            case "contains" -> value.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
            case "!contains" -> !value.toLowerCase(Locale.ROOT).contains(expected.toLowerCase(Locale.ROOT));
            case ">", "<", ">=", "<=" -> {
                final double a = Double.parseDouble(value), b = Double.parseDouble(expected);
                yield switch (op) {
                    case ">" -> a > b;
                    case "<" -> a < b;
                    case ">=" -> a >= b;
                    default -> a <= b;
                };
            }
            default -> throw new IllegalArgumentException("unknown op " + op);
        };
        return ok ? null : value;
    }

    private ItemStack carried(Minecraft mc) {
        // 1.20.1's creative screen keeps the cursor stack in its own menu
        return (screen.get() instanceof AbstractContainerScreen<?> cs ? cs.getMenu() : mc.player.containerMenu).getCarried();
    }

    private static int count(Minecraft mc, String id) {
        int n = 0;
        final var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) {
            final ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && BuiltInRegistries.ITEM.getKey(st.getItem()).toString().equals(id)) n += st.getCount();
        }
        return n;
    }

    /**
     * {@code menuslot<n>} / {@code menucount<n>}: one slot of the open menu by its raw menu index (a crafting table: result 0,
     * grid 1..9) as text, or as its count alone. The menu is the player's own {@code containerMenu}: the open container's, or
     * the inventory menu when no container is open.
     */
    private static String menuSlot(Minecraft mc, String what) {
        final boolean countOnly = what.startsWith("menucount");
        final String digits = what.substring(countOnly ? "menucount".length() : "menuslot".length());
        if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
            throw new IllegalArgumentException("menuslot / menucount needs a menu slot number");
        }
        final AbstractContainerMenu menu = mc.player.containerMenu;
        final int slot = Integer.parseInt(digits);
        if (slot < 0 || slot >= menu.slots.size()) {
            throw new IllegalArgumentException("no menu slot " + slot + " (this menu has " + menu.slots.size() + " slots)");
        }
        final ItemStack st = menu.getSlot(slot).getItem();
        if (countOnly) return String.valueOf(st.getCount());
        return st.isEmpty() ? "empty"
                : BuiltInRegistries.ITEM.getKey(st.getItem()) + " x" + st.getCount() + " damage=" + st.getDamageValue();
    }

    private String chat() throws Exception {
        final Path log = Path.of("logs", "latest.log");
        final byte[] all = Files.readAllBytes(log);
        final int from = (int) Math.min(chatMark, all.length);
        final StringBuilder sb = new StringBuilder();
        for (String line : new String(all, from, all.length - from, StandardCharsets.UTF_8).split("\n")) {
            final int i = line.indexOf("[CHAT] ");
            if (i >= 0) sb.append(line.substring(i + 7).strip()).append(" | ");
        }
        return sb.toString();
    }

    /** Runs a path for its effect ({@code call}) or reads it ({@code expect}). */
    Object path(String path) throws Exception {
        final List<String> parts = split(path);
        Object target = null;
        Class<?> type = null;
        int i = 0;
        for (String prefix : PACKAGES) {
            try {
                type = Class.forName(prefix + parts.get(0));
                break;
            } catch (ClassNotFoundException ignored) {
            }
        }
        if (type == null) throw new ClassNotFoundException(parts.get(0));
        for (i = 1; i < parts.size(); i++) {
            final String part = parts.get(i);
            final Class<?> owner = target == null ? type : target.getClass();
            final int open = part.indexOf('(');
            if (open < 0) {
                final Field f = field(owner, part);
                target = f.get(Modifier.isStatic(f.getModifiers()) ? null : target);
            } else {
                final String name = part.substring(0, open);
                final List<String> args = args(part.substring(open + 1, part.length() - 1));
                final Method m = method(owner, name, args.size());
                final Object[] values = new Object[args.size()];
                for (int a = 0; a < values.length; a++) values[a] = convert(args.get(a), m.getParameterTypes()[a]);
                target = m.invoke(Modifier.isStatic(m.getModifiers()) ? null : target, values);
            }
            if (target == null && i < parts.size() - 1) return null;
        }
        return target;
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                final Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(owner.getName() + "." + name);
    }

    private static Method method(Class<?> owner, String name, int args) throws NoSuchMethodException {
        // a JDK or game object (List.size(), ...): its public interface or class methods, never the hidden implementation's
        if (!owner.getName().startsWith("neiaddon.")) {
            for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
                for (Class<?> in : allInterfaces(c)) {
                    for (Method m : in.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == args) return m;
                }
                if (Modifier.isPublic(c.getModifiers())) {
                    for (Method m : c.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == args) return m;
                }
            }
        }
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == args) {
                    m.setAccessible(true);
                    return m;
                }
            }
            for (Class<?> in : c.getInterfaces()) {
                for (Method m : in.getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == args) return m;
                }
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name + "/" + args);
    }

    private static List<Class<?>> allInterfaces(Class<?> c) {
        final List<Class<?>> out = new ArrayList<>();
        for (Class<?> in : c.getInterfaces()) {
            if (Modifier.isPublic(in.getModifiers())) out.add(in);
            out.addAll(allInterfaces(in));
        }
        return out;
    }

    private static Object convert(String arg, Class<?> to) {
        if (arg.equals("null")) return null;
        if (to == boolean.class || to == Boolean.class) return Boolean.parseBoolean(arg);
        if (to == int.class || to == Integer.class) return Integer.parseInt(arg);
        if (to == long.class || to == Long.class) return Long.parseLong(arg);
        if (to == double.class || to == Double.class) return Double.parseDouble(arg);
        if (to == float.class || to == Float.class) return Float.parseFloat(arg);
        if (arg.startsWith("\"") && arg.endsWith("\"")) return arg.substring(1, arg.length() - 1);
        if (to == Object.class) {
            if (arg.equals("true") || arg.equals("false")) return Boolean.parseBoolean(arg);
            try {
                return Integer.parseInt(arg);
            } catch (NumberFormatException e) {
                return arg;
            }
        }
        return arg;
    }

    /** Splits {@code a.b(x, "y.z").c} at the dots outside parentheses and quotes. */
    private static List<String> split(String path) {
        final List<String> out = new ArrayList<>();
        int depth = 0, start = 0;
        boolean quoted = false;
        for (int i = 0; i < path.length(); i++) {
            final char ch = path.charAt(i);
            if (ch == '"') quoted = !quoted;
            else if (!quoted && ch == '(') depth++;
            else if (!quoted && ch == ')') depth--;
            else if (!quoted && depth == 0 && ch == '.') {
                out.add(path.substring(start, i));
                start = i + 1;
            }
        }
        out.add(path.substring(start));
        return out;
    }

    private static List<String> args(String inner) {
        final List<String> out = new ArrayList<>();
        if (inner.isBlank()) return out;
        boolean quoted = false;
        int start = 0;
        for (int i = 0; i < inner.length(); i++) {
            final char ch = inner.charAt(i);
            if (ch == '"') quoted = !quoted;
            else if (!quoted && ch == ',') {
                out.add(inner.substring(start, i).strip());
                start = i + 1;
            }
        }
        out.add(inner.substring(start).strip());
        return out;
    }
}
