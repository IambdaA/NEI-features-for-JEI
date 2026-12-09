# NEI Features for JEI, 26.1.2 tree (NeoForge + Fabric, JEI 29.x)

## Build and check
- `./gradlew build` builds both loaders. Jars: `<loader>/build/libs/neiaddon-<loader>-26.1.2-<version>.jar`.
- `tools/run-checks.sh` runs the plain-Java checks (`tools/*Check.java`, no Minecraft). Run it after any change to
  `common/src/main/java/neiaddon/chain` or `search`. FmtCheck, LayoutCheck and ModelCheck are KNOWN here (no stubs).
- A bug fix in code a check covers starts with a new case in that check that fails on the current code, then the fix.

## Layout
- `common/src/main/java/neiaddon/` shared code; `common/src/mc26_1/java` holds `McCompat`, the only code that
  differs from the 26.2 tree. `neoforge/`, `fabric/` hold the entry points and event hooks.
- Common code imports no loader classes: events come through `neiaddon.event`, loader calls through
  `neiaddon.platform`. JEI internals only by reflection through `JeiAreas`, catching
  `ReflectiveOperationException | RuntimeException | LinkageError`.
- 26.x API: `GuiGraphicsExtractor`, `Identifier.parse`, `isSameItemSameComponents`, `handleContainerInput`. No EMI.

## Branches
26.2 (default), 26.1, 1.21.1, 1.20.1. One fix per commit, with its failing check in the same or an earlier commit.
Carry it to the other branches with `git cherry-pick`; on 1.21.1 / 1.20.1 change only the API lines. `common/src/main`
and the loaders' `src/main` must stay identical to the 26.2 branch. A release needs every branch building, the checks
passing and the in-game smoke test passing on each loader.

## Read only when needed
- `BUILDING.md`: build details, layout, and an index of the per-feature notes in `docs/building/`.
- `README.md`: the player guide.
