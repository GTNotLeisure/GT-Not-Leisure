package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;

import codechicken.nei.ItemList;
import codechicken.nei.SearchField;
import codechicken.nei.api.ItemFilter;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorChoiceSearch<T> {

    private record Option<T> (T value, ItemStack stack, String name, String label) {}

    private record Hit<T> (T value, int rank) {}

    private final List<List<Option<T>>> rows = new ArrayList<>();

    public void add(T value, ItemStack stack, String label) {
        rows.add(new ArrayList<>());
        alternative(value, stack, label);
    }

    public void alternative(T value, ItemStack stack, String label) {
        String name = stack == null ? "" : normalize(stack.getDisplayName());
        rows.get(rows.size() - 1)
            .add(new Option<>(value, stack == null ? null : stack.copy(), name, normalize(label)));
    }

    private static String normalize(String text) {
        return EnumChatFormatting.getTextWithoutFormattingCodes(text)
            .toLowerCase(Locale.ROOT);
    }

    public CompletableFuture<List<T>> find(String query) {
        return find(query, value -> true);
    }

    public CompletableFuture<List<T>> find(String query, Predicate<T> allowed) {
        ItemFilter filter = SearchField.getFilter(query);
        boolean plain = !query.isEmpty() && !SearchField.searchParser.hasRedefinedPrefix(query.charAt(0))
            && query.chars()
                .allMatch(c -> Character.isLetterOrDigit(c) || c == ' ');
        String term = plain ? normalize(query).trim() : "";
        return CompletableFuture.supplyAsync(() -> matches(filter, term, allowed), ItemList.forkJoinPool);
    }

    private List<T> matches(ItemFilter filter, String term, Predicate<T> allowed) {
        List<Hit<T>> hits = new ArrayList<>();
        for (List<Option<T>> row : rows) {
            Hit<T> best = null;
            for (Option<T> option : row) {
                if (!allowed.test(option.value)) continue;
                int rank = rank(option, filter, term);
                if (rank < 0 || best != null && best.rank <= rank) continue;
                best = new Hit<>(option.value, rank);
                if (rank == 0 || term.isEmpty()) break;
            }
            if (best != null) hits.add(best);
        }
        hits.sort(Comparator.comparingInt(Hit::rank));
        List<T> results = new ArrayList<>(hits.size());
        for (Hit<T> hit : hits) results.add(hit.value);
        return results;
    }

    private static int rank(Option<?> option, ItemFilter filter, String term) {
        if (!term.isEmpty()) {
            if (option.name.equals(term) || option.label.equals(term)) return 0;
            if (option.name.startsWith(term) || option.label.endsWith(" " + term)
                || option.label.contains(" " + term + " ")) return 1;
            if (option.name.contains(term)) return 2;
            if (option.label.contains(term)) return 3;
        }
        return option.stack != null && filter.matches(option.stack) ? 4 : -1;
    }
}
