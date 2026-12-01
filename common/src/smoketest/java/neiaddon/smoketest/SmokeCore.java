package neiaddon.smoketest;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/**
 * The loader-neutral half of the test driver (1.20.1). Never shipped with the mod: each loader module builds it with a small
 * entry class into its own jar for test copies of Prism instances (see smoketest/README.md).
 *
 * <p>Runs the commands in {@code <game dir>/neif-smoketest/script.txt} (if present; or the file named by the system property
 * {@code neif.smoketest.script}) and then lines appended to {@code neif-smoketest/commands.txt} while the game runs. Results go
 * to {@code neif-smoketest/out.log} and the game log with the prefix {@code [NEIF-SMOKE]}. Coordinates are GUI-scaled. The
 * game's private input methods are found by their Mojang (dev, NeoForge), SRG (Forge) or intermediary (Fabric) names.
 *
 * <p>JEI is used only through {@link SmokeJeiPlugin}, and only after {@link SmokeJeiPlugin#ready()} says the runtime is up.
 * The addon's bookmark panel is read by reflection, so the driver loads without the addon.
 */
public final class SmokeCore {

    private static final Logger LOG = LogUtils.getLogger();
    private static final String WORLD = "neiftest";
    /** The world {@code world} opens: the sandstone one, or {@code neiftest-normal} after {@code world normal}. */
    private String world = WORLD;

    private static int[] FAKE_WIDGET;

