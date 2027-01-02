package com.science.gtnl.client.wireless;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraftforge.common.util.Constants.NBT;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.wireless.WirelessFrequency;
import com.science.gtnl.config.ConfigRegistry;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

@SideOnly(Side.CLIENT)
public class WirelessCardMemory {

    private static final String DIRECTORY = "me_routing_terminal";
    private static final String MACHINES = "machines", DEVICES = "devices", RECENT = "recent";
    private static final int MAX_RECENT = 8;

    private final Path file;
    private final ObjectOpenHashSet<String> machines = new ObjectOpenHashSet<>();
    private final LongOpenHashSet devices = new LongOpenHashSet();
    private final LongArrayList recent = new LongArrayList();

    private WirelessCardMemory(Path file) {
        this.file = file;
    }

    public static WirelessCardMemory load(UUID player, WirelessFrequency frequency) {
        if (frequency == null) return new WirelessCardMemory(null);
        var memory = new WirelessCardMemory(
            Loader.instance()
                .getConfigDir()
                .toPath()
                .resolve(ConfigRegistry.DIRECTORY)
                .resolve(DIRECTORY)
                .resolve(player.toString())
                .resolve(fileName(frequency)));
        memory.read();
        return memory;
    }

    private static String fileName(WirelessFrequency frequency) {
        if (!frequency.isLegacy()) return frequency.id() + ".dat";
        var position = frequency.legacy();
        return "position_" + position
            .dimension() + "_" + position.x() + "_" + position.y() + "_" + position.z() + ".dat";
    }

    private void read() {
        if (!Files.isRegularFile(file)) return;
        try {
            NBTTagCompound data = CompressedStreamTools
                .readCompressed(new ByteArrayInputStream(Files.readAllBytes(file)));
            NBTTagList keys = data.getTagList(MACHINES, NBT.TAG_STRING);
            for (int i = 0; i < keys.tagCount(); i++) machines.add(keys.getStringTagAt(i));
            readIds(data.getIntArray(DEVICES), devices::add);
            readIds(data.getIntArray(RECENT), recent::add);
        } catch (IOException failure) {
            ScienceNotLeisure.LOG.warn("Cannot read the saved favorites of the ME routing terminal", failure);
        }
    }

    private void write() {
        if (file == null) return;
        NBTTagCompound data = new NBTTagCompound();
        NBTTagList keys = new NBTTagList();
        for (String key : machines) keys.appendTag(new NBTTagString(key));
        data.setTag(MACHINES, keys);
        data.setIntArray(DEVICES, writeIds(devices.iterator(), devices.size()));
        data.setIntArray(RECENT, writeIds(recent.iterator(), recent.size()));
        try {
            Files.createDirectories(file.getParent());
            Path temporary = Files.createTempFile(file.getParent(), "favorites-", ".tmp");
            try {
                Files.write(temporary, CompressedStreamTools.compress(data));
                try {
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException failure) {
            ScienceNotLeisure.LOG.warn("Cannot save the favorites of the ME routing terminal", failure);
        }
    }

    private interface IdReader {

        void accept(long id);
    }

    private static void readIds(int[] halves, IdReader reader) {
        for (int i = 0; i + 1 < halves.length; i += 2)
            reader.accept((long) halves[i] << 32 | halves[i + 1] & 0xFFFFFFFFL);
    }

    private static int[] writeIds(LongIterator ids, int size) {
        int[] halves = new int[size * 2];
        for (int i = 0; ids.hasNext(); i += 2) {
            long id = ids.nextLong();
            halves[i] = (int) (id >>> 32);
            halves[i + 1] = (int) id;
        }
        return halves;
    }

    public boolean isFavorite(WirelessCardGroup group) {
        if (!machines.isEmpty() && machines.contains(group.key)) return true;
        if (group.machine || devices.isEmpty()) return false;
        for (WirelessCardPart part : group.parts) if (devices.contains(part.displayId)) return true;
        return false;
    }

    public void toggleFavorite(WirelessCardGroup group) {
        if (isFavorite(group)) {
            machines.remove(group.key);
            if (!group.machine) for (WirelessCardPart part : group.parts) devices.remove(part.displayId);
        } else if (group.machine || group.parts.isEmpty()) machines.add(group.key);
        else devices.add(group.parts.get(0).displayId);
        write();
    }

    public LongList recent() {
        return recent;
    }

    public void opened(WirelessCardPart part) {
        if (!recent.isEmpty() && recent.getLong(0) == part.displayId) return;
        recent.rem(part.displayId);
        recent.add(0, part.displayId);
        if (recent.size() > MAX_RECENT) recent.size(MAX_RECENT);
        write();
    }
}
