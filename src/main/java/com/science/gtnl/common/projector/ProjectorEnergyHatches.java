package com.science.gtnl.common.projector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.HatchElement;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatch.ConnectionType;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntComparator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import tectech.mechanics.pipe.IConnectsToEnergyTunnel;

public class ProjectorEnergyHatches {

    public static final String WIRED = "wired", WIRELESS = "wireless";
    private static final long KILO = 1L << 10, MEGA = 1L << 20, GIGA = 1L << 30, SHORTEN_FROM = 16 * KILO;

    public enum Flow {
        INPUT,
        OUTPUT
    }

    private record Family(Class<?> type, Flow flow, boolean wireless, boolean laser) {}

    private record Rating(Flow flow, boolean wireless, boolean laser, int tier, long amps) {}

    private record Entry(Rating rating, String model, double logAmps, String rawAmps, String displayAmps) {}

    private static final Entry[] ENTRIES = classify();

    private ProjectorEnergyHatches() {}

    private static Entry[] classify() {
        Entry[] entries = new Entry[GregTechAPI.METATILEENTITIES.length];
        Rating[] ratings = new Rating[entries.length];
        Map<Family, IntArrayList> groups = new HashMap<>();
        for (int id : ProjectorMachines.hatches()) {
            MTEHatch hatch = (MTEHatch) ProjectorMachines.prototype(id);
            Flow flow = flow(hatch);
            if (flow == null || ProjectorMachines.isCreative(id)) continue;
            ConnectionType connection = hatch.getConnectionType();
            boolean wireless = connection == ConnectionType.WIRELESS;
            boolean laser = connection == ConnectionType.LASER || hatch instanceof IConnectsToEnergyTunnel;
            long amps = flow == Flow.INPUT ? hatch.maxWorkingAmperesIn() : hatch.maxAmperesOut();
            ratings[id] = new Rating(flow, wireless, laser, hatch.mTier, amps);
            Family family = new Family(hatch.getClass(), flow, wireless, laser);
            groups.computeIfAbsent(family, key -> new IntArrayList())
                .add(id);
        }

        // Resolve base implementations first. A collision disqualifies the whole extension, including
        // its unique end tiers, so a buffered hatch cannot silently replace an ordinary one.
        List<Family> families = new ArrayList<>(groups.keySet());
        families.sort(
            Comparator.comparingInt((Family f) -> depth(f.type))
                .thenComparingInt(
                    f -> groups.get(f)
                        .getInt(0)));
        Set<Rating> occupied = new HashSet<>();
        Map<Family, LongOpenHashSet> standard = new HashMap<>();
        for (Family family : families) {
            IntArrayList ids = groups.get(family);
            boolean plain = interchangeable(family, ids, ratings, occupied, standard);
            for (int id : ids) {
                Rating rating = ratings[id];
                String model = plain ? (family.wireless ? WIRELESS : WIRED) : ProjectorMachines.seriesOf(id);
                if (model == null) model = family.type.getName() + "|"
                    + ProjectorMachines.prototype(id)
                        .getMetaName();
                long amps = rating.amps;
                entries[id] = new Entry(rating, model, Math.log(Math.max(1, amps)), amps + "A", amperesLabel(amps));
            }
        }
        return entries;
    }

    private static Flow flow(MTEHatch hatch) {
        if (HatchElement.Energy.matchesHatch(hatch) || HatchElement.ExoticEnergy.matchesHatch(hatch)) return Flow.INPUT;
        if (HatchElement.Dynamo.matchesHatch(hatch) || HatchElement.ExoticDynamo.matchesHatch(hatch))
            return Flow.OUTPUT;
        return null;
    }

    private static int depth(Class<?> type) {
        int depth = 0;
        for (; type != null; type = type.getSuperclass()) depth++;
        return depth;
    }

