package net.minecraft.world.item;
import java.util.HashMap;
import java.util.Map;
public class Item {
  public static final Map<String, Item> REGISTRY = new HashMap<>();
  public final String id;
  public Item(String id) { this.id = id; REGISTRY.put(id, this); }
  public static Item of(String id) { Item i = REGISTRY.get(id); return i != null ? i : new Item(id); }
  public ItemStack getDefaultInstance() { return new ItemStack(this); }
  public interface TooltipContext { static TooltipContext of(Object level) { return null; } }
}
