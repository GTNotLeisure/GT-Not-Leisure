package com.science.gtnl.common.projector;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchDynamo;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;
import gregtech.api.metatileentity.implementations.MTEWirelessEnergy;
import gregtech.api.util.ExoticEnergyInputHelper;
import it.unimi.dsi.fastutil.ints.Int2IntRBTreeMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import tectech.mechanics.pipe.IConnectsToEnergyTunnel;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoMulti;
import tectech.thing.metaTileEntity.hatch.MTEHatchEnergyMulti;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessDynamoMulti;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessMulti;

public class ProjectorEnergyHatches {

    public static final String WIRED = "wired", WIRELESS = "wireless";
    private static final long KILO = 1L << 10, MEGA = 1L << 20, GIGA = 1L << 30, SHORTEN_FROM = 16 * KILO;

    public enum Flow {
        INPUT,
        OUTPUT
    }

    private record Key(Flow flow, int tier, long amperes, boolean wireless, boolean laser) {}

    private static Int2ObjectOpenHashMap<String> models;

    private ProjectorEnergyHatches() {}

    public static Flow flowOf(int id) {
        IMetaTileEntity prototype = ProjectorMachines.prototype(id);
        if (prototype instanceof MTEHatchEnergy || ExoticEnergyInputHelper.isExoticEnergyInput(prototype))
            return Flow.INPUT;
        return prototype instanceof MTEHatchDynamo ? Flow.OUTPUT : null;
    }

    public static long amperes(int id) {
        IMetaTileEntity prototype = ProjectorMachines.prototype(id);
        if (prototype instanceof MTEHatchEnergyMulti multi) return multi.maxAmperes;
        if (prototype instanceof MTEHatchDynamoMulti multi) return multi.maxAmperes;
        if (!(prototype instanceof MetaTileEntity tile)) return 0;
        return flowOf(id) == Flow.INPUT ? tile.maxAmperesIn() : tile.maxAmperesOut();
    }

    public static boolean isWireless(int id) {
        IMetaTileEntity prototype = ProjectorMachines.prototype(id);
        return prototype instanceof MTEWirelessEnergy || prototype instanceof MTEHatchWirelessMulti
            || prototype instanceof MTEHatchWirelessDynamoMulti;
    }

    public static boolean isLaser(int id) {
        if (isWireless(id)) return amperes(id) > 64;
        return ProjectorMachines.prototype(id) instanceof IConnectsToEnergyTunnel;
    }

    public static String modelOf(int id) {
        return models().get(id);
    }

    public static String amperesLabel(long amperes) {
        if (amperes < SHORTEN_FROM) return amperes + "A";
        long unit = amperes >= GIGA ? GIGA : amperes >= MEGA ? MEGA : KILO;
        String suffix = unit == GIGA ? "G" : unit == MEGA ? "M" : "K";
        return (amperes % unit == 0 ? "" : "~") + Math.round(amperes / (double) unit) + suffix + "A";
    }

    // The class with the most hatches is the plain one; mana, tap and similar hatches get models of their own.
    private static synchronized Int2ObjectOpenHashMap<String> models() {
        if (models == null) {
            Object2IntOpenHashMap<Class<?>> popularity = new Object2IntOpenHashMap<>();
            Map<Key, IntArrayList> byKey = new HashMap<>();
            for (int id : ProjectorMachines.hatches()) {
                Flow flow = flowOf(id);
                if (flow == null || ProjectorMachines.isCreative(id)) continue;
                popularity.addTo(
                    ProjectorMachines.prototype(id)
                        .getClass(),
                    1);
                byKey.computeIfAbsent(key(flow, id), key -> new IntArrayList())
                    .add(id);
            }
            Int2ObjectOpenHashMap<String> found = new Int2ObjectOpenHashMap<>();
            Comparator<Integer> plainFirst = Comparator
                .comparingInt(
                    (Integer id) -> -popularity.getInt(
                        ProjectorMachines.prototype(id)
                            .getClass()))
                .thenComparingInt(ProjectorEnergyHatches::depth)
                .thenComparingInt(id -> id);
            Set<Class<?>> plain = new HashSet<>();
            for (IntArrayList ids : byKey.values()) {
                ids.sort(plainFirst);
                plain.add(
                    ProjectorMachines.prototype(ids.getInt(0))
                        .getClass());
            }
            for (Map.Entry<Key, IntArrayList> entry : byKey.entrySet()) {
                String plainModel = entry.getKey()
                    .wireless() ? WIRELESS : WIRED;
                for (int id : entry.getValue()) {
                    Class<?> type = ProjectorMachines.prototype(id)
                        .getClass();
                    found.put(id, plain.contains(type) ? plainModel : type.getName());
                }
            }
            models = found;
        }
        return models;
    }

