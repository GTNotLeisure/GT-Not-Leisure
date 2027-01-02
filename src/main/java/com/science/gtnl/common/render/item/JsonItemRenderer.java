package com.science.gtnl.common.render.item;

import java.lang.ref.WeakReference;
import java.util.function.BiFunction;
import java.util.function.Function;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraftforge.client.IItemRenderer;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.gtnhlib.client.model.loading.ModelDeserializer.Position;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.cel.api.util.NormI8;
import com.gtnewhorizon.gtnhlib.client.renderer.cel.model.quad.ModelQuadView;
import com.science.gtnl.common.render.model.JsonBlockModel.Geometry;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class JsonItemRenderer implements IItemRenderer {

    public static final float ITEM_BLOCK_ENTITY_SCALE = 2, ITEM_ENTITY_SCALE = 1;

    private final BiFunction<ItemStack, Position, Geometry> models;
    private final float entityScale;
    private final boolean cacheInventory;
    private WeakReference<Geometry> inventoryModel;
    private int inventoryList;

    public JsonItemRenderer(Function<Position, Geometry> models, float entityScale) {
        this(models, entityScale, false);
    }

    public JsonItemRenderer(Function<Position, Geometry> models, float entityScale, boolean cacheInventory) {
        this((item, position) -> models.apply(position), entityScale, cacheInventory);
    }

    public JsonItemRenderer(BiFunction<ItemStack, Position, Geometry> models, float entityScale) {
        this(models, entityScale, false);
    }

    private JsonItemRenderer(BiFunction<ItemStack, Position, Geometry> models, float entityScale,
        boolean cacheInventory) {
        this.cacheInventory = cacheInventory;
        this.models = models;
        this.entityScale = entityScale;
    }

    @Override
    public boolean handleRenderType(ItemStack item, ItemRenderType type) {
        return models.apply(item, position(type)) != null;
    }

    @Override
    public boolean shouldUseRenderHelper(ItemRenderType type, ItemStack item, ItemRendererHelper helper) {
        return switch (helper) {
            case INVENTORY_BLOCK -> false;
            case BLOCK_3D -> type == ItemRenderType.EQUIPPED;
            case EQUIPPED_BLOCK, ENTITY_ROTATION, ENTITY_BOBBING -> true;
        };
    }

    @Override
    public void renderItem(ItemRenderType type, ItemStack item, Object... data) {
        Geometry model = models.apply(item, position(type));
        if (model == null) return;
        boolean inventory = type == ItemRenderType.INVENTORY;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        try {
            Minecraft.getMinecraft().renderEngine.bindTexture(TextureMap.locationBlocksTexture);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            if (inventory) {
                GL11.glDisable(GL11.GL_LIGHTING);
            } else {
                // Keep the caller's world lightmap and light directions, including player rotation.
                GL11.glEnable(GL11.GL_LIGHTING);
                GL11.glEnable(GL11.GL_NORMALIZE);
            }
            GL11.glColor4f(1, 1, 1, 1);
            applyFrame(type);
            if (inventory && cacheInventory && drawCachedInventory(model)) return;
            draw(model, inventory);
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private boolean drawCachedInventory(Geometry model) {
        if (!TessellatorManager.isOnMainThread() || TessellatorManager.isCurrentlyCapturing()) return false;
        if (inventoryModel == null || inventoryModel.get() != model) {
            if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) return false;
            if (inventoryList != 0) GLAllocation.deleteDisplayLists(inventoryList);
            inventoryList = 0;
            // A texture stitch replaces the geometry. Do not retain the old atlas through its quads.
            inventoryModel = new WeakReference<>(model);
            for (ModelQuadView quad : model.quads()) {
                // Animated resource packs need the normal sprite visibility tracking on every draw.
                if (quad.celeritas$getSprite() instanceof TextureAtlasSprite sprite && sprite.hasAnimationMetadata())
                    return false;
            }
            int list = GLAllocation.generateDisplayLists(1);
            if (list == 0) return false;
            GL11.glNewList(list, GL11.GL_COMPILE);
            try {
                draw(model, true);
                inventoryList = list;
            } finally {
                GL11.glEndList();
                if (inventoryList == 0) GLAllocation.deleteDisplayLists(list);
            }
        }
        if (inventoryList == 0) return false;
        GL11.glCallList(inventoryList);
        return true;
    }

    private static void draw(Geometry model, boolean inventory) {
        boolean emissive = drawQuads(model, inventory, false);
        if (emissive) ItemGunRender.fullBright(() -> drawQuads(model, false, true));
    }

    private static boolean drawQuads(Geometry model, boolean inventory, boolean emissive) {
        boolean skippedEmissive = false;
        Tessellator tessellator = TessellatorManager.get();
        tessellator.startDrawingQuads();
        Object previousSprite = null;
        float previousShade = -1;
        for (int i = 0; i < model.quads().length; i++) {
            ModelQuadView quad = model.quads()[i];
            if (!inventory && quad.getEmissiveness() > 0 != emissive) {
                skippedEmissive |= !emissive;
                continue;
            }
            Object sprite = quad.celeritas$getSprite();
            if (sprite != previousSprite && sprite instanceof IIcon icon) {
                // Angelica only animates sprites whose UVs were read since the last tick. Baked quads never read them.
                icon.getMinU();
                previousSprite = sprite;
            }
            float shade = inventory ? model.shades()[i] : 1;
            if (shade != previousShade) {
                tessellator.setColorOpaque_F(shade, shade, shade);
                previousShade = shade;
            }
            if (!inventory) {
                int normal = quad.getComputedFaceNormal();
                tessellator.setNormal(NormI8.unpackX(normal), NormI8.unpackY(normal), NormI8.unpackZ(normal));
            }
            for (int vertex = 0; vertex < 4; vertex++) {
                tessellator.addVertexWithUV(
                    quad.getX(vertex),
                    quad.getY(vertex),
                    quad.getZ(vertex),
                    quad.getTexU(vertex),
                    quad.getTexV(vertex));
            }
        }
        tessellator.draw();
        return skippedEmissive;
    }

    private static Position position(ItemRenderType type) {
        return switch (type) {
            case INVENTORY -> Position.GUI;
            case EQUIPPED -> Position.THIRDPERSON_RIGHTHAND;
            case EQUIPPED_FIRST_PERSON -> Position.FIRSTPERSON_RIGHTHAND;
            case ENTITY -> RenderItem.renderInFrame ? Position.FIXED : Position.GROUND;
            default -> Position.FIXED;
        };
    }

    private void applyFrame(ItemRenderType type) {
        switch (type) {
            case INVENTORY -> {
                GL11.glTranslatef(8, 8, 0);
                GL11.glScalef(16, -16, 16);
            }
            // Forge scales a dropped block item by 0.25 and a plain item by 0.5 before calling the renderer.
            case ENTITY -> GL11.glScalef(entityScale, entityScale, entityScale);
            case EQUIPPED_FIRST_PERSON -> {
                // Cancel Forge's block offset and Minecraft's legacy item scale and resting yaw.
                GL11.glTranslatef(0.5F, 0.5F, 0.5F);
                GL11.glScalef(1 / 0.4F, 1 / 0.4F, 1 / 0.4F);
                GL11.glRotatef(-45, 0, 1, 0);
            }
            case EQUIPPED -> {
                GL11.glTranslatef(0.5F, 0.5F, 0.5F);
                GL11.glScalef(-1 / 0.375F, -1 / 0.375F, 1 / 0.375F);
                GL11.glRotatef(-45, 0, 1, 0);
                GL11.glRotatef(-20, 1, 0, 0);
                GL11.glTranslatef(0, 0, 4 / 16.0F);
                GL11.glRotatef(-90, 1, 0, 0);
                GL11.glRotatef(180, 0, 1, 0);
            }
            default -> {}
        }
    }
}
