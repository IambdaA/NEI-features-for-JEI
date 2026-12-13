package net.minecraft.client.gui.screens.inventory;
import net.minecraft.client.gui.screens.Screen;
public class AbstractContainerScreen<T extends net.minecraft.world.inventory.AbstractContainerMenu> extends Screen { public AbstractContainerScreen() { super(null); } public int getLeftPos() { return 0; } public T getMenu() { return null; } }
