package com.science.gtnl.common.machine.hatch;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.gtnewhorizon.gtnhlib.util.ItemUtil;

import appeng.api.storage.data.IAEItemStack;
import appeng.core.AELog;
import appeng.util.prioitylist.IPartitionList;

public class ItemFilteredList implements IPartitionList<IAEItemStack> {

    private static final Pattern REGEX_SPECIAL_CHARACTERS = Pattern
        .compile(".*[\\^\\$\\.\\\\\\+\\?\\{\\}\\[\\]\\|\\(\\)].*");
    private static final Cache<String, Predicate<String>> NAME_MATCHERS = CacheBuilder.newBuilder()
        .maximumSize(256)
        .build();

    public final Predicate<IAEItemStack> filterPredicate;

    public ItemFilteredList(String filter) {
        this.filterPredicate = makeFilter(filter.trim());
    }

    @Override
    public boolean isListed(IAEItemStack input) {
        return filterPredicate != null && filterPredicate.test(input);
    }

    @Override
    public boolean isEmpty() {
        return this.filterPredicate == null;
    }

    @Override
    public Iterable<IAEItemStack> getItems() {
        return null;
    }

    public static Predicate<IAEItemStack> makeFilter(String filter) {
        ItemMatcher matcher = compile(filter);
        return matcher == null ? null
            : stack -> stack != null && matcher.matches(stack.getItem(), stack.getItemDamage());
    }

    public static Predicate<ItemStack> makeMatcher(String filter) {
        ItemMatcher matcher = compile(filter);
        return matcher == null ? null
            : stack -> !ItemUtil.isStackInvalid(stack) && matcher.matches(stack.getItem(), stack.getItemDamage());
    }

    private static ItemMatcher compile(String filter) {
        if (filter.isEmpty()) return null;
        int metaIndex = filter.indexOf('@');
        String beforeMeta = metaIndex < 0 ? filter : filter.substring(0, metaIndex);
        int separator = beforeMeta.indexOf(':');
        String modid = separator < 0 ? ""
            : beforeMeta.substring(0, separator)
                .trim();
        String name = beforeMeta.substring(separator + 1)
            .trim();
        try {
            Integer meta = metaIndex < 0 ? null : Integer.valueOf(filter.substring(metaIndex + 1));
            return new ItemMatcher(modid, name, meta);
        } catch (PatternSyntaxException | NumberFormatException e) {
            AELog.debug("Failed to parse item filter: " + filter, e);
            return null;
        }
    }

    public static boolean matchesRegexOrWildcard(String value, String pattern) {
        return makeNameMatcher(pattern).test(value);
    }

    public static Predicate<String> makeNameMatcher(String pattern) {
        Predicate<String> matcher = NAME_MATCHERS.getIfPresent(pattern);
        if (matcher != null) return matcher;

        if (pattern.equals("*")) {
            matcher = value -> true;
        } else {
            boolean regex = REGEX_SPECIAL_CHARACTERS.matcher(pattern)
                .matches();
            if (regex || pattern.indexOf('*') >= 0) {
                Pattern compiled = Pattern.compile(regex ? pattern : pattern.replace("*", ".*"));
                matcher = value -> compiled.matcher(value)
                    .matches();
            } else {
                matcher = value -> value.equalsIgnoreCase(pattern);
            }
        }
        NAME_MATCHERS.put(pattern, matcher);
        return matcher;
    }

    private static final class ItemMatcher {

        private final Integer meta;
        private final Predicate<String> modMatcher;
        private final Predicate<String> nameMatcher;
        private final Map<Item, Boolean> names = new ConcurrentHashMap<>();

        ItemMatcher(String modid, String name, Integer meta) {
            this.meta = meta;
            modMatcher = makeNameMatcher(modid.isEmpty() ? "*" : modid);
            nameMatcher = makeNameMatcher(name.isEmpty() ? "*" : name);
        }

        // Registry names depend only on the item. Check metadata directly without copying stacks or their NBT.
        boolean matches(Item item, int damage) {
            if (meta != null && meta != damage) return false;
            Boolean known = names.get(item);
            if (known != null) return known;
            String id = Item.itemRegistry.getNameForObject(item);
            if (id == null || id.isEmpty()) return false;
            int colon = id.indexOf(':');
            boolean matched = modMatcher.test(colon < 0 ? "minecraft" : id.substring(0, colon))
                && nameMatcher.test(id.substring(colon + 1));
            names.put(item, matched);
            return matched;
        }
    }
}
