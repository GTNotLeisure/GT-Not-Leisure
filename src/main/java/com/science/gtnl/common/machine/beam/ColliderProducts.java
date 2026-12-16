package com.science.gtnl.common.machine.beam;

import static gregtech.api.objects.XSTR.XSTR_INSTANCE;

import java.util.Arrays;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import com.science.gtnl.common.beamline.BeamBuffer;

import gregtech.common.tileentities.machines.multi.beamcrafting.LHCModule;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEHatchAdvancedOutputBeamline;
import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.beamline.BeamLinePacket;
import gtnhlanth.common.beamline.Particle;

public class ColliderProducts {

    public static final List<LHCModule> MODULES = List
        .of(LHCModule.EM, LHCModule.Weak, LHCModule.Strong, LHCModule.Grav);
    private static final int SETTLEMENT_ROUNDS = 20;
    private final Pool[] pools = MODULES.stream()
        .map(Pool::new)
        .toArray(Pool[]::new);
    private final int[] reaction = { -1, -1, -1 };
    private final BeamBuffer[] pending = new BeamBuffer[MODULES.size() * 4];
    private final long[] held = new long[pending.length * 2];
    private final int[] fractions = new int[2];
    private final long[] reserved = new long[2];
    private int odd;
    private int cursor;
    private int rounds;
    private int pendingMask;
    private float energy;
    private float focus;
    private int sendingPorts;
    private long lastTotal;
    private long converted;

    public static int grade(Particle particle) {
        int w = particle.getLHCWeight();
        return w >= 400 ? 1 : w >= 150 ? 2 : w >= 80 ? 3 : w >= 40 ? 4 : 5;
    }

    public static boolean eligible(Particle particle, double collisionKeV) {
        return collisionKeV >= Math.max(0.5, particle.getMass()) * 1000;
    }

    public static double probability(int module, Particle particle, int target, double collisionKeV) {
        List<Particle> pool = MODULES.get(module).acceptedParticles;
        if (!pool.contains(particle) || !eligible(particle, collisionKeV)) return 0;
        int total = 0;
        for (Particle p : pool) {
            if (eligible(p, collisionKeV)) total += weight(p, target);
        }
        return (double) weight(particle, target) / total;
    }

    private static int weight(Particle p, int target) {
        return p.getLHCWeight() * (p.getId() == target ? 5 : 1);
    }

    public int target(int module) {
        return pools[module].target;
    }

    public void target(int module, int id) {
        if (id != -1 && (id < 0 || id >= Particle.VALUES.length
            || !MODULES.get(module).acceptedParticles.contains(Particle.VALUES[id]))) return;
        if (pools[module].target == id) return;
        pools[module].target = id;
        pools[module].cachedEnergy = -1;
    }

    public int selection(int slot) {
        return reaction[slot];
    }

    public static boolean allowed(int slot, Particle p, int first, int second) {
        if (!LHCModule.AllParticles.acceptedParticles.contains(p)) return false;
        if (slot < 2) return grade(p) < 5 && p.getId() != (slot == 0 ? second : first);
        return first >= 0 && second >= 0
            && first != second
            && grade(p) > grade(Particle.VALUES[first])
            && grade(p) > grade(Particle.VALUES[second]);
    }

    public void select(int slot, int id) {
        if (reaction[slot] == id) return;
        if (id != -1 && (id < 0 || id >= Particle.VALUES.length
            || !allowed(slot, Particle.VALUES[id], reaction[0], reaction[1]))) return;
        release();
        reaction[slot] = id;
        if (slot < 2 && reaction[2] >= 0 && !allowed(2, Particle.VALUES[reaction[2]], reaction[0], reaction[1])) {
            reaction[2] = -1;
        }
    }

    public int sendingPorts() {
        return sendingPorts;
    }

    public long total() {
        return lastTotal;
    }

    public long converted() {
        return converted;
    }

    private static boolean accepts(MTEHatchAdvancedOutputBeamline hatch, int id) {
        return Boolean.TRUE.equals(hatch.acceptedInputMap.get(Particle.VALUES[id]));
    }

