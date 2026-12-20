package neiaddon;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

/** The drawing transform of GuiGraphicsExtractor, under the names the older versions' Pose has. */
final class Pose {

    private final Matrix3x2fStack stack;

    private Pose(Matrix3x2fStack stack) {
        this.stack = stack;
    }

    static Pose of(GuiGraphicsExtractor g) {
        return new Pose(g.pose());
    }

    /** Starts a new stratum: what follows draws over everything drawn before it this frame. */
    static void front(GuiGraphicsExtractor g) {
        g.nextStratum();
    }

    /** 26.x batches GUI draws automatically in its extractor; just run {@code draw}. */
    static void batched(GuiGraphicsExtractor g, Runnable draw) {
        draw.run();
    }

    void pushMatrix() {
        stack.pushMatrix();
    }

    void popMatrix() {
        stack.popMatrix();
    }

    /** Resets to no translation or scale. */
    void identity() {
        stack.identity();
    }

    void translate(float x, float y) {
        stack.translate(x, y);
    }

    void scale(float x, float y) {
        stack.scale(x, y);
    }
}
