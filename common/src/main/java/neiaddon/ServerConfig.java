package neiaddon;

import neiaddon.config.ConfigSpec;

/**
 * The server's own settings file, {@code config/neiaddon-server.toml}. Common code that a dedicated server loads: no
 * client classes and none of the client settings. The file is read on the first craft request, and again when it
 * changes (checked at most once a second).
 */
public final class ServerConfig {

    private static final ConfigSpec.Builder B = new ConfigSpec.Builder();

    public static final ConfigSpec.IntValue AUTOCRAFT_MILLIS_PER_TICK = B
        .comment("The most milliseconds of server time one player's autocrafting request may use per tick; the rest "
            + "runs in the next ticks. 0 means no limit. The default (20, under half a tick) only stops a very long chain "
            + "from freezing the server for a moment. At least one step (up to 64 crafts of one recipe) always runs, so a "
            + "request can go over the limit by one step. The server picks up a change to this file within a second, no "
            + "restart needed.")
        .defineInRange("autocraftMillisPerTick", 20, 0, 1000);

    public static final ConfigSpec.BooleanValue CHAT_LINKS = B
        .comment("Whether players may share bookmarks as chat links (Ctrl + L).")
        .define("chatLinks", true);

    public static final ConfigSpec.IntValue CHAT_LINK_COOLDOWN_SECONDS = B
        .comment("Seconds a player must wait between two chat links. 0 means no wait.")
        .defineInRange("chatLinkCooldownSeconds", 3, 0, 3600);

    private static final ConfigSpec SPEC = B.build("neiaddon-server.toml");

    private static boolean warned;

    private ServerConfig() {}

    /** Whether chat links are allowed; true when the file can't be read. */
    public static boolean chatLinks() {
        try {
            SPEC.reloadIfChanged();
            return CHAT_LINKS.get();
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    /** The wait between one player's chat links in milliseconds; the default when the file can't be read. */
    public static long chatLinkCooldownMillis() {
        try {
            SPEC.reloadIfChanged();
            return CHAT_LINK_COOLDOWN_SECONDS.get() * 1000L;
        } catch (RuntimeException | LinkageError e) {
            return 3000;
        }
    }

    /**
     * The time limit of one chain request in nanoseconds, 0 for none. Picks up a changed file (at most once a second).
     * Never throws: a failed read counts as 0.
     */
    public static long limitNanos() {
        try {
            SPEC.reloadIfChanged();
            return AUTOCRAFT_MILLIS_PER_TICK.get() * 1_000_000L;
        } catch (RuntimeException | LinkageError e) {
            if (!warned) {
                warned = true;
                NeiAddon.LOGGER.warn("Could not read neiaddon-server.toml, autocrafting has no time limit", e);
            }
            return 0;
        }
    }
}
