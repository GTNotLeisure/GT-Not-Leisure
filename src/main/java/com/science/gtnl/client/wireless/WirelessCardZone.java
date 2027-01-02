package com.science.gtnl.client.wireless;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardZone {

    public WirelessCardHit hit;
    public WirelessCardPlace place;
    public Object subject;
    public int x, y, right, bottom;

    public void set(WirelessCardHit hit, WirelessCardPlace place, Object subject, int x, int y, int right, int bottom) {
        this.hit = hit;
        this.place = place;
        this.subject = subject;
        this.x = x;
        this.y = y;
        this.right = right;
        this.bottom = bottom;
    }

    public boolean contains(int mouseX, int mouseY) {
        return mouseX >= x && mouseX < right && mouseY >= y && mouseY < bottom;
    }

    public WirelessCardGroup group() {
        return subject instanceof WirelessCardPart part ? part.group : (WirelessCardGroup) subject;
    }
}
