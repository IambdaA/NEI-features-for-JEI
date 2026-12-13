package neiaddon.fabric;

import neiaddon.AutoCraft;
import neiaddon.CalcKeys;
import neiaddon.Craft;
import neiaddon.HighlightTips;
import neiaddon.Lang;
import neiaddon.NeiAddon;
import neiaddon.Share;
import neiaddon.ShareClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Fabric client entry point: key mappings, the highlight tip, the channel's client half and the event hooks. */
public final class NeiAddonFabricClient implements ClientModInitializer {

    /** Set once the "JEI is missing" line is in chat. */
    private static boolean toldNoJei;

    @Override
    public void onInitializeClient() {
        // Fabric can't require JEI on the client only (a dedicated server runs without it), so fabric.mod.json only
        // suggests it. Without JEI the client half stays off instead of crashing on JEI's classes.
        if (!FabricLoader.getInstance().isModLoaded("jei")) {
            NeiAddon.LOGGER.error("NEI Features for JEI needs JEI (Just Enough Items) installed; its client features stay off");
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                if (toldNoJei || client.player == null) return;
                toldNoJei = true;
                client.player.sendSystemMessage(Component.literal(Lang.get("neiaddon.loader.jei_missing")).withStyle(ChatFormatting.RED));
            });
            return;
        }
        NeiAddon.initClient(new FabricClientPlatform());
        CalcKeys.all()
            .forEach(KeyBindingHelper::registerKeyBinding);
        ClientPlayNetworking.registerGlobalReceiver(Share.SHARED_PAYLOAD, (client, handler, buf, responseSender) -> {
            Share.SharedPayload payload = Share.SharedPayload.decode(buf);
            client.execute(() -> ShareClient.keep(payload.id(), payload.payload()));
        });
        ClientPlayNetworking.registerGlobalReceiver(Share.IMPORT_REQUEST, (client, handler, buf, responseSender) -> {
            Share.ImportRequest request = Share.ImportRequest.decode(buf);
            client.execute(() -> ShareClient.open(request.id()));
        });
        ClientPlayNetworking.registerGlobalReceiver(Craft.CRAFT_RESULT, (client, handler, buf, responseSender) -> {
            Craft.CraftResult result = Craft.CraftResult.decode(buf);
            client.execute(() -> AutoCraft.serverCraftResult(result));
        });
        ClientPlayNetworking.registerGlobalReceiver(Craft.CHAIN_RESULT, (client, handler, buf, responseSender) -> {
            Craft.CraftChainResult result = Craft.CraftChainResult.decode(buf);
            client.execute(() -> AutoCraft.serverChainResult(result));
        });
        HighlightTips tips = HighlightTips.layer();
        HudRenderCallback.EVENT.register((graphics, tickDelta) -> {
            if (!Minecraft.getInstance().options.hideGui) tips.render(graphics, tickDelta);
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> KeyMapFix.tick());
        FabricEvents.install();
        FabricEventsAccess.active = true;
    }
}
