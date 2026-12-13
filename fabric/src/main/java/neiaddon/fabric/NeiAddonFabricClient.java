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
import net.minecraft.client.gui.LayeredDraw;

/** Fabric client entry point: key mappings, the highlight tip layer, the channel's client half and the event hooks. */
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
        ClientPlayNetworking.registerGlobalReceiver(Share.SharedPayload.TYPE, (payload, context) -> ShareClient.keep(payload.id(), payload.payload()));
        ClientPlayNetworking.registerGlobalReceiver(Share.ImportRequest.TYPE, (payload, context) -> ShareClient.open(payload.id()));
        ClientPlayNetworking.registerGlobalReceiver(Craft.CraftResult.TYPE,
            (payload, context) -> AutoCraft.serverCraftResult(payload));
        ClientPlayNetworking.registerGlobalReceiver(Craft.CraftChainResult.TYPE,
            (payload, context) -> AutoCraft.serverChainResult(payload));
        LayeredDraw.Layer tips = HighlightTips.layer();
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> {
            if (!Minecraft.getInstance().options.hideGui) tips.render(graphics, deltaTracker);
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> KeyMapFix.tick());
        FabricEvents.install();
        FabricEventsAccess.active = true;
    }
}
