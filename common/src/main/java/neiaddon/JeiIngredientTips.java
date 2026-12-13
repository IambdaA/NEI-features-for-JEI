package neiaddon;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.rendering.BatchRenderElement;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * Alt hotkey tips under the other ingredients of JEI's item list (see {@link JeiIngredients}). JEI 15 has no tooltip event
 * for types other than items, so JEI's renderer of each such type is replaced by one that delegates to the original and
 * adds the tip lines when its ingredient is the one under the mouse in the list. JEI's internals are found by type, not
 * by field name; when they differ, nothing is wrapped and everything else works.
 */
final class JeiIngredientTips {

    private static final int DEPTH = 4;
    private static boolean warned;

    private JeiIngredientTips() {}

    /** Wraps the renderers of the runtime's other ingredient types; safe to call again for every new runtime. */
    static void install(IJeiRuntime rt) {
        try {
            IIngredientType<?> bee = Bees.type();
            Set<Object> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            walk(rt, rt.getIngredientManager(), bee, seen, 0);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!warned) {
                warned = true;
                NeiAddon.LOGGER.warn("Could not add the hotkey tips to JEI's other ingredient types; they only show in the addon's panel", e);
            }
        }
    }

    /** Looks through the object's fields for the per-type records (the objects that hold a renderer) up to a few levels deep. */
    private static void walk(IJeiRuntime rt, Object o, IIngredientType<?> bee, Set<Object> seen, int depth)
        throws ReflectiveOperationException {
        if (o == null || depth > DEPTH || !seen.add(o)) return;
        if (o instanceof Map<?, ?> map) {
            for (Object v : map.values()) walk(rt, v, bee, seen, depth + 1);
            return;
        }
        if (o instanceof Collection<?> c) {
            for (Object v : c) walk(rt, v, bee, seen, depth + 1);
            return;
        }
        if (!o.getClass()
            .getName()
            .startsWith("mezz.jei.")) return;
        Field rendererField = null;
        IIngredientType<?> type = null;
        List<Object> children = new ArrayList<>();
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType()
                    .isPrimitive()) continue;
                f.setAccessible(true);
                Object v = f.get(o);
                if (v == null) continue;
                if (IIngredientRenderer.class.isAssignableFrom(f.getType()) && rendererField == null) rendererField = f;
                else if (v instanceof IIngredientType<?> t && type == null) type = t;
                else children.add(v);
            }
        }
        if (rendererField != null && type != null) {
            wrap(rt, o, rendererField, type, bee);
            return;
        }
        for (Object child : children) walk(rt, child, bee, seen, depth + 1);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void wrap(IJeiRuntime rt, Object info, Field rendererField, IIngredientType<?> type, IIngredientType<?> bee)
        throws ReflectiveOperationException {
        if (type == bee || !JeiIngredients.isOther(rt, type)) return;
        Object current = rendererField.get(info);
        if (current == null || current instanceof Wrapper) return;
        rendererField.set(info, new Wrapper((IIngredientRenderer) current, type));
    }

    /** Delegates everything to JEI's own renderer; the two tooltip forms add the hotkey lines for the ingredient hovered in the list. */
    @SuppressWarnings({ "deprecation", "removal" })
    static final class Wrapper<V> implements IIngredientRenderer<V> {

        private final IIngredientRenderer<V> inner;
        private final IIngredientType<V> type;

        Wrapper(IIngredientRenderer<V> inner, IIngredientType<V> type) {
            this.inner = inner;
            this.type = type;
        }

        @Override
        public void render(GuiGraphicsExtractor g, V ingredient) {
            inner.render(g, ingredient);
        }

        @Override
        public void render(GuiGraphicsExtractor g, V ingredient, int x, int y) {
            inner.render(g, ingredient, x, y);
        }

        @Override
        public void renderBatch(GuiGraphicsExtractor g, List<BatchRenderElement<V>> elements) {
            inner.renderBatch(g, elements);
        }

        @Override
        public List<Component> getTooltip(V ingredient, net.minecraft.world.item.Item.TooltipContext context,
            net.minecraft.world.entity.player.Player player, TooltipFlag flag) {
            List<Component> tip = inner.getTooltip(ingredient, context, player, flag);
            try {
                List<String> lines = lines(ingredient);
                if (lines.isEmpty()) return tip;
                List<Component> out = new ArrayList<>(tip);
                int at = Math.min(1, out.size());
                for (String line : lines) out.add(at++, Component.literal(line));
                return out;
            } catch (RuntimeException | LinkageError e) {
                warnTip(e);
                return tip;
            }
        }

        @Override
        public void getTooltip(ITooltipBuilder builder, V ingredient, net.minecraft.world.item.Item.TooltipContext context,
            net.minecraft.world.entity.player.Player player, TooltipFlag flag) {
            inner.getTooltip(builder, ingredient, context, player, flag);
            try {
                for (String line : lines(ingredient)) builder.add(Component.literal(line));
            } catch (RuntimeException | LinkageError e) {
                warnTip(e);
            }
        }

        @Override
        public Font getFontRenderer(Minecraft minecraft, V ingredient) {
            return inner.getFontRenderer(minecraft, ingredient);
        }

        @Override
        public int getWidth() {
            return inner.getWidth();
        }

        @Override
        public int getHeight() {
            return inner.getHeight();
        }

        private List<String> lines(V ingredient) {
            ItemStack carrier = JeiIngredients.listedCarrier(type, ingredient);
            if (carrier.isEmpty()) return List.of();
            return HotkeyTips.hotkeyLines(HotkeyTips.ingredientKeys(carrier));
        }
    }

    private static boolean warnedTip;

    private static void warnTip(Throwable e) {
        if (!warnedTip) {
            warnedTip = true;
            NeiAddon.LOGGER.warn("Could not add the hotkey tips to a JEI ingredient's tooltip", e);
        }
    }
}
