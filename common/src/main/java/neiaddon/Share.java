package neiaddon;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import neiaddon.platform.Platform;

/**
 * Ctrl + L chat links, the networking half (NEI: NEISPH SEND_CHAT_ITEM_LINK, NEIServerUtils.sendChatItemLink and
 * NEICPH CACHE_BOOKMARK_DATA). The sender's client sends the bookmark payload to the server; the server gives it an id,
 * sends payload and id to every client to keep, and broadcasts a chat message whose click runs
 * {@code /neiaddon_bookmark <id>}; that server command answers the clicking player with an import request (see
 * {@link ShareClient}).
 *
 * <p>
 * Common code: it loads on a dedicated server too, so nothing from the client may be touched here. The channel is
 * optional, so players without the addon (or a server without it) can still connect. Each loader registers the three
 * payloads, routes them to {@link #broadcast}, {@link ShareClient#keep} and {@link ShareClient#open}, and registers
 * {@link #command()}.
 */
public final class Share {

    public static final String COMMAND = "neiaddon_bookmark";
    /** Longest payload text the channel accepts (a string field holds 32767 characters). */
    public static final int MAX_LENGTH = 30000;

    /** Client to server: share this payload. */
    public record ShareRequest(String payload) implements CustomPacketPayload {

        public static final Type<ShareRequest> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NeiAddon.MODID, "share_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ShareRequest> STREAM_CODEC = StreamCodec
            .composite(ByteBufCodecs.STRING_UTF8, ShareRequest::payload, ShareRequest::new);

        @Override
        public Type<ShareRequest> type() {
            return TYPE;
        }
    }

    /** Server to every client: keep this payload under this id until someone clicks the link. */
    public record SharedPayload(String id, String payload) implements CustomPacketPayload {

        public static final Type<SharedPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NeiAddon.MODID, "shared_payload"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SharedPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            SharedPayload::id,
            ByteBufCodecs.STRING_UTF8,
            SharedPayload::payload,
            SharedPayload::new);

