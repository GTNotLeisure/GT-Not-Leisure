package com.science.gtnl.compat.waila;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.fluids.FluidStack;

import com.google.common.io.ByteStreams;
import com.gtnewhorizon.gtnhlib.util.numberformatting.options.FormatOptions;
import com.science.gtnl.utils.machine.MachineOutput;

import gregtech.api.util.GTUtility;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderStack;

public class MachineOutputWaila {

    private static final FormatOptions FULL_NUMBERS = new FormatOptions().disableExponentialFormatting();
    private static final String OUTPUTS = "gtnlOutputs";
    private static final String TOTAL = "gtnlOutputTypes";
    private static final int PREVIEW_SIZE = 3;
    // Reserve space for machine status and other providers in the Waila packet.
    private static final int OUTPUT_BYTES = 18 * 1024;

    public static void write(NBTTagCompound tag, List<MachineOutput<ItemStack>> items,
        List<MachineOutput<FluidStack>> fluids, int groups) {
        int types = items.size() + fluids.size();
        if (types == 0) return;
        NBTTagList preview = new NBTTagList();
        int remaining = OUTPUT_BYTES / groups;
        for (int i = 0; i < Math.min(types, PREVIEW_SIZE); i++) {
            NBTTagCompound entry = new NBTTagCompound();
            if (i < items.size()) {
                MachineOutput<ItemStack> output = items.get(i);
                output.stack()
                    .writeToNBT(entry);
                entry.setLong("Total", output.amount());
            } else {
                MachineOutput<FluidStack> output = fluids.get(i - items.size());
                output.stack()
                    .writeToNBT(entry);
                entry.setLong("Total", output.amount());
            }
            remaining -= encodedSize(entry);
            if (remaining < 0) break;
            preview.appendTag(entry);
        }
        tag.setTag(OUTPUTS, preview);
        tag.setInteger(TOTAL, types);
    }

    private static int encodedSize(NBTTagCompound entry) {
        try (DataOutputStream sink = new DataOutputStream(ByteStreams.nullOutputStream())) {
            CompressedStreamTools.write(entry, sink);
            return sink.size();
        } catch (IOException oversizedString) {
            return OUTPUT_BYTES + 1;
        }
    }

    public static boolean hasPreview(NBTTagCompound tag) {
        return tag != null && (tag.hasKey(TOTAL) || tag.hasKey("SynthesisWorkers") || tag.hasKey("EntanglementTasks"));
    }

    public static NBTTagCompound withoutPreviews(NBTTagCompound tag) {
        NBTTagCompound reduced = (NBTTagCompound) tag.copy();
        reduced.removeTag(OUTPUTS);
        NBTTagList workers = reduced.getTagList("SynthesisWorkers", NBT.TAG_COMPOUND);
        for (int i = 0; i < workers.tagCount(); i++) workers.getCompoundTagAt(i)
            .removeTag(OUTPUTS);
        NBTTagList entanglement = reduced.getTagList("EntanglementTasks", NBT.TAG_COMPOUND);
        for (int i = 0; i < entanglement.tagCount(); i++) entanglement.getCompoundTagAt(i)
            .removeTag(OUTPUTS);
        return reduced;
    }

    public static NBTTagCompound progressOnly(NBTTagCompound tag) {
        NBTTagCompound status = new NBTTagCompound();
        for (String key : List.of("WailaX", "WailaY", "WailaZ", "progress", "maxProgress", TOTAL)) {
            if (tag.hasKey(key)) status.setInteger(key, tag.getInteger(key));
        }
        status.setString("WailaID", tag.getString("WailaID"));
        status.setBoolean("incompleteStructure", tag.getBoolean("incompleteStructure"));
        status.setBoolean("isActive", tag.getBoolean("isActive"));
        status.setBoolean("isAllowedToWork", tag.getBoolean("isAllowedToWork"));
        return status;
    }

    public static void appendRecipe(List<String> lines, NBTTagCompound tag) {
        if (!tag.hasKey(TOTAL) || tag.getBoolean("incompleteStructure")) return;
        lines.add(translateToLocal("GT5U.waila.producing"));
        if (tag.getBoolean("isLockedToRecipe"))
            lines.add(translateToLocal("GT5U.waila.multiblock.status.locked_recipe"));
        appendOutputs(lines, tag);
    }

    public static void appendOutputs(List<String> lines, NBTTagCompound tag) {
        NBTTagList preview = tag.getTagList(OUTPUTS, NBT.TAG_COMPOUND);
        for (int i = 0; i < preview.tagCount(); i++) {
            NBTTagCompound entry = preview.getCompoundTagAt(i);
            String name;
            ItemStack icon;
            boolean fluid = entry.hasKey("FluidName");
            if (fluid) {
                FluidStack stack = FluidStack.loadFluidStackFromNBT(entry);
                if (stack == null) continue;
                name = stack.getLocalizedName();
                icon = GTUtility.getFluidDisplayStack(stack, false);
            } else {
                icon = ItemStack.loadItemStackFromNBT(entry);
                if (icon == null) continue;
                name = icon.getDisplayName();
            }
            lines.add(
                "  " + TTRenderStack.create(icon, true)
                    + EnumChatFormatting.AQUA
                    + name
                    + EnumChatFormatting.RESET
                    + " x "
                    + EnumChatFormatting.GOLD
                    + formatNumber(entry.getLong("Total"), FULL_NUMBERS)
                    + (fluid ? " L" : ""));
        }
        int more = tag.getInteger(TOTAL) - preview.tagCount();
        if (more > 0) lines.add(translateToLocalFormatted("GT5U.waila.producing.andmore", formatNumber(more)));
    }
}
