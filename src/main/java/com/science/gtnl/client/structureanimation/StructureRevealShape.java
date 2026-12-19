package com.science.gtnl.client.structureanimation;

import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import com.science.gtnl.common.structureanimation.StructurePlaceLayers;
import com.science.gtnl.common.structureanimation.StructureRevealGroups;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.floats.FloatArrayList;

@SideOnly(Side.CLIENT)
public class StructureRevealShape {

    private static final int[][] DIRS = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 },
        { 0, 0, -1 } };
    private static final int[][][] CORNERS = { { { 1, 0, 0 }, { 1, 1, 0 }, { 1, 1, 1 }, { 1, 0, 1 } },
        { { 0, 0, 1 }, { 0, 1, 1 }, { 0, 1, 0 }, { 0, 0, 0 } }, { { 0, 1, 0 }, { 0, 1, 1 }, { 1, 1, 1 }, { 1, 1, 0 } },
        { { 0, 0, 1 }, { 0, 0, 0 }, { 1, 0, 0 }, { 1, 0, 1 } }, { { 1, 0, 1 }, { 1, 1, 1 }, { 0, 1, 1 }, { 0, 0, 1 } },
        { { 0, 0, 0 }, { 0, 1, 0 }, { 1, 1, 0 }, { 1, 0, 0 } } };

    public final int groups, cells;
    public final int[] first, last;
    public final float fadeTotal;
    public final FloatArrayList[] shells, pieceOutlines;
    public final FloatArrayList outline = new FloatArrayList();
    private final int sizeX, sizeY, sizeZ;
    private final short[] kinds;
    private final byte[] groupOf;

    // A dismantle takes fewer, larger pieces and wants each piece's own outline, to leave behind where it has gone.
    public StructureRevealShape(int sizeX, int sizeY, int sizeZ, byte[] deflated, byte[] kindLayers, boolean byPiece)
        throws DataFormatException {
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        kinds = inflate(deflated, sizeX * sizeY * sizeZ);
        int count = 0;
        for (short kind : kinds) if (kind != 0) count++;
        cells = count;
        int[] cx = new int[count], cy = new int[count], cz = new int[count];
        int n = 0;
        for (int y = 0; y < sizeY; y++) for (int z = 0; z < sizeZ; z++) for (int x = 0; x < sizeX; x++) {
            if (kinds[index(x, y, z)] == 0) continue;
            cx[n] = x;
            cy[n] = y;
            cz[n++] = z;
        }
        groups = byPiece ? StructureRevealGroups.dismantleGroups(sizeY)
            : StructureRevealGroups.groupCount(sizeY, count);
        fadeTotal = StructureRevealGroups.fadeTotal(count);
        byte[] cellGroups = StructureRevealGroups.assign(cx, cy, cz, groups);
        // Where each piece's first and last cell falls in the server's placing order: piece after piece, with falling
        // blocks and fluids after everything else.
        byte[] cellLayers = new byte[count];
        groupOf = new byte[kinds.length];
        for (int i = 0; i < count; i++) {
            int at = index(cx[i], cy[i], cz[i]), kind = kinds[at] & 0xFFFF;
            groupOf[at] = cellGroups[i];
            cellLayers[i] = kind < kindLayers.length ? kindLayers[kind] : StructurePlaceLayers.SOLID;
        }
        int[] order = StructurePlaceLayers.byLayer(StructureRevealGroups.order(cellGroups, groups), cellLayers);
        first = new int[groups];
        last = new int[groups];
        Arrays.fill(first, Integer.MAX_VALUE);
        Arrays.fill(last, -1);
        for (int k = 0; k < order.length; k++) {
            int g = cellGroups[order[k]];
            first[g] = Math.min(first[g], k);
            last[g] = k;
        }
        shells = new FloatArrayList[groups];
        for (int g = 0; g < groups; g++) shells[g] = new FloatArrayList();
        for (int i = 0; i < count; i++) addFaces(cx[i], cy[i], cz[i], groupOf);
        creases(new FloatArrayList[] { outline }, false);
        pieceOutlines = new FloatArrayList[byPiece ? groups : 0];
        for (int g = 0; g < pieceOutlines.length; g++) pieceOutlines[g] = new FloatArrayList();
        if (byPiece) creases(pieceOutlines, true);
    }

    private int index(int x, int y, int z) {
        return (y * sizeZ + z) * sizeX + x;
    }

    // The piece a cell of the box belongs to, or -1 where nothing is built.
    public int groupAt(int x, int y, int z) {
        return kindAt(x, y, z) == 0 ? -1 : groupOf[index(x, y, z)];
    }

    private int kindAt(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) return 0;
        return kinds[index(x, y, z)];
    }

    public static short[] inflate(byte[] deflated, int volume) throws DataFormatException {
        byte[] raw = new byte[volume * 2];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(deflated);
            int read = 0;
            while (read < raw.length && !inflater.finished()) {
                int got = inflater.inflate(raw, read, raw.length - read);
                if (got == 0 && (inflater.needsInput() || inflater.needsDictionary())) break;
                read += got;
            }
            if (read != raw.length) throw new DataFormatException("Projector build shape is truncated");
        } finally {
            inflater.end();
        }
        short[] kinds = new short[volume];
        for (int i = 0; i < volume; i++) kinds[i] = (short) (((raw[i * 2] & 0xFF) << 8) | (raw[i * 2 + 1] & 0xFF));
        return kinds;
    }

    private void addFaces(int x, int y, int z, byte[] groupOf) {
        int g = groupOf[index(x, y, z)];
        for (int d = 0; d < 6; d++) {
            int nx = x + DIRS[d][0], ny = y + DIRS[d][1], nz = z + DIRS[d][2];
            if (kindAt(nx, ny, nz) != 0 && groupOf[index(nx, ny, nz)] == g) continue;
            FloatArrayList shell = shells[g];
            for (int[] corner : CORNERS[d]) {
                shell.add(x + corner[0]);
                shell.add(y + corner[1]);
                shell.add(z + corner[2]);
            }
        }
    }

    private boolean crease(int a, int b, int c, int d) {
        int n = (a != 0 ? 1 : 0) + (b != 0 ? 1 : 0) + (c != 0 ? 1 : 0) + (d != 0 ? 1 : 0);
        if (n == 1 || n == 3) return true;
        if (n != 2) return false;
        if (a != 0 && d != 0 || b != 0 && c != 0) return true;
        int first = a != 0 ? a : b != 0 ? b : c;
        int second = d != 0 ? d : c != 0 && (a != 0 || b != 0) ? c : b;
        return first != second;
    }

    // The creases of the whole structure along each axis, joined into runs of unit edges. Without pieces every run goes
    // to the one list; by piece each unit edge goes to the piece of the first filled cell beside it, so the pieces'
    // outlines together are the structure's outline.
    private void creases(FloatArrayList[] into, boolean byPiece) {
        int[] size = { sizeX, sizeY, sizeZ };
        int[] stride = { 1, sizeX * sizeZ, sizeX };
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            for (int i = 0; i <= size[u]; i++) for (int j = 0; j <= size[v]; j++) {
                int base = i * stride[u] + j * stride[v];
                int start = 0, owner = -1;
                for (int k = 0; k <= size[axis]; k++) {
                    int piece = -1;
                    if (k < size[axis]) {
                        int at = base + k * stride[axis];
                        piece = owner(
                            i > 0 && j > 0 ? at - stride[u] - stride[v] : -1,
                            i < size[u] && j > 0 ? at - stride[v] : -1,
                            i > 0 && j < size[v] ? at - stride[u] : -1,
                            i < size[u] && j < size[v] ? at : -1,
                            byPiece);
                    }
                    if (piece == owner) continue;
                    if (owner >= 0) {
                        vertex(into[owner], axis, i, j, start);
                        vertex(into[owner], axis, i, j, k);
                    }
                    start = k;
                    owner = piece;
                }
            }
        }
    }

    // Indices follow the same diagonal order as the crease test. A negative index is outside the box.
    private int owner(int a, int b, int c, int d, boolean byPiece) {
        int ka = a < 0 ? 0 : kinds[a], kb = b < 0 ? 0 : kinds[b];
        int kc = c < 0 ? 0 : kinds[c], kd = d < 0 ? 0 : kinds[d];
        if (!crease(ka, kb, kc, kd)) return -1;
        if (!byPiece) return 0;
        return groupOf[ka != 0 ? a : kb != 0 ? b : kc != 0 ? c : d];
    }

    private static void vertex(FloatArrayList into, int axis, int i, int j, int k) {
        into.add(axis == 0 ? k : axis == 1 ? j : i);
        into.add(axis == 0 ? i : axis == 1 ? k : j);
        into.add(axis == 0 ? j : axis == 1 ? i : k);
    }
}