    private int destination(MTEHatchAdvancedOutputBeamline[] ports) {
        if (reaction[2] < 0) return -1;
        for (int id : reaction) {
            if (!eligible(Particle.VALUES[id], energy)) return -1;
        }
        boolean first = false;
        boolean second = false;
        int destination = -1;
        for (int i = 0; i < ports.length; i++) {
            int index = (i + cursor) % ports.length;
            MTEHatchAdvancedOutputBeamline port = ports[index];
            if (port == null || port.dataPacket != null || !port.isValid()) continue;
            first |= accepts(port, reaction[0]);
            second |= accepts(port, reaction[1]);
            if (destination < 0 && accepts(port, reaction[2])) destination = index;
            if (first && second && destination >= 0) return destination;
        }
        return -1;
    }

    public void collide(MTEHatchAdvancedOutputBeamline[] ports, ColliderBeam beam, float beamFocus) {
        float collision = (float) (beam.energyKeV() * 2);
        if (energy != collision || focus != beamFocus) release();
        energy = collision;
        focus = beamFocus;
        int destination = destination(ports);
        if (destination < 0 && rounds > 0) release();
        if (destination >= 0) rounds++;
        boolean settling = rounds == SETTLEMENT_ROUNDS;
        sendingPorts = 0;
        lastTotal = 0;
        int rate = (int) ((3L * beam.rate() + odd) / 2);
        odd = (odd + beam.rate()) & 1;
        for (int i = 0; i < ports.length; i++) {
            MTEHatchAdvancedOutputBeamline port = ports[i];
            if (port == null || port.dataPacket != null || !port.isValid()) continue;
            int id = pools[i / 4].roll(energy);
            if (id < 0 || !accepts(port, id)) continue;
            int amount = destination < 0 ? rate : rate - reserve(i, id, rate);
            if (amount == 0) continue;
            // Only shared or backlogged ports need to merge packets before dispatch.
            if (i == destination || (pendingMask & (1 << i)) != 0 || (settling && hasSurplus(i))) {
                enqueue(i, id, amount);
            } else {
                send(port, new BeamInformation(energy, amount, id, focus));
            }
        }
        converted = 0;
        if (destination >= 0) {
            long pairs = Math.min(reserved[0], reserved[1]);
            if (pairs > 0 && enqueue(destination, reaction[2], pairs)) {
                converted = pairs;
                consume(0, pairs);
                consume(1, pairs);
                cursor = (destination + 1) % ports.length;
            }
            if (settling) returnSurplus();
        }
        if (pendingMask != 0) flush(ports);
    }

    private boolean hasSurplus(int port) {
        return held[port * 2] != 0 || held[port * 2 + 1] != 0;
    }

    private int reserve(int port, int id, int rate) {
        int input = id == reaction[0] ? 0 : id == reaction[1] ? 1 : -1;
        if (input < 0) return 0;
        int index = port * 2 + input;
        long available = (long) rate + fractions[input];
        int share = (int) (available / 4);
        fractions[input] = (int) (available % 4);
        held[index] += share;
        reserved[input] += share;
        return share;
    }

    private void consume(int input, long amount) {
        reserved[input] -= amount;
        for (int i = input; i < held.length && amount > 0; i += 2) {
            long used = Math.min(amount, held[i]);
            held[i] -= used;
            amount -= used;
        }
    }

    public void release() {
        returnSurplus();
        Arrays.fill(fractions, 0);
        converted = 0;
        sendingPorts = 0;
        lastTotal = 0;
    }

    private void returnSurplus() {
        rounds = 0;
        if (reserved[0] == 0 && reserved[1] == 0) return;
        for (int i = 0; i < held.length; i++) {
            if (held[i] == 0) continue;
            enqueue(i / 2, reaction[i % 2], held[i]);
            held[i] = 0;
        }
        Arrays.fill(reserved, 0);
    }

    private boolean enqueue(int port, int particle, long amount) {
        if (pending[port] == null) pending[port] = new BeamBuffer();
        if (!pending[port].add(particle, amount, energy, focus)) return false;
        pendingMask |= 1 << port;
        return true;
    }

    public boolean flushPending(MTEHatchAdvancedOutputBeamline[] ports) {
        sendingPorts = 0;
        lastTotal = 0;
        return pendingMask != 0 && flush(ports);
    }

