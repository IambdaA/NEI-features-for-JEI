package neiaddon;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final Map<String, String> MOD_NAMES = new ConcurrentHashMap<>();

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
            low = SearchQuery.fold(haystack);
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
            String display = MOD_NAMES.computeIfAbsent(ns, k -> {
                try {
                    return Platform.get().modDisplayName(k).orElse(k);
                } catch (RuntimeException ignored) {
                    return k;
                }
            });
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
                java.util.List<net.minecraft.network.chat.Component> lines = stack.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.Default.NORMAL);
                StringBuilder sb = new StringBuilder();
                for (int i = 0, n = lines.size(); i < n; i++) {
                    if (i > 0) sb.append('\n');
                    sb.append(lines.get(i).getString());
                }
                tooltip = sb.toString();
            } catch (RuntimeException e) {
                tooltip = "";
            } finally {
                HotkeyTips.building = false;
            }
        }
        return tooltip;
    }

    private String tags() {
        if (tags == null) {
            StringBuilder sb = new StringBuilder();
            BuiltInRegistries.ITEM.wrapAsHolder(stack.getItem()).tags().forEach(t -> {
                if (sb.length() > 0) sb.append(' ');
                sb.append(t.location());
            });
            tags = sb.toString();
        }
        return tags;
    }
}
