package com.science.gtnl.common.render.tile;

import net.minecraft.util.MathHelper;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.structurelib.alignment.enumerable.Rotation;
import com.science.gtnl.common.machine.multiblock.structuralReconstructionPlan.KuangBiaoOneGiantNuclearFusionReactor;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class KuangBiaoOneGiantNuclearFusionReactorRenderer {

    private static final ReactorRing OUTER_RING = new ReactorRing(7.8f, 1.2f);
    private static final ReactorRing INNER_RING = new ReactorRing(7.8f, 1f);

    public static void renderTileEntityAt(KuangBiaoOneGiantNuclearFusionReactor machine, double x, double y, double z,
        float partialTicks) {
        ForgeDirection back = machine.getExtendedFacing()
            .getRelativeBackInWorld();
        ForgeDirection up = machine.getExtendedFacing()
            .getRelativeUpInWorld();
        Rotation rot = machine.getExtendedFacing()
            .getRotation();

        int xOffset = 19 * back.offsetX + 6 * up.offsetX;
        int yOffset = 19 * back.offsetY + 6 * up.offsetY;
        int zOffset = 19 * back.offsetZ + 6 * up.offsetZ;

        GL11.glPushMatrix();

        GL11.glTranslated(x + 0.5 + xOffset, y + 0.5 + yOffset, z + 0.5 + zOffset);

        applyFacingRotation(back, rot);

        float rotationTick = machine.prevRotation
            + MathHelper.wrapAngleTo180_float(machine.rotation - machine.prevRotation) * partialTicks;
        GL11.glRotatef(rotationTick, -0.05f, 1f, 0f);
        OUTER_RING.render();

        GL11.glRotatef(2 * rotationTick, 0f, -1f, 0f);
        INNER_RING.render();

        renderLightBeams(8, 9.5f, 2f, 0.3f, rotationTick);
        renderLightBeams(6, 6.5f, 1.5f, 0.1f, -rotationTick);

        GL11.glPopMatrix();
    }

    /** Align local +Z with the back of the machine, then rotate around that axis. */
    public static void applyFacingRotation(ForgeDirection back, Rotation rot) {
        switch (back) {
            case SOUTH:
                break; // +Z -> +Z
            case NORTH:
                GL11.glRotatef(180f, 0f, 1f, 0f);
                break; // +Z -> -Z
            case EAST:
                GL11.glRotatef(90f, 0f, 1f, 0f);
                break; // +Z -> +X
            case WEST:
                GL11.glRotatef(-90f, 0f, 1f, 0f);
                break; // +Z -> -X
            case UP:
                GL11.glRotatef(-90f, 1f, 0f, 0f);
                break; // +Z -> +Y
            case DOWN:
                GL11.glRotatef(90f, 1f, 0f, 0f);
                break; // +Z -> -Y
            default:
                break;
        }

        switch (rot) {
            case NORMAL:
                break;
            case CLOCKWISE:
                GL11.glRotatef(90f, 0f, 0f, 1f);
                break;
            case COUNTER_CLOCKWISE:
                GL11.glRotatef(-90f, 0f, 0f, 1f);
                break;
            case UPSIDE_DOWN:
                GL11.glRotatef(180f, 0f, 0f, 1f);
                break;
        }
    }

    public static void renderLightBeams(int beamCount, float innerRadius, float beamHeight, float beamThickness,
        float rotationTick) {
        GL11.glPushMatrix();

        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL11.glColor4f(1f, 1f, 1f, 0.8f);

        double rotation = Math.toRadians(rotationTick * 10);
        for (int i = 0; i < beamCount; i++) {
            double angle = 2 * Math.PI * i / beamCount + rotation;
            double x = innerRadius * Math.cos(angle);
            double z = innerRadius * Math.sin(angle);

            GL11.glPushMatrix();
            GL11.glTranslated(x, 0, z);
            GL11.glScaled(beamThickness, beamHeight, beamThickness);
            drawUnitCube();
            GL11.glPopMatrix();
        }

        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_TEXTURE_2D);

        GL11.glPopMatrix();
    }

    public static void drawUnitCube() {
        GL11.glBegin(GL11.GL_QUADS);

        GL11.glVertex3d(-0.5, 0.5, -0.5);
        GL11.glVertex3d(0.5, 0.5, -0.5);
        GL11.glVertex3d(0.5, 0.5, 0.5);
        GL11.glVertex3d(-0.5, 0.5, 0.5);

        GL11.glVertex3d(-0.5, -0.5, -0.5);
        GL11.glVertex3d(0.5, -0.5, -0.5);
        GL11.glVertex3d(0.5, -0.5, 0.5);
        GL11.glVertex3d(-0.5, -0.5, 0.5);

        GL11.glVertex3d(-0.5, -0.5, 0.5);
        GL11.glVertex3d(0.5, -0.5, 0.5);
        GL11.glVertex3d(0.5, 0.5, 0.5);
        GL11.glVertex3d(-0.5, 0.5, 0.5);

        GL11.glVertex3d(-0.5, -0.5, -0.5);
        GL11.glVertex3d(0.5, -0.5, -0.5);
        GL11.glVertex3d(0.5, 0.5, -0.5);
        GL11.glVertex3d(-0.5, 0.5, -0.5);

        GL11.glVertex3d(-0.5, -0.5, -0.5);
        GL11.glVertex3d(-0.5, -0.5, 0.5);
        GL11.glVertex3d(-0.5, 0.5, 0.5);
        GL11.glVertex3d(-0.5, 0.5, -0.5);

        GL11.glVertex3d(0.5, -0.5, -0.5);
        GL11.glVertex3d(0.5, -0.5, 0.5);
        GL11.glVertex3d(0.5, 0.5, 0.5);
        GL11.glVertex3d(0.5, 0.5, -0.5);

        GL11.glEnd();
    }

    public static void renderRing(double x, double y, double z, float partialTicks, float radius, float tubeRadius,
        int segments, int sides) {
        ReactorRing.draw(radius, tubeRadius, segments, sides);
    }
}
