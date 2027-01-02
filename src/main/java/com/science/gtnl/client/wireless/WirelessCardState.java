package com.science.gtnl.client.wireless;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import it.unimi.dsi.fastutil.objects.Object2BooleanOpenHashMap;

@SideOnly(Side.CLIENT)
public class WirelessCardState {

    public static final String FAVORITES = "favorites";

    public String query = "";
    public Integer dimension;
    public WirelessCardStatus filter;
    public String kind = "", machine = "", favorite = "", selected = "";
    public WirelessCardPlace from = WirelessCardPlace.KIND;
    public int page, scroll, matesScroll;
    private final Object2BooleanOpenHashMap<String> folded = new Object2BooleanOpenHashMap<>();
    private long version;

    public WirelessCardState copy() {
        WirelessCardState copy = new WirelessCardState();
        copy.query = query;
        copy.dimension = dimension;
        copy.filter = filter;
        copy.kind = kind;
        copy.machine = machine;
        copy.favorite = favorite;
        copy.selected = selected;
        copy.from = from;
        copy.page = page;
        copy.scroll = scroll;
        copy.matesScroll = matesScroll;
        copy.folded.putAll(folded);
        return copy;
    }

    public long version() {
        return version;
    }

    public void touch() {
        version++;
    }

    public boolean folded(String band, boolean byDefault) {
        return folded.containsKey(band) ? folded.getBoolean(band) : byDefault;
    }

    public void fold(String band, boolean closed) {
        folded.put(band, closed);
        touch();
    }

    public boolean searching() {
        return !query.isBlank() || filter != null;
    }
}
