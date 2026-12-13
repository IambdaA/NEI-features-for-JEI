package neiaddon;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import mezz.jei.api.runtime.IJeiRuntime;
public final class Calculator {
  public static IJeiRuntime runtime;
  public static boolean available() { return runtime != null; }
  public static final class StackKey {
    public final Item item; public final DataComponentPatch patch; public final ItemStack sample;
    public StackKey(ItemStack stack) { item = stack.getItem(); patch = stack.getComponentsPatch(); sample = stack.copyWithCount(1); }
    @Override public boolean equals(Object o) { return o instanceof StackKey k && k.item == item && k.patch.equals(patch); }
    @Override public int hashCode() { return 31 * item.hashCode() + patch.hashCode(); }
  }
}
