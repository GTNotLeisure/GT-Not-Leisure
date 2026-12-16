package com.science.gtnl.common.nac;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

import com.science.gtnl.common.nac.NacProviderConfig.Route;
import com.science.gtnl.config.NacChatConfig;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public class NacTerminalData extends WorldSavedData {

    private static final String NAME = "GTNL_NacPreferences";
    private NBTTagCompound terminals = new NBTTagCompound();

    public record Address(UUID id, int dimension, int x, int y, int z) {

        public static Address of(IGregTechTileEntity tile, UUID id) {
            return new Address(
                id,
                tile.getWorld().provider.dimensionId,
                tile.getXCoord(),
                tile.getYCoord(),
                tile.getZCoord());
        }

        private String position() {
            return x + ":" + y + ":" + z;
        }
    }

    public record Selection(int model, int effort, boolean nearby, boolean thinking) {

        static final Selection DEFAULT = new Selection(0, -1, false, false);
    }

    public NacTerminalData(String name) {
        super(name);
    }

    static NacTerminalData get(World world) {
        var storage = world.perWorldStorage;
        var data = (NacTerminalData) storage.loadData(NacTerminalData.class, NAME);
        if (data == null) {
            data = new NacTerminalData(NAME);
            storage.setData(NAME, data);
        }
        return data;
    }

    Selection selection(Address address, List<Route> routes) {
        NBTTagCompound settings = terminal(address).getCompoundTag("settings");
        String provider = settings.getString("provider");
        String modelId = settings.getString("model");
        int model = 0;
        for (int i = 0; i < routes.size(); i++) {
            Route route = routes.get(i);
            if (route.provider().id.equals(provider) && route.model().id.equals(modelId)) {
                model = i;
                break;
            }
        }
        List<String> efforts = routes.isEmpty() ? List.of()
            : routes.get(model)
                .model().efforts;
        int effort = efforts.isEmpty() ? -1 : Math.max(0, efforts.indexOf(settings.getString("effort")));
        return new Selection(
            model,
            effort,
            settings.hasKey("nearby") ? settings.getBoolean("nearby") : NacChatConfig.defaultNearby,
            settings.hasKey("thinking") ? settings.getBoolean("thinking") : NacChatConfig.defaultThinking);
    }

    void save(Address address, Selection choice, List<Route> routes, boolean saveRoute) {
        NBTTagCompound terminal = terminal(address);
        NBTTagCompound settings = terminal.getCompoundTag("settings");
        if (saveRoute) {
            Route route = routes.get(choice.model());
            settings.setString("provider", route.provider().id);
            settings.setString("model", route.model().id);
            if (choice.effort() >= 0) settings.setString("effort", route.model().efforts.get(choice.effort()));
            else settings.removeTag("effort");
        }
        settings.setBoolean("nearby", choice.nearby());
        settings.setBoolean("thinking", choice.thinking());
        terminal.setTag("settings", settings);
        terminals.setTag(address.position(), terminal);
        markDirty();
    }

    private NBTTagCompound terminal(Address address) {
        NBTTagCompound terminal = terminals.getCompoundTag(address.position());
        String id = address.id()
            .toString();
        if (!id.equals(terminal.getString("id"))) {
            terminal = new NBTTagCompound();
            terminal.setString("id", id);
        } else if (!terminal.hasKey("settings")) {
            // Older saves stored one preset per player. Select the lowest UUID deterministically.
            NBTTagCompound legacy = terminal;
            List<String> owners = new ArrayList<>(terminal.func_150296_c());
            owners.removeIf(
                key -> key.length() != 36 || !legacy.getCompoundTag(key)
                    .hasKey("nearby"));
            if (!owners.isEmpty()) {
                owners.sort(String::compareTo);
                terminal.setTag("settings", terminal.getCompoundTag(owners.get(0)));
                for (String owner : owners) terminal.removeTag(owner);
                markDirty();
            }
        }
        return terminal;
    }

    void remove(Address address) {
        if (address.id()
            .toString()
            .equals(
                terminals.getCompoundTag(address.position())
                    .getString("id"))) {
            terminals.removeTag(address.position());
            markDirty();
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound data) {
        terminals = data.getCompoundTag("terminals");
    }

    @Override
    public void writeToNBT(NBTTagCompound data) {
        data.setTag("terminals", terminals);
    }
}