    private static Key key(Flow flow, int id) {
        return new Key(flow, ProjectorMachines.tier(id), amperes(id), isWireless(id), isLaser(id));
    }

    private static int depth(int id) {
        int depth = 0;
        for (Class<?> type = ProjectorMachines.prototype(id)
            .getClass(); type != null; type = type.getSuperclass()) depth++;
        return depth;
    }

    public static Comparator<Integer> order() {
        return Comparator.comparingInt(ProjectorMachines::tier)
            .thenComparingLong(ProjectorEnergyHatches::amperes)
            .thenComparing(ProjectorEnergyHatches::isLaser);
    }

    public static List<Integer> tierChoices(List<Integer> ids, int current) {
        Int2IntRBTreeMap tiers = new Int2IntRBTreeMap();
        for (int id : ids) {
            int tier = ProjectorMachines.tier(id);
            int best = tiers.get(tier);
            if (best == 0 || compareAmperesFirst(id, best, current) < 0) tiers.put(tier, id);
        }
        return new IntArrayList(tiers.values());
    }

    public static List<Integer> amperesChoices(List<Integer> ids, int current) {
        IntArrayList sorted = new IntArrayList(ids);
        sorted.sort(
            Comparator.comparingLong(ProjectorEnergyHatches::amperes)
                .thenComparing(ProjectorEnergyHatches::isLaser));
        IntArrayList choices = new IntArrayList();
        int best = 0;
        for (int id : sorted) {
            if (best != 0 && (amperes(best) != amperes(id) || isLaser(best) != isLaser(id))) {
                choices.add(best);
                best = 0;
            }
            if (best == 0 || compareTierFirst(id, best, current) < 0) best = id;
        }
        if (best != 0) choices.add(best);
        return choices;
    }

    public static int closest(List<Integer> ids, int current) {
        int best = ids.get(0);
        for (int id : ids) {
            if (compareTierFirst(id, best, current) < 0) best = id;
        }
        return best;
    }

    public static int compareTierFirst(int first, int second, int current) {
        if (first == second) return 0;
        if (first == current || second == current) return first == current ? -1 : 1;
        int tier = Integer.compare(tierDistance(first, current), tierDistance(second, current));
        if (tier != 0) return tier;
        int amperes = Double.compare(amperesDistance(first, current), amperesDistance(second, current));
        return amperes != 0 ? amperes : Integer.compare(first, second);
    }

    private static int compareAmperesFirst(int first, int second, int current) {
        if (first == current || second == current) return first == second ? 0 : first == current ? -1 : 1;
        int amperes = Double.compare(amperesDistance(first, current), amperesDistance(second, current));
        return amperes != 0 ? amperes : Integer.compare(first, second);
    }

    private static int tierDistance(int id, int current) {
        return Math.abs(ProjectorMachines.tier(id) - ProjectorMachines.tier(current));
    }

    private static double amperesDistance(int id, int current) {
        double distance = Math.abs(Math.log(Math.max(1, amperes(id))) - Math.log(Math.max(1, amperes(current))));
        return isLaser(id) == isLaser(current) ? distance : distance + 0.5;
    }
}
