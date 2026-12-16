package com.science.gtnl.common.machine.beam;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.beamline.Particle;
import it.unimi.dsi.fastutil.ints.Int2LongMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;

public class BeamParticleStorage {

    private final Int2LongMap particles = new Int2LongOpenHashMap();
    private long total;

    public boolean add(BeamInformation beam) {
        if (beam == null) return false;
        return add(beam.getParticleId(), beam.getRate());
    }

    private boolean add(int particle, long amount) {
        if (particle < 0 || particle >= Particle.VALUES.length || amount <= 0 || amount > Long.MAX_VALUE - total) {
            return false;
        }
        particles.put(particle, particles.get(particle) + amount);
        total += amount;
        return true;
    }

    public long get(int particle) {
        return particles.get(particle);
    }

    public long getTotal() {
        return total;
    }

    public int getTypeCount() {
        return particles.size();
    }

    public boolean clear(Particle particle) {
        long removed = particles.remove(particle.getId());
        total -= removed;
        return removed > 0;
    }

    public boolean canExtract(int particleA, long amountA, int particleB, long amountB) {
        if (amountA < 0 || amountB < 0) return false;
        if (particleA == particleB) {
            return amountA <= Long.MAX_VALUE - amountB && get(particleA) >= amountA + amountB;
        }
        return get(particleA) >= amountA && get(particleB) >= amountB;
    }

    public boolean extract(int particleA, long amountA, int particleB, long amountB) {
        if (!canExtract(particleA, amountA, particleB, amountB)) return false;
        remove(particleA, amountA);
        remove(particleB, amountB);
        return true;
    }

    private void remove(int particle, long amount) {
        if (amount == 0) return;
        long remaining = get(particle) - amount;
        if (remaining == 0) particles.remove(particle);
        else particles.put(particle, remaining);
        total -= amount;
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList entries = new NBTTagList();
        for (Int2LongMap.Entry entry : particles.int2LongEntrySet()) {
            NBTTagCompound stored = new NBTTagCompound();
            stored.setInteger("Particle", entry.getIntKey());
            stored.setLong("Amount", entry.getLongValue());
            entries.appendTag(stored);
        }
        tag.setTag("Entries", entries);
        return tag;
    }

    public void readFromNBT(NBTTagCompound tag) {
        particles.clear();
        total = 0;
        NBTTagList entries = tag.getTagList("Entries", 10);
        for (int index = 0; index < entries.tagCount(); index++) {
            NBTTagCompound entry = entries.getCompoundTagAt(index);
            add(entry.getInteger("Particle"), entry.getLong("Amount"));
        }
    }
}
