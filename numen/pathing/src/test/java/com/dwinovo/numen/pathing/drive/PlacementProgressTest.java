package com.dwinovo.numen.pathing.drive;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlacementProgressTest {
    @Test void repeatedPlacementWithoutDisplacementStops() {
        var progress = new PlacementProgress();
        for (int i = 0; i < 7; i++) assertFalse(progress.observe(new Vec3(i % 2 * .1, 64, 0), true));
        assertTrue(progress.observe(new Vec3(0, 64, 0), true));
    }
    @Test void bridgingAndVerticalPillarsCountAsProgressEvenAwayFromGoal() {
        for (boolean vertical : new boolean[]{true, false}) {
            var progress = new PlacementProgress();
            for (int i = 0; i < 40; i++)
                assertFalse(progress.observe(vertical ? new Vec3(0, 64 + i, 0) : new Vec3(i, 64, 0), true));
        }
    }
}
