package com.science.gtnl.common.render.item;

import static com.science.gtnl.ScienceNotLeisure.RESOURCE_ROOT_ID;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.IItemRenderer;

import org.lwjgl.opengl.GL11;

import com.science.gtnl.common.render.model.PackedTriangleModel;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ItemTwilightSwordRender implements IItemRenderer {

    private static final ResourceLocation TEXTURE = new ResourceLocation(RESOURCE_ROOT_ID, "models/twilight_sword.png");
    private final PackedTriangleModel swordModel = new PackedTriangleModel(RESOURCE_ROOT_ID, "models/twilight_sword");

    @Override
    public boolean handleRenderType(ItemStack item, ItemRenderType type) {
        return true;
    }

    @Override
    public boolean shouldUseRenderHelper(ItemRenderType type, ItemStack item, IItemRenderer.ItemRendererHelper helper) {
        return false;
    }

    @Override
    public void renderItem(ItemRenderType type, ItemStack item, Object... data) {
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_LIGHTING_BIT);
        try {
            GL11.glEnable(GL11.GL_LIGHTING);
            transform(type);
            Minecraft.getMinecraft().renderEngine.bindTexture(TEXTURE);
            swordModel.render();
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }

    private static void transform(ItemRenderType type) {
        switch (type) {
            case EQUIPPED:
                GL11.glScalef(10f, 10f, 10f);
                GL11.glRotatef(-90, 0f, 1f, 0f);
                GL11.glRotatef(90, 1f, 0f, 0f);
                break;
            case EQUIPPED_FIRST_PERSON:
                GL11.glScalef(2f, 2f, 2f);
                GL11.glTranslatef(0.3f, -0.1f, 0.3f);
                GL11.glRotatef(-90, 0f, 1f, 0f);
                break;
            case ENTITY:
                GL11.glScalef(20f, 20f, 20f);
                GL11.glTranslatef(0f, -0.5f, 0f);
                break;
            case INVENTORY:
                GL11.glScalef(10f, 10f, 10f);
                GL11.glTranslatef(0.5f, 1f, 1.5f);
                GL11.glRotatef(180, 1f, 0f, 0f);
                GL11.glRotatef(-60, 0f, 0f, 1f);
                GL11.glRotatef(45, 0f, 1f, 0f);
                break;
            default:
                break;
        }
    }
}
