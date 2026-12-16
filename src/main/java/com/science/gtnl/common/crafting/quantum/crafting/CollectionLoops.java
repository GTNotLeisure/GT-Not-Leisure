package com.science.gtnl.common.crafting.quantum.crafting;

import java.util.List;
import java.util.Optional;
import java.util.RandomAccess;
import java.util.function.Consumer;
import java.util.function.Predicate;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/** Iteration helpers for the planner's array-backed lists. */
final class CollectionLoops {

    private CollectionLoops() {}

    public static <T> void forEach(Iterable<? extends T> source, Consumer<? super T> action) {
        if (source instanceof ObjectArrayList<?>list) {
            Object[] elements = list.elements();
            for (int i = 0, size = list.size(); i < size; i++) action.accept((T) elements[i]);
        } else if (source instanceof List<?>list && source instanceof RandomAccess) {
            for (int i = 0, size = list.size(); i < size; i++) action.accept((T) list.get(i));
        } else {
            for (T t : source) action.accept(t);
        }
    }

    private static <T> boolean matches(Iterable<? extends T> source, Predicate<? super T> test, boolean all) {
        if (source instanceof ObjectArrayList<?>list) {
            Object[] elements = list.elements();
            for (int i = 0, size = list.size(); i < size; i++) if (test.test((T) elements[i]) != all) return !all;
        } else if (source instanceof List<?>list && source instanceof RandomAccess) {
            for (int i = 0, size = list.size(); i < size; i++) if (test.test((T) list.get(i)) != all) return !all;
        } else {
            for (T t : source) if (test.test(t) != all) return !all;
        }
        return all;
    }

    public static <T> boolean allMatch(Iterable<? extends T> source, Predicate<? super T> test) {
        return matches(source, test, true);
    }

    public static <T> boolean anyMatch(Iterable<? extends T> source, Predicate<? super T> test) {
        return matches(source, test, false);
    }

    public static <T> boolean noneMatch(Iterable<? extends T> source, Predicate<? super T> test) {
        return !matches(source, test, false);
    }

    public static <T> ObjectArrayList<T> copy(Iterable<? extends T> source) {
        var result = new ObjectArrayList<T>();
        forEach(source, result::add);
        return result;
    }

    public static <T> Optional<T> findFirst(Iterable<? extends T> source, Predicate<? super T> test) {
        if (source instanceof ObjectArrayList<?>list) {
            Object[] elements = list.elements();
            for (int i = 0, size = list.size(); i < size; i++) {
                var item = (T) elements[i];
                if (test.test(item)) return Optional.of(item);
            }
        } else if (source instanceof List<?>list && source instanceof RandomAccess) {
            for (int i = 0, size = list.size(); i < size; i++) {
                var item = (T) list.get(i);
                if (test.test(item)) return Optional.of(item);
            }
        } else {
            for (T item : source) {
                if (test.test(item)) return Optional.of(item);
            }
        }
        return Optional.empty();
    }
}
