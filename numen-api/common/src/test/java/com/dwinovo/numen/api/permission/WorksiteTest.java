package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.api.FakeWorld;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.store.Io;
import com.dwinovo.numen.permission.Mode;
import com.dwinovo.numen.permission.RuleSet;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

@Tag("mc")
class WorksiteTest {
    @BeforeAll static void boot() { assertTrue(FakeWorld.boot()); }
    @org.junit.jupiter.api.BeforeEach void tags() {
        ((net.minecraft.core.MappedRegistry<net.minecraft.world.level.block.Block>) net.minecraft.core.registries.BuiltInRegistries.BLOCK)
                .prepareTagReload(new net.minecraft.tags.TagLoader.LoadResult<>(net.minecraft.core.registries.Registries.BLOCK,
                        Map.of(net.minecraft.tags.BlockTags.MINEABLE_WITH_PICKAXE, List.of(net.minecraft.core.registries.BuiltInRegistries.BLOCK.wrapAsHolder(Blocks.STONE)))))
                .apply();
        ((net.minecraft.core.MappedRegistry<net.minecraft.world.item.Item>) net.minecraft.core.registries.BuiltInRegistries.ITEM)
                .prepareTagReload(new net.minecraft.tags.TagLoader.LoadResult<>(net.minecraft.core.registries.Registries.ITEM,
                        Map.of(net.minecraft.tags.ItemTags.PICKAXES, List.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.wrapAsHolder(Items.DIAMOND_PICKAXE)))))
                .apply();
    }
    @org.junit.jupiter.api.AfterEach void clearTags() {
        ((net.minecraft.core.MappedRegistry<net.minecraft.world.level.block.Block>) net.minecraft.core.registries.BuiltInRegistries.BLOCK)
                .prepareTagReload(new net.minecraft.tags.TagLoader.LoadResult<>(net.minecraft.core.registries.Registries.BLOCK, Map.of())).apply();
        ((net.minecraft.core.MappedRegistry<net.minecraft.world.item.Item>) net.minecraft.core.registries.BuiltInRegistries.ITEM)
                .prepareTagReload(new net.minecraft.tags.TagLoader.LoadResult<>(net.minecraft.core.registries.Registries.ITEM, Map.of())).apply();
    }
    private static Worksite site() {
        return new Worksite("mountain", "minecraft:overworld", 70, 63, 70,
                Map.of(1, List.of(new Worksite.ExcavationSpan(1, 3), new Worksite.ExcavationSpan(7, 8))),
                Set.of("minecraft:stone", "minecraft:dirt", "minecraft:oak_log", "minecraft:chest"),
                Set.of(Worksite.column(3, 1)));
    }
    private static Action dig(int x, int y) { return Action.breakBlock(new BlockPos(x, y, 1), Blocks.STONE.defaultBlockState()); }

    @Test void concaveGapsLayerFloorAndDimensionAreEnforced() {
        Worksite s = site();
        assertNull(s.judge(dig(1,70), s.dimension(), false));
        assertNotNull(s.judge(dig(5,70), s.dimension(), false));
        assertNotNull(s.judge(dig(1,70), "minecraft:the_nether", false));
        assertNotNull(s.judge(dig(1,69), s.dimension(), false));
        assertNotNull(s.judge(dig(1,62), s.dimension(), true));
        assertNull(s.judge(dig(1,69), s.dimension(), true), "only recorded team scaffold may be cleaned below current layer");
        assertNotNull(s.judge(dig(3,70), s.dimension(), true), "supports stay protected even if scaffold flag is set");
        assertNotNull(s.judge(Action.place(new BlockPos(5,70,1), Blocks.AIR.defaultBlockState(), Items.DIRT), s.dimension(), false));
        assertFalse(s.editable(new BlockPos(1,70,1), Blocks.CHEST.defaultBlockState()));
    }

    @Test void bypassCannotBypassWorksiteAndNoContractKeepsExistingRules() {
        FakeWorld world = new FakeWorld();
        var policy = Layers.policy(Mode.BYPASS, List.of(), RuleSet.EMPTY, RuleSet.EMPTY);
        var gate = new Gate(Actor.NOBODY, policy, new PlacedBlocks(), Structures.NONE, false, List.of(), Hits.NONE,
                site(), "minecraft:overworld", "");
        assertFalse(gate.judge(dig(5,70), world).allowed());
        assertFalse(gate.judge(dig(1,69), world).allowed());
        assertTrue(gate.judge(dig(1,70), world).allowed());
        var unrestricted = new Gate(Actor.NOBODY, policy, new PlacedBlocks(), Structures.NONE, false, List.of(), Hits.NONE);
        assertTrue(unrestricted.judge(dig(5,60), world).allowed());
        var locked = new Gate(Actor.NOBODY, policy, new PlacedBlocks(), Structures.NONE, false, List.of(), Hits.NONE,
                null, "minecraft:overworld", "broken config");
        assertFalse(locked.judge(dig(1,70), world).allowed());
    }

    @Test void verificationFindsMissedBlocksAboveAndDoesNotAdvanceThroughUnloadedColumns() {
        FakeWorld world = new FakeWorld();
        world.set(new BlockPos(7,72,1), Blocks.STONE.defaultBlockState());
        WorksiteScan scan = new WorksiteScan(site());
        scan.step(world, p -> true, p -> 72, 100);
        assertTrue(scan.done());
        assertTrue(scan.problem().contains("7, 72, 1"));
        assertTrue(scan.problem().contains("1 remaining terrain blocks"));
        WorksiteScan unloaded = new WorksiteScan(site());
        unloaded.step(world, p -> p.getX() != 2, p -> 72, 100);
        assertTrue(unloaded.problem().contains("unloaded"));
        world.set(new BlockPos(7,72,1), Blocks.AIR.defaultBlockState());
        world.set(new BlockPos(3,72,1), Blocks.STONE.defaultBlockState());
        WorksiteScan clear = new WorksiteScan(site());
        clear.step(world, p -> true, p -> 72, 1);
        assertFalse(clear.done(), "budget must bound work per tick");
        clear.step(world, p -> true, p -> 72, 100);
        assertTrue(clear.done());
        assertEquals("", clear.problem(), "protected support is excluded from excavation");
    }

    @Test void wrongToolForRequiredDropsIsRefused() {
        assertNotNull(site().tool(dig(1,70), ItemStack.EMPTY));
        assertNull(site().tool(dig(1,70), new ItemStack(Items.DIAMOND_PICKAXE)));
    }

    @Test void malformedReloadFailsClosedAndRepairRecovers(@TempDir Path dir) throws Exception {
        WorksiteStore store = new WorksiteStore(new Home(dir, Io.direct(e -> { throw e; })));
        store.reload();
        assertNull(store.snapshot());
        assertEquals("", store.problem());
        Files.writeString(dir.resolve(WorksiteStore.FILE), "oops");
        store.reload();
        assertFalse(store.problem().isEmpty());
        Files.writeString(dir.resolve(WorksiteStore.FILE), config());
        store.reload();
        assertEquals("", store.problem());
        assertEquals(70, store.snapshot().layer());
        assertTrue(store.runtime().contains("retain Y=62"));
    }

    @Test void rejectsOverlappingRowsAndPreservesMultipleIntervals() {
        Worksite s = Worksite.parse(JsonParser.parseString(config()).getAsJsonObject());
        assertFalse(s.contains(new BlockPos(5,70,1)));
        assertThrows(IllegalArgumentException.class, () -> Worksite.parse(JsonParser.parseString(
                config().replace("[7,8]", "[2,8]")).getAsJsonObject()));
        assertEquals(62, s.atLayer(62).layer());
        assertThrows(IllegalArgumentException.class, () -> s.atLayer(61));
    }

    @Test void progressSurvivesReloadButChangedContractResetsIt(@TempDir Path dir) throws Exception {
        var root = JsonParser.parseString(config()).getAsJsonObject();
        Files.writeString(dir.resolve(WorksiteStore.FILE), root.toString());
        var progress = new com.google.gson.JsonObject();
        progress.add("contract", root.deepCopy());
        progress.addProperty("layer", 65);
        Files.writeString(dir.resolve("worksite-progress.json"), progress.toString());
        WorksiteStore store = new WorksiteStore(new Home(dir, Io.direct(e -> { throw e; })));
        store.reload();
        assertEquals(65, store.snapshot().layer());
        root.addProperty("id", "new mountain");
        Files.writeString(dir.resolve(WorksiteStore.FILE), root.toString());
        store.reload();
        assertEquals(70, store.snapshot().layer());
    }

    @Test void actualTargetPagesSkipAirSupportsAndOtherShares() {
        FakeWorld world = new FakeWorld();
        world.set(new BlockPos(1,70,1), Blocks.STONE.defaultBlockState());
        world.set(new BlockPos(3,70,1), Blocks.STONE.defaultBlockState());
        world.set(new BlockPos(7,70,1), Blocks.DIRT.defaultBlockState());
        var a = site().batch(world, p -> true, 1, 2, 0);
        var b = site().batch(world, p -> true, 2, 2, 0);
        assertEquals(List.of(new BlockPos(1,70,1)), a.blocks());
        assertEquals(List.of(new BlockPos(7,70,1)), b.blocks());
        assertTrue(a.complete() && b.complete());
        assertTrue(site().batch(world, p -> true, 1, 2, a.next()).blocks().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> site().batch(world, p -> false, 1, 2, 0));
        Map<Integer,List<Worksite.ExcavationSpan>> rows = Map.of(1,List.of(new Worksite.ExcavationSpan(1,700)));
        var large = new Worksite("page",site().dimension(),70,63,70,rows,Set.of("minecraft:stone"),Set.of());
        var empty = large.batch(world, p -> true, 1, 1, 0);
        assertEquals(512, empty.next());
        assertFalse(empty.complete());
        assertTrue(large.batch(world,p -> true,1,1,512).complete());
    }

    @Test void worksiteCannotBuildAnElevatedRoadOrExtendItWithItsOwnScaffolds() {
        FakeWorld world = new FakeWorld();
        BlockPos floor = new BlockPos(1,67,1);
        world.set(floor,Blocks.STONE.defaultBlockState());
        var placed = new PlacedBlocks();
        assertTrue(site().lowScaffold(floor.above(),world,placed));
        assertTrue(site().lowScaffold(floor.above(2),world,placed));
        assertFalse(site().lowScaffold(floor.above(3),world,placed));
        BlockPos scaffold = floor.above(2);
        world.set(scaffold,Blocks.DIRT.defaultBlockState());
        placed.record(scaffold,new PlacedBlocks.Placer(java.util.UUID.randomUUID(),"bot",null,PlacedBlocks.Way.PATH));
        assertFalse(site().lowScaffold(scaffold.above(),world,placed));
        var gate = new Gate(Actor.NOBODY,Layers.policy(Mode.BYPASS,List.of(),RuleSet.EMPTY,RuleSet.EMPTY),placed,
                Structures.NONE,false,List.of(),Hits.NONE,site(),site().dimension(),"");
        assertFalse(gate.judge(Action.place(scaffold.above(),Blocks.AIR.defaultBlockState(),Items.DIRT),world).allowed());
        assertTrue(gate.judge(Action.useBlock(new BlockPos(3,70,1),Blocks.CHEST.defaultBlockState()),world).allowed());
        assertTrue(gate.judge(Action.take(new BlockPos(3,70,1),Blocks.CHEST.defaultBlockState(),Items.COPPER_INGOT),world).allowed());
    }

    private static String config() {
        return "{\"id\":\"mountain\",\"dimension\":\"minecraft:overworld\",\"first_layer\":70,\"last_layer\":63,"
                + "\"rows\":[[1,[[1,3],[7,8]]]],\"terrain\":[\"minecraft:stone\",\"minecraft:dirt\"],\"protected_columns\":[[3,1]]}";
    }
}
