package com.science.gtnl.common.render.model;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.model.ModelFormatException;
import net.minecraftforge.client.model.obj.Face;
import net.minecraftforge.client.model.obj.TextureCoordinate;
import net.minecraftforge.client.model.obj.Vertex;
import net.minecraftforge.client.model.obj.WavefrontObject;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class PackedTriangleModel implements IResourceManagerReloadListener {

    private static final int TRI1 = 0x54524931;
    private final ResourceLocation packed;
    private final ResourceLocation override;
    private int displayList;
    private Runnable geometry;

    public PackedTriangleModel(String domain, String path) {
        packed = new ResourceLocation(domain, path + ".tri");
        override = new ResourceLocation(domain, path + ".obj");
        if (Minecraft.getMinecraft()
            .getResourceManager() instanceof IReloadableResourceManager manager) {
            manager.registerReloadListener(this);
        }
    }

    public void render() {
        if (displayList == 0) {
            if (geometry == null) geometry = load(
                Minecraft.getMinecraft()
                    .getResourceManager());
            // A caller may already be compiling a display list for this item.
            if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) {
                geometry.run();
                return;
            }
            int id = GLAllocation.generateDisplayLists(1);
            if (id == 0) {
                geometry.run();
                return;
            }
            GL11.glNewList(id, GL11.GL_COMPILE);
            try {
                geometry.run();
                displayList = id;
                geometry = null;
            } finally {
                GL11.glEndList();
                if (displayList == 0) GLAllocation.deleteDisplayLists(id);
            }
        }
        GL11.glCallList(displayList);
    }

    @Override
    public void onResourceManagerReload(IResourceManager manager) {
        if (displayList != 0) GLAllocation.deleteDisplayLists(displayList);
        displayList = 0;
        geometry = null;
    }

    private Runnable load(IResourceManager manager) {
        // Resource packs can still supply the original OBJ path.
        try (InputStream input = manager.getResource(override)
            .getInputStream()) {
            return new WavefrontObject(override.toString(), input)::renderAll;
        } catch (FileNotFoundException absent) {
            return loadPacked(manager);
        } catch (IOException e) {
            throw new ModelFormatException("Cannot load " + override, e);
        }
    }

    private Runnable loadPacked(IResourceManager manager) {
        try (DataInputStream input = new DataInputStream(
            new BufferedInputStream(
                manager.getResource(packed)
                    .getInputStream()))) {
            if (input.readInt() != TRI1) throw new IOException("Expected TRI1 header");
            int vertexCount = input.readUnsignedShort();
            int paletteSize = input.readUnsignedShort();
            int triangles = input.readInt();
            if (vertexCount == 0 || paletteSize == 0 || paletteSize > 256 || triangles < 1 || triangles > 1_000_000) {
                throw new IOException("Invalid triangle model dimensions");
            }
            Vertex[] vertices = new Vertex[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                vertices[i] = new Vertex(input.readFloat(), input.readFloat(), input.readFloat());
            }
            TextureCoordinate[] palette = new TextureCoordinate[paletteSize];
            for (int i = 0; i < paletteSize; i++) {
                palette[i] = new TextureCoordinate(input.readFloat(), input.readFloat());
            }
            char[] indices = new char[triangles * 3];
            int vertex = 0;
            for (int i = 0; i < indices.length; i++) {
                vertex = (vertex + input.readShort()) & 0xFFFF;
                if (vertex >= vertexCount) throw new IOException("Invalid vertex index");
                indices[i] = (char) vertex;
            }
            byte[] colors = new byte[triangles];
            input.readFully(colors);
            for (byte color : colors) {
                if ((color & 255) >= paletteSize) throw new IOException("Invalid UV index");
            }
            if (input.read() != -1) throw new IOException("Trailing triangle data");
            return () -> draw(vertices, palette, indices, colors);
        } catch (IOException e) {
            throw new ModelFormatException("Cannot load " + packed, e);
        }
    }

    private static void draw(Vertex[] vertices, TextureCoordinate[] palette, char[] indices, byte[] colors) {
        Tessellator tessellator = Tessellator.instance;
        Face face = new Face();
        face.vertices = new Vertex[3];
        face.textureCoordinates = new TextureCoordinate[3];
        // Keep each draw below the tessellator's vertex limit and end on a complete triangle.
        for (int start = 0; start < colors.length; start += 16384) {
            int end = Math.min(start + 16384, colors.length);
            tessellator.startDrawing(GL11.GL_TRIANGLES);
            for (int i = start; i < end; i++) {
                for (int j = 0; j < 3; j++) face.vertices[j] = vertices[indices[i * 3 + j]];
                Arrays.fill(face.textureCoordinates, palette[colors[i] & 255]);
                face.faceNormal = null;
                face.addFaceForRender(tessellator);
            }
            tessellator.draw();
        }
    }
}
