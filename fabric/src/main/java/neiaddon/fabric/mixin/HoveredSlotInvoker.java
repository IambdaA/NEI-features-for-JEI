package neiaddon.fabric.mixin;

import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The container screen's hovered slot (26.4 keeps it behind a protected method; NeoForge makes it public). */
@Mixin(AbstractContainerScreen.class)
public interface HoveredSlotInvoker {

    @Invoker("getHoveredSlot")
    SlotWidget neiaddon$hoveredSlot();
}
