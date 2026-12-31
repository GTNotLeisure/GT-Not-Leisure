package com.science.gtnl.common.packet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import gregtech.api.structure.error.PositionedStructureError;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.structure.error.TranslatableText;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class ProjectorUnformedPacketTest {

    private static ProjectorUnformedPacket sent(List<StructureError> errors) {
        ByteBuf buffer = Unpooled.buffer();
        new ProjectorUnformedPacket(1000, 3, errors).write(buffer);
        ProjectorUnformedPacket received = new ProjectorUnformedPacket();
        received.read(buffer);
        assertEquals(0, buffer.readableBytes(), "everything written is read");
        return received;
    }

    @Test
    public void keepsReasons() {
        List<StructureError> errors = List.of(
            StructureErrors.of("nanite"),
            StructureErrors.of("chip", TranslatableText.literal("name")),
            new PositionedStructureError(1, 2, 3, List.of("tile.water.name")),
            StructureErrorRegistry.UNKNOWN_STRUCTURE_ERROR);
        assertEquals(errors, sent(errors).errors(), "each kind of reason arrives as it was");
    }

    @Test
    public void longList() {
        List<StructureError> errors = new ArrayList<>();
        for (int i = 0; i < 300; i++) errors.add(new PositionedStructureError(i, 0, 0));
        ProjectorUnformedPacket received = sent(errors);
        assertEquals(errors.subList(0, ProjectorUnformedPacket.SHOWN), received.errors(), "only the first are sent");
        assertEquals(300, received.total(), "with the number of all");
    }
}
