package neiaddon;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IPlatformFluidHelper;
import neiaddon.platform.ClientPlatform;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * A recipe as read from a JEI recipe layout: its input and output slots, each with every item it accepts (tags) and the
 * count of each. The tree builder picks the {@linkplain Slot#active active} item of each input slot, then
 * {@link #toData} turns the shape into what the bookmark panel stores.
 *
 * <p>
 * Only INPUT and OUTPUT slots count; catalysts, fuel and render-only slots are not real inputs and are skipped.
 */
public final class RecipeShape {

    public record Alt(ItemStack stack, int count) {

        public String id() {
            return RecipeData.idOf(stack);
        }
    }

    public static final class Slot {

        public final List<Alt> alts;
        public int active;
        /** The active item is the player's pick: a saved tag default or a kept pick, not a favorite's (#39). */
        public boolean picked;
        /**
         * An output that drops only with a chance below 100% (the recipe's own chance lines, or EMI's chance): shown with
         * its recipe, never counted as made. Always false for inputs. The answer may not be worked out yet, and a
         * {@link RecipeShape#copy} shares it.
         */
        private BooleanSupplier chance = CERTAIN;

        Slot(List<Alt> alts) {
            this.alts = alts;
        }

        public boolean chanced() {
            return chance.getAsBoolean();
        }

        public void setChanced(boolean chanced) {
            chance = chanced ? CHANCED : CERTAIN;
        }

        public Alt chosen() {
            return alts.get(Math.max(0, Math.min(active, alts.size() - 1)));
        }

        public int indexOf(String itemId) {
            for (int i = 0; i < alts.size(); i++) {
                if (alts.get(i)
                    .id()
                    .equals(itemId)) return i;
            }
            return -1;
        }
    }

    private static final BooleanSupplier CERTAIN = () -> false;
    private static final BooleanSupplier CHANCED = () -> true;

    /** Chance checks not run yet, oldest first, for {@link #settleWaiting}. */
    private static final Queue<OnDemand> WAITING = new ConcurrentLinkedQueue<>();

    /** A chance check that runs when its answer is first asked for, or when {@link #settleWaiting} gets to it. */
    private static final class OnDemand implements BooleanSupplier {

        private BooleanSupplier check;
        private boolean answer;

        OnDemand(BooleanSupplier check) {
            this.check = check;
        }

        @Override
        public boolean getAsBoolean() {
            if (check != null) {
                answer = check.getAsBoolean();
                check = null;
            }
            return answer;
        }
    }

    public final String id;
    public final List<Slot> inputs = new ArrayList<>();
    public final List<Slot> outputs = new ArrayList<>();
    /** The result the recipe tree needs from this recipe: listed first by {@link #toData}. Null = the recipe's own order. */
    public String leadResult;

    public RecipeShape(String id) {
        this.id = id;
    }

    public RecipeShape copy() {
        return copyAs(id);
    }

    /** A copy of this shape carrying another id. */
    public RecipeShape withId(String newId) {
        return copyAs(newId);
    }

    private RecipeShape copyAs(String newId) {
        RecipeShape c = new RecipeShape(newId);
        c.leadResult = leadResult;
        for (Slot s : inputs) {
            Slot n = new Slot(s.alts);
            n.active = s.active;
            n.picked = s.picked;
            c.inputs.add(n);
        }
        for (Slot s : outputs) {
            Slot n = new Slot(s.alts);
            n.active = s.active;
            n.picked = s.picked;
            n.chance = s.chance;
            c.outputs.add(n);
        }
        return c;
    }

    private static final class Acc {

        final ItemStack stack;
        long factor;
        boolean picked;
        boolean chanced;
        final Set<String> options = new LinkedHashSet<>();

        Acc(ItemStack stack) {
            this.stack = stack;
        }
    }

    /**
     * Results: one part per distinct item, counts added up. Ingredients: one part per distinct chosen item, the count
     * being the sum over every slot that chose it. {@code onlyResultId} keeps just that result (NEI's single-recipe
     * bookmark); null keeps all of them (recipe trees).
     */
    public RecipeData toData(String onlyResultId) {
        RecipeData data = new RecipeData(id);

        Map<String, Acc> results = new LinkedHashMap<>();
        for (Slot slot : outputs) {
            Alt a = slot.chosen();
            // a chanced result is its own part: it never merges with a guaranteed result of the same item ('?' is not
            // in any item id, so the key cannot clash)
            boolean chanced = slot.chanced();
            Acc acc = results.computeIfAbsent(chanced ? "?" + a.id() : a.id(), k -> new Acc(a.stack()));
            acc.factor += a.count();
            acc.options.add(a.id());
            acc.chanced = chanced;
        }
        if (leadResult != null && results.containsKey(leadResult)) {
            Map<String, Acc> ordered = new LinkedHashMap<>();
            ordered.put(leadResult, results.remove(leadResult));
            ordered.putAll(results);
            results = ordered;
        }
        if (onlyResultId != null && results.containsKey(onlyResultId)) {
            results.keySet()
                .removeIf(k -> !k.equals(onlyResultId));
        }
        for (Acc acc : results.values()) {
            RecipeData.Part part = new RecipeData.Part(acc.stack, acc.factor, new ArrayList<>(acc.options));
            part.chanced = acc.chanced;
            data.results.add(part);
        }

        Map<String, Acc> ingredients = new LinkedHashMap<>();
        for (Slot slot : inputs) {
            Alt a = slot.chosen();
            Acc acc = ingredients.computeIfAbsent(a.id(), k -> new Acc(a.stack()));
            acc.factor += a.count();
            acc.picked |= slot.picked;
            for (Alt alt : slot.alts) acc.options.add(alt.id());
        }
        for (Acc acc : ingredients.values()) {
            RecipeData.Part part = new RecipeData.Part(acc.stack, acc.factor, new ArrayList<>(acc.options));
            part.picked = acc.picked;
            data.ingredients.add(part);
        }
        return data;
    }

    /**
     * One output slot for each result of {@link #toData}, in the recipe's own order ({@link #leadResult} is not applied
     * here). Only an item that two slots give
     * needs the chance check here (a chanced one is a result of its own), so a recipe page builds no tooltips for the
     * rest.
     */
    public List<Slot> resultSlots() {
        Set<String> given = new HashSet<>();
        Set<String> twice = new HashSet<>();
        for (Slot slot : outputs) {
            String id = slot.chosen()
                .id();
            if (!given.add(id)) twice.add(id);
        }
        Map<String, Slot> results = new LinkedHashMap<>();
        for (Slot slot : outputs) {
            String id = slot.chosen()
                .id();
            results.put(twice.contains(id) && slot.chanced() ? "?" + id : id, slot);
        }
        return new ArrayList<>(results.values());
    }

    /**
     * Runs waiting chance checks for about {@code nanos}, at least one of them. A tooltip can read the held keys and a
     * recipe's layout can be dropped, so they are worked off soon after the recipe is read and not left to the key press
     * that needs them.
     */
    public static void settleWaiting(long nanos) {
        long start = System.nanoTime();
        for (OnDemand next = WAITING.poll(); next != null; next = WAITING.poll()) {
            next.getAsBoolean();
            if (System.nanoTime() - start >= nanos) return;
        }
    }

    /** Drops the waiting list: after a JEI reload the old layouts are gone. */
    public static void forgetWaiting() {
        WAITING.clear();
    }

    // ---------------------------------------------------------------- reading a JEI layout

    public static RecipeShape read(IRecipeLayoutDrawable<?> layout) {
        String id = idOf(layout);
        RecipeShape shape = read(layout.getRecipeSlotsView(), id);
        GtChance.apply(id, layout, shape.outputs);
        return shape;
    }

    public static RecipeShape read(IRecipeSlotsView view, String id) {
        RecipeShape shape = new RecipeShape(id);
        for (IRecipeSlotView slot : view.getSlotViews()) {
            RecipeIngredientRole role = slot.getRole();
            if (role != RecipeIngredientRole.INPUT && role != RecipeIngredientRole.OUTPUT) continue;
            List<Alt> alts = altsOf(slot);
            if (alts.isEmpty()) continue;
            Slot s = new Slot(alts);
            if (role == RecipeIngredientRole.OUTPUT) {
                // a slot that cycles through items shows another one later, so it is checked now
                if (slot.getAllIngredients()
                    .limit(2)
                    .count() > 1) s.setChanced(chancedSlot(slot));
                else {
                    OnDemand check = new OnDemand(() -> chancedSlot(slot));
                    s.chance = check;
                    WAITING.add(check);
                }
            }
            (role == RecipeIngredientRole.INPUT ? shape.inputs : shape.outputs).add(s);
        }
        return shape;
    }

    // ---------------------------------------------------------------- chances

    /** Translation keys of the chance lines that always mean a drop below 100%. */
    private static final Set<String> CHANCE_KEYS = Set.of(
        "create.recipe.processing.chance",
        "jei.farmersdelight.chance",
        "gtceu.gui.content.chance_no_boost",
        "gtceu.gui.content.chance_no_boost_logic",
        "gtceu.gui.content.chance_base",
        "gtceu.gui.content.chance_base_logic",
        "info.cofh.chance",
        "info.cofh.chance_additional");

    /** Keys that contain "chance" but are not a drop chance: inputs that are not consumed, and a miner's weight. */
    private static final Set<String> NOT_DROP_CHANCE_KEYS = Set.of("occultism.jei.miner.chance");

    /**
     * Whether a JEI output slot says its item drops only sometimes: one of its tooltip lines (the mods' own tooltip
     * callbacks, which draw nothing) is a chance line. Any problem reading the tooltip counts the slot as certain.
     */
    static boolean chancedSlot(IRecipeSlotView slot) {
        if (!(slot instanceof IRecipeSlotDrawable drawable)) return false;
        try {
            for (Component line : drawable.getTooltip()) {
                if (chanceLine(line)) return true;
            }
        } catch (RuntimeException | LinkageError e) {
            NeiAddon.LOGGER.debug("Could not read the tooltip of a recipe slot; its output counts as certain", e);
        }
        return false;
    }

    /** Whether the line or one of its siblings is a chance line (see {@link #chanceKey}). */
    static boolean chanceLine(Component line) {
        if (line == null) return false;
        if (line.getContents() instanceof TranslatableContents text && chanceKey(text)) return true;
        for (Component sibling : line.getSiblings()) {
            if (chanceLine(sibling)) return true;
        }
        return false;
    }

    /**
     * Whether a translatable line is a drop chance below 100%: a listed key, a GregTech boosted line, or any other key with
     * "chance" in it whose first number is below 100 (not a key ending in {@code _nc}, not a weight). Plain text is never
     * a chance line.
     */
    public static boolean chanceKey(TranslatableContents text) {
        String key = text.getKey();
        if (CHANCE_KEYS.contains(key) || key.startsWith("gtceu.gui.content.chance_boosted")) return true;
        if (!key.contains("chance") || key.endsWith("_nc") || NOT_DROP_CHANCE_KEYS.contains(key)) return false;
        for (Object arg : text.getArgs()) {
            Double number = numberOf(arg);
            if (number != null) return number < 100;
        }
        return false;
    }

    /** The argument as a number (a Number, or a String that parses), or null. */
    private static Double numberOf(Object arg) {
        if (arg instanceof Number n) return n.doubleValue();
        if (arg instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** A shape with one slot per non-empty list of alternatives, in order (for recipes read from EMI). */
    public static RecipeShape of(String id, List<List<Alt>> inputs, List<List<Alt>> outputs) {
        RecipeShape shape = new RecipeShape(id);
        for (List<Alt> alts : inputs) {
            if (!alts.isEmpty()) shape.inputs.add(new Slot(new ArrayList<>(alts)));
        }
        for (List<Alt> alts : outputs) {
            if (!alts.isEmpty()) shape.outputs.add(new Slot(new ArrayList<>(alts)));
        }
        return shape;
    }

    /** The alternative for an item stack and its amount (items that stand for a fluid keep the amount in their data). */
    public static Alt altOf(ItemStack stack, long amount) {
        String id = RecipeData.idOf(stack);
        long count = Math.max(1, amount);
        // items that stand for a fluid (NTM - Continuum) keep the amount in their data; the tooltip says it in mB
        long milli = StackIds.milliAmount(stack, id);
        if (milli > 0) count = milli;
        return new Alt(stack.copyWithCount(1), (int) Math.min(Integer.MAX_VALUE, count));
    }

    /** The alternative for a fluid, given in millibuckets (the carrier stack of {@link FluidStacks}). */
    public static Alt fluidAlt(ResourceLocation fluidId, long milliBuckets) {
        return new Alt(FluidStacks.carrier(fluidId), (int) Math.max(1, Math.min(Integer.MAX_VALUE, milliBuckets)));
    }

    /** Every item and fluid the slot accepts, each once. */
    public static List<Alt> altsOf(IRecipeSlotView slot) {
        List<Alt> alts = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ItemStack s : slot.getItemStacks()
            .toList()) {
            if (s.isEmpty()) continue;
            String id = RecipeData.idOf(s);
            if (!seen.add(id)) continue;
            alts.add(altOf(s, s.getCount()));
        }
        addFluids(slot, alts, seen);
        addIngredients(slot, alts, seen);
        return alts;
    }

    /** Other JEI ingredients of the slot (Mekanism chemicals, ...), as carrier stacks counted in millibuckets. */
    private static void addIngredients(IRecipeSlotView slot, List<Alt> alts, Set<String> seen) {
        if (!Calculator.available()) return;
        try {
            for (ITypedIngredient<?> ing : allIngredients(slot)) {
                if (ing == null) continue;
                JeiIngredients.Hit hit = JeiIngredients.of(ing);
                if (hit == null || !seen.add(RecipeData.idOf(hit.carrier()))) continue;
                alts.add(new Alt(hit.carrier(), (int) Math.max(1, Math.min(Integer.MAX_VALUE, hit.milliBuckets()))));
            }
        } catch (RuntimeException | LinkageError e) {
            NeiAddon.LOGGER.debug("Could not read the other ingredients of a recipe slot", e);
        }
    }

    /** Fluid ingredients of the slot (JEI's platform fluid type), as carrier stacks counted in millibuckets. */
    private static void addFluids(IRecipeSlotView slot, List<Alt> alts, Set<String> seen) {
        if (!Calculator.available()) return;
        try {
            addFluids(slot, Calculator.runtime.getJeiHelpers()
                .getPlatformFluidHelper(), alts, seen);
        } catch (RuntimeException e) {
            NeiAddon.LOGGER.debug("Could not read the fluids of a recipe slot", e);
        }
    }

    private static <T> void addFluids(IRecipeSlotView slot, IPlatformFluidHelper<T> helper, List<Alt> alts, Set<String> seen) {
        long unitsPerMilliBucket = Math.max(1, helper.bucketVolume() / 1000);
        for (T fluid : slot.getIngredients(helper.getFluidIngredientType())
            .toList()) {
            Fluid base = helper.getFluidIngredientType()
                .getBase(fluid);
            if (base == null || base == Fluids.EMPTY) continue;
            ResourceLocation fluidId = BuiltInRegistries.FLUID.getKey(base);
            if (!seen.add(RecipeData.idOf(FluidStacks.carrier(fluidId)))) continue;
            long milliBuckets = ClientPlatform.get()
                .fluidAmount(fluid) / unitsPerMilliBucket;
            alts.add(fluidAlt(fluidId, milliBuckets));
        }
    }

    // ---------------------------------------------------------------- pages that only show information

    /**
     * Recipe types of pages that only show information, not recipes (JEI's information pages, GregTech's diagrams,
     * multiblock and circuit pages): they get no heart and no keys, and never become a favorite or a tree node. Checked ids
     * only; add a type here only after its uid is checked in the mod's jar.
     */
    private static final Set<String> INFO_TYPES = Set.of(
        "jei:information",
        "gtceu:ore_processing_diagram",
        "gtceu:ore_vein_diagram",
        "gtceu:bedrock_fluid_diagram",
        "gtceu:bedrock_ore_diagram",
        "gtceu:multiblock_info",
        "gtceu:programmed_circuit");

    /** Whether the recipe type uid is one of the pages that only show information. */
    public static boolean infoType(String typeUid) {
        return typeUid != null && INFO_TYPES.contains(typeUid);
    }

    /**
     * Whether a recipe id ({@code type|identifier} or {@code type#hash}) names a page that only shows information: its type
     * part, the text before the first {@code |} or {@code #}, is an info type. False for null or an id with neither.
     */
    public static boolean infoOnly(String recipeId) {
        if (recipeId == null) return false;
        int bar = recipeId.indexOf('|');
        int hash = recipeId.indexOf('#');
        int sep = bar < 0 ? hash : hash < 0 ? bar : Math.min(bar, hash);
        return sep >= 0 && infoType(recipeId.substring(0, sep));
    }

    // ---------------------------------------------------------------- recipe ids

    /**
     * A stable id for the recipe on screen: {@code recipeTypeUid|registryId} when JEI knows the recipe's identifier,
     * else {@code recipeTypeUid#hash} of its slots. Equal recipes give equal ids, also after a restart.
     */
    public static <R> String idOf(IRecipeLayoutDrawable<R> layout) {
        return idOf(layout.getRecipeCategory(), layout.getRecipe(), layout.getRecipeSlotsView());
    }

    public static <R> String idOf(IRecipeCategory<R> category, R recipe, IRecipeSlotsView slots) {
        String type = category.getRecipeType()
            .getUid()
            .toString();
        ResourceLocation identifier = null;
        try {
            identifier = category.getRegistryName(recipe);
        } catch (RuntimeException ignored) {}
        if (identifier != null) return type + "|" + identifier;
        return type + "#" + hash(slots);
    }

    /** The same id {@link #idOf(IRecipeCategory, Object, IRecipeSlotsView)} gives, for a recipe built from its alternatives. */
    public static String idFor(String type, String identifier, List<List<Alt>> inputs, List<List<Alt>> outputs) {
        if (identifier != null) return type + "|" + identifier;
        StringBuilder sb = new StringBuilder();
        for (List<Alt> slot : inputs) appendAlts(sb, "INPUT:", slot);
        for (List<Alt> slot : outputs) appendAlts(sb, "OUTPUT:", slot);
        return type + "#" + digest(sb.toString());
    }

    private static void appendAlts(StringBuilder sb, String role, List<Alt> alts) {
        sb.append(role);
        for (Alt alt : alts) {
            sb.append(alt.id())
                .append('x')
                .append(alt.count())
                .append(',');
        }
        sb.append(';');
    }

    /**
     * What identifies a non-item ingredient in a recipe id: its registry id (and the amount of a fluid). Recipes whose
     * slots hold only fluids must differ by which fluids and how much, or they would all get the same id.
     */
    private static <V> String describe(ITypedIngredient<V> ing) {
        String type = ing.getType()
            .getIngredientClass()
            .getName();
        if (!Calculator.available()) return type;
        try {
            var helpers = Calculator.runtime.getJeiHelpers();
            String id = String.valueOf(Calculator.runtime.getIngredientManager()
                .getIngredientHelper(ing.getType())
                .getResourceLocation(ing.getIngredient()));
            String amount = "";
            if (ing.getType() == helpers.getPlatformFluidHelper()
                .getFluidIngredientType()) {
                amount = "x" + ClientPlatform.get()
                    .fluidAmount(ing.getIngredient());
            }
            return type + ":" + id + amount;
        } catch (RuntimeException e) {
            return type;
        }
    }

    private static boolean noIngredientsList;

    /** A slot's ingredients; {@code getAllIngredientsList()} is missing from older JEI (15.20), whose stream does the same. */
    static java.util.List<ITypedIngredient<?>> allIngredients(IRecipeSlotView slot) {
        if (!noIngredientsList) {
            try {
                return slot.getAllIngredientsList();
            } catch (NoSuchMethodError e) {
                noIngredientsList = true;
            }
        }
        return slot.getAllIngredients()
            .toList();
    }

    private static String hash(IRecipeSlotsView view) {
        StringBuilder sb = new StringBuilder();
        for (IRecipeSlotView slot : view.getSlotViews()) {
            sb.append(
                slot.getRole()
                    .name())
                .append(':');
            for (ITypedIngredient<?> ing : allIngredients(slot)) {
                if (ing == null) continue;
                var stack = ing.getItemStack();
                if (stack.isPresent()) {
                    sb.append(RecipeData.idOf(stack.get()))
                        .append('x')
                        .append(stack.get()
                            .getCount());
                } else {
                    sb.append(describe(ing));
                }
                sb.append(',');
            }
            sb.append(';');
        }
        return digest(sb.toString());
    }

    /** The first 8 bytes of the SHA-1 of the text, in hex (the text's hash if SHA-1 is missing). */
    private static String digest(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) hex.append(String.format("%02x", digest[i]));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(text.hashCode());
        }
    }
}
