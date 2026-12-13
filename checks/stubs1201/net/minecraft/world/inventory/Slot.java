package net.minecraft.world.inventory;
import net.minecraft.world.item.ItemStack;
public class Slot { public int index; public boolean hasItem() { return false; } public ItemStack getItem() { return ItemStack.EMPTY; } public boolean mayPickup(net.minecraft.world.entity.player.Player p) { return true; } public boolean mayPlace(ItemStack s) { return true; } public int getMaxStackSize(ItemStack s) { return 64; } }
