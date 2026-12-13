package neiaddon.neoforge;

import neiaddon.CalcKeys;
import neiaddon.HighlightTips;
import neiaddon.NeiAddon;
import neiaddon.NeiSettings;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** NeoForge client entry point: key mappings, the highlight tip layer, the event hooks and the Mods list settings button. */
@Mod(value = NeiAddon.MODID, dist = Dist.CLIENT)
public final class NeiAddonNeoForgeClient {

    public NeiAddonNeoForgeClient(IEventBus modBus, ModContainer container) {
        NeiAddon.initClient(new NeoClientPlatform());
        modBus.addListener(NeiAddonNeoForgeClient::registerKeys);
        registerHudLayer(modBus);
        NeoEvents.install();
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> NeiSettings.create(parent));
    }

    private static void registerKeys(RegisterKeyMappingsEvent event) {
        event.registerCategory(CalcKeys.CATEGORY);
        CalcKeys.all()
            .forEach(event::register);
    }

    /**
     * NeoForge's 26.4 betas renamed the HUD layer event (RegisterGuiLayersEvent up to 26.4.0.4-beta, RegisterHudLayersEvent
     * after it) and its layer interface, so the layer is registered by reflection and works with either.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void registerHudLayer(IEventBus modBus) {
        Class<?> event = null;
        for (String name : new String[] { "RegisterHudLayersEvent", "RegisterGuiLayersEvent" }) {
            try {
                event = Class.forName("net.neoforged.neoforge.client.event." + name);
                break;
            } catch (ClassNotFoundException ignored) {
                // the other name
            }
        }
        if (event == null) {
            NeiAddon.LOGGER.warn("No HUD layer event in this NeoForge; the block tip is off");
            return;
        }
        modBus.addListener(net.neoforged.bus.api.EventPriority.NORMAL, false, (Class) event,
            (java.util.function.Consumer) NeiAddonNeoForgeClient::attachHudLayer);
    }

    private static void attachHudLayer(Object event) {
        try {
            java.lang.reflect.Method add = null;
            for (java.lang.reflect.Method m : event.getClass().getMethods()) {
                if (m.getName().equals("registerAbove") && m.getParameterCount() == 3) add = m;
            }
            if (add == null) throw new NoSuchMethodException("registerAbove");
            Class<?> layerType = add.getParameterTypes()[2];
            Object layer = java.lang.reflect.Proxy.newProxyInstance(layerType.getClassLoader(), new Class<?>[] { layerType },
                (proxy, method, args) -> {
                    if (method.getName().equals("render") && args != null && args[0] instanceof net.minecraft.client.gui.GuiGraphicsExtractor g) {
                        HighlightTips.render(g, net.minecraft.client.Minecraft.getInstance().getDeltaTracker());
                    }
                    return null;
                });
            add.invoke(event, net.minecraft.resources.Identifier.withDefaultNamespace("crosshair"), HighlightTips.LAYER_ID, layer);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            NeiAddon.LOGGER.warn("Could not register the block tip HUD layer: {}", e.toString());
        }
    }
}
