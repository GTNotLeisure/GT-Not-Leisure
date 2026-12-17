package com.science.gtnl.utils.structure;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

public class MbsCodec {

    private static final int MBS1 = 0x4D425331;
    private static final int MBS2 = 0x4D425332;
    private static final int MAX_LAYERS = 1 << 16;
    private static final int MAX_ROWS = 1 << 24;
    private static final int MAX_STRINGS = 1 << 22;
    private static final int MAX_WIDTH = 1 << 20;
    private static final int MAX_STRING_BYTES = 128 << 20;

    private MbsCodec() {}

    public static String[][] read(InputStream source) throws IOException {
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(source, 4096))) {
            int version = input.readInt();
            if (version == MBS1) return readLegacy(input);
            if (version != MBS2) throw new IOException("Unknown MBS header");
            Inflater inflater = new Inflater();
            try (InflaterInputStream stream = new InflaterInputStream(input, inflater, 4096)) {
                Decoder body = new Decoder(stream);
                String[][] shape = readLayers(body);
                // Consume the zlib trailer so the inflater verifies the checksum.
                if (!body.exhausted() || !inflater.finished() || inflater.getRemaining() > 0 || input.read() != -1) {
                    throw new IOException("Invalid MBS stream ending");
                }
                return shape;
            } finally {
                inflater.end();
            }
        }
    }

    private static String[][] readLayers(Decoder input) throws IOException {
        String[][] shape = new String[checked(input.readVarInt(), MAX_LAYERS)][];
        List<String> strings = new ArrayList<>();
        byte[] buffer = new byte[0];
        int remainingBytes = MAX_STRING_BYTES;
        int remainingRows = MAX_ROWS;
        for (int layer = 0; layer < shape.length; layer++) {
            int reference = checked(input.readVarInt(), layer);
            if (reference != 0) {
                String[] previous = shape[reference - 1];
                remainingRows -= checked(previous.length, remainingRows);
                shape[layer] = previous.clone();
                continue;
            }
            int count = checked(input.readVarInt(), remainingRows);
            remainingRows -= count;
            String[] rows = new String[count];
            for (int row = 0; row < count; row++) {
                int id = checked(input.readVarInt(), strings.size());
                if (id != 0) {
                    rows[row] = strings.get(id - 1);
                    continue;
                }
                checked(strings.size() + 1, MAX_STRINGS);
                int header = input.readVarInt();
                int width = checked(header >>> 1, Math.min(MAX_WIDTH, remainingBytes));
                remainingBytes -= width;
                if (buffer.length < width) buffer = new byte[width];
                rows[row] = readString(input, buffer, width, (header & 1) != 0);
                strings.add(rows[row]);
            }
            shape[layer] = rows;
        }
        return shape;
    }

    private static String readString(Decoder input, byte[] buffer, int width, boolean mirrored) throws IOException {
        int limit = mirrored ? (width + 1) / 2 : width;
        for (int offset = 0; offset < limit;) {
            int token = input.readVarInt();
            int length = checked(token >>> 1, limit - offset);
            if (length == 0) throw new IOException("Empty MBS run");
            if ((token & 1) == 0) {
                input.copy(buffer, offset, length);
            } else {
                Arrays.fill(buffer, offset, offset + length, (byte) ' ');
            }
            offset += length;
        }
        for (int i = limit; i < width; i++) {
            buffer[i] = buffer[width - 1 - i];
        }
        return new String(buffer, 0, width, StandardCharsets.UTF_8);
    }

    public static void write(OutputStream target, String[][] shape) throws IOException {
        try (DataOutputStream output = new DataOutputStream(target)) {
            output.writeInt(MBS2);
            try (OutputStream body = new BufferedOutputStream(new DeflaterOutputStream(output))) {
                writeLayers(body, shape);
            }
        }
    }

    private static void writeLayers(OutputStream output, String[][] shape) throws IOException {
        Map<List<String>, Integer> layers = new HashMap<>();
        Map<String, Integer> strings = new HashMap<>();
        int remainingRows = MAX_ROWS;
        int remainingBytes = MAX_STRING_BYTES;
        writeVarInt(output, checked(shape.length, MAX_LAYERS));
        for (int i = 0; i < shape.length; i++) {
            String[] rows = shape[i];
            remainingRows -= checked(rows.length, remainingRows);
            Integer previous = layers.putIfAbsent(Arrays.asList(rows), i + 1);
            if (previous != null) {
                writeVarInt(output, previous);
                continue;
            }
            // Zero introduces a new layer or string. References are one-based.
            writeVarInt(output, 0);
            writeVarInt(output, rows.length);
            for (String row : rows) {
                Integer id = strings.get(row);
                if (id != null) {
                    writeVarInt(output, id);
                    continue;
                }
                strings.put(row, checked(strings.size() + 1, MAX_STRINGS));
                byte[] bytes = row.getBytes(StandardCharsets.UTF_8);
                remainingBytes -= checked(bytes.length, Math.min(MAX_WIDTH, remainingBytes));
                writeVarInt(output, 0);
                writeString(output, bytes);
            }
        }
    }

    private static void writeString(OutputStream output, byte[] bytes) throws IOException {
        boolean mirrored = true;
        for (int i = 0; i < bytes.length / 2; i++) {
            if (bytes[i] != bytes[bytes.length - 1 - i]) {
                mirrored = false;
                break;
            }
        }
        writeVarInt(output, (bytes.length << 1) | (mirrored ? 1 : 0));
        int limit = mirrored ? (bytes.length + 1) / 2 : bytes.length;
        for (int start = 0; start < limit;) {
            boolean space = bytes[start] == ' ';
            int end = start + 1;
            while (end < limit && (bytes[end] == ' ') == space) end++;
            writeVarInt(output, ((end - start) << 1) | (space ? 1 : 0));
            if (!space) output.write(bytes, start, end - start);
            start = end;
        }
    }

    private static String[][] readLegacy(DataInputStream input) throws IOException {
        String[] strings = new String[checked(input.readInt(), MAX_STRINGS)];
        int remainingBytes = MAX_STRING_BYTES;
        byte[] buffer = new byte[0];
        for (int i = 0; i < strings.length; i++) {
            int width = checked(input.readInt(), Math.min(MAX_WIDTH, remainingBytes));
            remainingBytes -= width;
            if (buffer.length < width) buffer = new byte[width];
            input.readFully(buffer, 0, width);
            strings[i] = new String(buffer, 0, width, StandardCharsets.UTF_8);
        }
        String[][] shape = new String[checked(input.readInt(), MAX_LAYERS)][];
        int remainingRows = MAX_ROWS;
        for (int i = 0; i < shape.length; i++) {
            String[] rows = new String[checked(input.readInt(), remainingRows)];
            remainingRows -= rows.length;
            for (int j = 0; j < rows.length; j++) {
                rows[j] = strings[checked(input.readInt(), strings.length - 1)];
            }
            shape[i] = rows;
        }
        return shape;
    }

    private static int checked(int value, int maximum) throws IOException {
        if (value < 0 || value > maximum) {
            throw new IOException("Invalid MBS size or reference " + value + " (maximum " + maximum + ")");
        }
        return value;
    }

    private static class Decoder {

        private final InputStream stream;
        private final byte[] bytes = new byte[4096];
        private int offset;
        private int limit;

        private Decoder(InputStream stream) {
            this.stream = stream;
        }

        private boolean exhausted() throws IOException {
            return offset == limit && stream.read() == -1;
        }

        private void refill() throws IOException {
            limit = stream.read(bytes);
            if (limit <= 0) throw new EOFException("Truncated MBS body");
            offset = 0;
        }

        private int readVarInt() throws IOException {
            int result = 0;
            for (int shift = 0; shift < 28; shift += 7) {
                if (offset == limit) refill();
                int b = bytes[offset++] & 255;
                result |= (b & 127) << shift;
                if (b < 128) return result;
            }
            throw new IOException("Oversized MBS integer");
        }

        private void copy(byte[] target, int start, int length) throws IOException {
            while (length > 0) {
                if (offset == limit) refill();
                int count = Math.min(length, limit - offset);
                System.arraycopy(bytes, offset, target, start, count);
                offset += count;
                start += count;
                length -= count;
            }
        }
    }

    private static void writeVarInt(OutputStream output, int value) throws IOException {
        while (value >= 128) {
            output.write((value & 127) | 128);
            value >>>= 7;
        }
        output.write(value);
    }
}
