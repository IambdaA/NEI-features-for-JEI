package neiaddon;
import net.minecraft.world.item.ItemStack;
/** Overlay stand-in for the plain-Java model check: no other JEI ingredient types exist. */
final class JeiIngredients {
  record Hit(ItemStack carrier, long milliBuckets) {}
  static boolean isId(String id) { return false; }
  static String idOf(ItemStack stack) { return null; }
  static ItemStack stackOf(String id) { return ItemStack.EMPTY; }
  static Hit of(Object ingredient) { return null; }
}
