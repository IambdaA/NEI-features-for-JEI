## This is the Minecraft 1.21.1 build
Same features as the 26.x builds, converted to the 1.21.1 / NeoForge 21.1 APIs (JEI 19.x). Other Minecraft versions have their own branches.
What differs from the 26.x code: drawing uses `GuiGraphics` (1.21.1 draws with a depth test, so everything drawn in front of an
item goes through `Pose.over` / `Pose.begin`, or a `Pose.translateZ`), screens use the old `render` / `mouseClicked(double, double, int)`
methods, ids are `ResourceLocation`s, chat link click and hover events are the 1.21.1 ones, the loader hooks are in the `neoforge/` and `fabric/` modules, and `ScreenEvent.Render.Post` stands in for 26.x's `Render.Foreground`. NativeImage pixels are read with `getPixelRGBA` / `setPixelRGBA`.
