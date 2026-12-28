package com.science.gtnl.common.render.tile;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.client.model.loading.ModelDeserializer.Position;
import com.gtnewhorizon.gtnhlib.client.model.loading.ResourceLoc.ModelLoc;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.cel.model.quad.ModelQuadView;
import com.science.gtnl.common.block.blocks.BlockProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation;
import com.science.gtnl.common.block.blocks.tile.TileEntityProjectorStation.State;
import com.science.gtnl.common.render.model.JsonBlockModel;
import com.science.gtnl.common.render.model.JsonBlockModel.Geometry;
import com.science.gtnl.common.render.model.JsonItemModel;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ProjectorStationRenderer implements ISimpleBlockRenderingHandler {

    public static final int ID = RenderingRegistry.getNextAvailableRenderId();
    private final JsonBlockModel[] pending = new JsonBlockModel[2];
    private volatile Geometry[][] models;
    private volatile Map<Position, Geometry> items;

    @SubscribeEvent
    public void stitch(TextureStitchEvent.Pre event) {
        if (event.map.getTextureType() != 0) return;
        String path = RESOURCE_ROOT_ID + ":block/projector_station/";
        pending[0] = new JsonBlockModel(JsonItemModel.load(ModelLoc.fromStr(path + "rack")));
        pending[1] = new JsonBlockModel(JsonItemModel.load(ModelLoc.fromStr(path + "online")));
        for (JsonBlockModel model : pending) {
            for (String texture : model.textureNames()) event.map.registerIcon(texture);
        }
    }

    @SubscribeEvent
    public void bake(TextureStitchEvent.Post event) {
        if (event.map.getTextureType() != 0) return;
        Geometry[][] baked = new Geometry[2][6];
        for (int i = 0; i < pending.length; i++) {
            for (ForgeDirection front : ForgeDirection.VALID_DIRECTIONS) {
                if (front.offsetY == 0) baked[i][front.ordinal()] = pending[i].bake(front, ForgeDirection.UP);
            }
        }
        Geometry housing = baked[0][ForgeDirection.NORTH.ordinal()];
        Map<Position, Geometry> transforms = JsonItemModel.bakeItems(pending[0], housing);
        // Inventory lighting follows the original block faces, before the GUI camera rotates them.
        Geometry gui = transforms.get(Position.GUI);
        transforms.put(Position.GUI, new Geometry(gui.quads(), housing.shades(), gui.cullFaces(), gui.lightSides()));
        items = transforms;
        models = baked;
        pending[0] = pending[1] = null;
    }

    public Geometry item(Position position) {
        Map<Position, Geometry> baked = items;
        return baked == null ? null : baked.get(position);
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int id,
        RenderBlocks renderer) {
        if (renderer.hasOverrideBlockTexture()) return renderer.renderStandardBlock(block, x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        ForgeDirection port = BlockProjectorStation.socket(meta);
        if (port == ForgeDirection.UNKNOWN) return false;
        Geometry[][] baked = models;
        if (baked == null) return false;
        ForgeDirection front = port.getRotation(ForgeDirection.UP);
        boolean active = world.getTileEntity(x, y, z) instanceof TileEntityProjectorStation tile
            && tile.state() == State.ONLINE;
        // Only the socket emits geometry, with the model origin in the central block.
        x -= port.offsetX;
        y++;
        z -= port.offsetZ;
        Tessellator buffer = TessellatorManager.get();
        buffer.setBrightness(block.getMixedBrightnessForBlock(world, x, y, z));
        emit(buffer, baked[0][front.ordinal()], x, y, z);
        if (active) {
            buffer.setBrightness(0xF000F0);
            emit(buffer, baked[1][front.ordinal()], x, y, z);
        }
        return true;
    }

    private static void emit(Tessellator buffer, Geometry model, int x, int y, int z) {
        float previousShade = -1;
        for (int i = 0; i < model.quads().length; i++) {
            ModelQuadView quad = model.quads()[i];
            float shade = model.shades()[i];
            if (shade != previousShade) {
                buffer.setColorOpaque_F(shade, shade, shade);
                previousShade = shade;
            }
            for (int j = 0; j < 4; j++) {
                buffer.addVertexWithUV(
                    x + (double) quad.getX(j),
                    y + (double) quad.getY(j),
                    z + (double) quad.getZ(j),
                    quad.getTexU(j),
                    quad.getTexV(j));
            }
        }
    }

    @Override
    public int getRenderId() {
        return ID;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelId, RenderBlocks renderer) {
        // JsonItemRenderer owns all item transforms, including dropped stacks.
    }
}
