package neiaddon;

import java.util.Arrays;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

/**
 * A 2D-style view of GuiGraphics' PoseStack (26.x has a flat Matrix3x2fStack; this keeps the same method names so the
 * drawing code reads the same on both versions). 1.21.1 draws with a depth test: things drawn later must sit nearer
 * (higher z) than what is under them, so the layer helpers below move drawing forward.
 */
final class Pose {

    /** Items are drawn 150 above the pose; counts and decorations at 200. This is "in front of an item". */
    static final float OVER = 250f;
    /** Vanilla tooltips are drawn at z 400. */
    static final float TOOLTIP = 400f;

    private final PoseStack stack;

    private Pose(PoseStack stack) {
        this.stack = stack;
    }

    static Pose of(GuiGraphics g) {
        return new Pose(g.pose());
    }

    /** 26.x starts a new stratum here; these versions layer by depth (translateZ), so there is nothing to do. */
    static void front(GuiGraphics g) {}

    void pushMatrix() {
        stack.pushPose();
    }

    void popMatrix() {
        stack.popPose();
    }

    /** Resets to no translation or scale. */
    void identity() {
        stack.last()
            .pose()
            .identity();
        stack.last()
            .normal()
            .identity();
    }

    void translate(float x, float y) {
        stack.translate(x, y, 0f);
    }

    void translateZ(float z) {
        stack.translate(0f, 0f, z);
    }

    void scale(float x, float y) {
        stack.scale(x, y, 1f);
    }

    /** Moves everything drawn from now on {@code z} forward, until {@link #end}. */
    static void begin(GuiGraphics g, float z) {
        Pose pose = of(g);
        pose.pushMatrix();
        pose.translateZ(z);
    }

    static void end(GuiGraphics g) {
        of(g).popMatrix();
    }

    /**
     * Runs a recipe picture's drawing (another mod's recipe category can draw anything) in front of everything and
     * keeps what it does from leaking: the pose it leaves unbalanced or moved, and render state like the depth test
     * (a leaked pose or depth state drew the bookmarks after a GregTech recipe over the item on the cursor).
     */
    static void isolated(GuiGraphics g, Runnable draw) {
        PoseStack ps = g.pose();
        PoseStack.Pose top = ps.last();
        org.joml.Matrix4f matrix = new org.joml.Matrix4f(top.pose());
        org.joml.Matrix3f normal = new org.joml.Matrix3f(top.normal());
        g.flush();
        ps.pushPose();
        // above the items (150 to 250) and the tooltip box (400) the picture sits in
        ps.translate(0f, 0f, 150f);
        try {
            draw.run();
        } finally {
            g.flush();
            // pops a push the drawing left open
            for (int i = 0; i < 64 && ps.last() != top && !ps.clear(); i++) ps.popPose();
            top.pose().set(matrix);
            top.normal().set(normal);
            com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
            com.mojang.blaze3d.systems.RenderSystem.depthFunc(515);
            com.mojang.blaze3d.systems.RenderSystem.depthMask(true);
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
    }

    /** Runs {@code draw} in front of items (counts, highlights, badges). */
    static void over(GuiGraphics g, Runnable draw) {
        Pose pose = of(g);
        pose.pushMatrix();
        pose.translateZ(OVER);
        try {
            draw.run();
        } finally {
            pose.popMatrix();
        }
    }

    /** Runs GUI fill/blit calls without flushing between each one (collapses a group into one draw call). */
    static void batched(GuiGraphics g, Runnable draw) {
        g.drawManaged(draw);
    }

    /**
     * Batches non-overlapping plain baked-model item renders on 1.20.1 and 1.21.1 into two lighting passes (3D-lit and
     * flat-lit) so a panel flushes twice instead of once per slot. Fluids, carriers and custom-rendered models return
     * false from {@link #add} and fall back to {@link FluidStacks#item}.
     */
    static final class ItemBatch {
        private static final Matrix4f FLIP_Y = new Matrix4f().scaling(1.0F, -1.0F, 1.0F);

        private static final class Pass {
            ItemStack[] stacks = new ItemStack[32];
            BakedModel[] models = new BakedModel[32];
            int[] xs = new int[32];
            int[] ys = new int[32];
            int count;

            void add(ItemStack stack, BakedModel model, int x, int y) {
                if (count == stacks.length) {
                    int next = count << 1;
                    stacks = Arrays.copyOf(stacks, next);
                    models = Arrays.copyOf(models, next);
                    xs = Arrays.copyOf(xs, next);
                    ys = Arrays.copyOf(ys, next);
                }
                stacks[count] = stack;
                models[count] = model;
                xs[count] = x;
                ys[count] = y;
                count++;
            }

            void clear() {
                Arrays.fill(stacks, 0, count, null);
                Arrays.fill(models, 0, count, null);
                count = 0;
            }
        }

        private final Pass lit = new Pass();
        private final Pass flat = new Pass();

        void reset() {
            lit.clear();
            flat.clear();
        }

        /** Queues a stack for cell top-left {@code (x, y)}; the item itself draws at {@code (+1, +1)} inside the cell. */
        boolean add(ItemStack stack, int x, int y) {
            if (stack.isEmpty() || FluidStacks.isFluid(stack) || FluidStacks.isIngredient(stack)) return false;
            Minecraft mc = Minecraft.getInstance();
            BakedModel model = mc.getItemRenderer().getModel(stack, mc.level, mc.player, 0);
            if (model.isCustomRenderer()) return false;
            (model.usesBlockLight() ? lit : flat).add(stack, model, x, y);
            return true;
        }

        void flush(GuiGraphics g, int slot) {
            if (lit.count == 0 && flat.count == 0) return;
            ItemRenderer ir = Minecraft.getInstance().getItemRenderer();
            PoseStack ps = g.pose();
            MultiBufferSource.BufferSource buf = g.bufferSource();
            boolean scaled = slot != 18;
            float factor = scaled ? slot / 18f : 1f;
            g.flush();
            if (lit.count > 0) {
                renderPass(ir, ps, buf, lit, scaled, factor);
                g.flush();
            }
            if (flat.count > 0) {
                Lighting.setupForFlatItems();
                try {
                    renderPass(ir, ps, buf, flat, scaled, factor);
                    g.flush();
                } finally {
                    Lighting.setupFor3DItems();
                }
            }
            reset();
        }

        private static void renderPass(ItemRenderer ir, PoseStack ps, MultiBufferSource buf, Pass pass,
            boolean scaled, float factor) {
            for (int i = 0; i < pass.count; i++) {
                ps.pushPose();
                try {
                    ps.translate(pass.xs[i], pass.ys[i], 0f);
                    if (scaled) ps.scale(factor, factor, 1f);
                    ps.translate(9f, 9f, 150f);
                    ps.mulPoseMatrix(FLIP_Y);
                    ps.scale(16.0F, 16.0F, 16.0F);
                    ir.render(pass.stacks[i], ItemDisplayContext.GUI, false, ps, buf,
                        LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pass.models[i]);
                } finally {
                    ps.popPose();
                }
            }
        }
    }
}
