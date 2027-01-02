package com.science.gtnl.client.wireless;

import java.util.Locale;

import com.science.gtnl.compat.nech.NechSearchMatcher;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class WirelessCardSearch {

    private final NechSearchMatcher matcher = new NechSearchMatcher();
    private String query = "";

    public void query(String text) {
        query = text.strip()
            .toLowerCase(Locale.ROOT);
    }

    public boolean active() {
        return !query.isEmpty();
    }

    public boolean matches(String text) {
        return text.contains(query) || matcher.contains(text, query);
    }

    public void mark(WirelessCardGroup group) {
        group.found = !active() || group.namesMatch(this);
        for (WirelessCardPart part : group.parts) {
            part.found = active() && matches(part.searchText);
            group.found |= part.found;
        }
    }
}
