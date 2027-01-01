package com.science.gtnl.client.projector;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import com.science.gtnl.ScienceNotLeisure;
import com.science.gtnl.common.projector.ProjectorMachines;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.config.ConfigRegistry;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

// Edited designs last until the player leaves the world, built ones are kept in a file shared by all worlds.
@SideOnly(Side.CLIENT)
public class ProjectorDesigns {

    private static final int EDITED_KEPT = 16;
    private static final String FILE = "projector-designs.dat", DESIGNS = "Designs";
    private static ProjectorDesigns instance;

    private final Path file;
    private boolean loadFailed;
    private final Int2ObjectLinkedOpenHashMap<ProjectorPlan> edited = new Int2ObjectLinkedOpenHashMap<>(EDITED_KEPT);
    private final Int2ObjectOpenHashMap<ProjectorPlan> built = new Int2ObjectOpenHashMap<>();
    // Machines of a mod that is not installed right now stay in the file.
    private final List<NBTTagCompound> unknown = new ArrayList<>();

    public ProjectorDesigns(File file) {
        this.file = file.toPath();
        load();
    }

    public static ProjectorDesigns get() {
        if (instance == null) {
            File directory = new File(
                Loader.instance()
                    .getConfigDir(),
                ConfigRegistry.DIRECTORY);
            instance = new ProjectorDesigns(new File(directory, FILE));
        }
        return instance;
    }

    public static void leftWorld() {
        if (instance != null) instance.edited.clear();
    }

    public ProjectorPlan find(int machine) {
        ProjectorPlan design = edited.getAndMoveToLast(machine);
        return design == null ? built.get(machine) : design;
    }

    public void restoreBuilt(ProjectorPlan plan) {
        ProjectorPlan previous = built.get(plan.machine);
        if (previous != null) plan.restoreSettings(previous.settings());
    }

    public void edited(ProjectorPlan plan) {
        // Going back to the defaults is an edit as well once something else was built.
        if (!plan.hasDesign() && !built.containsKey(plan.machine)) {
            edited.remove(plan.machine);
            return;
        }
        edited.putAndMoveToLast(plan.machine, plan.copy());
        if (edited.size() > EDITED_KEPT) edited.removeFirst();
    }

    public void built(ProjectorPlan plan) {
        ProjectorPlan design = new ProjectorPlan();
        design.useDesign(plan);
        design.clearStack();
        ProjectorPlan draft = edited.get(plan.machine);
        if (draft != null && draft.settings()
            .equals(design.settings())) edited.remove(plan.machine);
        ProjectorPlan last = built.get(plan.machine);
        if (last == null ? !design.hasDesign()
            : last.settings()
                .equals(design.settings()))
            return;
        if (design.hasDesign()) built.put(plan.machine, design);
        else built.remove(plan.machine);
        save();
    }

    public void remove(int machine) {
        edited.remove(machine);
        if (built.remove(machine) != null) save();
    }

    private void load() {
        if (!Files.isRegularFile(file)) return;
        try (InputStream in = Files.newInputStream(file)) {
            NBTTagList designs = CompressedStreamTools.readCompressed(in)
                .getTagList(DESIGNS, Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < designs.tagCount(); i++) {
                NBTTagCompound tag = designs.getCompoundTagAt(i);
                ProjectorPlan design = new ProjectorPlan();
                design.readFromNBT(tag);
                if (ProjectorMachines.isSupported(design.machine)) {
                    design.dropUnknownHatches();
                    built.put(design.machine, design);
                } else unknown.add(tag);
            }
        } catch (IOException | RuntimeException e) {
            loadFailed = true;
            ScienceNotLeisure.LOG
                .warn("Could not read the projector designs from {}. Keeping the original file.", file, e);
        }
    }

    private void save() {
        if (loadFailed) return;
        NBTTagList designs = new NBTTagList();
        for (ProjectorPlan design : built.values()) designs.appendTag(design.writeToNBT());
        for (NBTTagCompound tag : unknown) designs.appendTag(tag);
        NBTTagCompound root = new NBTTagCompound();
        root.setTag(DESIGNS, designs);
        // A crash while writing must not cost the designs saved before.
        Path fresh = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(fresh)) {
                CompressedStreamTools.writeCompressed(root, out);
            }
            Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            ScienceNotLeisure.LOG.warn("Could not save the projector designs to {}", file, e);
        }
    }
}
