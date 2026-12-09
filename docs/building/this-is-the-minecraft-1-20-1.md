## This is the Minecraft 1.20.1 (Forge 47) build
Converted from the 1.21.1 copy: Forge's events (now run through the addon's own bus), a `SimpleChannel` instead of payloads for the chat links,
`IGuiOverlay` instead of GUI layers (highlight tips), `TickEvent.ClientTickEvent` (and `TickEvent.RenderTickEvent` for the tree picture), NBT tags instead of data components, and `mods.toml`.
JEI's API is the same as on 1.21.1. Item tag filters in the info pages default to the `forge:` namespace instead of `c:`.
The Mods list "Config" button opens the addon's own settings screen (Forge 1.20.1 has no automatic config screen).
