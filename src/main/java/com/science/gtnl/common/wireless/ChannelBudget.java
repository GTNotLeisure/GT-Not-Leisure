package com.science.gtnl.common.wireless;

import java.util.Set;

public class ChannelBudget {

    public static final int CHANNELS_PER_FACE = 32;
    private final int capacity;
    private int allocated;

    public ChannelBudget(int capacity) {
        if (capacity < 0) throw new IllegalArgumentException("Negative channel capacity");
        this.capacity = capacity;
    }

    public boolean hasRemaining() {
        return allocated < capacity;
    }

    public void recordAllocation() {
        if (!hasRemaining()) throw new IllegalStateException("Channel budget exhausted");
        allocated++;
    }

    public int capacity() {
        return capacity;
    }

    public int allocated() {
        return allocated;
    }

    public static int capacityOf(Set<Position> controllers) {
        // Each shared face hides one side of both controllers. Count each pair once.
        long faces = 6L * controllers.size();
        for (Position p : controllers) {
            if (controllers.contains(new Position(p.dimension, p.x + 1, p.y, p.z))) faces -= 2;
            if (controllers.contains(new Position(p.dimension, p.x, p.y + 1, p.z))) faces -= 2;
            if (controllers.contains(new Position(p.dimension, p.x, p.y, p.z + 1))) faces -= 2;
        }
        return (int) Math.min(Integer.MAX_VALUE, faces * CHANNELS_PER_FACE);
    }

    public record Position(int dimension, int x, int y, int z) {}
}
