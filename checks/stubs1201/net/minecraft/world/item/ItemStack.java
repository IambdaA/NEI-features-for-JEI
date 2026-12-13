package net.minecraft.world.item;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.chat.Component;
public class ItemStack {
  public static final ItemStack EMPTY = new ItemStack((Item) null);
  private final Item item;
  private final int count;
  public java.util.List<Component> getTooltipLines(Item.TooltipContext c, Object player, TooltipFlag f) { return java.util.List.of(); }
  public int getMaxStackSize() { return 64; }
  public ItemStack(Item i) { this(i, 1); }
  public ItemStack(Item i, int c) { item = i; count = c; }
  public boolean isEmpty() { return item == null; }
  public Item getItem() { return item; }
  public ItemStack copyWithCount(int n) { return new ItemStack(item, n); }
  public int getCount() { return count; }
  public static boolean isSameItemSameComponents(ItemStack a, ItemStack b) { return a.item == b.item; }
  public Component getHoverName() { return Component.literal(""); }
  public DataComponentPatch getComponentsPatch() { return new DataComponentPatch(); }
  public void setTag(net.minecraft.nbt.CompoundTag t) {}
}
