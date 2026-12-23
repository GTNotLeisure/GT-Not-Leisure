package com.science.gtnl.client.projector;

import java.util.ArrayList;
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

import com.gtnllib.client.fx.world.FxBlockMesh;
import com.science.gtnl.common.render.PlayerDollRenderManagerClient;
import com.science.gtnl.loader.BlockLoader;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.ints.IntArrayList;

@SideOnly(Side.CLIENT)
public class ProjectorMesh extends FxBlockMesh {

    @Override
    protected boolean hasModel(Block block) {
        return block == BlockLoader.playerDoll;
    }

    @Override
    protected void renderModels(IntArrayList cells) {
        // A simulated doll has no owner. Batch its default skin without overriding the projector's depth and blend
        // passes.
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
            // Match the tile renderer's quarter turns around the block centre.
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