    private boolean flush(MTEHatchAdvancedOutputBeamline[] ports) {
        boolean changed = false;
        for (int mask = pendingMask; mask != 0; mask &= mask - 1) {
            int i = Integer.numberOfTrailingZeros(mask);
            MTEHatchAdvancedOutputBeamline port = ports[i];
            if (port == null || !port.isValid() || port.dataPacket != null) continue;
            BeamInformation beam = pending[i].poll();
            changed = true;
            if (pending[i].getParticleCount() == 0) pendingMask &= ~(1 << i);
            if (!accepts(port, beam.getParticleId())) continue;
            send(port, beam);
        }
        return changed;
    }

    private void send(MTEHatchAdvancedOutputBeamline port, BeamInformation beam) {
        port.dataPacket = new BeamLinePacket(beam);
        port.markDirty();
        sendingPorts++;
        lastTotal += beam.getRate();
    }

    public void save(NBTTagCompound tag) {
        tag.setFloat("Energy", energy);
        tag.setFloat("Focus", focus);
        tag.setInteger("Odd", odd);
        tag.setInteger("Cursor", cursor);
        tag.setInteger("Rounds", rounds);
        tag.setIntArray("Reaction", reaction.clone());
        tag.setIntArray("Fractions", fractions.clone());
        for (int i = 0; i < pools.length; i++) tag.setInteger("Target" + i, target(i));
        for (int i = 0; i < held.length; i++) {
            if (held[i] != 0) tag.setLong("Held" + i, held[i]);
        }
        for (int mask = pendingMask; mask != 0; mask &= mask - 1) {
            int i = Integer.numberOfTrailingZeros(mask);
            tag.setTag("Pending" + i, pending[i].writeToNBT());
        }
    }

    public void load(NBTTagCompound tag) {
        pendingMask = 0;
        sendingPorts = 0;
        lastTotal = 0;
        converted = 0;
        Arrays.fill(pending, null);
        Arrays.fill(held, 0);
        Arrays.fill(reserved, 0);
        Arrays.fill(reaction, -1);
        Arrays.fill(fractions, 0);
        energy = tag.getFloat("Energy");
        focus = tag.getFloat("Focus");
        odd = tag.getInteger("Odd") & 1;
        cursor = Math.floorMod(tag.getInteger("Cursor"), pending.length);
        int[] ids = tag.getIntArray("Reaction");
        for (int i = 0; i < Math.min(ids.length, reaction.length); i++) select(i, ids[i]);
        rounds = 0;
        if (reaction[2] >= 0) {
            rounds = Math.floorMod(tag.getInteger("Rounds"), SETTLEMENT_ROUNDS);
            int[] saved = tag.getIntArray("Fractions");
            for (int i = 0; i < Math.min(saved.length, fractions.length); i++) fractions[i] = saved[i] & 3;
            long limit = rounds * ((Integer.MAX_VALUE + 3L) / 4);
            for (int i = 0; i < held.length; i++) {
                held[i] = Math.max(0, Math.min(limit, tag.getLong("Held" + i)));
                reserved[i % 2] += held[i];
            }
        }
        for (int i = 0; i < pools.length; i++) {
            String key = "Target" + i;
            target(i, tag.hasKey(key) ? tag.getInteger(key) : -1);
        }
        for (int i = 0; i < pending.length; i++) {
            String key = "Pending" + i;
            if (!tag.hasKey(key)) continue;
            BeamBuffer buffer = new BeamBuffer();
            buffer.readFromNBT(tag.getCompoundTag(key));
            if (buffer.getParticleCount() == 0) continue;
            pending[i] = buffer;
            pendingMask |= 1 << i;
        }
    }

    private static class Pool {

        private final List<Particle> particles;
        private final int[] cumulative;
        private int target = -1;
        private float cachedEnergy = -1;

        private Pool(LHCModule module) {
            particles = module.acceptedParticles;
            cumulative = new int[particles.size()];
        }

        private int roll(float energy) {
            if (cachedEnergy != energy) {
                int total = 0;
                for (int i = 0; i < particles.size(); i++) {
                    Particle p = particles.get(i);
                    if (eligible(p, energy)) total += weight(p, target);
                    cumulative[i] = total;
                }
                cachedEnergy = energy;
            }
            int total = cumulative[cumulative.length - 1];
            if (total == 0) return -1;
            int roll = XSTR_INSTANCE.nextInt(total);
            int i = 0;
            while (roll >= cumulative[i]) i++;
            return particles.get(i)
                .getId();
        }
    }
}
