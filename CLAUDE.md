# NEI Features for JEI, 1.21.1 tree (NeoForge + Fabric, JEI 19.x)

## Build and check
- `./gradlew build` builds both loaders. Jars: `<loader>/build/libs/neiaddon-<loader>-1.21.1-<version>.jar`.
- `tools/run-checks.sh` runs the plain-Java checks (`tools/*Check.java`, no Minecraft). Run it after any change to
  `common/src/main/java/neiaddon/chain` or `search`. FmtCheck, LayoutCheck and ModelCheck are KNOWN here (no stubs).
- A bug fix in code a check covers starts with a new case in that check that fails on the current code, then the fix.

## Layout
- `common/src/main/java/neiaddon/` shared code; `neoforge/`, `fabric/` hold the entry points and event hooks.
  EMI support (optional) lives only in `neiaddon.emi`; everything else goes through `EmiCompat`.
- Common code imports no loader classes: events come through `neiaddon.event`, loader calls through
  `neiaddon.platform`. JEI internals only by reflection through `JeiAreas`, catching
  `ReflectiveOperationException | RuntimeException | LinkageError`.
- 1.21.1 API: `GuiGraphics`, `ResourceLocation.parse`, `isSameItemSameComponents`, `ClientTickEvent.Post`; EMI recipes give a `RecipeHolder`.

## Branches
26.2 (default), 26.1, 1.21.1, 1.20.1. One fix per commit, with its failing check in the same or an earlier commit.
Carry it to the other branches with `git cherry-pick`; change only the API lines. A release needs every branch
building, the checks passing and the in-game smoke test passing on each loader.

## Read only when needed
- `BUILDING.md`: build details, layout, and an index of the per-feature notes in `docs/building/`.
- `README.md`: the player guide.
