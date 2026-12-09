package com.dwinovo.numen.pathing.search;

import com.dwinovo.numen.pathing.Fixtures;
import com.dwinovo.numen.pathing.TestWorld;
import com.dwinovo.numen.pathing.Vanilla;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TerrainRouteQualityTest {
    @BeforeAll static void boot() { Vanilla.boot(); }

    @Test void existingWalkwayCompetesWithBuildingAcrossAnOpening() {
        for (int gap : new int[] {1, 2, 3, 4, 6, 10}) {
            for (int detour : new int[] {2, 4, 6, 8, 10, 12, 16}) {
                TestWorld world = new TestWorld().floor(-2, -2, gap + 3, detour + 2, 63)
                        .fill(1, 63, -2, gap, 63, detour - 1, Blocks.AIR.defaultBlockState());
                BlockPos start = new BlockPos(0, 64, 0), end = new BlockPos(gap + 1, 64, 0);
                Search editable = new Search(world, Fixtures.withCobble(Fixtures.natural()), start,
                        Goals.at(end), 20000, Favoring.NONE);
                Search walking = new Search(world, Fixtures.withCobble(RouteSpec.defaults()), start,
                        Goals.at(end), 20000, Favoring.NONE);
                SearchResult original = AStar.run(editable, 2, () -> false);
                SearchResult chosen = AStar.run(editable, () -> false);
                SearchResult ground = AStar.run(walking, () -> false);
                assertTrue(chosen.arrived()); assertTrue(ground.arrived());
                System.out.println("route-quality gap=" + gap + " detour=" + detour
                        + " edit=" + chosen.route().alterations() + " cost=" + chosen.route().cost()
                        + " before=" + original.route().cost() + " ground=" + ground.route().cost()
                        + " nodes=" + chosen.expanded());
                assertTrue(chosen.route().cost() <= original.route().cost() + 0.01,
                        "The improvement must never replace an existing solution with a more expensive route");
                assertTrue(chosen.route().cost() <= ground.route().cost() + 0.01,
                        "An existing shorter walkway lost to terrain edits: gap=" + gap + " detour=" + detour);
            }
        }
    }
    @Test void aNecessaryBridgeIsKeptAndAllSearchWorkFitsTheBudget() {
        TestWorld world = new TestWorld().floor(-2, -2, 0, 2, 63).floor(3, -2, 5, 2, 63);
        Search input = new Search(world, Fixtures.withCobble(Fixtures.natural()), new BlockPos(0, 64, 0),
                Goals.at(new BlockPos(3, 64, 0)), 96, Favoring.NONE);
        SearchResult result = AStar.run(input, () -> false);
        assertTrue(result.arrived());
        assertTrue(result.route().alterations() > 0);
        assertTrue(result.expanded() <= input.budget(), "The improvement must share the original node budget");
    }

    @Test void anExpiredSharedClockKeepsTheValidRouteWithoutStartingAnotherSearch() {
        TestWorld world = new TestWorld().floor(-2, -2, 5, 8, 63)
                .fill(1, 63, -2, 2, 63, 5, Blocks.AIR.defaultBlockState());
        Search input = new Search(world, Fixtures.withCobble(Fixtures.natural()), new BlockPos(0, 64, 0),
                Goals.at(new BlockPos(3, 64, 0)), 20000, Favoring.NONE);
        SearchResult original = AStar.run(input, 2, () -> false);
        assertTrue(original.route().alterations() > 0);
        long limit = original.expanded();
        Search timed = input.within(new Deadline(SearchClock.counting(1, 0), (limit * 16 + 14) / 15));
        SearchResult result = AStar.run(timed, () -> false);
        assertTrue(result.arrived());
        assertEquals(original.expanded(), result.expanded());
        assertEquals(original.route().cost(), result.route().cost());
    }

    @Test void segmentedWalkwaysCompeteBeforeTerrainChangesAreExecuted() {
        int improved = 0;
        for (int gap : new int[]{2, 4, 6, 10}) {
            for (int detour : new int[]{2, 4, 6, 8}) {
                TestWorld world = new TestWorld().floor(-2, -2, 100, detour + 2, 63)
                        .fill(1, 63, -2, gap, 63, detour - 1, Blocks.AIR.defaultBlockState());
                Search input = new Search(world, Fixtures.withCobble(Fixtures.natural()), new BlockPos(0,64,0),
                        Goals.at(new BlockPos(95,64,0)), 20000, Favoring.NONE).advancing(80);
                SearchResult original = AStar.run(input, 2, () -> false);
                SearchResult chosen = AStar.run(input, () -> false);
                assertTrue(chosen.reached());
                assertTrue(chosen.expanded() <= input.budget());
                assertTrue(chosen.route().cost() <= original.route().cost() + 0.01);
                if (chosen.route().alterations() < original.route().alterations()) improved++;
            }
        }
        assertTrue(improved > 0, "At least one segmented terrain-edit detour must be replaced by an existing walkway");
    }

}
