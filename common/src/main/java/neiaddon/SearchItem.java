package neiaddon;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import neiaddon.platform.Platform;
import neiaddon.search.SearchQuery;

/**
 * An item as the NEI search language sees it: the name for plain terms, {@code @} the mod (id or display name),
 * {@code #} the tooltip text, {@code $} the item tags and {@code &} the registry id. The texts are worked out the first
 * time they are asked for and kept per item.
 */
public final class SearchItem implements SearchQuery.Item {

    private static final Map<String, SearchItem> cache = new HashMap<>();

    private final ItemStack stack;
    private final String id;
    private String name, mod, tooltip, tags;

    private SearchItem(ItemStack stack, String id) {
        this.stack = stack.copyWithCount(1);
        this.id = id;
    }

    public static SearchItem of(ItemStack stack) {
        String id = RecipeData.idOf(stack);
        return cache.computeIfAbsent(id, k -> new SearchItem(stack, id));
    }

    public static void reset() {
        cache.clear();
    }

    public ItemStack stack() {
        return stack;
    }

    @Override
    public boolean test(char prefix, String text, boolean regex) {
        int k = switch (prefix) {
            case '@' -> 1;
            case '#' -> 2;
            case '$' -> 3;
            case '&' -> 4;
            default -> 0;
        };
        String haystack = switch (k) {
            case 1 -> mod();
            case 2 -> tooltip();
            case 3 -> tags();
            case 4 -> id;
            default -> name();
        };
        if (haystack == null) return false;
        // the lower case of each text is kept with it (a search asks every item the same terms)
        String low = lower[k];
        if (low == null || lowerOf[k] != haystack) {
            low = haystack.toLowerCase();
            lower[k] = low;
            lowerOf[k] = haystack;
        }
        return SearchQuery.textMatches(haystack, low, text, regex);
    }

    private final String[] lower = new String[5];
    private final String[] lowerOf = new String[5];

    private String name() {
        if (name == null) name = FluidStacks.name(stack)
            .getString();
        return name;
    }

    private String mod() {
        if (mod == null) {
            String ns = FluidStacks.namespaceOf(stack);
            String display = ns;
            try {
                display = Platform.get().modDisplayName(ns).orElse(ns);
            } catch (RuntimeException ignored) {}
            mod = ns + " " + display;
        }
        return mod;
    }

    private String tooltip() {
        if (tooltip == null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return "";
            HotkeyTips.building = true;
            try {
                tooltip = stack.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.Default.NORMAL)
                    .stream()
                    .map(c -> c.getString())
                    .collect(Collectors.joining("\n"));
            } catch (RuntimeException e) {
                tooltip = "";
            } finally {
                HotkeyTips.building = false;
            }
        }
        return tooltip;
    }

    private String tags() {
        if (tags == null) tags = BuiltInRegistries.ITEM.wrapAsHolder(stack.getItem())
            .tags()
            .map(
                t -> t.location()
                    .toString())
            .collect(Collectors.joining(" "));
        return tags;
    }
}
