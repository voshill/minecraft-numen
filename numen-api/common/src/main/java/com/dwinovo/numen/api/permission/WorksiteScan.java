package com.dwinovo.numen.api.permission;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** 按固定读预算核查整层和上方,不加载区块,不在一次游戏刻里扫描整座山。 */
public final class WorksiteScan {
    private final Worksite site;
    private final List<BlockPos> columns;
    private int cursor;
    private int y = Integer.MIN_VALUE;
    private boolean done;
    private String problem = "";
    private int remaining;
    private BlockPos first;

    public WorksiteScan(Worksite site) {
        this.site = site;
        var cells = new java.util.ArrayList<BlockPos>();
        site.rows().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(e -> {
            for (Worksite.ExcavationSpan span : e.getValue()) for (int x = span.min(); x <= span.max(); x++) {
                var pos = new BlockPos(x, site.layer(), e.getKey());
                if (!site.protectedColumns().contains(Worksite.column(x, e.getKey()))) cells.add(pos);
            }
        });
        columns = List.copyOf(cells);
    }

    public void step(BlockGetter view, Predicate<BlockPos> loaded, ToIntFunction<BlockPos> top, int budget) {
        if (done) return;
        for (int read = 0; read < budget && cursor < columns.size(); read++) {
            BlockPos column = columns.get(cursor);
            if (!loaded.test(column)) { problem = "unloaded column " + column.toShortString() + "; visit it before verification"; done = true; return; }
            if (y == Integer.MIN_VALUE) y = Math.max(site.layer(), top.applyAsInt(column));
            BlockPos pos = column.atY(y);
            if (site.editable(pos, view.getBlockState(pos))) {
                remaining++;
                if (first == null) first = pos;
            }
            if (--y < site.layer()) { cursor++; y = Integer.MIN_VALUE; }
        }
        if (cursor == columns.size()) {
            done = true;
            if (remaining > 0) problem = "verified scan: " + remaining + " remaining terrain blocks; first at " + first.toShortString();
        }
    }

    public boolean done() { return done; }
    public String problem() { return problem; }
}
