package com.science.gtnl.common.projector;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import net.minecraft.item.Item;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import com.science.gtnl.common.projector.ProjectorLedger.Build;
import com.science.gtnl.common.projector.ProjectorLedger.Kind;

import cpw.mods.fml.common.registry.FMLControlledNamespacedRegistry;

public class ProjectorLedgerTest {

    private static final Kind STONE = new Kind(4001, 0, 1, 0, -1), WOOL = new Kind(4002, 14, 35, 14, -1),
        CONTROLLER = new Kind(4003, 21010, 900, 3, 21010), GONE = new Kind(4004, 0, 901, 0, -1);

    // The game's own registration needs the mod loader's class loader.
    @BeforeAll
    static void registerItems() throws ReflectiveOperationException {
        Method add = FMLControlledNamespacedRegistry.class
            .getDeclaredMethod("addObjectRaw", int.class, String.class, Object.class);
        add.setAccessible(true);
        for (Kind kind : new Kind[] { STONE, WOOL, CONTROLLER })
            add.invoke(Item.itemRegistry, kind.item(), "test:item" + kind.item(), new Item());
    }

    private static Map<Long, Kind> cells(Build build) {
        Map<Long, Kind> cells = new HashMap<>();
        for (int i = 0; i < build.size(); i++) cells.put(build.position(i), build.kind(i));
        return cells;
    }

    @Test
    void saveAndLoad() {
        Kind[] kinds = { STONE, WOOL, CONTROLLER };
        Build build = new Build();
        Random random = new Random(1);
        for (int i = 0; i < 5000; i++) {
            int x = -29_999_990 + random.nextInt(177), y = 1 + random.nextInt(121), z = 1_000_000 - random.nextInt(177);
            build.add(CoordinatePacker.pack(x, y, z), kinds[i % kinds.length]);
        }
        Build loaded = Build.read(build.write());
        assertEquals(build.time, loaded.time);
        assertEquals(cells(build).keySet(), cells(loaded).keySet(), "every cell keeps its place");
        assertEquals(build.size(), loaded.size());
        for (int i = 0; i < 9; i++) {
            Build single = new Build();
            single.add(build.position(i), build.kind(i));
            assertEquals(cells(single), cells(Build.read(single.write())), "every cell keeps its block");
        }
    }

    @Test
    void missingItem() {
        Build build = new Build();
        build.add(CoordinatePacker.pack(1, 2, 3), GONE);
        build.add(CoordinatePacker.pack(1, 2, 4), STONE);
        Build loaded = Build.read(build.write());
        assertEquals(Map.of(CoordinatePacker.pack(1, 2, 4), STONE), cells(loaded), "only items that still exist load");
    }
}
