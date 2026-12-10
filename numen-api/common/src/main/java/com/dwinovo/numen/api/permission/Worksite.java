package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.permission.Verb;
import com.dwinovo.numen.permission.Verdict;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 服主指定的移山承诺。不可变快照同时交给寻路与实际落点;模型无权扩大它。 */
public record Worksite(String id, String dimension, int firstLayer, int lastLayer, int layer,
                       Map<Integer, List<ExcavationSpan>> rows, Set<String> terrain, Set<Long> protectedColumns) {
    public record ExcavationSpan(int min, int max) {}
    public record ExcavationRow(int z, List<ExcavationSpan> spans) {}
    public record ExcavationStatus(boolean active, String dimension, int layer, int lastLayer, boolean finished,
                         List<ExcavationRow> rows, String message) {}

    public record ExcavationBatch(int layer, int next, boolean complete, List<BlockPos> blocks) {}

    public Worksite {
        Map<Integer, List<ExcavationSpan>> copy = new HashMap<>();
        rows.forEach((z, spans) -> copy.put(z, List.copyOf(spans)));
        rows = Map.copyOf(copy);
        terrain = Set.copyOf(terrain);
        protectedColumns = Set.copyOf(protectedColumns);
    }

    public static Worksite parse(JsonObject root) {
        String id = root.get("id").getAsString();
        String dimension = root.get("dimension").getAsString();
        net.minecraft.resources.Identifier.parse(dimension);
        int first = root.get("first_layer").getAsInt(), last = root.get("last_layer").getAsInt();
        if (id.isBlank() || first < last || first > 319 || last < -64) throw new IllegalArgumentException("invalid worksite layers/id");
        Map<Integer, List<ExcavationSpan>> rows = new HashMap<>();
        int cells = 0;
        for (var value : root.getAsJsonArray("rows")) {
            var row = value.getAsJsonArray();
            int z = row.get(0).getAsInt();
            List<ExcavationSpan> spans = new ArrayList<>();
            long previous = Long.MIN_VALUE;
            for (var interval : row.get(1).getAsJsonArray()) {
                var pair = interval.getAsJsonArray();
                int min = pair.get(0).getAsInt(), max = pair.get(1).getAsInt();
                if (Math.abs((long) min) > 30000000 || Math.abs((long) max) > 30000000 || Math.abs((long) z) > 30000000 || min > max || min <= previous || (long) max - min > 1024) throw new IllegalArgumentException("invalid worksite row");
                previous = max;
                cells = Math.addExact(cells, max - min + 1);
                spans.add(new ExcavationSpan(min, max));
            }
            if (rows.put(z, spans) != null) throw new IllegalArgumentException("duplicate worksite row");
        }
        if (cells == 0 || cells > 262144) throw new IllegalArgumentException("invalid worksite area");
        Set<String> terrain = new HashSet<>();
        root.getAsJsonArray("terrain").forEach(n -> terrain.add(n.getAsString()));
        if (terrain.isEmpty()) throw new IllegalArgumentException("empty worksite terrain");
        Set<Long> protectedColumns = new HashSet<>();
        root.getAsJsonArray("protected_columns").forEach(value -> {
            var pair = value.getAsJsonArray();
            protectedColumns.add(column(pair.get(0).getAsInt(), pair.get(1).getAsInt()));
        });
        return new Worksite(id, dimension, first, last, first, rows, terrain, protectedColumns);
    }

    public Worksite atLayer(int y) {
        if (y < lastLayer - 1 || y > firstLayer) throw new IllegalArgumentException("invalid worksite progress");
        return new Worksite(id, dimension, firstLayer, lastLayer, y, rows, terrain, protectedColumns);
    }

    public static long column(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }

    public boolean contains(BlockPos pos) {
        for (ExcavationSpan span : rows.getOrDefault(pos.getZ(), List.of()))
            if (pos.getX() >= span.min() && pos.getX() <= span.max()) return true;
        return false;
    }

    public boolean editable(BlockPos pos, BlockState state) {
        return contains(pos) && !protectedColumns.contains(column(pos.getX(), pos.getZ()))
                && terrain.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())
                && !state.hasBlockEntity() && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES);
    }

    /** null 表示这份承诺不反对,仍需走普通权限规则;不是越过普通规则的 allow。 */
    public Verdict judge(Action action, String actualDimension, boolean scaffold) {
        if (action.kind() == Verb.COMMAND) return Verdict.deny("worksite: game commands cannot bypass the excavation contract");
        if (action.kind() != Verb.BREAK && action.kind() != Verb.PLACE) return null;
        BlockPos p = action.pos();
        if (!dimension.equals(actualDimension) || p == null || !contains(p)) return Verdict.deny("worksite: outside the approved coast/obsidian boundary");
        if (p.getY() < lastLayer) return Verdict.deny("worksite: retain the ground at Y=" + (lastLayer - 1));
        if (protectedColumns.contains(column(p.getX(), p.getZ()))) return Verdict.deny("worksite: protected base/support column");
        if (action.kind() == Verb.BREAK) {
            if (!editable(p, action.state()) && !scaffold) return Verdict.deny("worksite: protected tree, structure or non-terrain block");
            if (p.getY() < layer && !scaffold) return Verdict.deny("worksite: shared layer Y=" + layer + " must finish first; use numen.work.site({advance=true}) to verify");
        } else if (action.state().hasBlockEntity() || action.state().is(BlockTags.LOGS) || action.state().is(BlockTags.LEAVES)) {
            return Verdict.deny("worksite: do not replace trees or functional blocks");
        }
        return null;
    }

    /** 只返回当前层实际剩余的地形;每页至多读取512格,不会为了空地创建行走目标。 */
    public ExcavationBatch batch(net.minecraft.world.level.BlockGetter view,
                                 java.util.function.Predicate<BlockPos> loaded, int part, int parts, int cursor) {
        if (parts < 1 || parts > 3 || part < 1 || part > parts || cursor < 0)
            throw new IllegalArgumentException("part must be 1..parts, parts 1..3, cursor nonnegative");
        int total = rows.values().stream().flatMap(List::stream).mapToInt(p -> p.max() - p.min() + 1).sum();
        int start = (int) ((long) total * (part - 1) / parts), end = (int) ((long) total * part / parts);
        int offset = start + Math.min(cursor, end - start), walked = 0, next = offset;
        List<BlockPos> blocks = new ArrayList<>();
        outer: for (ExcavationRow row : status("").rows()) {
            for (ExcavationSpan span : row.spans()) {
                for (int x = span.min(); x <= span.max(); x++, walked++) {
                    if (walked < offset) continue;
                    if (walked >= end || next - offset >= 512 || blocks.size() >= 32) break outer;
                    BlockPos p = new BlockPos(x, layer, row.z());
                    if (!loaded.test(p)) throw new IllegalArgumentException("worksite: target chunk unloaded; do not infer an empty sector");
                    if (layer >= lastLayer && editable(p, view.getBlockState(p))) blocks.add(p);
                    next = walked + 1;
                }
            }
        }
        return new ExcavationBatch(layer, next - start, next >= end, List.copyOf(blocks));
    }

    /** 临时路面只能高出真实地形两格;已有垫块不再充当无限向上/向外搭路的支撑。 */
    public boolean lowScaffold(BlockPos p, net.minecraft.world.level.BlockGetter view, PlacedBlocks placed) {
        for (int dy = 1; dy <= 2; dy++) {
            BlockPos below = p.below(dy);
            BlockState state = view.getBlockState(below);
            PlacedBlocks.Placer by = placed == null ? null : placed.placerIn(view, below);
            if ((by == null || by.way() != PlacedBlocks.Way.PATH)
                    && terrain.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())
                    && !state.getCollisionShape(view, below).isEmpty()) return true;
        }
        return false;
    }

    /** 只在真实动手前看主手;规划期尚未自动换工具,不能拿旧主手误判。 */
    public Verdict tool(Action action, ItemStack held) {
        if (action.kind() != Verb.BREAK || action.state() == null) return null;
        BlockState state = action.state();
        if ((state.is(BlockTags.MINEABLE_WITH_PICKAXE) && !held.is(ItemTags.PICKAXES))
                || (state.is(BlockTags.MINEABLE_WITH_SHOVEL) && !held.is(ItemTags.SHOVELS))
                || (state.requiresCorrectToolForDrops() && !held.isCorrectToolForDrops(state))) {
            return Verdict.deny("worksite: equip a usable pickaxe for stone/ore or shovel for soil; resupply before continuing");
        }
        return null;
    }

    public ExcavationStatus status(String message) {
        return new ExcavationStatus(true, dimension, layer, lastLayer, layer < lastLayer,
                rows.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(e -> new ExcavationRow(e.getKey(), e.getValue())).toList(), message);
    }
}
