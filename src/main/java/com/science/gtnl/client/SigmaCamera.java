package com.science.gtnl.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnllib.utils.Vec3d;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaBECFabryPerotResonator;
import com.science.gtnl.common.machine.multiblock.sigma.SigmaCalibration;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
@EventBusSubscriber(side = Side.CLIENT)
public class SigmaCamera {

    public enum View {

        PLAYER("player"),
        ISO("iso"),
        TOP("top"),
        FRONT("frontView"),
        SIDE("sideView");

        private final String key;

        View(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    private static View preset = View.PLAYER;
    private static EntityOtherPlayerMP camera;
    private static EntityLivingBase previous;

    public static EntityPlayer viewer() {
        return camera == null ? Minecraft.getMinecraft().thePlayer : camera;
    }

    public static View view() {
        return preset;
    }

    public static void reset() {
        preset = View.PLAYER;
        camera = null;
    }

    public static void set(View view, SigmaBECFabryPerotResonator machine) {
        reset();
        if (view == View.PLAYER || machine == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        var facing = machine.getExtendedFacing();
        Vec3d center = SigmaCalibration.origin(machine.getBaseMetaTileEntity(), facing);
        Vec3d right = Vec3d.of(facing.getRelativeRightInWorld());
        Vec3d back = Vec3d.of(facing.getRelativeBackInWorld());
        Vec3d offset = switch (view) {
            case TOP -> back.scale(-0.02)
                .add(0, 25, 0);
            case FRONT -> back.scale(-25);
            case SIDE -> right.scale(25);
            default -> right.scale(13)
                .add(0, 11, 0)
                .add(back.scale(-18));
        };
        Vec3d position = center.add(offset);
        float yaw = (float) Math.toDegrees(Math.atan2(offset.x(), -offset.z()));
        float pitch = (float) Math.toDegrees(Math.asin(offset.y() / offset.length()));
        camera = new EntityOtherPlayerMP(mc.theWorld, mc.thePlayer.getGameProfile());
        camera.setLocationAndAngles(position.x(), position.y() - camera.getEyeHeight(), position.z(), yaw, pitch);
        camera.lastTickPosX = camera.posX;
        camera.lastTickPosY = camera.posY;
        camera.lastTickPosZ = camera.posZ;
        camera.prevRotationYaw = yaw;
        camera.prevRotationPitch = pitch;
        preset = view;
    }

    @SubscribeEvent
    public static void render(TickEvent.RenderTickEvent event) {
        Minecraft client = Minecraft.getMinecraft();
        if (event.phase == TickEvent.Phase.END) {
            if (previous != null) client.renderViewEntity = previous;
            previous = null;
        } else if (camera != null) {
            if (!SigmaTrackInput.active() || client.currentScreen == null) {
                reset();
                return;
            }
            previous = client.renderViewEntity;
            client.renderViewEntity = camera;
        }
    }
}
