package com.science.gtnl.common.machine.multiblock.sigma;

public class SigmaStructure {

    public static final int BACK = 20;
    public static final int UP = 36;
    private static final String[][] SHAPE = build();

    private SigmaStructure() {}

    public static String[][] shape() {
        return SHAPE;
    }

    private static String[][] build() {
        String[][] shape = new String[41][10];
        for (int z = -BACK; z <= BACK; z++) {
            for (int y = -1; y <= 8; y++) {
                char[] row = new char[41];
                for (int x = -20; x <= 20; x++) row[x + 20] = block(Math.abs(x), y, z);
                shape[z + BACK][8 - y] = new String(row);
            }
        }
        return shape;
    }

    private static char block(int x, int y, int z) {
        int d = Math.abs(z);
        int radius = (int) Math.round(Math.sqrt(x * x + d * d));
        boolean spoke = x <= 1 || d <= 1 || Math.abs(x - d) <= 1;

        // Separate service galleries and four pairs of exposed optical terminals.
        if (d >= 17 && x <= 16) {
            if (y == -1 || y == 1) return x % 4 == 0 ? 'A' : 'B';
            if (y == 0) {
                if (d != BACK) return 'A';
                if (z < 0) return x == 0 ? '~' : '1';
                return x < 3 ? '2' : x <= 8 ? '4' : 'B';
            }
        }
        if (x >= 17 && d <= 7 && (d == 2 || d == 6)) {
            if (y == 0 && x == 20) return '3';
            if (y >= -1 && y <= 1) return y == 0 ? 'C' : 'A';
        }

        // Terraced collector, concentric containment rings and a raised central lens.
        if (y == -1 && radius <= 18) return spoke ? 'A' : radius > 15 ? 'B' : 'H';
        if (radius <= 4 && y <= 3) {
            if (y == 3) return radius < 3 ? 'H' : 'C';
            return radius == 4 ? 'G' : y == 1 ? 'F' : 'A';
        }
        if (radius == 6 && y <= 2) return y == 1 ? 'H' : 'G';
        if (radius == 11 && y <= 1) return y == 0 ? 'D' : 'F';
        if (radius == 16 && y <= 2) return y == 1 ? 'H' : 'E';
        if (spoke && radius <= 17 && y == 0) return 'A';

        // Eight stepped pylons leave the axis and the air above the dish clear.
        if (spoke && radius >= 14 && radius <= 18) {
            if (y == 8 && radius == 15) return 'C';
            if (radius == 16 && y <= 7) return y % 2 == 0 ? 'G' : 'H';
            if (radius == 17 && y <= 6) return 'B';
            if (radius == 15 && y <= 7) return y == 7 ? 'F' : 'A';
            if (y <= 3) return 'B';
        }
        return ' ';
    }
}
