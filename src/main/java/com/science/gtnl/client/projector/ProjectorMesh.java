package com.science.gtnl.client.projector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraftforge.client.model.obj.Face;
import net.minecraftforge.client.model.obj.GroupObject;
import net.minecraftforge.client.model.obj.TextureCoordinate;
import net.minecraftforge.client.model.obj.Vertex;
import net.minecraftforge.client.model.obj.WavefrontObject;

import com.gtnllib.client.fx.world.FxBlockCells;
import com.gtnllib.client.fx.world.FxBlockMesh;
import com.science.gtnl.common.projector.ProjectorContainers;
import com.science.gtnl.common.projector.ProjectorPlan;
import com.science.gtnl.common.projector.ProjectorStructure;
import com.science.gtnl.common.render.PlayerDollRenderManagerClient;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import it.unimi.dsi.fastutil.ints.IntArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorMesh extends FxBlockMesh {

    private static final int KEPT = 2;
    private static final long KEPT_NANOS = 60_000_000_000L;
    private static final List<Whole> WHOLE = new ArrayList<>();
    private static ProjectorStructure offered;
    private static FxBlockCells offeredCells;
    private static long offeredAt;

    private static class Whole {

        private final ProjectorStructure structure;
        private final ProjectorMesh mesh = new ProjectorMesh();
        private long used;

        private Whole(ProjectorStructure structure) {
            this.structure = structure;
        }
    }

    /**
     * The whole structure for the preview and the projection to {@link #slice}. It outlives a closed screen for a
     * while. Ask again before every use, as resource reloads release it.
     */
    public static ProjectorMesh of(ProjectorStructure structure) {
        Whole found = null;
        for (int i = 0; i < WHOLE.size(); i++) if (WHOLE.get(i).structure == structure) found = WHOLE.get(i);
        if (found == null) {
            Whole like = last(structure.settings.machine());
            found = new Whole(structure);
            FxBlockCells cells = structure == offered ? offeredCells : cellsOf(structure);
            if (structure == offered) offer(null, null);
            found.mesh.prepare(cells, like == null ? null : like.mesh);
            if (WHOLE.size() >= KEPT) {
                Whole oldest = Collections.min(WHOLE, Comparator.comparingLong(whole -> whole.used));
                WHOLE.remove(oldest);
                oldest.mesh.release();
            }
            WHOLE.add(found);
        }
        found.used = System.nanoTime();
        return found.mesh;
    }

    private static Whole last(int machine) {
        Whole last = null;
        for (int i = 0; i < WHOLE.size(); i++) {
            Whole whole = WHOLE.get(i);
            if (whole.structure.settings.machine() == machine && (last == null || whole.used > last.used)) last = whole;
        }
        return last;
    }

    public static ProjectorStructure cached(ProjectorPlan.Settings settings) {
        for (int i = 0; i < WHOLE.size(); i++) {
            Whole whole = WHOLE.get(i);
            if (whole.structure.settings.equals(settings)) return whole.structure;
        }
        return offered != null && offered.settings.equals(settings) ? offered : null;
    }

    public static FxBlockCells lastCells(int machine) {
        Whole last = last(machine);
        return last == null ? null : last.mesh.view.cells;
    }

    // Touches nothing but the finished structure, so any thread may do it.
    public static FxBlockCells cellsOf(ProjectorStructure structure) {
        Block[] blocks = structure.blocks;
        if (structure.settings.machine() >= ProjectorContainers.FIRST_ID) {
            for (int i = 0; i < structure.slotCells(); i++) {
                int cell = structure.slotCell(i);
                if (!ProjectorContainers.cycling(structure.choiceAt(cell)) || structure.hasBlockOverride(cell))
                    continue;
                if (blocks == structure.blocks) blocks = blocks.clone();
                blocks[cell] = ProjectorContainers.cyclingHint();
            }
        }
        return new FxBlockCells(
            structure.world,
            structure.xs,
            structure.ys,
            structure.zs,
            blocks,
            structure.renderMetadata());
    }

    public static void offer(ProjectorStructure structure, FxBlockCells cells) {
        offered = structure;
        offeredCells = cells;
        offeredAt = System.nanoTime();
    }

    public static void releaseUnused() {
        long now = System.nanoTime();
        if (offered != null && now - offeredAt >= KEPT_NANOS) offer(null, null);
        WHOLE.removeIf(whole -> {
            if (now - whole.used < KEPT_NANOS) return false;
            whole.mesh.release();
            return true;
        });
    }

    public static void releaseAll() {
        for (Whole whole : WHOLE) whole.mesh.release();
        WHOLE.clear();
        offer(null, null);
    }

    @Override
    protected boolean hasModel(Block block) {
        return block == BlockLoader.playerDoll;
    }

    @Override
    protected boolean useTileRenderer(Block block) {
        return block != GregTechAPI.sBlockMachines;
    }

    @Override
    protected boolean isAnimated(Block block) {
        return block == ProjectorContainers.cyclingHint();
    }

    @Override
    protected void renderModels(IntArrayList cells) {
        // Do not use the doll's own renderer here: it sets depth and blending, which the projector changes per pass.
        var textures = Minecraft.getMinecraft()
            .getTextureManager();
        textures.bindTexture(PlayerDollRenderManagerClient.DEFAULT_SKIN);
        try {
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            for (int i = 0; i < cells.size(); i++) {
                int cell = cells.getInt(i);
                int x = x(cell), y = y(cell), z = z(cell);
                Doll.draw(t, x + 0.5, y, z + 0.5, view.getBlockMetadata(x, y, z));
            }
            t.draw();
        } finally {
            textures.bindTexture(TextureMap.locationBlocksTexture);
        }
    }

    private static class Doll {

        private static final Face[] FACES = faces();

        private static Face[] faces() {
            WavefrontObject model = (WavefrontObject) PlayerDollRenderManagerClient.MODEL;
            List<Face> faces = new ArrayList<>();
            for (GroupObject group : model.groupObjects) {
                switch (group.name) {
                    case "Body", "Head", "Left_Leg", "Right_Leg", "Left_Arm_Alex", "Right_Arm_Alex", "Body_Layer", "Head_Layer", "Left_Leg_Layer", "Right_Leg_Layer", "Left_Arm_Alex_Layer", "Right_Arm_Alex_Layer" -> faces
                        .addAll(group.faces);
                }
            }
            return faces.toArray(new Face[0]);
        }

        private static void draw(Tessellator t, double x, double y, double z, int meta) {
            // Must match the quarter turns of PlayerDollRenderer.
            int cos = switch (meta) {
                case 3 -> 1;
                case 4, 5 -> 0;
                default -> -1;
            };
            int sin = meta == 4 ? -1 : meta == 5 ? 1 : 0;
            for (Face face : FACES) {
                for (int i = 0; i < face.vertices.length; i++) {
                    Vertex v = face.vertices[i];
                    TextureCoordinate uv = face.textureCoordinates[i];
                    t.addVertexWithUV(x + cos * v.x + sin * v.z, y + v.y, z + cos * v.z - sin * v.x, uv.u, uv.v);
                }
            }
        }
    }
}
