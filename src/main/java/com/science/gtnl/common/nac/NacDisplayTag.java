package com.science.gtnl.common.nac;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidRegistry;

import com.science.gtnl.config.NacChatConfig;

import gregtech.api.enums.Materials;

public class NacDisplayTag {

    public static final int MAX_BYTES = 1024;

    private NacDisplayTag() {}

    public static String encode(NBTTagCompound source) {
        if (source == null || NacChatConfig.displayNbtBytes <= 0) return "";
        NBTTagCompound tag = project(source);
        if (tag.hasNoTags()) return "";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            CompressedStreamTools.write(tag, new DataOutputStream(bytes));
        } catch (IOException invalid) {
            return "";
        }
        return bytes.size() <= Math.min(MAX_BYTES, NacChatConfig.displayNbtBytes) ? Base64.getEncoder()
            .encodeToString(bytes.toByteArray()) : "";
    }

    public static NBTTagCompound decode(String encoded) {
        if (encoded.isEmpty() || encoded.length() > 4 * ((MAX_BYTES + 2) / 3)) return null;
        try {
            byte[] data = Base64.getDecoder()
                .decode(encoded);
            if (data.length > MAX_BYTES) return null;
            try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(data))) {
                if (input.readUnsignedByte() != 10 || !readString(input).isEmpty()) return null;
                NBTTagCompound tag = readCompound(input, true);
                return input.available() == 0 ? project(tag) : null;
            }
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    private static NBTTagCompound readCompound(DataInputStream input, boolean root) throws IOException {
        NBTTagCompound tag = new NBTTagCompound();
        for (int type; (type = input.readUnsignedByte()) != 0;) {
            String key = readString(input);
            if (root && type == 10) tag.setTag(key, readCompound(input, false));
            else if (!root && type == 3) tag.setInteger(key, input.readInt());
            else if (!root && type == 8) tag.setString(key, readString(input));
            else throw new IOException("Unsupported display tag type");
        }
        return tag;
    }

    private static String readString(DataInputStream input) throws IOException {
        input.mark(2);
        int length = input.readUnsignedShort();
        if (length > input.available() || length > 3 * 96) throw new IOException("Invalid display string length");
        input.reset();
        return input.readUTF();
    }

    private static NBTTagCompound project(NBTTagCompound source) {
        NBTTagCompound result = new NBTTagCompound();
        NBTTagCompound display = source.getCompoundTag("display");
        if (display.hasKey("color", 3)) {
            NBTTagCompound color = new NBTTagCompound();
            color.setInteger("color", display.getInteger("color") & 0xffffff);
            result.setTag("display", color);
        }
        NBTTagCompound tool = source.getCompoundTag("GT.ToolStats");
        if (!tool.hasNoTags()) {
            NBTTagCompound materials = new NBTTagCompound();
            copyMaterial(tool, materials, "PrimaryMaterial");
            copyMaterial(tool, materials, "SecondaryMaterial");
            if (!materials.hasNoTags()) result.setTag("GT.ToolStats", materials);
        }
        NBTTagCompound fluid = source.getCompoundTag("Fluid");
        String name = fluid.getString("FluidName");
        if (!name.isEmpty() && name.length() <= 96 && FluidRegistry.getFluid(name) != null) {
            NBTTagCompound contents = new NBTTagCompound();
            contents.setString("FluidName", name);
            contents.setInteger("Amount", Math.max(0, fluid.getInteger("Amount")));
            result.setTag("Fluid", contents);
        }
        return result;
    }

    private static void copyMaterial(NBTTagCompound from, NBTTagCompound to, String key) {
        String name = from.getString(key);
        if (!name.isEmpty() && name.length() <= 96 && Materials.get(name) != Materials._NULL) to.setString(key, name);
    }
}
