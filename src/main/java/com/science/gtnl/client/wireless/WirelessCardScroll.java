package com.science.gtnl.client.wireless;

import net.minecraft.client.Minecraft;

import com.cleanroommc.modularui.api.UpOrDown;
import com.science.gtnl.compat.lwjgl3ify.MouseWheelCompat;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardScroll {

    public static final int NOTCH = 36;
    private static final double EASE_MILLIS = 110;

    private int position, from, target, max;
    private long start;

    public int position() {
        return position;
    }

    public int max() {
        return max;
    }

    public void limit(int content, int visible) {
        max = Math.max(0, content - visible);
        target = clamp(target);
        from = clamp(from);
        position = clamp(position);
    }

    public void jump(int value) {
        position = from = target = clamp(value);
    }

    public void ease(int value) {
        from = position;
        target = clamp(value);
        start = Minecraft.getSystemTime();
    }

    public void wheel(UpOrDown direction, int amount) {
        int step = NOTCH * Math.max(1, Math.abs(MouseWheelCompat.normalizeTicks(amount)));
        boolean same = Integer.signum(target - position) == -direction.modifier;
        ease((same ? target : position) - direction.modifier * step);
    }

    public void advance() {
        if (position == target) return;
        double remaining = Math.max(0, 1 - (Minecraft.getSystemTime() - start) / EASE_MILLIS);
        position = target + (int) Math.round((from - target) * remaining * remaining * remaining);
    }

    private int clamp(int value) {
        return Math.max(0, Math.min(max, value));
    }
}
