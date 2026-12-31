package com.science.gtnl.common.projector;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

public class ProjectorIndexTest {

    @Test
    public void numbers() {
        Random random = new Random(3);
        ProjectorIndex index = new ProjectorIndex();
        Map<Long, Integer> wanted = new HashMap<>();
        for (int i = 0; i < 50_000; i++) {
            int x = random.nextInt(400) - 200, y = random.nextInt(300) - 150, z = random.nextInt(120) - 60;
            index.put(x, y, z, i);
            wanted.put(ProjectorPlan.pack(x, y, z), i);
        }
        for (int i = 0; i < 50_000; i++) {
            int x = random.nextInt(420) - 210, y = random.nextInt(320) - 160, z = random.nextInt(140) - 70;
            assertEquals(
                wanted.getOrDefault(ProjectorPlan.pack(x, y, z), -1),
                index.get(x, y, z),
                "number at " + x + " " + y + " " + z);
        }
    }
}
