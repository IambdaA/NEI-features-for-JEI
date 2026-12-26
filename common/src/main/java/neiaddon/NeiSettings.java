package neiaddon;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import neiaddon.config.ConfigSpec;
import neiaddon.event.EventPriority;
import neiaddon.event.ScreenEvent;
import neiaddon.event.SubscribeEvent;

/**
 * This addon's settings, drawn and laid out like NEI's options screen ({@code GuiOptionList}): a column of at most 320
 * pixels with a thin black scroll bar on its right, drawn only when the page scrolls (#45), the full
 * background of vanilla's own menus behind everything ({@link Screen#renderBackground(GuiGraphics)}: darkened dirt
 * without a world, darkened world in one; also #45), the page's name centered at the top and a Back
 * button at the bottom. A page lists its options as:
 * <ul>
 * <li>a full-width button that opens a sub page,</li>
 * <li>a full-width button that cycles a choice (Cheat Mode),</li>
 * <li>the option's name on the left and its value as a button on the right (Yes / No, Enabled / Disabled, a name),</li>
 * <li>the option's name on the left and a text field on the right for a number or a color,</li>
 * <li>the option's name on the left and a row of 20 x 20 icon buttons (Utilities, Gamemodes): a lit button is on, left
 * click turns one on and right click off.</li>
 * <li>JEI's own settings ({@link JeiSettings}), one page per JEI category: the same layouts as above, a toggle or a
 * choice, or a text field that JEI checks when the field is left (a red outline when JEI refuses the text).</li>
 * </ul>
 * The mouse and keys come through screen events, like the other screens of this addon. The screen does not pause the
 * game. Esc goes back one page at a time (#45): from a sub page to its parent page, from the root page to
 * the screen the settings were opened from.
 *
 * <p>
 * Ported from GTNH NotEnoughItems (LGPL-3.0-or-later).
 */
public final class NeiSettings extends Screen {

    private static final int LIST_TOP = 20;
    private static final int ROW_H = 24;
    private static final int BTN_H = 20;
    private static final int PREFIX_X = 10;
    private static final int MAX_SLOT_W = 320;
    private static final int LEFT_PAD = 24;
    private static final int RIGHT_PAD = 20;
    private static final int BAR_W = 6;
    private static final int MAX_FIELD_W = 100;
    /** Longest text a JEI field takes (JEI's colour list is several hundred characters). */
    private static final int JEI_TEXT_MAX = 8192;
    private static final int ICON = 24;
    private static final int SHEET = 512;

    private static final ResourceLocation SPRITES = new ResourceLocation(NeiAddon.MODID, "textures/nei_sprites.png");
    private static final ResourceLocation DIRT = new ResourceLocation("minecraft", "textures/block/dirt.png");
    private static final ResourceLocation WIDGETS = new ResourceLocation("minecraft:textures/gui/widgets.png");

    private enum Kind {
        PAGE, ACTION, TOGGLE, NUMBER, CHOICE, COLOR, ICONS, JEI_TOGGLE, JEI_CHOICE, JEI_TEXT, HEADER, SEARCH
    }

    /** One icon button of an icon row: its name (the tooltip), the yes/no it sets and where its picture is on the sheet (or an item stack). */
    private record Icon(String name, ConfigSpec.BooleanValue value, int u, int v, Item item) {

        Icon(String name, ConfigSpec.BooleanValue value, int u, int v) {
            this(name, value, u, v, null);
        }
    }

    private record Box(int x, int w) {}

    /** One line of a page. */
    private static final class Entry {

        final Kind kind;
        final String label;
        final String tip;
        ConfigSpec.ConfigValue<?> value;
        String[] names;
        int min;
        int max;
        Page page;
        Runnable action;
        boolean prefixed;
        List<Icon> icons;
        /** JEI's config value of a JEI_ entry (read live, never cached); null for the other kinds. */
        Object jei;
        /** The second button of a row that holds two half-width buttons (the grid at the foot of the main page). */
        Entry mate;
        /** Text typed into a JEI_TEXT field that JEI refused, shown until it is fixed. */
        String edit;
        /** A JEI_TEXT field whose text JEI refused: its outline is red. */
        boolean bad;

        Entry(Kind kind, String label, String tip) {
            this.kind = kind;
            this.label = label == null ? "" : label;
            this.tip = tip == null ? "" : tip;
        }
    }

    private static final class Page {

        final String id;
        final String title;
        final List<Entry> entries = new ArrayList<>();
        /** The search page: every setting of the NEI pages, and the field that narrows them down. */
        List<Entry> all;
        Entry search;
        /** The root page's own rows, shown while the search field is empty (the field sits above them). */
        List<Entry> home;
        /** Which tip key the next entry takes ({@code tip} when null). */
        private String nextTip;

        Page(String id) {
            this.id = id;
            String k = "neiaddon.options.page." + id;
            this.title = Lang.get(k);
        }

        private String key(String entry) {
            return "neiaddon.options." + id + "." + entry;
        }

        private String tipOf(String entry) {
            String k = key(entry) + "." + (nextTip == null ? "tip" : nextTip);
            nextTip = null;
            return Lang.has(k) ? Lang.get(k) : "";
        }

        private String[] namesOf(String entry, String[] names) {
            String[] out = new String[names.length];
            for (int i = 0; i < names.length; i++) out[i] = Lang.get(key(entry) + "." + names[i]);
            return out;
        }

        private static String word(String w) {
            String k = "neiaddon.options.word." + w;
            return Lang.get(k);
        }

        /** Collects the settings of {@code from} and the pages under it, each once. */
        static void collect(Page from, List<Entry> out) {
            for (Entry e : from.entries) {
                if (e.kind == Kind.PAGE) collect(e.page, out);
                else if (e.value != null || e.icons != null) {
                    if (!out.contains(e)) out.add(e);
                }
            }
        }

        /** A search page over {@code root}: the field first, then the settings whose name, tip or value names hold every word typed. */
        static Page searchPage(Page root) {
            Page p = new Page("search");
            p.all = new ArrayList<>();
            collect(root, p.all);
            p.search = new Entry(Kind.SEARCH, "", "");
            p.refilter("");
            return p;
        }