        @Override
        public Type<SharedPayload> type() {
            return TYPE;
        }
    }

    /** Server to one client: import the payload you kept under this id (the player clicked the chat link). */
    public record ImportRequest(String id) implements CustomPacketPayload {

        public static final Type<ImportRequest> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NeiAddon.MODID, "import_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ImportRequest> STREAM_CODEC = StreamCodec
            .composite(ByteBufCodecs.STRING_UTF8, ImportRequest::id, ImportRequest::new);

        @Override
        public Type<ImportRequest> type() {
            return TYPE;
        }
    }

    private Share() {}

    /**
     * What a click on the chat link runs. A server command (the client-side command route did not register), which
     * only tells the clicking client to import what it kept under the id. The loader registers it.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        NeiAddon.LOGGER.info("Registering the /{} command", COMMAND);
        return Commands.literal(COMMAND)
            .executes(context -> {
                // no id: import the newest link the client kept (a way in when clicking the chat link does not work)
                ServerPlayer player = context.getSource().getPlayerOrException();
                try {
                    Platform.get().sendToPlayer(player, new ImportRequest(""));
                } catch (RuntimeException e) {
                    NeiAddon.LOGGER.debug("Could not send bookmark import request to {}", player.getName().getString(), e);
                }
                return 1;
            })
            .then(
                Commands.argument("id", StringArgumentType.word())
                    .executes(context -> {
                        ServerPlayer player = context.getSource()
                            .getPlayerOrException();
                        String id = StringArgumentType.getString(context, "id");
                        NeiAddon.LOGGER.info("Chat link command from {}: {}", player.getName().getString(), id);
                        try {
                            Platform.get().sendToPlayer(player, new ImportRequest(id));
                        } catch (RuntimeException e) {
                            NeiAddon.LOGGER.debug("Could not send bookmark import request to {}", player.getName().getString(), e);
                        }
                        return 1;
                    }));
    }

    /** When each player last shared a link ({@link System#currentTimeMillis}), for the server's cooldown. */
    private static final Map<UUID, Long> LAST_SHARE = new HashMap<>();

    /**
     * Gives the target stack the item data (NBT before 1.21, components since) the sender's own item line carries, so the
     * hover shows what the sender's item shows (NEI sends the whole stack). A line that does not read leaves the plain item.
     */
    private static void applyData(ItemStack stack, String targetId, String itemLines, ServerPlayer sender) {
        String prefix = "c=";
        try {
            for (String line : itemLines.split("\n")) {
                String[] p = line.split("\t", -1);
                if (p.length < 11 || !p[0].equals("item") || !p[1].equals(targetId)) continue;
                for (int i = 8; i < p.length; i++) {
                    if (!p[i].startsWith(prefix)) continue;
                    String snbt = new String(java.util.Base64.getUrlDecoder().decode(p[i].substring(2)), java.nio.charset.StandardCharsets.UTF_8);
                    net.minecraft.nbt.Tag tag = net.minecraft.nbt.TagParser.create(net.minecraft.nbt.NbtOps.INSTANCE).parseFully(snbt);
                    stack.applyComponents(net.minecraft.core.component.DataComponentPatch.CODEC
                        .parse(sender.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), tag)
                        .getOrThrow());
                    return;
                }
                return;
            }
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | RuntimeException e) {
            // unreadable data: the hover shows the plain item
        }
    }

    /** NEIServerUtils.sendChatItemLink. */
    public static void broadcast(ServerPlayer sender, String payload) {
        if (!ServerConfig.chatLinks()) {
            sender.sendSystemMessage(Component.empty().append(Lang.sent("neiaddon.share.links_off")).withStyle(ChatFormatting.GRAY));
            return;
        }
        long now = System.currentTimeMillis();
        long cooldown = ServerConfig.chatLinkCooldownMillis();
        synchronized (LAST_SHARE) {
            if (LAST_SHARE.size() > 256) LAST_SHARE.values().removeIf(t -> now - t > 3_600_000L || t > now);
            Long last = LAST_SHARE.get(sender.getUUID());
            if (cooldown > 0 && last != null && now >= last && now - last < cooldown) {
                long wait = (cooldown - (now - last) + 999) / 1000;
                sender.sendSystemMessage(Component.empty().append(Lang.sent("neiaddon.share.wait", wait)).withStyle(ChatFormatting.GRAY));
                return;
            }
        }
        if (payload == null || payload.length() > MAX_LENGTH || !payload.startsWith("share\t")) {
            sender.sendSystemMessage(Lang.sent("neiaddon.share.invalid_payload"));
            return;
        }
        String id = UUID.randomUUID()
            .toString()
            .substring(0, 8);
        String[] lines = payload.split("\n", 3);
        String kind = lines[0].split("\t", -1)[1];
        MutableComponent clickable = null;
        if (lines.length > 1 && lines[1].startsWith("target\t")) {
            try {
                String targetId = lines[1].substring(7);
                ItemStack stack = FluidStacks.serverStackOf(targetId);
                if (!stack.isEmpty() && lines.length > 2) applyData(stack, targetId, lines[2], sender);
                if (!stack.isEmpty()) {
                    // built like JEI's own item chat links: plain text carrying the click and the item hover
                    clickable = Component.literal("[" + FluidStacks.name(stack).getString() + "]")
                        .withStyle(style -> style.withColor(ChatFormatting.AQUA).withHoverEvent(new HoverEvent.ShowItem(ItemStackTemplate.fromNonEmptyStack(stack))));
                }
            } catch (RuntimeException ignored) {
                // unreadable item id: fall back to the plain label
            }
        }
        if (clickable == null) {
            clickable = Component.empty().append(Lang.sent(kind.equals("group") ? "neiaddon.share.link_group" : kind.equals("recipe") ? "neiaddon.share.link_recipe" : "neiaddon.share.link_item"));
        }
        clickable.withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand(COMMAND + " " + id)));
        NeiAddon.LOGGER.info("Sharing a {} link from {} as {} ({} characters)", kind, sender.getName().getString(), id, payload.length());
        Component message = Component.literal("<")
            .append(sender.getDisplayName())
            .append("> ")
            .append(Component.empty().append(Lang.sent("neiaddon.share.click_to_add")).withStyle(ChatFormatting.GOLD))
            .append(clickable);

        synchronized (LAST_SHARE) {
            LAST_SHARE.put(sender.getUUID(), now);
        }
        MinecraftServer server = sender.level()
            .getServer();
        SharedPayload cache = new SharedPayload(id, payload);
        for (ServerPlayer player : server.getPlayerList()
            .getPlayers()) {
            try {
                Platform.get().sendToPlayer(player, cache);
            } catch (RuntimeException e) {
                NeiAddon.LOGGER.debug("Could not send shared bookmark payload to {}", player.getName().getString(), e);
            }
            player.sendSystemMessage(message);
        }
    }
}