    /**
     * The keys the driver holds down: {@code press} adds a key until {@code release}, and {@code key} / {@code click} hold
     * their modifiers while they send. {@code mixin.InputConstantsMixin} makes {@code InputConstants.isKeyDown} answer true for
     * these, so vanilla's hasShiftDown() / hasControlDown() / hasAltDown() see them.
     */
    public static final java.util.Set<Integer> HELD = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** The left button held by {@code mousedown} until {@code mouseup} (only the addon's GLFW check of a bookmark drag reads it). */
    public static volatile boolean MOUSE_HELD;

    private final Deque<String> queue = new ArrayDeque<>();
    private Path dir, commands, out;
    private long commandsRead;
    private int waitTicks;
    private boolean waitingForWorld, started;
    private int errors;
    private int passes, fails;
    private String section = "";
    private final Expect expect = new Expect(() -> Minecraft.getInstance().screen);
    private int menuTicks;
    /** The last position the test moved the mouse to (GUI-scaled), put back before keys and screenshots: on Wayland the
     * real cursor cannot be moved, and its own events would otherwise move the game's mouse back between ticks. */
    private double lastX = -1, lastY = -1;

    public SmokeCore() {
        dir = Path.of("neif-smoketest").toAbsolutePath(); // the game directory is the working directory (Prism, dev runs)
        commands = dir.resolve("commands.txt");
        out = dir.resolve("out.log");
        try {
            Files.createDirectories(dir.resolve("shots"));
            Files.writeString(out, "");
            Files.writeString(commands, "");
            Path script = dir.resolve("script.txt");
            String prop = System.getProperty("neif.smoketest.script");
            if (prop != null && !prop.isBlank()) script = Path.of(prop);
            if (Files.exists(script)) queue.addAll(Files.readAllLines(script));
        } catch (IOException e) {
            throw new RuntimeException("NEIF smoke test: cannot set up " + dir, e);
        }
        report("driver loaded, commands file " + commands);
    }

    /** The stand-in for another mod's widget ({@code fakewidget}) to add to a container screen being set up, or null. */
    public Button fakeWidget(Screen screen) {
        int[] f = FAKE_WIDGET;
        if (f == null || !(screen instanceof AbstractContainerScreen<?>)) return null;
        return Button.builder(Component.literal("FAKE"), b -> report("fake widget clicked")).bounds(f[0], f[1], f[2], f[3]).build();
    }

    /** Call at the end of every client tick. */
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!started) {
            // a modpack may replace the title screen (ATM9's Pack Menu): any menu with no world, stable for 2 seconds;
            // a game launched straight into a server (the runner's JOIN) never shows one, so a world with no screen
            // open, stable for 2 seconds, counts too
            boolean menu = mc.getOverlay() == null && mc.level == null && mc.screen != null;
            boolean joined = mc.getOverlay() == null && mc.level != null && mc.player != null && mc.screen == null;
            if (!menu && !joined) {
                menuTicks = 0;
                return;
            }
            if (++menuTicks < 40) return;
            started = true;
            report(menu ? "READY title screen (" + mc.screen.getClass().getName() + ")" : "READY in a joined world");
        }
        pollCommandsFile();
        if (waitingForWorld) {
            if (mc.player == null || mc.level == null || mc.screen != null) return;
            waitingForWorld = false;
            waitTicks = 60; // let chunks settle (a modpack takes longer)
            report("IN_WORLD " + world);
            return;
        }
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        // one command per tick so screens can open and lay out between steps
        while (!queue.isEmpty()) {
            String line = queue.poll().strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                run(mc, line);
            } catch (Throwable t) {
                errors++;
                StringWriter sw = new StringWriter();
                t.printStackTrace(new PrintWriter(sw));
                report("ERROR in '" + line + "': " + sw);
                fail("'" + line + "' threw " + (t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null
                        ? ite.getCause() : t));
            }
            break;
        }
    }

    private void run(Minecraft mc, String line) throws Exception {
        String[] a = line.split("\\s+");
        Window w = mc.getWindow();
        if (lastX >= 0 && List.of("key", "press", "release", "type", "shot", "scroll").contains(a[0].toLowerCase(Locale.ROOT))) {
            move(mc, lastX, lastY);
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "world" -> { // world: opens the test world, creating it (a flat world of sandstone) when it does not exist yet
                // world normal: the normal preset instead, for packs whose spawn search fails in a flat world (Lost Cities)
                boolean normal = a.length > 1 && a[1].equalsIgnoreCase("normal");
                world = normal ? WORLD + "-normal" : WORLD;
                if (mc.getLevelSource().levelExists(world)) {
                    mc.createWorldOpenFlows().loadLevel(new TitleScreen(), world);
                } else {
                    GameRules rules = new GameRules();
                    rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
                    rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                    rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                    LevelSettings settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                            rules, WorldDataConfiguration.DEFAULT);
                    mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(12345L, false, false),
                            normal ? WorldPresets::createNormalWorldDimensions : SmokeCore::sandstoneDimensions);
                }
                waitingForWorld = true;
                report("opening world " + world);
            }
            case "wait" -> waitTicks = Integer.parseInt(a[1]);
            case "window" -> { // window <width> <height>: resizes the game window (Prism's own size setting is not reliable)
                if (w.isFullscreen()) w.toggleFullScreen();
                GLFW.glfwSetWindowSize(w.getWindow(), Integer.parseInt(a[1]), Integer.parseInt(a[2]));
                waitTicks = 10;
                report("window " + a[1] + "x" + a[2]);
            }
            case "inv" -> {
                mc.setScreen(new InventoryScreen(mc.player));
                waitTicks = 5;
                report("opened inventory");
            }
            case "close" -> { // as Esc does: a container screen tells the server its menu closed
                if (mc.screen != null) mc.screen.onClose();
                else mc.setScreen(null);
                report("closed screen");
            }
            case "screen" -> {
                Screen s = mc.screen;
                report("SCREEN " + (s == null ? "none" : s.getClass().getName()) + " gui=" + w.getGuiScaledWidth() + "x"
                        + w.getGuiScaledHeight() + " scale=" + w.getGuiScale());
            }
            case "carried" -> { // the cursor stack and the player's inventory item count, to check give / delete clicks
                int inv = 0;
                for (ItemStack st : mc.player.getInventory().items) inv += st.getCount();
                ItemStack carried = (mc.screen instanceof AbstractContainerScreen<?> cs
                        ? cs.getMenu() : mc.player.containerMenu).getCarried(); // 1.20.1's creative screen has its own menu
                report("CARRIED " + (carried.isEmpty() ? "empty" : carried.getCount() + "x " + carried.getItem()) + " inv=" + inv);
            }
            case "use" -> { // right-click what the player looks at (opens a machine placed in front of the player)
                Method use = method(Minecraft.class, "startUseItem", "m_91277_", "method_1583");
                use.invoke(mc);
                waitTicks = 10;
                report("used " + (mc.hitResult == null ? "nothing" : mc.hitResult.getType()));
            }
            case "move" -> move(mc, Double.parseDouble(a[1]), Double.parseDouble(a[2]));
            case "moveby" -> move(mc, lastX + Double.parseDouble(a[1]), lastY + Double.parseDouble(a[2])); // moveby dx dy: from where the mouse is
            case "click" -> { // click x y [left|right|middle] [mods]: moves there now, presses on the next tick (as a hand would)
                move(mc, Double.parseDouble(a[1]), Double.parseDouble(a[2]));
                queue.addFirst("clicknow" + line.substring(line.indexOf(' ')));
            }
            case "clicknow" -> {
                move(mc, Double.parseDouble(a[1]), Double.parseDouble(a[2]));
                int button = a.length > 3 ? switch (a[3]) {
                    case "right" -> GLFW.GLFW_MOUSE_BUTTON_RIGHT;
                    case "middle" -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
                    default -> GLFW.GLFW_MOUSE_BUTTON_LEFT;
                } : GLFW.GLFW_MOUSE_BUTTON_LEFT;
                int mods = mods(a, 4);
                Method onPress = onPress(mc);
                List<Integer> added = hold(modifierKeys(mods));
                try {
                    onPress.invoke(mc.mouseHandler, w.getWindow(), button, GLFW.GLFW_PRESS, mods);
                    onPress.invoke(mc.mouseHandler, w.getWindow(), button, GLFW.GLFW_RELEASE, mods);
                } finally {
                    HELD.removeAll(added);
                }
                report("clicked " + a[1] + "," + a[2]);
            }
            case "drag" -> {
                // drag x1 y1 x2 y2: press, move in 10 steps one tick apart, release (put at the front of the queue)
                double x1 = Double.parseDouble(a[1]), y1 = Double.parseDouble(a[2]);
                double x2 = Double.parseDouble(a[3]), y2 = Double.parseDouble(a[4]);
                List<String> steps = new ArrayList<>();
                steps.add("mousedown " + x1 + " " + y1);
                for (int i = 1; i <= 10; i++) steps.add("move " + (x1 + (x2 - x1) * i / 10) + " " + (y1 + (y2 - y1) * i / 10));
                steps.add("mouseup " + x2 + " " + y2);
                for (int i = steps.size() - 1; i >= 0; i--) queue.addFirst(steps.get(i));
            }
            case "mousedown", "mouseup" -> {
                move(mc, Double.parseDouble(a[1]), Double.parseDouble(a[2]));
                MOUSE_HELD = a[0].equalsIgnoreCase("mousedown");
                onPress(mc).invoke(mc.mouseHandler, w.getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT,
                        a[0].equalsIgnoreCase("mousedown") ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE, 0);
                report(a[0] + " " + a[1] + "," + a[2]);
            }
            case "press", "release" -> {
                boolean press = a[0].equalsIgnoreCase("press");
                int key = keyCode(a[1]);
                if (press) HELD.add(key); else HELD.remove(key);
                keyPress(mc).invoke(mc.keyboardHandler, w.getWindow(), key, GLFW.glfwGetKeyScancode(key),
                        press ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE, 0);
                report((press ? "holding " : "released ") + a[1]);
            }
            case "fakewidget" -> {
                FAKE_WIDGET = a[1].equals("off") ? null : new int[] {Integer.parseInt(a[1]), Integer.parseInt(a[2]),
                        Integer.parseInt(a[3]), Integer.parseInt(a[4])};
                report("fake widget " + (FAKE_WIDGET == null ? "off" : String.join(" ", a[1], a[2], a[3], a[4]))
                        + " (reopen the screen)");
            }
            case "scroll" -> {
                if (a[1].equals("here")) a = new String[] {a[0], String.valueOf(lastX), String.valueOf(lastY), a[2]}; // scroll here <amount>
                move(mc, Double.parseDouble(a[1]), Double.parseDouble(a[2]));
                method(mc.mouseHandler.getClass(), "onScroll", "m_91526_", "method_1598", long.class, double.class, double.class)
                        .invoke(mc.mouseHandler, w.getWindow(), 0.0, Double.parseDouble(a[3]));
                report("scrolled " + a[3]);
            }
            case "key" -> {
                int mods = mods(a, 2);
                int key = keyCode(a[1]);
                Method keyPress = keyPress(mc);
                int scan = GLFW.glfwGetKeyScancode(key);
                List<Integer> added = hold(modifierKeys(mods));
                try {
                    keyPress.invoke(mc.keyboardHandler, w.getWindow(), key, scan, GLFW.GLFW_PRESS, mods);
                    keyPress.invoke(mc.keyboardHandler, w.getWindow(), key, scan, GLFW.GLFW_RELEASE, mods);
                } finally {
                    HELD.removeAll(added);
                }
                boolean ctrlAlt = (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) != 0 || HELD.contains(GLFW.GLFW_KEY_LEFT_CONTROL)
                        || HELD.contains(GLFW.GLFW_KEY_LEFT_ALT);
                if (a[1].length() == 1 && Character.isLetterOrDigit(a[1].charAt(0)) && !ctrlAlt) {
                    boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0 || HELD.contains(GLFW.GLFW_KEY_LEFT_SHIFT);
                    queue.addFirst("type " + (shift ? a[1].toUpperCase(Locale.ROOT) : a[1].toLowerCase(Locale.ROOT))); // the character GLFW sends after the key
                }
                report("pressed " + a[1]);
            }
            case "type" -> {
                String text = line.substring(line.indexOf(' ') + 1);
                Method charTyped = method(mc.keyboardHandler.getClass(), "charTyped", "m_90889_", "method_1457", long.class, int.class, int.class);
                for (int cp : text.codePoints().toArray()) charTyped.invoke(mc.keyboardHandler, w.getWindow(), cp, 0);
                report("typed '" + text + "'");
            }
            case "cmd" -> {
                String c = line.substring(line.indexOf(' ') + 1);
                mc.player.connection.sendCommand(c.startsWith("/") ? c.substring(1) : c);
                waitTicks = 5;
                report("command " + c);
            }
            case "shot" -> {
                String name = a.length > 1 ? a[1] : "shot";
                Path file = dir.resolve("shots").resolve(name + ".png");
                Files.deleteIfExists(file);
                try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    image.writeToFile(file);
                }
                report("SHOT " + file);
            }
            case "clickpath", "movepath" -> { // clickpath <x path> <y path> <dx> <dy> [right|left] [mods]: click a spot the addon recorded
                double x = Double.parseDouble(String.valueOf(expect.path(a[1]))) + Double.parseDouble(a[3]);
                double y = Double.parseDouble(String.valueOf(expect.path(a[2]))) + Double.parseDouble(a[4]);
                if (a[0].equalsIgnoreCase("movepath")) move(mc, x, y);
                else {
                    StringBuilder c = new StringBuilder("click " + x + " " + y);
                    for (int i = 5; i < a.length; i++) c.append(' ').append(a[i]);
                    queue.addFirst(c.toString());
                }
            }
            case "clickbottom" -> { // clickbottom <x> <distance from the bottom> [right] [mods]: buttons along the bottom edge
                StringBuilder c = new StringBuilder("click " + a[1] + " " + ((mc.screen).height - Double.parseDouble(a[2])));
                for (int i = 3; i < a.length; i++) c.append(' ').append(a[i]);
                queue.addFirst(c.toString());
            }
            case "clickwindow" -> { // clickwindow <dx> <dy> [right] [mods]: a click relative to the container window's top-left corner
                Screen sc = mc.screen;
                if (!(sc instanceof AbstractContainerScreen<?> c)) throw new IllegalStateException("no container screen");
                int left = intField(c, "leftPos", "f_97735_", "field_2776"), top = intField(c, "topPos", "f_97736_", "field_2800");
                StringBuilder cl = new StringBuilder("click " + (left + Double.parseDouble(a[1])) + " " + (top + Double.parseDouble(a[2])));
                for (int i = 3; i < a.length; i++) cl.append(' ').append(a[i]);
                queue.addFirst(cl.toString());
            }
            case "section" -> { // section <name>: names the checks that follow
                section = line.substring(line.indexOf(' ') + 1);
                report("SECTION " + section);
            }
            case "expect" -> { // expect <value> <op> <expected ...>: see Expect
                String[] e = line.split("\\s+", 4);
                String expected = e.length > 3 ? e[3] : "";
                String got;
                try {
                    got = expect.value(e[1]);
                } catch (Throwable t) {
                    got = "ERROR " + (t instanceof java.lang.reflect.InvocationTargetException ite ? ite.getCause() : t);
                }
                String bad;
                try {
                    bad = got.startsWith("ERROR ") ? got : expect.check(got, e[2], expected);
                } catch (RuntimeException ex) {
                    bad = got + " (" + ex.getMessage() + ")";
                }
                String what = section + ": " + e[1] + " " + e[2] + " " + expected;
                if (bad == null) {
                    passes++;
                    report("PASS " + what);
                } else {
                    fails++;
                    report("FAIL " + what + "  -> got: " + (bad.length() > 300 ? bad.substring(0, 300) + "..." : bad));
                }
            }
            case "call" -> { // call <path>: runs a method of the addon's classes (setting up a test)
                Object r = expect.path(line.substring(line.indexOf(' ') + 1));
                report("called " + a[1] + " = " + r);
            }
            case "chatmark" -> {
                expect.chatMark();
                report("chat mark");
            }
            case "search" -> { // search <text>: puts text into JEI's ingredient filter (empty text clears it)
                final String text = line.indexOf(' ') < 0 ? "" : line.substring(line.indexOf(' ') + 1);
                if (jeiReady()) {
                    SmokeJeiPlugin.search(text);
                    report("searched '" + text + "'");
                }
            }
            case "finditem" -> { // finditem <name>: moves the mouse onto that entry of JEI's ingredient list (exact name, else containing)
                // finditem BOOKMARKS <name>: the same in the addon's bookmark panel
                final String rest = line.indexOf(' ') < 0 ? "" : line.substring(line.indexOf(' ') + 1).strip();
                if (rest.startsWith("BOOKMARKS ")) {
                    findEntry(mc, "BOOKMARKS", rest.substring("BOOKMARKS ".length()).strip().toLowerCase(Locale.ROOT), 1, SmokeCore::bookmarkAt);
                } else if (rest.isEmpty()) {
                    throw new IllegalArgumentException("finditem needs an item name");
                } else {
                    // JEI's list first; when JEI has no list overlay (TooManyRecipeViewers) or does not show the item, EMI's list
                    final String want = rest.toLowerCase(Locale.ROOT);
                    boolean found = false;
                    boolean jeiUsed = false;
                    try {
                        if (SmokeJeiPlugin.ready()) {
                            jeiUsed = true;
                            found = findEntry(mc, "the ingredient list", want, mc.screen.width / 2, this::listAt, true);
                        }
                    } catch (Exception | LinkageError e) {
                        LogUtils.getLogger().info("finditem: JEI's list is not usable ({}), trying EMI's", e.toString());
                    }
                    if (!found && emiPresent()) {
                        found = findEntry(mc, "EMI's item list", want, 1, SmokeCore::emiListAt, true);
                    }
                    if (!found && emiPresent() && Setup.emiSearchReady()) {
                        // not on EMI's visible page: search for the name, then page through the result
                        emiSetBySearch = false;
                        queue.addFirst("emifind search 0 " + want);
                    } else if (!found) {
                        error("finditem: no '" + want + "' in " + (jeiUsed ? "the ingredient list" : "any item list"));
                        if (lastX >= 0) move(mc, lastX, lastY);
                    }
                }
            }
            case "emifind" -> emiFind(mc, a); // internal: the steps of finditem over EMI's list
            case "emisearch" -> { // emisearch <text>: EMI's search box (empty text clears it)
                final String text = line.indexOf(' ') < 0 ? "" : line.substring(line.indexOf(' ') + 1);
                if (Setup.emiSearch(text)) {
                    emiSetBySearch = false;
                    waitTicks = 5;
                    report("NOTE emisearch '" + text + "'");
                } else {
                    error("emisearch: EMI's search box is not there");
                }
            }
            case "resetbookmarks" -> report("NOTE " + Setup.resetBookmarks());
            case "bookmark" -> report("NOTE " + Setup.bookmark(a[1], a.length > 2 ? a[2] : null)); // bookmark <item id> [count]
            case "unbookmark" -> report("NOTE " + Setup.unbookmark(a[1]));
            case "emiunfavorite" -> report("NOTE " + Setup.emiUnfavorite(a[1]));
            case "chainmode" -> { // chainmode on|off: sets the page's chain mode, never flips it
                if (!a[1].equalsIgnoreCase("on") && !a[1].equalsIgnoreCase("off")) throw new IllegalArgumentException("chainmode on|off");
                report("NOTE " + Setup.chainMode(a[1].equalsIgnoreCase("on")));
            }
            case "serverpath" -> { // serverpath off|on: off makes canCraftOnServer() false (autocrafting clicks), on restores it
                if (!a[1].equalsIgnoreCase("on") && !a[1].equalsIgnoreCase("off")) throw new IllegalArgumentException("serverpath off|on");
                serverPath(a[1].equalsIgnoreCase("on"));
            }
            case "closeall" -> { // closeall: closes screens as Esc does until none is open (at most 5)
                int closed = 0;
                while (mc.screen != null && closed < 5) {
                    final Screen before = mc.screen;
                    before.onClose();
                    if (mc.screen == before) mc.setScreen(null);
                    closed++;
                }
                if (mc.screen != null) error("closeall: a screen is still open after 5 closes (" + mc.screen.getClass().getName() + ")");
                else report("NOTE closeall: closed " + closed + " screens");
            }
            case "showrecipes", "showuses" -> { // showrecipes|showuses <item id>: JEI's recipes of the item as output | as input
                final ResourceLocation rl = ResourceLocation.tryParse(a[1]);
                final Item item = rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
                if (item == null) {
                    error(a[0] + ": no item " + a[1]);
                } else if (jeiReady()) {
                    final boolean uses = a[0].equalsIgnoreCase("showuses");
                    SmokeJeiPlugin.show(new ItemStack(item), uses);
                    waitTicks = 10;
                    report((uses ? "uses of " : "recipes of ") + a[1]);
                }
            }
            case "clickhere" -> { // clickhere [right]: click where the mouse is (after finditem)
                queue.addFirst("click " + lastX + " " + lastY + (a.length > 1 ? " " + a[1] : ""));
            }
            case "clickinv", "moveinv" -> { // clickinv <player inventory slot> [right]: 0-8 hotbar, 9-35 main inventory, on any container screen
                int want = Integer.parseInt(a[1]);
                Screen sc = mc.screen;
                if (!(sc instanceof AbstractContainerScreen<?> c)) throw new IllegalStateException("no container screen");
                int left = intField(c, "leftPos", "f_97735_", "field_2776"), top = intField(c, "topPos", "f_97736_", "field_2800");
                net.minecraft.world.inventory.Slot found = null;
                for (net.minecraft.world.inventory.Slot sl : c.getMenu().slots) {
                    if (sl.container == mc.player.getInventory() && sl.getContainerSlot() == want && sl.isActive()) found = sl;
                }
                if (found == null) throw new IllegalStateException("no inventory slot " + want + " on this screen");
                queue.addFirst((a[0].equalsIgnoreCase("moveinv") ? "move " : "click ") + (left + found.x + 8) + " " + (top + found.y + 8)
                        + (a.length > 2 && a[0].equalsIgnoreCase("clickinv") ? " " + a[2] : ""));
            }
            case "clickmenu" -> { // clickmenu <menu slot> [pickup|quickmove] [n] [stale]: the click AutoCraft's send makes, sent n times
                // inside this one command call: the same client tick, no mouse move and no delay between the clicks
                int want = Integer.parseInt(a[1]);
                String mode = "pickup";
                int times = 1;
                boolean stale = false;
                for (int i = 2; i < a.length; i++) { // the extra words in any order: the mode, how many clicks, the stale flag
                    String opt = a[i].toLowerCase(Locale.ROOT);
                    if (opt.equals("stale")) stale = true;
                    else if (opt.equals("pickup") || opt.equals("quickmove")) mode = opt;
                    else times = Integer.parseInt(opt);
                }
                Screen sc = mc.screen;
                if (!(sc instanceof AbstractContainerScreen<?> c)) {
                    error("clickmenu: no container screen");
                } else if (want < 0 || want >= c.getMenu().slots.size()) {
                    error("clickmenu: no menu slot " + want + " (this menu has " + c.getMenu().slots.size() + " slots)");
                } else {
                    AbstractContainerMenu menu = c.getMenu();
                    int sent = menu.getStateId(); // 1.20.1's packet carries the menu's own state id (gameMode has none of its own yet)
                    for (int i = 0; i < times; i++) {
                        if (stale) { // exactly AutoCraft's forceAnswer before its send: far ahead, so the server answers the click in full
                            for (int s = 0; s < 1000; s++) menu.incrementStateId();
                            sent = menu.getStateId();
                        }
                        mc.gameMode.handleInventoryMouseClick(menu.containerId, want, 0,
                                mode.equals("quickmove") ? ClickType.QUICK_MOVE : ClickType.PICKUP, mc.player);
                    }
                    report("CLICKMENU " + mode + " slot=" + want + " n=" + times + (stale ? " stale" : " fresh") + " state=" + sent);
                }
            }
            case "dumpmenu" -> { // dumpmenu: the whole open menu, so the test sees what one of those clicks did to every slot
                AbstractContainerMenu menu = (mc.screen instanceof AbstractContainerScreen<?> c
                        ? c.getMenu() : mc.player.containerMenu); // as the carried command reads the menu (1.20.1's creative screen has its own)
                report("MENU class=" + menu.getClass().getSimpleName() + " state=" + menu.getStateId() + " slots=" + menu.slots.size());
                report("MENU carried " + (menu.getCarried().isEmpty() ? "empty" : menuStack(menu.getCarried())));
                for (net.minecraft.world.inventory.Slot sl : menu.slots) {
                    if (!sl.getItem().isEmpty()) report("MENU " + sl.index + " " + menuStack(sl.getItem()));
                }
            }
            case "recipetree" -> treeErrors("recipetree", RecipeTrees.tree(mc, a, this::report)); // recipetree <item id> <max depth>: the crafting recipes as TREE lines
            case "chainrecipes" -> treeErrors("chainrecipes", RecipeTrees.chain(mc, a, this::report)); // chainrecipes <top amount> <recipe id> ...: a new chain group
            case "log" -> report("NOTE " + line.substring(line.indexOf(' ') + 1));
            case "probe" -> report("PROBE " + a[1] + " = " + expect.value(a[1])); // logs a probe's value
            case "scrolluntil" -> { // scrolluntil <path> <text> <max> [n]: scroll where the mouse is until the path's value contains the text
                final int max = Integer.parseInt(a[3]);
                final int done = a.length > 4 ? Integer.parseInt(a[4]) : 0;
                final String raw = String.valueOf(expect.value(a[1]));
                final String v = raw + " " + Expect.nameOf(raw); // an id also matches by its item's name
                if (v.toLowerCase(Locale.ROOT).contains(a[2].replace('_', ' ').toLowerCase(Locale.ROOT))) {
                    report("SCROLLED to " + a[2] + " after " + done);
                } else if (done >= max) {
                    error("scrolluntil: " + a[1] + " never contained " + a[2] + " (last " + v + ")");
                } else {
                    queue.addFirst("scrolluntil " + a[1] + " " + a[2] + " " + max + " " + (done + 1));
                    queue.addFirst("wait 2");
                    queue.addFirst("scroll here -1");
                }
            }
            case "waituntil" -> { // waituntil <path> <text> <max checks>: waits (5 ticks a check) until the path's value contains the text
                final int max = Integer.parseInt(a[3]);
                final int done = a.length > 4 ? Integer.parseInt(a[4]) : 0;
                final String v = String.valueOf(expect.value(a[1]));
                if (v.toLowerCase(Locale.ROOT).contains(a[2].toLowerCase(Locale.ROOT))) {
                    report("WAITED for " + a[1] + " " + a[2] + ": " + done * 5 + " ticks");
                } else if (done >= max) {
                    fails++;
                    report("gave up waiting for " + a[1] + " " + a[2] + " (last " + v + ")");
                    report("FAIL " + section + ": waituntil " + a[1] + " contains " + a[2] + " timed out after " + max * 5 + " ticks");
                } else {
                    queue.addFirst("waituntil " + a[1] + " " + a[2] + " " + max + " " + (done + 1));
                    queue.addFirst("wait 5");
                }
            }
            case "expectuntil" -> { // expectuntil <value> <op> <expected ...> <max ticks>: expect, re-checked every tick until it holds
                final String[] e = line.split("\\s+");
                final boolean retry = e[e.length - 1].startsWith("@");
                final int done = retry ? Integer.parseInt(e[e.length - 1].substring(1)) : 0;
                final int last = e.length - (retry ? 2 : 1);
                final int max = Integer.parseInt(e[last]);
                final String[] xw = line.split("\\s+", 4); // the expected text as written, as expect keeps it
                final String tail = xw.length > 3 ? xw[3] : "";
                final String expected = tail.replaceFirst("(^|\\s+)\\S+(\\s+@\\d+)?\\s*$", "");
                String got;
                try {
                    got = expect.value(e[1]);
                } catch (Throwable t) {
                    got = "ERROR " + (t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t);
                }
                String bad;
                try {
                    bad = got.startsWith("ERROR ") ? got : expect.check(got, e[2], expected);
                } catch (RuntimeException ex) {
                    bad = got + " (" + ex.getMessage() + ")";
                }
                final String what = section + ": " + e[1] + " " + e[2] + " " + expected;
                if (bad == null) {
                    passes++;
                    report("PASS " + what + (done > 0 ? " (after " + done + " ticks)" : ""));
                } else if (done >= max) {
                    fails++;
                    report("FAIL " + section + ": expectuntil " + e[1] + " " + e[2] + " " + expected + " timed out after " + max
                            + " ticks  -> got: " + (bad.length() > 300 ? bad.substring(0, 300) + "..." : bad));
                } else {
                    // re-queue the line as written so the expected text keeps its spacing
                    queue.addFirst(line.replaceFirst("\\s+@\\d+\\s*$", "") + " @" + (done + 1));
                }
            }
            case "requires", "unless" -> {
                // requires <item id>: the rest of the section is skipped unless that item exists.
                // unless <item id>: skipped when the item exists (e.g. a vanilla recipe a mod changes).
                final boolean has = hasItem(a[1]);
                final boolean ok = a[0].equals("unless") ? !has : has;
                if (!ok) {
                    int dropped = 0;
                    while (!queue.isEmpty() && !queue.peek().strip().startsWith("section ") && !queue.peek().strip().equals("quit")) {
                        queue.poll();
                        dropped++;
                    }
                    report("SKIP the rest of the section: " + line + " (" + dropped + " lines)");
                }
            }
            case "quit" -> {
                report("QUIT errors=" + errors + " passes=" + passes + " fails=" + fails);
                mc.stop();
            }
            default -> error("unknown command '" + line + "'");
        }
    }

    private Object originalPlatform; // the addon's ClientPlatform while serverpath off is active

    /** Swaps the addon's ClientPlatform for a proxy that answers canCraftOnServer() false (off), or puts the original back (on). */
    private void serverPath(boolean on) {
        try {
            Class<?> iface = Class.forName("neiaddon.platform.ClientPlatform", true, Thread.currentThread().getContextClassLoader());
            Object holder = iface.getField("HOLDER").get(null);
            java.lang.reflect.Field f = holder.getClass().getDeclaredField("platform");
            f.setAccessible(true);
            Object current = f.get(holder);
            if (on) {
                if (originalPlatform != null) f.set(holder, originalPlatform);
                originalPlatform = null;
            } else if (originalPlatform == null) {
                final Object original = current;
                if (original == null) throw new IllegalStateException("ClientPlatform is not set yet");
                originalPlatform = original;
                f.set(holder, java.lang.reflect.Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, m, args) -> {
                    if (m.getName().equals("canCraftOnServer")) return false;
                    try {
                        return m.invoke(original, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
            }
            report("serverpath " + (on ? "on" : "off"));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            error("serverpath " + (on ? "on" : "off") + " failed: " + e);
        }
    }

    /** An error: counts in errors and in fails, and prints an ERROR line and a FAIL line (the one a grep for ^FAIL finds). */
    private void error(String what) {
        errors++;
        report("ERROR " + what);
        fail(what);
    }

    /** A FAIL line for the section, counted in fails. */
    private void fail(String what) {
        fails++;
        report("FAIL " + section + ": " + (what.length() > 300 ? what.substring(0, 300) + "..." : what));
    }

    /** RecipeTrees and the like count their own errors: they go into errors and fails here. */
    private void treeErrors(String command, int n) {
        if (n <= 0) return;
        errors += n;
        fails += n;
        report("FAIL " + section + ": " + command + " logged " + n + " ERROR lines");
    }

    /** Set when finditem put text into EMI's search box: it is cleared again if the entry is not found. */
    private boolean emiSetBySearch;

    /**
     * The steps of finditem over EMI's list, one per tick (internal; finditem queues the first). {@code emifind search <tick>
     * <name>}: sets EMI's search text (first tick), then looks for the entry each tick, up to 20 ticks while the list
     * refreshes. {@code emifind page <n> <name>}: looks, then clicks EMI's next-page button, up to 40 pages. A miss clears the
     * search again when finditem set it; after a find the search text stays, so the entry stays under the mouse (clear it
     * with {@code emisearch}).
     */
    private void emiFind(Minecraft mc, String[] a) throws Exception {
        final String phase = a[1];
        final int n = Integer.parseInt(a[2]);
        final String want = String.join(" ", List.of(a).subList(3, a.length));
        if (phase.equals("search") && n == 0) {
            final String before = Setup.emiSearchText();
            if (!want.equals(before)) {
                if (!Setup.emiSearch(want)) {
                    error("finditem: no '" + want + "' in EMI's item list (EMI's search box is not usable)");
                    return;
                }
                emiSetBySearch = before != null && before.isEmpty();
            }
            queue.addFirst("emifind search 1 " + want);
            return;
        }
        if (findEntry(mc, "EMI's item list", want, 1, SmokeCore::emiListAt, true)) return;
        if (phase.equals("search")) {
            if (n < 20) {
                queue.addFirst("emifind search " + (n + 1) + " " + want);
                return;
            }
            queue.addFirst("emifind page 0 " + want); // the search did not show it on the first page: next pages
            return;
        }
        if (n < 40 && Setup.emiNextPage()) {
            queue.addFirst("emifind page " + (n + 1) + " " + want);
            queue.addFirst("wait 2");
            return;
        }
        if (emiSetBySearch) {
            Setup.emiSearch("");
            emiSetBySearch = false;
        }
        error("finditem: no '" + want + "' in EMI's item list (searched, " + n + " pages)");
        if (lastX >= 0) move(mc, lastX, lastY);
    }

    /** The flat world of the test: one layer of four sandstone blocks, no bedrock, desert biome, no structures. */
    private static WorldDimensions sandstoneDimensions(RegistryAccess ra) {
        HolderLookup.RegistryLookup<Biome> biomes = ra.lookupOrThrow(Registries.BIOME);
        FlatLevelGeneratorSettings flat = FlatLevelGeneratorSettings.getDefault(biomes,
                ra.lookupOrThrow(Registries.STRUCTURE_SET), ra.lookupOrThrow(Registries.PLACED_FEATURE))
                .withBiomeAndLayers(List.of(new FlatLayerInfo(4, Blocks.SANDSTONE)), Optional.empty(),
                        biomes.getOrThrow(Biomes.DESERT));
        return WorldPresets.createNormalWorldDimensions(ra).replaceOverworldGenerator(ra, new FlatLevelSource(flat));
    }

    /** Whether JEI's runtime is up; if not, counts the error. JEI's classes are touched only after this says yes. */
    private boolean jeiReady() {
        boolean ready;
        try {
            ready = SmokeJeiPlugin.ready();
        } catch (LinkageError e) {
            ready = false; // JEI is not installed: the plugin class cannot load
        }
        if (!ready) error("JEI runtime not ready");
        return ready;
    }

    /** Whether the registry has an item with that id. */
    private static boolean hasItem(String id) {
        final ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl);
    }

    /** How {@code dumpmenu} writes a stack of the menu: its item id and size, plus the damage when a tool has any. */
    private static String menuStack(ItemStack st) {
        return BuiltInRegistries.ITEM.getKey(st.getItem()) + " x" + st.getCount()
                + (st.getDamageValue() > 0 ? " damage=" + st.getDamageValue() : "");
    }

    /** What a finditem scan sees at a point: the entry's display name and the object that identifies the entry, or null. */
    private record Seen(String name, Object key) {}

    /** Looks at the entry under a point (GUI-scaled) of a panel. */
    @FunctionalInterface
    private interface Look {
        Seen at(double x, double y) throws Exception;
    }

    /**
     * The shared finditem search: scans the panel (x from {@code startX}, y from 2, steps of 4) for an entry whose name is the
     * wanted one (exact, else containing), then moves the mouse to the middle of that entry's slot.
     */
    private void findEntry(Minecraft mc, String what, String want, int startX, Look look) throws Exception {
        findEntry(mc, what, want, startX, look, false);
    }

    /** As above; {@code quiet}: a miss only returns false (the caller reports it), the mouse stays where it was. */
    private boolean findEntry(Minecraft mc, String what, String want, int startX, Look look, boolean quiet) throws Exception {
        if (want.isEmpty()) throw new IllegalArgumentException("finditem needs an item name");
        final Screen sc = mc.screen;
        if (sc == null) throw new IllegalStateException("no screen to search");
        double[] exact = null, partial = null;
        String exactName = null, partialName = null;
        for (int y = 2; y < sc.height && exact == null; y += 4) {
            for (int x = startX; x < sc.width && exact == null; x += 4) {
                final Seen s = look.at(x, y);
                if (s == null) continue;
                final String name = s.name().toLowerCase(Locale.ROOT);
                if (name.equals(want)) {
                    exact = new double[] {x, y};
                    exactName = s.name();
                } else if (partial == null && name.contains(want)) {
                    partial = new double[] {x, y};
                    partialName = s.name();
                }
            }
        }
        final double[] at = exact != null ? exact : partial;
        if (at == null) {
            if (quiet) return false;
            error("finditem: no '" + want + "' in " + what);
            if (lastX >= 0) move(mc, lastX, lastY); // put the mouse back where the test had it
            return false;
        }
        // the middle of that slot: step to its edges, as long as the same entry is under the point
        final Seen here = look.at(at[0], at[1]);
        double x0 = at[0], x1 = at[0], y0 = at[1], y1 = at[1];
        while (x0 > 0 && same(look.at(x0 - 1, at[1]), here)) x0--;
        while (x1 + 1 < sc.width && same(look.at(x1 + 1, at[1]), here)) x1++;
        while (y0 > 0 && same(look.at(at[0], y0 - 1), here)) y0--;
        while (y1 + 1 < sc.height && same(look.at(at[0], y1 + 1), here)) y1++;
        move(mc, Math.floor((x0 + x1) / 2), Math.floor((y0 + y1) / 2));
        report("FOUND '" + (exact != null ? exactName : partialName) + "' at " + (int) lastX + "," + (int) lastY);
        return true;
    }

    private static Method emiPresent, emiStackAt;

    /** Whether the addon is loaded and has EMI (its {@code EmiCompat.present()}), read by reflection. */
    private static boolean emiPresent() {
        try {
            if (emiPresent == null) emiPresent = Class.forName("neiaddon.EmiCompat").getMethod("present");
            return Boolean.TRUE.equals(emiPresent.invoke(null));
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    /** The item of EMI's list under a point, through the addon's {@code EmiCompat.sidebarStackAt}; null when none. */
    private static Seen emiListAt(double x, double y) throws ReflectiveOperationException {
        if (emiStackAt == null) emiStackAt = Class.forName("neiaddon.EmiCompat").getMethod("sidebarStackAt", int.class, int.class);
        final ItemStack stack = (ItemStack) emiStackAt.invoke(null, (int) x, (int) y);
        if (stack == null || stack.isEmpty()) return null;
        return new Seen(stack.getHoverName().getString(), String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem())));
    }

    private static boolean same(Seen a, Seen b) {
        return a != null && b != null && (a.key() == b.key() || Objects.equals(a.key(), b.key()));
    }

    /** The ingredient list entry under a point; the mouse is moved there with {@code onMove} only (no cursor move). */
    private Seen listAt(double x, double y) throws Exception {
        hover(Minecraft.getInstance(), x, y);
        final SmokeJeiPlugin.Hit hit = SmokeJeiPlugin.listHit();
        return hit == null ? null : new Seen(hit.name(), hit.ingredient());
    }

    private static Method cellAt;

    /** The bookmark panel's slot under a point, read through its private static {@code cellAt}; null without the addon. */
    private static Seen bookmarkAt(double x, double y) throws ReflectiveOperationException {
        if (cellAt == null) {
            cellAt = Class.forName("neiaddon.BookmarkPanel").getDeclaredMethod("cellAt", double.class, double.class);
            cellAt.setAccessible(true);
        }
        final Object cell = cellAt.invoke(null, x, y);
        if (cell == null) return null;
        final Object entry = call(cell, "entry"); // the bookmarked item behind the slot (Bookmarks.Entry)
        if (entry == null) return null;
        final Object key = entry.getClass().getField("key").get(entry); // Calculator.StackKey, null for an uninstalled item
        final String name = key != null
                ? ((ItemStack) key.getClass().getField("sample").get(key)).getHoverName().getString()
                : String.valueOf(call(entry, "itemId"));
        return new Seen(name, cell);
    }

    /** Calls a no-argument method by name, private ones included (records' accessors, the addon's private types). */
    private static Object call(Object o, String name) throws ReflectiveOperationException {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                final Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m.invoke(o);
            } catch (NoSuchMethodException e) {
                // look in the superclass
            }
        }
        final Method m = o.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(o);
    }

    private static Method onPress(Minecraft mc) throws NoSuchMethodException {
        return method(mc.mouseHandler.getClass(), "onPress", "m_91530_", "method_1601", long.class, int.class, int.class, int.class);
    }

    private static Method keyPress(Minecraft mc) throws NoSuchMethodException {
        return method(mc.keyboardHandler.getClass(), "keyPress", "m_90893_", "method_1466", long.class, int.class, int.class, int.class, int.class);
    }

    private void move(Minecraft mc, double gx, double gy) throws ReflectiveOperationException {
        Window w = mc.getWindow();
        lastX = gx;
        lastY = gy;
        double rx = gx * w.getScreenWidth() / w.getGuiScaledWidth();
        double ry = gy * w.getScreenHeight() / w.getGuiScaledHeight();
        GLFW.glfwSetCursorPos(w.getWindow(), rx, ry); // keep the real cursor (and its hover) where the test points
        hover(mc, gx, gy);
    }

    /** Moves the game's mouse to a point (GUI-scaled) through its handler only, leaving the real cursor where it is. */
    private static void hover(Minecraft mc, double gx, double gy) throws ReflectiveOperationException {
        Window w = mc.getWindow();
        double rx = gx * w.getScreenWidth() / w.getGuiScaledWidth();
        double ry = gy * w.getScreenHeight() / w.getGuiScaledHeight();
        method(mc.mouseHandler.getClass(), "onMove", "m_91561_", "method_1600", long.class, double.class, double.class)
                .invoke(mc.mouseHandler, w.getWindow(), rx, ry);
    }

    /** A private method by its Mojang, SRG or intermediary name (whichever the running game uses). */
    private static Method method(Class<?> owner, String mojang, String srg, String intermediary, Class<?>... params)
            throws NoSuchMethodException {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            for (String n : new String[] {mojang, srg, intermediary}) {
                try {
                    Method m = c.getDeclaredMethod(n, params);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException ignored) {
                }
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + mojang);
    }

    /** A field of a screen class by its Mojang, SRG or intermediary name. */
    private static int intField(Object obj, String... names) throws ReflectiveOperationException {
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
            for (String n : names) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(n);
                    f.setAccessible(true);
                    return f.getInt(obj);
                } catch (NoSuchFieldException ignored) {
                }
            }
        }
        throw new NoSuchFieldException(names[0]);
    }

    /** The modifier keys (GLFW key codes) a GLFW modifier mask names: shift, ctrl, alt. */
    private static List<Integer> modifierKeys(int mods) {
        List<Integer> keys = new ArrayList<>();
        if ((mods & GLFW.GLFW_MOD_SHIFT) != 0) keys.add(GLFW.GLFW_KEY_LEFT_SHIFT);
        if ((mods & GLFW.GLFW_MOD_CONTROL) != 0) keys.add(GLFW.GLFW_KEY_LEFT_CONTROL);
        if ((mods & GLFW.GLFW_MOD_ALT) != 0) keys.add(GLFW.GLFW_KEY_LEFT_ALT);
        return keys;
    }

    /** Holds the keys that are not held yet; returns those, so the caller releases only what it added. */
    private static List<Integer> hold(List<Integer> keys) {
        List<Integer> added = new ArrayList<>();
        for (int k : keys) {
            if (HELD.add(k)) added.add(k);
        }
        return added;
    }

    private static int mods(String[] a, int from) {
        int mods = 0;
        for (int i = from; i < a.length; i++) mods |= switch (a[i]) {
            case "shift" -> GLFW.GLFW_MOD_SHIFT;
            case "ctrl" -> GLFW.GLFW_MOD_CONTROL;
            case "alt" -> GLFW.GLFW_MOD_ALT;
            default -> throw new IllegalArgumentException("unknown modifier " + a[i]);
        };
        return mods;
    }

    private static int keyCode(String name) {
        String n = name.toUpperCase(Locale.ROOT);
        return switch (n) {
            case "ESC", "ESCAPE" -> GLFW.GLFW_KEY_ESCAPE;
            case "ENTER", "RETURN" -> GLFW.GLFW_KEY_ENTER;
            case "BACKSPACE" -> GLFW.GLFW_KEY_BACKSPACE;
            case "TAB" -> GLFW.GLFW_KEY_TAB;
            case "SPACE" -> GLFW.GLFW_KEY_SPACE;
            case "DELETE" -> GLFW.GLFW_KEY_DELETE;
            case "SHIFT" -> GLFW.GLFW_KEY_LEFT_SHIFT;
            case "CTRL", "CONTROL" -> GLFW.GLFW_KEY_LEFT_CONTROL;
            case "ALT" -> GLFW.GLFW_KEY_LEFT_ALT;
            case "UP" -> GLFW.GLFW_KEY_UP;
            case "DOWN" -> GLFW.GLFW_KEY_DOWN;
            case "LEFT" -> GLFW.GLFW_KEY_LEFT;
            case "RIGHT" -> GLFW.GLFW_KEY_RIGHT;
            case "PAGEUP" -> GLFW.GLFW_KEY_PAGE_UP;
            case "PAGEDOWN" -> GLFW.GLFW_KEY_PAGE_DOWN;
            case "HOME" -> GLFW.GLFW_KEY_HOME;
            case "KP0" -> GLFW.GLFW_KEY_KP_0;
            case "F7" -> GLFW.GLFW_KEY_F7;
            case "END" -> GLFW.GLFW_KEY_END;
            default -> {
                if (n.length() == 1 && n.charAt(0) >= 'A' && n.charAt(0) <= 'Z') yield GLFW.GLFW_KEY_A + (n.charAt(0) - 'A');
                if (n.length() == 1 && n.charAt(0) >= '0' && n.charAt(0) <= '9') yield GLFW.GLFW_KEY_0 + (n.charAt(0) - '0');
                if (n.matches("F([1-9]|1[0-2])")) yield GLFW.GLFW_KEY_F1 + Integer.parseInt(n.substring(1)) - 1;
                throw new IllegalArgumentException("unknown key " + name);
            }
        };
    }

    private void pollCommandsFile() {
        try {
            long size = Files.size(commands);
            if (size <= commandsRead) return;
            byte[] all = Files.readAllBytes(commands);
            String fresh = new String(all, (int) commandsRead, all.length - (int) commandsRead, StandardCharsets.UTF_8);
            int lastNl = fresh.lastIndexOf('\n');
            if (lastNl < 0) return; // wait for a complete line
            commandsRead += fresh.substring(0, lastNl + 1).getBytes(StandardCharsets.UTF_8).length;
            queue.addAll(List.of(fresh.substring(0, lastNl).split("\n")));
        } catch (IOException e) {
            LOG.warn("[NEIF-SMOKE] cannot read {}: {}", commands, e.toString());
        }
    }

    private synchronized void report(String msg) {
        LOG.info("[NEIF-SMOKE] {}", msg);
        try {
            Files.writeString(out, msg + "\n", StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }
}