    private static boolean interchangeable(Family family, IntArrayList ids, Rating[] all, Set<Rating> occupied,
        Map<Family, LongOpenHashSet> standard) {
        Set<Rating> ratings = new HashSet<>();
        IntOpenHashSet tiers = new IntOpenHashSet();
        LongOpenHashSet amps = new LongOpenHashSet();
        for (int id : ids) {
            Rating rating = all[id];
            if (occupied.contains(rating) || !ratings.add(rating)
                || ProjectorMachines.prototype(id)
                    .getSizeInventory() > 0)
                return false;
            tiers.add(rating.tier);
            amps.add(rating.amps);
        }
        // A subclass can extend an existing amperage to new tiers or introduce a multi-amp series.
        // Unrelated singleton ratings on an established connection retain their own names.
        for (Class<?> parent = family.type.getSuperclass(); parent != null; parent = parent.getSuperclass()) {
            LongOpenHashSet inherited = standard.get(new Family(parent, family.flow, family.wireless, family.laser));
            if (inherited == null) continue;
            if (tiers.size() == ids.size() && Collections.disjoint(inherited, amps)) return false;
            break;
        }
        occupied.addAll(ratings);
        standard.put(family, amps);
        return true;
    }

    private static Entry entry(int id) {
        return id > 0 && id < ENTRIES.length ? ENTRIES[id] : null;
    }

    public static Flow flowOf(int id) {
        Entry entry = entry(id);
        return entry == null ? null : entry.rating.flow;
    }

    public static long amperes(int id) {
        Entry entry = entry(id);
        return entry == null ? 0 : entry.rating.amps;
    }

    public static boolean matchesAmperes(int id, String text) {
        Entry entry = entry(id);
        return entry != null && (text.equalsIgnoreCase(entry.rawAmps) || text.equalsIgnoreCase(entry.displayAmps));
    }

    public static boolean isWireless(int id) {
        Entry entry = entry(id);
        return entry != null && entry.rating.wireless;
    }

    public static boolean isLaser(int id) {
        Entry entry = entry(id);
        return entry != null && entry.rating.laser;
    }

    public static String modelOf(int id) {
        Entry entry = entry(id);
        return entry == null ? null : entry.model;
    }

    public static String amperesLabel(long amperes) {
        if (amperes < SHORTEN_FROM) return amperes + "A";
        long unit = amperes >= GIGA ? GIGA : amperes >= MEGA ? MEGA : KILO;
        String suffix = unit == GIGA ? "G" : unit == MEGA ? "M" : "K";
        return (amperes % unit == 0 ? "" : "~") + Math.round(amperes / (double) unit) + suffix + "A";
    }

    public static Comparator<Integer> order() {
        return Comparator.comparingInt(ProjectorMachines::tier)
            .thenComparingLong(ProjectorEnergyHatches::amperes)
            .thenComparing(ProjectorEnergyHatches::isLaser);
    }

    public static List<Integer> tierChoices(List<Integer> ids, int current) {
        Int2IntOpenHashMap tiers = new Int2IntOpenHashMap();
        for (int id : ids) {
            int tier = ENTRIES[id].rating.tier;
            int best = tiers.get(tier);
            if (best == 0 || compareAmperesFirst(id, best, current) < 0) tiers.put(tier, id);
        }
        IntArrayList choices = new IntArrayList(tiers.values());
        choices.sort((IntComparator) (a, b) -> Integer.compare(ENTRIES[a].rating.tier, ENTRIES[b].rating.tier));
        return choices;
    }

    public static List<Integer> amperesChoices(List<Integer> ids, int current) {
        Long2IntOpenHashMap amps = new Long2IntOpenHashMap();
        for (int id : ids) {
            Rating rating = ENTRIES[id].rating;
            // Keep laser and cable variants distinct even at the same amperage.
            long key = rating.laser ? ~rating.amps : rating.amps;
            int best = amps.get(key);
            if (best == 0 || compareTierFirst(id, best, current) < 0) amps.put(key, id);
        }
        IntArrayList choices = new IntArrayList(amps.values());
        choices.sort((IntComparator) (a, b) -> {
            int rank = Long.compare(amperes(a), amperes(b));
            return rank != 0 ? rank : Boolean.compare(isLaser(a), isLaser(b));
        });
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
        Entry a = ENTRIES[id], b = ENTRIES[current];
        double distance = Math.abs(a.logAmps - b.logAmps);
        return a.rating.laser == b.rating.laser ? distance : distance + 0.5;
    }
}
