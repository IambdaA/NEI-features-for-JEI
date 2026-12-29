package neiaddon;

import java.util.List;
import java.util.function.Predicate;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.registration.IIngredientAliasRegistration;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import java.util.ArrayList;
import java.util.Collection;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** JEI entry point. Registers NEI-style information pages as JEI ingredient info. */
@JeiPlugin
public class NeiAddonJeiPlugin implements IModPlugin {

    @Override
    public ResourceLocation getPluginUid() {
        // not the mod id on purpose: EMI skips the JEI plugin of every mod that also has an EMI plugin (matched by this
        // namespace), and the addon needs its JEI plugin next to its EMI one
        return ResourceLocation.fromNamespaceAndPath(NeiAddon.MODID + "_jei", "main");
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        List<InfoPages.Page> pages = InfoPages.load();
        int count = 0;
        for (InfoPages.Page page : pages) {
            Predicate<Item> filter = InfoPages.compile(page.filter());
            if (filter == null) continue;
            List<ItemStack> matches = BuiltInRegistries.ITEM.stream()
                .filter(filter)
                .map(Item::getDefaultInstance)
                .filter(s -> !s.isEmpty())
                .toList();
            if (matches.isEmpty()) continue;
            registration.addItemStackInfo(matches, InfoPages.components(page.text()));
            count++;
        }
        NeiAddon.LOGGER.info("Registered {} NEI-style info pages with JEI", count);
    }

    /** NEI's favorite (heart) button on every recipe. */
    @Override
    public void registerAdvanced(IAdvancedRegistration registration) {
        // JEI's recipe button API is missing from older JEI versions that modpacks ship (15.20, 19.25): draw them ourselves there
        if (RecipeButtonsFallback.jeiHasButtons()) {
            try {
                JeiRecipeButtons.register(registration);
                return;
            } catch (LinkageError e) {
                NeiAddon.LOGGER.warn("JEI's recipe button API could not be used; drawing the hearts ourselves", e);
            }
        }
        RecipeButtonsFallback.register(registration);
    }

    /** NEI's item untranslator: find items by their English name too. */
    @Override
    public void registerIngredientAliases(IIngredientAliasRegistration registration) {
        Untranslator.register(registration);
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        Calculator.onRuntime(jeiRuntime);
    }

    @Override
    public void onRuntimeUnavailable() {
        Calculator.onRuntime(null);
    }

    /** How long our areas must stay the same before JEI is told about a change, and the longest a change is held back. */
    private static final long SETTLE_NS = 400_000_000L, MAX_HOLD_NS = 1_500_000_000L;
    private static List<Rect2i> reported = List.of(), candidate = List.of();
    private static long candidateSince, changingSince;
    private static Object lastScreen;

    static void clearScreenCache() {
        lastScreen = null;
    }

    /**
     * Our areas follow JEI's item list, and JEI moves that list when its toast area (an advancement or recipe toast) joins
     * the same set. Reporting the new areas at once makes JEI lay out again, which moves the list, which moves our areas:
     * the item list shook until the toast went away. So a changed set is passed on only after it has stayed the same for a
     * moment; while the areas keep changing, JEI keeps getting the last settled ones and its layout stays put. A change is
     * held back for 1.5 seconds at most, so a bar that stays out of step cannot stay unreserved for long. A bar or panel
     * appearing or disappearing (the number of areas changes), and a new screen, are passed on at once. Runs on the render thread only (JEI asks for the
     * areas while it lays out or draws).
     */
    private static List<Rect2i> settled(List<Rect2i> now) {
        long t = System.nanoTime();
        Object screen = McCompat.screen();
        boolean fresh = screen != lastScreen;
        lastScreen = screen;
        if (fresh || now.size() != reported.size()) {
            reported = candidate = now;
            candidateSince = changingSince = t;
            return reported;
        }
        if (!sameAreas(now, candidate)) {
            candidate = now;
            candidateSince = t;
        }
        if (sameAreas(candidate, reported)) {
            changingSince = t;
        } else if (t - candidateSince >= SETTLE_NS || t - changingSince >= MAX_HOLD_NS) {
            reported = candidate;
            changingSince = t;
        }
        return reported;
    }