        /** Puts the search field above this page's rows: typing swaps the rows for the matching settings. */
        Page searchable() {
            all = new ArrayList<>();
            collect(this, all);
            search = new Entry(Kind.SEARCH, "", "");
            home = new ArrayList<>(entries);
            refilter("");
            return this;
        }

        /** Pairs the rows from {@code start} on into rows of two half-width buttons (an odd last one keeps its full row). */
        Page grid(int start) {
            List<Entry> rows = new ArrayList<>(entries.subList(start, entries.size()));
            while (entries.size() > start) entries.remove(entries.size() - 1);
            for (int i = 0; i < rows.size(); i += 2) {
                Entry a = rows.get(i);
                if (i + 1 < rows.size()) a.mate = rows.get(i + 1);
                entries.add(a);
            }
            return this;
        }

        void refilter(String query) {
            entries.clear();
            entries.add(search);
            String[] words = query.toLowerCase(java.util.Locale.ROOT).trim().split("\\s+");
            if (words.length == 1 && words[0].isEmpty()) {
                if (home != null) entries.addAll(home);
                return;
            }
            for (Entry e : all) {
                StringBuilder hay = new StringBuilder(e.label).append(' ').append(e.tip);
                if (e.names != null) for (String n : e.names) hay.append(' ').append(n);
                if (e.icons != null) for (Icon i : e.icons) hay.append(' ').append(i.name());
                String h = hay.toString().toLowerCase(java.util.Locale.ROOT);
                boolean hit = true;
                for (String w : words) if (!h.contains(w)) hit = false;
                if (hit) entries.add(e);
            }
        }

        private Entry add(Kind kind, String label, String tip) {
            Entry e = new Entry(kind, label, tip);
            entries.add(e);
            return e;
        }

        /** The next entry shows the tip {@code <entry>.<suffix>} instead of {@code <entry>.tip}. */
        Page tip(String suffix) {
            nextTip = suffix;
            return this;
        }

        Page sub(Page child) {
            add(Kind.PAGE, child.title, "").page = child;
            return this;
        }

        Page action(String id, Runnable run) {
            add(Kind.ACTION, Lang.get(key(id)), tipOf(id)).action = run;
            return this;
        }

        Page toggle(String id, ConfigSpec.BooleanValue v, String off, String on) {
            Entry e = add(Kind.TOGGLE, Lang.get(key(id)), tipOf(id));
            e.value = v;
            e.names = new String[] { word(off), word(on) };
            e.prefixed = true;
            return this;
        }

        Page toggle(String id, ConfigSpec.BooleanValue v) {
            return toggle(id, v, "no", "yes");
        }

        Page enabled(String id, ConfigSpec.BooleanValue v) {
            return toggle(id, v, "disabled", "enabled");
        }

        Page number(String id, ConfigSpec.IntValue v, int min, int max) {
            Entry e = add(Kind.NUMBER, Lang.get(key(id)), tipOf(id));
            e.value = v;
            e.min = min;
            e.max = max;
            e.prefixed = true;
            return this;
        }

        /** A choice with its name on the left, the chosen value as a button on the right. */
        Page choice(String id, ConfigSpec.IntValue v, String... names) {
            Entry e = add(Kind.CHOICE, Lang.get(key(id)), tipOf(id));
            e.value = v;
            e.names = namesOf(id, names);
            e.min = 0;
            e.max = names.length - 1;
            e.prefixed = true;
            return this;
        }

        /** A choice that is one full-width button showing the chosen value. */
        Page cycle(String id, ConfigSpec.IntValue v, String... names) {
            Entry e = add(Kind.CHOICE, "", tipOf(id));
            e.value = v;
            e.names = namesOf(id, names);
            e.min = 0;
            e.max = names.length - 1;
            return this;
        }

        Page color(String id, ConfigSpec.IntValue v) {
            Entry e = add(Kind.COLOR, Lang.get(key(id)), tipOf(id));
            e.value = v;
            e.min = 0;
            e.max = 0xFFFFFF;
            e.prefixed = true;
            return this;
        }

        Page icons(String id, Icon... icons) {
            Entry e = add(Kind.ICONS, Lang.get(key(id)), tipOf(id));
            e.icons = List.of(icons);
            e.prefixed = true;
            return this;
        }

        /** A section title inside a page (one of JEI's categories): centered text, not clickable. */
        Page header(String title) {
            add(Kind.HEADER, title, "");
            return this;
        }

        /** One of JEI's config values: a toggle, a choice or a typed text, with its name on the left. */
        Page jei(Object v) {
            Kind kind = JeiSettings.isToggle(v) ? Kind.JEI_TOGGLE : JeiSettings.choices(v).isEmpty() ? Kind.JEI_TEXT : Kind.JEI_CHOICE;
            Entry e = add(kind, JeiSettings.name(v), JeiSettings.description(v));
            e.jei = v;
            e.prefixed = true;
            return this;
        }
    }

    // ---------------------------------------------------------------- the pages (NEI's structure)

