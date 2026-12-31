package com.science.gtnl.common.structureanimation;

import java.util.Arrays;

public class StructureRevealGroups {

    public static final int MAX_SEEDS = 360, CELLS_PER_GROUP = 500, MAX_GROUPS = 32, CELLS_PER_SEED = 25;
    private static final int[] AXIS_WEIGHTS = { 25, 49, 25 };

    private StructureRevealGroups() {}

    public static int groupCount(int height, int cells) {
        return Math.max(dismantleGroups(height), Math.min(MAX_GROUPS, (cells + CELLS_PER_GROUP - 1) / CELLS_PER_GROUP));
    }

    public static int dismantleGroups(int height) {
        return height <= 6 ? Math.max(3, height) : height <= 30 ? 5 : height <= 64 ? 6 : 8;
    }

    public static float fadeTotal(int cells) {
        if (cells <= 100) return 0.9f;
        if (cells <= 1000) return 1.5f;
        if (cells <= 10000) return 2.2f;
        if (cells <= 100000) return 3f;
        return 3.8f;
    }

    public static byte[] assign(StructureAnimationStyle.Site site) {
        return assign(site, groupCount(site.sizeY(), site.xs().length));
    }

    public static byte[] assign(StructureAnimationStyle.Site site, int groups) {
        int count = site.xs().length;
        int[] cx = new int[count], cy = new int[count], cz = new int[count];
        for (int i = 0; i < count; i++) {
            cx[i] = site.xs()[i] - site.minX();
            cy[i] = site.ys()[i] - site.minY();
            cz[i] = site.zs()[i] - site.minZ();
        }
        return assign(cx, cy, cz, groups);
    }

    public static int hash(int a, int b, int c) {
        int h = (a + 101) * 374761393 ^ (b + 57) * 668265263 ^ (c + 13) * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        return h ^ (h >>> 16);
    }

    // The server and every client must split alike: integers only, cells relative to the box and sorted by y, z, x.
    public static byte[] assign(int[] cx, int[] cy, int[] cz, int groups) {
        int n = cx.length;
        byte[] groupOf = new byte[n];
        if (n == 0) return groupOf;
        int seeds = Math.max(groups * 3, Math.min(MAX_SEEDS, n / CELLS_PER_SEED));
        int[] sx = new int[seeds], sy = new int[seeds], sz = new int[seeds], held = new int[seeds];
        long[] rank = new long[seeds];
        for (int s = 0; s < seeds; s++) {
            int i = Integer.remainderUnsigned(hash(s, 7, 31), n);
            int jitter = Integer.remainderUnsigned(hash(s, 3, 11), 9) - 4;
            sx[s] = cx[i];
            sy[s] = cy[i];
            sz[s] = cz[i];
            rank[s] = (long) (cy[i] * 10 + jitter + 4) << 32 | s;
        }
        int[] seedOf = nearest(new int[][] { cx, cy, cz }, new int[][] { sx, sy, sz });
        for (int seed : seedOf) held[seed]++;
        Arrays.sort(rank);
        byte[] seedGroup = new byte[seeds];
        long before = 0;
        for (long entry : rank) {
            int s = (int) entry;
            seedGroup[s] = (byte) Math.min(groups - 1, (before + held[s] / 2) * groups / n);
            before += held[s];
        }
        for (int i = 0; i < n; i++) groupOf[i] = seedGroup[seedOf[i]];
        return groupOf;
    }

    // The lowest seed number has to win a tie, as the split must come out the same everywhere.
    private static int[] nearest(int[][] cells, int[][] seeds) {
        int main = 0, longest = -1, top = 0;
        for (int axis = 0; axis < 3; axis++) {
            int max = 0;
            for (int at : cells[axis]) max = Math.max(max, at);
            if (AXIS_WEIGHTS[axis] * max * max <= longest) continue;
            longest = AXIS_WEIGHTS[axis] * max * max;
            main = axis;
            top = max;
        }
        int a = (main + 1) % 3, b = (main + 2) % 3, count = seeds[main].length;
        long[] sorted = new long[count];
        for (int s = 0; s < count; s++) sorted[s] = (long) seeds[main][s] << 32 | s;
        Arrays.sort(sorted);
        int[] id = new int[count], seedMain = new int[count], seedA = new int[count], seedB = new int[count];
        for (int k = 0; k < count; k++) {
            id[k] = (int) sorted[k];
            seedMain[k] = seeds[main][id[k]];
            seedA[k] = seeds[a][id[k]];
            seedB[k] = seeds[b][id[k]];
        }
        int[] startOf = new int[top + 1];
        for (int at = 0, k = 0; at <= top; at++) {
            while (k < count && seedMain[k] < at) k++;
            startOf[at] = k;
        }
        int weightMain = AXIS_WEIGHTS[main], weightA = AXIS_WEIGHTS[a], weightB = AXIS_WEIGHTS[b];
        int[] nearest = new int[cells[main].length];
        for (int i = 0; i < nearest.length; i++) {
            int atMain = cells[main][i], atA = cells[a][i], atB = cells[b][i];
            int best = Integer.MAX_VALUE, near = 0, start = startOf[atMain];
            for (int step = 1, from = start; step >= -1; step -= 2, from = start - 1) {
                for (int k = from; k >= 0 && k < count; k += step) {
                    int dMain = seedMain[k] - atMain, dA = seedA[k] - atA, dB = seedB[k] - atB;
                    int distance = weightMain * dMain * dMain;
                    if (distance > best) break;
                    distance += weightA * dA * dA + weightB * dB * dB;
                    if (distance > best || distance == best && id[k] > near) continue;
                    best = distance;
                    near = id[k];
                }
            }
            nearest[i] = near;
        }
        return nearest;
    }

    public static int[] order(byte[] groupOf, int groups) {
        int[] next = new int[groups + 1];
        for (byte group : groupOf) next[group + 1]++;
        for (int g = 0; g < groups; g++) next[g + 1] += next[g];
        int[] order = new int[groupOf.length];
        for (int i = 0; i < groupOf.length; i++) order[next[groupOf[i]]++] = i;
        return order;
    }
}