    private static boolean sameAreas(List<Rect2i> a, List<Rect2i> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            Rect2i x = a.get(i), y = b.get(i);
            if (x.getX() != y.getX() || x.getY() != y.getY() || x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) return false;
        }
        return true;
    }

    @Override
    @SuppressWarnings({ "unchecked", "rawtypes" })
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        // keep JEI's own overlays out of the bookmark panel
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {

            @Override
            public Collection<Rect2i> getGuiExtraAreas() {
                // BookmarkPanel reads the other areas from JEI to lay itself out; do not loop back into that
                if (JeiAreas.querying) return List.of();
                List<Rect2i> areas = new ArrayList<>(BookmarkPanel.extraAreas());
                areas.addAll(QuantityField.extraAreas());
                areas.addAll(CraftablesPanel.extraAreas());
                return settled(areas);
            }
        });
        // drag items from JEI's list onto a group (or anywhere on the panel = the active group)
        registration.addGhostIngredientHandler((Class) AbstractContainerScreen.class, new BookmarkDropHandler());
    }

    /**
     * A drop of an item on the bookmark panel at (x, y), the same rule for JEI's targets and EMI's drop handler (see
     * {@link neiaddon.emi.NeiAddonEmiPlugin}): the group under the mouse takes it, else the panel's active group. True when the panel took it.
     */
    public static boolean dropOnPanel(ItemStack stack, int x, int y) {
        if (stack.isEmpty()) return false;
        Bookmarks.ensureLoaded();
        for (BookmarkPanel.GroupArea area : BookmarkPanel.groupAreas()) {
            if (!area.rect().contains(x, y)) continue;
            Bookmarks.add(stack, 1, area.groupId());
            return true;
        }
        // whole panel as a fallback, after the group headers
        if (!BookmarkPanel.panelRect().contains(x, y)) return false;
        Bookmarks.add(stack, 1, Bookmarks.NO_GROUP);
        return true;
    }

    private static final class BookmarkDropHandler implements IGhostIngredientHandler<AbstractContainerScreen<?>> {

        @Override
        public <I> java.util.List<Target<I>> getTargetsTyped(AbstractContainerScreen<?> gui, ITypedIngredient<I> ingredient,
            boolean doStart) {
            java.util.List<Target<I>> targets = new ArrayList<>();
            if (ingredient.getItemStack().isEmpty()) return targets;
            // while EMI's drag-and-drop handler for the panel works, it takes the drop onto the panel (dropOnPanel) and EMI
            // draws the targets: JEI's copy would paint the panel green as well
            if (EmiCompat.panelDropLive) return targets;
            Bookmarks.ensureLoaded();
            for (BookmarkPanel.GroupArea area : BookmarkPanel.groupAreas()) {
                targets.add(target(area.rect(), area.groupId()));
            }
            // whole panel as a fallback, listed last so group headers win (the same rule as dropOnPanel)
            targets.add(target(BookmarkPanel.panelRect(), Bookmarks.NO_GROUP));
            return targets;
        }

        private static <I> Target<I> target(Rect2i rect, int groupId) {
            return new Target<I>() {

                @Override
                public Rect2i getArea() {
                    return rect;
                }

                @Override
                public void accept(I ingredient) {
                    if (ingredient instanceof net.minecraft.world.item.ItemStack stack) {
                        Bookmarks.add(stack, 1, groupId);
                    }
                }
            };
        }

        /** JEI would paint the whole panel green whenever an item is merely hovered; only show targets while dragging. */
        @Override
        public boolean shouldHighlightTargets() {
            return false;
        }

        @Override
        public void onComplete() {}
    }
}