    private static Page root(Screen[] holder) {
        Page highlight = new Page("highlight")
            .toggle("highlight_tooltips", AddonConfig.HUD_ENABLED, "hidden", "shown")
            .number("horizontal_position", AddonConfig.HUD_X, 0, 10000)
            .number("vertical_position", AddonConfig.HUD_Y, 0, 10000)
            .toggle("show_mod_name", AddonConfig.HUD_SHOW_MOD)
            .toggle("show_registry_id", AddonConfig.HUD_SHOW_ID);
        Page bookmarks = new Page("bookmarks")
            .toggle("bookmarks_panel_visibility", AddonConfig.BM_VISIBLE, "hidden", "visible")
            .toggle("world_specific", AddonConfig.BM_WORLD_SPECIFIC)
            .toggle("rei_style_animation_in_bookmarks", AddonConfig.BM_ANIMATION)
            .toggle("item_appearing_animation", AddonConfig.BM_APPEAR_ANIMATION)
            .toggle("group_missing_items", AddonConfig.BM_GROUP_MISSING)
            .choice("show_recipe_tooltips_in_bookmarks", AddonConfig.BM_TOOLTIP_MODE, "none", "in_horizontal_view", "in_vertical_view", "always")
            .choice("show_recipe_marker", AddonConfig.BM_MARKER_MODE, "first_result", "every_result_r", "background")
            .number("chain_tooltip_rows", AddonConfig.BM_TIP_ROWS, 0, 50)
            .toggle("chain_tooltip_vertical", AddonConfig.BM_TIP_VERTICAL)
            .toggle("jeis_bookmark_button_fills_this_panel", AddonConfig.BM_JEI_BOOKMARKS)
            .toggle("warn_about_jei_plus_plus", AddonConfig.WARN_JEI_PLUS_PLUS)
            .number("panel_margin_top", AddonConfig.BM_MARGIN_TOP, 0, 400)
            .number("panel_margin_left", AddonConfig.BM_MARGIN_LEFT, 0, 400)
            .number("bookmark_scale", AddonConfig.BM_SCALE, 50, 100)
                        .color("recipe_marker_color", AddonConfig.BM_MARKER_COLOR)
            .toggle("show_handler_icon", AddonConfig.BM_HANDLER_ICON)
            .number("handler_icon_scale", AddonConfig.BM_HANDLER_ICON_SCALE, 50, 200)
            .toggle("bookmark_items_with_recipe", AddonConfig.BM_ITEMS_WITH_RECIPE)
            .toggle("bookmark_recipe_with_count", AddonConfig.BM_RECIPE_WITH_COUNT)
            .toggle("highlight_chain_items", AddonConfig.HIGHLIGHT_CHAIN)
            .toggle("tree_zoom_without_ctrl", AddonConfig.TREE_ZOOM_WITHOUT_CTRL)
            .toggle("compact_fluid_amounts", AddonConfig.FLUID_COMPACT);
        Page craftables = new Page("craftables")
            .enabled("craftables_panel_visibility", AddonConfig.CRAFTABLES_ENABLED)
            .number("rows", AddonConfig.CRAFTABLES_ROWS, 1, 5)
            .toggle("show_favorites_only", AddonConfig.CRAFTABLES_FAVORITES_ONLY);
        Page zoom = new Page("zoom")
            .enabled("item_zoom_panel_visibility", AddonConfig.ZOOM_ENABLED)
            .enabled("nei_overlays_only", AddonConfig.ZOOM_OVERLAYS_ONLY)
            .enabled("show_only_solid_items", AddonConfig.ZOOM_ONLY_SOLID)
            .choice("preferred_side", AddonConfig.ZOOM_SIDE, "auto", "left", "right")
            .enabled("display_help_text", AddonConfig.ZOOM_HELP)
            .number("zoom_amount", AddonConfig.ZOOM_AMOUNT, 0, 1000)
            .toggle("display_name", AddonConfig.ZOOM_NAME, "hide", "show")
            .color("display_name_color", AddonConfig.ZOOM_NAME_COLOR);
        Page recipes = new Page("recipes")
            .toggle("recipe_search_field", AddonConfig.RECIPE_SEARCH)
            .toggle("favorite_recipes_first", AddonConfig.RECIPE_SORT_FAVORITES)
            .toggle("scroll_to_pick_favorite_result", AddonConfig.HEART_SCROLL_RESULT)
            .toggle("highlight_present_item", AddonConfig.HIGHLIGHT_PRESENT);
        Page favorites = new Page("favorites")
            .toggle("show_recipe_tooltips_in_right_panel", AddonConfig.RECIPE_TIP_LIST)
            .toggle("show_recipe_tooltips_in_recipe_gui", AddonConfig.RECIPE_TIP_GUI)
            .number("depth", AddonConfig.FAVORITES_DEPTH, 0, 100)
            .toggle("generate_single_recipe_favorites", AddonConfig.FAVORITES_AUTO);
        Page history = new Page("history")
            .toggle("history_as_wide_as_preferred_side", AddonConfig.HISTORY_MATCH_LIST);
        Page inventory = new Page("inventory")
            .cycle("cheat_mode", AddonConfig.CHEAT_MODE, "recipe_mode", "utility_mode", "cheat_mode")
            .icons("utilities",
                new Icon(Lang.get("neiaddon.options.inventory.utilities.time"), AddonConfig.UTIL_TIME, UtilityBar.Kind.NOON.u, UtilityBar.Kind.NOON.v),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.rain"), AddonConfig.UTIL_RAIN, UtilityBar.Kind.RAIN.u, UtilityBar.Kind.RAIN.v),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.heal"), AddonConfig.UTIL_HEAL, UtilityBar.Kind.HEAL.u, UtilityBar.Kind.HEAL.v),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.delete"), AddonConfig.UTIL_DELETE, UtilityBar.Kind.DELETE.u, UtilityBar.Kind.DELETE.v),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.magnet"), AddonConfig.UTIL_MAGNET, UtilityBar.Kind.MAGNET.u, UtilityBar.Kind.MAGNET.v),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.gamemode"), AddonConfig.UTIL_GAMEMODE, UtilityBar.Kind.GAMEMODE.u, UtilityBar.Kind.GAMEMODE.v),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.enchant"), AddonConfig.UTIL_ENCHANT, -1, -1, Items.DIAMOND_SWORD),
                new Icon(Lang.get("neiaddon.options.inventory.utilities.potion"), AddonConfig.UTIL_POTION, -1, -1, Items.POTION))
            .icons("gamemodes",
                new Icon(Lang.get("neiaddon.options.inventory.gamemodes.creative"), AddonConfig.GM_CREATIVE, UtilityBar.CREATIVE_ICON[0], UtilityBar.CREATIVE_ICON[1]),
                new Icon(Lang.get("neiaddon.options.inventory.gamemodes.adventure"), AddonConfig.GM_ADVENTURE, UtilityBar.ADVENTURE_ICON[0], UtilityBar.ADVENTURE_ICON[1]))
            .sub(bookmarks)
            .sub(recipes)
            .sub(history)
            .sub(craftables)
            .sub(zoom)
            .sub(favorites)
            .toggle("show_hotkeys_help_text", AddonConfig.HOTKEYS_HELP)
            .toggle("show_hotkeys", AddonConfig.SHOW_HOTKEYS)
            .toggle("show_item_quantity_widget", AddonConfig.QUANTITY_WIDGET)
            .enabled("autocrafting", AddonConfig.AUTOCRAFTING)
            .tip("tip_emi")
            .enabled("collapsible_item_groups", AddonConfig.COLLAPSIBLE_ITEMS)
            .enabled("subsets", AddonConfig.SUBSETS)
            .choice("subsets_widget_position", AddonConfig.SUBSETS_POSITION, "bottom", "top")
            .enabled("restore_inventory_layout", AddonConfig.AUTOCRAFTING_RESTORE)
            .number("autocrafting_speed", AddonConfig.AUTOCRAFTING_SPEED, 0, 4096)
            .toggle("release_note_in_chat", AddonConfig.RELEASE_NOTE)
            .toggle("emi_note_in_chat", AddonConfig.EMI_NOTE)
            .toggle("ftb_sidebar_left", AddonConfig.FTB_MOVE)
            .toggle("ftb_cheat_hidden", AddonConfig.FTB_ABSORB)
            .enabled("item_untranslator", AddonConfig.UNTRANSLATE)
            .number("item_quantity", AddonConfig.ITEM_QUANTITY, 0,
                Integer.MAX_VALUE);
        Page world = new Page("world").sub(highlight);
        Page dumps = new Page("dumps")
            .action("dump_items", DataDumps::items)
            .action("dump_blocks", DataDumps::blocks)
            .action("dump_potion_effects", DataDumps::effects)
            .action("dump_potions", DataDumps::potions)
            .action("dump_entities", DataDumps::entities)
            .action("dump_enchantments", DataDumps::enchantments)
            .action("dump_biomes", DataDumps::biomes)
            .action("dump_jei_item_list", DataDumps::jeiItems);
        Page tools = new Page("tools").sub(dumps);
        Page share = new Page("share")
            .action("copy", () -> say(SettingsShare.copy()))
            .action("paste", () -> say(SettingsShare.paste()));
        for (int slot = 1; slot <= SettingsShare.SLOTS; slot++) {
            int n = slot;
            share.action("save_" + n, () -> say(SettingsShare.save(n)));
            share.action("load_" + n, () -> say(SettingsShare.load(n)));
        }
        Page base = new Page("main").sub(inventory)
            .sub(world)
            .sub(tools);
        int gridStart = base.entries.size();
        base.sub(share);
        // #45: the "JEI Options" row itself only shows when JEI's own settings can actually be read
        // (no JEI installed, or no world yet: the row used to sit there and its click did nothing)
        // #61: with EMI installed, EMI's settings get a row too (or the only row), and with both a small menu picks one
        Runnable openJei = () -> {
            // a config GUI mod registered for JEI (mezz's): its screen is the one JEI's own wrench used to open
            Screen nativeScreen = JeiSettings.nativeScreen(holder[0]);
            if (nativeScreen != null) {
                McCompat.setScreen(nativeScreen);
                return;
            }
            List<JeiSettings.Category> categories = JeiSettings.categories();
            if (categories.isEmpty()) return;
            // one page in JEI's own order, each category under its title
            Page jeiPage = new Page("jei");
            for (JeiSettings.Category category : categories) {
                jeiPage.header(category.title());
                for (Object value : category.values()) jeiPage.jei(value);
            }
            McCompat.setScreen(new NeiSettings(holder[0], jeiPage));
        };
        boolean emiRow = false;
        emiRow = EmiCompat.installed();
        switch (viewerRows(JeiSettings.available(), emiRow)) {
            case JEI -> base.action("jei_options", openJei);
            case EMI -> base.action("emi_options", () -> EmiCompat.openSettings(holder[0]));
            case BOTH -> base.sub(new Page("viewer").action("jei", openJei)
                .action("emi", () -> EmiCompat.openSettings(holder[0])));
            default -> {}
        }
        if (GuideLink.available()) base.action("guide", GuideLink::open);
        base.action("report_issues",
            () -> net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(ReleaseNote.URL, holder[0], true));
        return base.grid(gridStart).searchable();
    }

    /** Which recipe viewer rows the main page shows (#61): one per viewer that has settings, a menu when both do. */
    enum Viewers { NONE, JEI, EMI, BOTH }

    static Viewers viewerRows(boolean jei, boolean emi) {
        return jei ? (emi ? Viewers.BOTH : Viewers.JEI) : emi ? Viewers.EMI : Viewers.NONE;
    }

    /** For the driver's checks: the class of the settings screen a config GUI mod gives JEI, "none" without one. */
    public static String jeiNativeScreen() {
        Screen s = JeiSettings.nativeScreen(null);
        return s == null ? "none" : s.getClass()
            .getName();
    }

    /** For the driver's checks: the rows {@link #viewerRows} gives when the viewers named in {@code have} ("jei", "emi") are there. */
    public static String viewerRowsName(String have) {
        return viewerRows(have.contains("jei"), have.contains("emi")).name();
    }

    /** The settings screen, for the loader's mod list button. */
    public static Screen create(Screen parent) {
        Screen[] holder = new Screen[1];
        Page root = root(holder);
        NeiSettings screen = new NeiSettings(parent, root);
        holder[0] = screen;
        return screen;
    }

    /** The settings screen already on its search page (the same page the first row of the main page opens). */
    public static void openSearch(Screen parent) {
        Screen[] holder = new Screen[1];
        NeiSettings screen = new NeiSettings(parent, root(holder));
        holder[0] = screen;
        screen.focus = screen.page.search;
        McCompat.setScreen(screen);
    }

    public static void open(Screen parent) {
        McCompat.setScreen(create(parent));
    }

    // ---------------------------------------------------------------- the screen

    /** The line the last copy / apply / profile click left; it replaces the title for a few seconds. */
    private static String status = "";
    private static long statusAt;

    private static void say(String text) {
        status = text;
        statusAt = System.currentTimeMillis();
    }

    private final Screen parent;
    private final Page page;
    private int scroll;
    private Entry focus;
    private String text = "";
    private int caret;
    private boolean dragging;
    private int dragGrab;

    private NeiSettings(Screen parent, Page page) {
        super(Component.literal(page.title));
        this.parent = parent;
        this.page = page;
        if (page.search != null && page.home == null) focus = page.search;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Esc: back one page, the same screen the Back button opens (#45): a sub page returns to its
     * parent page, the root page returns to the screen the settings were opened from. The old code unwound the
     * whole parent chain, so Esc from any sub page jumped straight out of the settings. */
    @Override
    public void onClose() {
        McCompat.setScreen(parent);
    }

    private static String shown(Entry e) {
        return switch (e.kind) {
            case TOGGLE -> e.names[(Boolean) e.value.get() ? 1 : 0];
            case CHOICE -> e.names[Math.max(0, Math.min((Integer) e.value.get(), e.names.length - 1))];
            case JEI_TOGGLE -> Lang.get(JeiSettings.isOn(e.jei) ? "neiaddon.options.word.yes" : "neiaddon.options.word.no");
            case JEI_CHOICE -> JeiSettings.shown(e.jei);
            default -> e.label;
        };
    }

    /** The text of a field when it is not being edited. */
    private static String display(Entry e) {
        if (e.kind == Kind.SEARCH) return e.edit == null ? "" : e.edit;
        if (e.kind == Kind.JEI_TEXT) return e.edit != null ? e.edit : JeiSettings.text(e.jei);
        return e.kind == Kind.COLOR ? String.format("#%06X", (Integer) e.value.get()) : String.valueOf(e.value.get());
    }

    @SuppressWarnings("unchecked")
    private static void setInt(Entry e, int v, boolean save) {
        ((ConfigSpec.ConfigValue<Integer>) e.value).set(Math.max(e.min, Math.min(e.max, v)));
        if (save) e.value.save();
    }

    private static void click() {
        Minecraft.getInstance()
            .getSoundManager()
            .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    // ---------------------------------------------------------------- geometry

    private int slotW() {
        return Math.min(width - 80, MAX_SLOT_W);
    }

    private int slotX() {
        return (width - slotW()) / 2;
    }

    private int listH() {
        return height - 50;
    }

    private int listBottom() {
        return LIST_TOP + listH();
    }

    private int contentX() {
        return slotX() + LEFT_PAD;
    }

    private int contentW() {
        return slotW() - LEFT_PAD - RIGHT_PAD;
    }

    private int barX() {
        return slotX() + slotW() - RIGHT_PAD + (RIGHT_PAD - BAR_W) / 2;
    }

    private int maxScroll() {
        return Math.max(0, page.entries.size() * ROW_H - (listH() - 8));
    }

    private int rowY(int i) {
        return LIST_TOP + 4 + i * ROW_H - scroll + 2;
    }

    private int thumbH() {
        int total = page.entries.size() * ROW_H + 8;
        return Math.max(32, Math.min(listH(), (int) ((long) listH() * listH() / Math.max(1, total))));
    }

    private int thumbY() {
        int ms = maxScroll();
        return ms == 0 ? LIST_TOP : LIST_TOP + (int) ((long) (listH() - thumbH()) * scroll / ms);
    }

    private int backW() {
        return Math.min(200, width - 40);
    }

    private boolean overBack(double mx, double my) {
        int x = (width - backW()) / 2;
        return mx >= x && mx < x + backW() && my >= height - 25 && my < height - 25 + BTN_H;
    }

    /** Where an entry's button (or text field, or icon row) is, across the page's column. */
    private Box box(Entry e, Font font) {
        int cx = contentX();
        int cw = contentW();
        switch (e.kind) {
            case TOGGLE, CHOICE, JEI_TOGGLE, JEI_CHOICE -> {
                if (!e.prefixed) return new Box(cx, cw);
                int w = Math.max(60, font.width(shown(e)) + 8);
                return new Box(cx + cw - w, w);
            }
            case NUMBER, COLOR, JEI_TEXT -> {
                int prefixW = font.width(e.label) + PREFIX_X;
                int w = Math.max(60, Math.min(MAX_FIELD_W, cw - prefixW) - 16);
                return new Box(cx + cw - w, w);
            }
            case ICONS -> {
                int w = 24 * e.icons.size() - 4;
                return new Box(cx + cw - w, w);
            }
            default -> {
                return e.mate == null ? new Box(cx, cw) : new Box(cx, halfW());
            }
        }
    }

    private int halfW() {
        return (contentW() - 4) / 2;
    }

    /** The right-hand button of a row of two. */
    private Box mateBox() {
        return new Box(contentX() + halfW() + 4, contentW() - halfW() - 4);
    }

    // ---------------------------------------------------------------- drawing

    /** NEI's button, cut from the game's widgets.png like LayoutManager.drawButtonBackground: 0 disabled, 1 normal, 2 hovered. */
    static void button(GuiGraphics g, Font font, int x, int y, int w, int h, String label, int type) {
        int tiles = 0;
        int ew = w;
        if (w / 2 > 100) {
            tiles = (w - 200) / 50 + 1;
            ew = 200;
        }
        int w1 = ew / 2;
        int h1 = h / 2;
        int w2 = (ew + 1) / 2;
        int h2 = (h + 1) / 2;
        int x2 = x + w - w2;
        int y2 = y + h - h2;
        int ty = 46 + type * 20;
        int ty2 = ty + 20 - h2;
        int tx2 = 200 - w2;
        g.blit(WIDGETS, x, y, 0, ty, w1, h1);
        g.blit(WIDGETS, x, y2, 0, ty2, w1, h2);
        for (int tile = 0; tile < tiles; tile++) {
            int tx = x + w1 + 50 * tile;
            g.blit(WIDGETS, tx, y, 75, ty, 50, h1);
            g.blit(WIDGETS, tx, y2, 75, ty2, 50, h2);
        }
        g.blit(WIDGETS, x2, y, tx2, ty, w2, h1);
        g.blit(WIDGETS, x2, y2, tx2, ty2, w2, h2);
        if (label == null || label.isEmpty()) return;
        String t = font.width(label) > w - 4 ? font.plainSubstrByWidth(label, w - 4) : label;
        int textColor = type == 0 ? 0xFFA0A0A0 : type == 2 && !EmiCompat.installed() ? 0xFFFFFFA0 : 0xFFE0E0E0;
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2, textColor, true);
    }

    private static void icon(GuiGraphics g, int u, int v, int x, int y) {
        Pose pose = Pose.of(g);
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(0.5f, 0.5f);
        g.blit(SPRITES, 0, 0, (float) u, (float) v, ICON, ICON, SHEET, SHEET);
        pose.popMatrix();
    }

    private void field(GuiGraphics g, Font font, int x, int y, int w, Entry e) {
        boolean focused = focus == e;
        String t = focused ? text : display(e);
        int pad = e.kind == Kind.COLOR ? 20 : 4;
        g.fill(x, y, x + w, y + BTN_H, e.bad ? 0xFFFF5555 : focused ? 0xFFFFFFFF : 0xFFA0A0A0);
        g.fill(x + 1, y + 1, x + w - 1, y + BTN_H - 1, 0xFF000000);
        if (e.kind == Kind.COLOR) {
            g.fill(x + 4, y + 4, x + 16, y + BTN_H - 4, 0xFFFFFFFF);
            g.fill(x + 5, y + 5, x + 15, y + BTN_H - 5, 0xFF000000 | (Integer) e.value.get());
        }
        int inner = w - pad - 4;
        String visible = t;
        int caretX = 0;
        if (focused) {
            // a long text shows the part that fits, ending at the caret when the text before it does not fit
            int start = windowStart(font, t, caret, inner);
            if (font.width(t) > inner) visible = font.plainSubstrByWidth(t.substring(start), inner);
            caretX = font.width(t.substring(start, Math.max(start, Math.min(caret, t.length()))));
        } else if (font.width(t) > inner) {
            visible = e.kind == Kind.JEI_TEXT ? font.plainSubstrByWidth(t, inner) : font.plainSubstrByWidth(t, inner, true);
        }
        if (e.kind == Kind.SEARCH && t.isEmpty()) g.drawString(font, Lang.get("neiaddon.options.search.hint"), x + pad, y + 6, 0xFF707070, true);
        g.drawString(font, visible, x + pad, y + 6, 0xFFE0E0E0, true);
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            int cx = x + pad + caretX;
            g.fill(cx, y + 5, cx + 1, y + 15, 0xFFD0D0D0);
        }
    }

    /** A JEI row's tooltip: the full name when the label is cut short, the description, the valid values of a typed text. */
    private static void jeiTip(Entry e, Font font, int avail, List<String> tip) {
        if (font.width(e.label) > avail) tip.add(e.label);
        if (!e.tip.isEmpty()) tip.add(e.tip);
        if (e.kind == Kind.JEI_TEXT) {
            String valid = JeiSettings.validValues(e.jei);
            if (!valid.isEmpty()) tip.add(valid);
        }
    }

    private void drawDirtBand(GuiGraphics g, int y0, int y1) {
        if (y1 <= y0) return;
        g.enableScissor(0, y0, width, y1);
        try {
            for (int ty = y0; ty < y1; ty += 32) {
                for (int tx = 0; tx < width; tx += 32) {
                    g.blit(DIRT, tx, ty, 0f, 0f, 32, 32, 32, 32);
                }
            }
        } finally {
            g.disableScissor();
        }
        g.fill(0, y0, width, y1, 0xA8000000);
    }

    private void fade(GuiGraphics g, int y, boolean down) {
        for (int k = 0; k < 4; k++) {
            int alpha = 255 - (int) (255 * (k + 0.5) / 4);
            int row = down ? y + k : y - 1 - k;
            g.fill(0, row, width, row + 1, alpha << 24);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        // #45: the whole screen gets the background of vanilla's own menus (Screen.renderBackground
        // tiles darkened dirt over everything when there is no world, and darkens the world when there is one)
        // instead of our old bright tile strips over nothing, so this screen looks like every other menu
        renderBackground(g);
        super.render(g, mouseX, mouseY, delta);
        Font font = Minecraft.getInstance().font;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        int cx = contentX();
        int cw = contentW();
        int lb = listBottom();
        List<String> tip = new ArrayList<>();

        // Full-width uniform translucent dark tint across the scrollable band (no solid black center slab)
        g.fill(0, LIST_TOP, width, lb, 0x48000000);

        // #45: draw the scroll bar's track only when there is a scroll bar: short pages used to show
        // an empty black track under the (already gated) thumb
        if (maxScroll() > 0) g.fill(barX(), LIST_TOP, barX() + BAR_W, lb, 0xFF000000);
        g.enableScissor(slotX(), LIST_TOP, slotX() + slotW(), lb);
        try {
            for (int i = 0; i < page.entries.size(); i++) {
                int y = rowY(i);
                if (y + BTN_H <= LIST_TOP || y >= lb) continue;
                Entry e = page.entries.get(i);
                Box b = box(e, font);
                boolean inRow = mouseY >= y && mouseY < y + BTN_H && mouseY >= LIST_TOP && mouseY < lb && mouseX >= cx && mouseX < cx + cw;
                boolean overBox = inRow && mouseX >= b.x() && mouseX < b.x() + b.w();
                int avail = Math.max(0, b.x() - cx - PREFIX_X - 4);
                if (e.prefixed) {
                    g.drawString(font, font.plainSubstrByWidth(e.label, avail), cx + PREFIX_X, y + 6, 0xFFFFFFFF, true);
                }
                switch (e.kind) {
                    case PAGE, ACTION -> {
                        button(g, font, b.x(), y, b.w(), BTN_H, e.label, overBox ? 2 : 1);
                        if (e.mate != null) {
                            Box m = mateBox();
                            boolean overMate = inRow && mouseX >= m.x() && mouseX < m.x() + m.w();
                            button(g, font, m.x(), y, m.w(), BTN_H, e.mate.label, overMate ? 2 : 1);
                            if (overMate && tip.isEmpty() && !e.mate.tip.isEmpty()) tip.add(e.mate.tip);
                        }
                    }
                    case TOGGLE, CHOICE, JEI_TOGGLE, JEI_CHOICE -> button(g, font, b.x(), y, b.w(), BTN_H, shown(e), overBox ? 2 : 1);
                    case NUMBER, COLOR, JEI_TEXT, SEARCH -> field(g, font, b.x(), y, b.w(), e);
                    case HEADER -> {
                        String t = font.plainSubstrByWidth(e.label, cw);
                        g.drawString(font, t, cx + (cw - font.width(t)) / 2, y + 6, 0xFFFFFF55, true);
                    }
                    case ICONS -> {
                        for (int k = 0; k < e.icons.size(); k++) {
                            Icon ic = e.icons.get(k);
                            int ix = b.x() + 24 * k;
                            boolean on = ic.value().get();
                            button(g, font, ix, y, BTN_H, BTN_H, "", on ? 1 : 0);
                            if (ic.item() == null) {
                                icon(g, ic.u(), ic.v(), ix + 4, y + 4);
                            } else if (Minecraft.getInstance().level != null) {
                                // only in a world: on 26.x an item has no components (and cannot be drawn) before that
                                Pose p = Pose.of(g);
                                p.pushMatrix();
                                p.translate(ix + 4, y + 4);
                                p.scale(0.75f, 0.75f);
                                FluidStacks.item(g, new ItemStack(ic.item()), 0, 0);
                                p.popMatrix();
                            }
                            if (inRow && mouseX >= ix && mouseX < ix + BTN_H) {
                                tip.add(ic.name());
                                tip.add(Lang.get(on ? "neiaddon.options.icon_on" : "neiaddon.options.icon_off"));
                            }
                        }
                    }
                }
                if (inRow && tip.isEmpty() && (e.kind != Kind.ICONS || mouseX < b.x()) && (e.mate == null || mouseX < mateBox().x())) {
                    if (e.jei != null) jeiTip(e, font, avail, tip);
                    else if (!e.tip.isEmpty()) tip.add(e.tip);
                }
            }
        } finally {
            g.disableScissor();
        }

        // #95: GTNH NEI-style darkened dirt header and footer bars with crisp 1px edge lines and smooth fades
        drawDirtBand(g, 0, LIST_TOP);
        drawDirtBand(g, lb, height);
        g.fill(0, LIST_TOP, width, LIST_TOP + 1, 0xFF000000);
        g.fill(0, lb - 1, width, lb, 0xFF000000);
        fade(g, LIST_TOP + 1, true);
        fade(g, lb - 1, false);

        if (maxScroll() > 0) {
            int ty = thumbY();
            int th = thumbH();
            g.fill(barX(), ty, barX() + BAR_W, ty + th, 0xFF808080);
            g.fill(barX(), ty, barX() + BAR_W - 1, ty + th - 1, 0xFFC0C0C0);
        }
        boolean saying = !status.isEmpty() && System.currentTimeMillis() - statusAt < 6000;
        String head = saying ? status : title.getString();
        g.drawString(font, head, (width - font.width(head)) / 2, 6, saying ? 0xFF55FF55 : 0xFFFFFFFF, true);
        button(g, font, (width - backW()) / 2, height - 25, backW(), BTN_H, Lang.get("neiaddon.options.back"), overBack(mouseX, mouseY) ? 2 : 1);

        if (!tip.isEmpty()) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            for (String s : tip) lines.addAll(font.split(Component.literal(s), 260));
            g.renderTooltip(font, lines, mouseX, mouseY);
        }
    }

    // ---------------------------------------------------------------- editing a text field

    private void focus(Entry e) {
        if (focus == e) return;
        blur();
        focus = e;
        text = display(e);
        caret = text.length();
    }

    /** Leaves the field: a JEI text is handed to JEI (red when it refuses), any other value is saved. */
    private void blur() {
        Entry e = focus;
        focus = null;
        if (e == null) return;
        if (e.kind == Kind.SEARCH) return;
        if (e.kind == Kind.JEI_TEXT) {
            // a text left as JEI has it is not handed back: JEI may refuse its own value (one edited by hand out of range)
            if (e.edit == null && text.equals(JeiSettings.text(e.jei))) return;
            e.bad = !JeiSettings.setText(e.jei, text);
            e.edit = e.bad ? text : null;
        } else {
            e.value.save();
        }
    }

    /** Esc in a JEI text: the typed text is thrown away and nothing is set. */
    private void discard() {
        Entry e = focus;
        focus = null;
        if (e == null) return;
        e.edit = null;
        e.bad = false;
    }

    private static Long parse(Entry e, String s) {
        try {
            if (e.kind == Kind.COLOR) {
                String h = s.startsWith("#") ? s.substring(1) : s.startsWith("0x") || s.startsWith("0X") ? s.substring(2) : s;
                return h.isEmpty() || h.length() > 6 ? null : Long.valueOf(Long.parseLong(h, 16));
            }
            return s.isEmpty() ? null : Long.valueOf(Long.parseLong(s));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** NEI's number fields take the value as soon as the text is a valid one; what is not valid is dropped on leaving. */
    private void apply() {
        Entry e = focus;
        if (e == null || e.kind == Kind.JEI_TEXT) return;
        if (e.kind == Kind.SEARCH) {
            e.edit = text;
            page.refilter(text);
            scroll = 0;
            return;
        }
        Long v = parse(e, text);
        if (v != null && v >= e.min && v <= e.max) setInt(e, (int) (long) v, false);
    }

    // ---------------------------------------------------------------- mouse

    private void mouse(double mx, double my, int button) {
        Font font = Minecraft.getInstance().font;
        if (overBack(mx, my)) {
            blur();
            click();
            McCompat.setScreen(parent);
            return;
        }
        int lb = listBottom();
        if (maxScroll() > 0 && mx >= barX() && mx < barX() + BAR_W && my >= LIST_TOP && my < lb) {
            blur();
            int ty = thumbY();
            dragGrab = my >= ty && my < ty + thumbH() ? (int) my - ty : thumbH() / 2;
            dragging = true;
            dragTo(my);
            return;
        }
        int hit = -1;
        if (my >= LIST_TOP && my < lb && mx >= contentX() && mx < contentX() + contentW()) {
            for (int i = 0; i < page.entries.size(); i++) {
                int y = rowY(i);
                if (my >= y && my < y + BTN_H) hit = i;
            }
        }
        if (hit < 0) {
            blur();
            return;
        }
        Entry e = page.entries.get(hit);
        Box b = box(e, font);
        if (e.mate != null && mx >= mateBox().x()) {
            e = e.mate;
            b = mateBox();
        }
        boolean onBox = mx >= b.x() && mx < b.x() + b.w();
        if (focus != null && !(focus == e && onBox)) blur();
        if (!onBox) return;
        switch (e.kind) {
            case PAGE -> {
                click();
                McCompat.setScreen(new NeiSettings(this, e.page));
            }
            case ACTION -> {
                click();
                e.action.run();
            }
            case TOGGLE -> {
                click();
                @SuppressWarnings("unchecked")
                ConfigSpec.ConfigValue<Boolean> v = (ConfigSpec.ConfigValue<Boolean>) e.value;
                v.set(!v.get());
                v.save();
            }
            case CHOICE -> {
                click();
                int n = e.names.length;
                setInt(e, ((Integer) e.value.get() + (button == 1 ? -1 : 1) + n) % n, true);
            }
            case JEI_TOGGLE -> {
                click();
                JeiSettings.toggle(e.jei);
            }
            case JEI_CHOICE -> {
                click();
                JeiSettings.cycle(e.jei, button == 1);
            }
            case NUMBER, JEI_TEXT, SEARCH -> clickField(e, b, font, mx);
            case COLOR -> {
                if (mx < b.x() + 18) {
                    click();
                    ConfigSpec.IntValue v = (ConfigSpec.IntValue) e.value;
                    McCompat.setScreen(new ColorPickerScreen(this, Component.literal(e.label), v::get, c -> {
                        v.set(c);
                        v.save();
                    }));
                } else {
                    clickField(e, b, font, mx);
                }
            }
            case ICONS -> {
                int k = (int) (mx - b.x()) / 24;
                if (k < 0 || k >= e.icons.size() || mx - b.x() - 24 * k >= BTN_H) return;
                ConfigSpec.BooleanValue v = e.icons.get(k)
                    .value();
                // NEI turns an icon on with the left button and off with the right one; here the left button switches it
                // both ways (an icon that is already on would otherwise look dead), the right button still turns it off
                if (button == 0 || button == 1 && v.get()) {
                    click();
                    v.set(button == 0 && !v.get());
                    v.save();
                }
            }
        }
    }

    private void clickField(Entry e, Box b, Font font, double mx) {
        boolean focused = focus == e;
        focus(e);
        int pad = e.kind == Kind.COLOR ? 20 : 4;
        int inner = b.w() - pad - 4;
        // the caret goes where the click is in the text the field showed: a focused field shows the part around the
        // caret, a long JEI text its start; any other long text its end, so the caret goes there
        int start = 0;
        if (font.width(text) > inner) {
            if (focused) {
                start = windowStart(font, text, caret, inner);
            } else if (e.kind != Kind.JEI_TEXT && e.kind != Kind.SEARCH) {
                caret = text.length();
                return;
            }
        }
        String shown = text.substring(start);
        int rel = (int) mx - (b.x() + pad);
        int c = 0;
        while (c < shown.length() && font.width(shown.substring(0, c + 1)) - font.width(shown.substring(c, c + 1)) / 2 <= rel) c++;
        caret = start + c;
    }

    /** Where the shown part of a focused field's text starts: the part that fits ends at the caret when the text before it does not fit. */
    private static int windowStart(Font font, String t, int caret, int inner) {
        if (font.width(t) <= inner) return 0;
        String before = t.substring(0, Math.min(caret, t.length()));
        return before.length() - font.plainSubstrByWidth(before, inner, true)
            .length();
    }

    private void dragTo(double my) {
        int span = listH() - thumbH();
        if (span <= 0) return;
        scroll = (int) ((my - dragGrab - LIST_TOP) * maxScroll() / span);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    // ---------------------------------------------------------------- events

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof NeiSettings s)) return;
        event.setCanceled(true);
        s.mouse(event.getMouseX(), event.getMouseY(), event.getButton());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (!(event.getScreen() instanceof NeiSettings s)) return;
        s.dragging = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (!(event.getScreen() instanceof NeiSettings s) || !s.dragging) return;
        event.setCanceled(true);
        s.dragTo(event.getMouseY());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (!(event.getScreen() instanceof NeiSettings s)) return;
        s.scroll -= (int) Math.signum(event.getScrollDelta()) * ROW_H;
        s.scroll = Math.max(0, Math.min(s.scroll, s.maxScroll()));
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onKey(ScreenEvent.KeyPressed.Pre event) {
        if (!(event.getScreen() instanceof NeiSettings s) || s.focus == null) return;
        event.setCanceled(true);
        int code = event.getKeyCode();
        if (code == Keys.ESCAPE && s.focus.kind == Kind.JEI_TEXT) {
            s.discard();
        } else if (code == Keys.ENTER || code == Keys.KP_ENTER || code == Keys.ESCAPE) {
            s.blur();
        } else if (code == Keys.BACKSPACE && s.caret > 0) {
            s.text = s.text.substring(0, s.caret - 1) + s.text.substring(s.caret);
            s.caret--;
            s.apply();
        } else if (code == Keys.DELETE && s.caret < s.text.length()) {
            s.text = s.text.substring(0, s.caret) + s.text.substring(s.caret + 1);
            s.apply();
        } else if (code == Keys.LEFT) {
            s.caret = Math.max(0, s.caret - 1);
        } else if (code == Keys.RIGHT) {
            s.caret = Math.min(s.text.length(), s.caret + 1);
        } else if (code == Keys.HOME) {
            s.caret = 0;
        } else if (code == Keys.END) {
            s.caret = s.text.length();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onChar(ScreenEvent.CharacterTyped.Pre event) {
        if (!(event.getScreen() instanceof NeiSettings s) || s.focus == null) return;
        event.setCanceled(true);
        int c = event.getCodePoint();
        if (s.focus.kind == Kind.JEI_TEXT || s.focus.kind == Kind.SEARCH) {
            if (c >= ' ' && s.text.length() < JEI_TEXT_MAX) {
                String typed = new String(Character.toChars(c));
                s.text = s.text.substring(0, s.caret) + typed + s.text.substring(s.caret);
                s.caret += typed.length();
                s.apply();
            }
            return;
        }
        boolean color = s.focus.kind == Kind.COLOR;
        boolean ok = color ? c < 128 && (Character.digit(c, 16) >= 0 || c == '#' || c == 'x' || c == 'X') : c >= '0' && c <= '9';
        if (!ok || s.text.length() >= (color ? 8 : 10)) return;
        s.text = s.text.substring(0, s.caret) + (char) c + s.text.substring(s.caret);
        s.caret++;
        s.apply();
    }
}
