package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.Heightmap;

/** 服务器工作区与共享层高。配置不交给模型写;进度单独保存,不会改写管理员配置。 */
public final class WorksiteStore {
    public static final String FILE = "worksite.json";
    private final JsonDoc config;
    private final JsonDoc progress;
    private JsonObject contract;
    private volatile Worksite site;
    private volatile String problem = "";
    private WorksiteScan scan;
    private String verification = "not yet verified";

    public WorksiteStore(Home home) {
        config = new JsonDoc(home.file(FILE), JsonDoc.Format.of(1), home.io());
        progress = new JsonDoc(home.file("worksite-progress.json"), JsonDoc.Format.of(1), home.io());
    }

    public void reload() {
        scan = null;
        try {
            JsonObject root = config.read().orElse(null);
            if (root == null) { site = null; contract = null; problem = ""; return; }
            Worksite loaded = Worksite.parse(root);
            JsonObject saved = progress.read().orElse(null);
            if (saved != null && root.equals(saved.get("contract"))) loaded = loaded.atLayer(saved.get("layer").getAsInt());
            contract = root.deepCopy();
            site = loaded;
            problem = "";
            verification = "not yet verified";
        } catch (RuntimeException invalid) {
            // 写坏的承诺绝不能退化成无限制开挖,修文件后 /reload 才恢复。
            problem = "worksite: invalid configuration/progress; excavation is locked until repaired";
            Constants.LOG.error("[numen-worksite] {}: {}", config.file(), invalid.toString());
        }
    }

    public Worksite snapshot() { return site; }
    public String problem() { return problem; }

    public Worksite.ExcavationStatus status(boolean advance) {
        if (!problem.isEmpty()) return new Worksite.ExcavationStatus(true, "", 0, 0, false, java.util.List.of(), problem);
        Worksite current = site;
        if (current == null) return new Worksite.ExcavationStatus(false, "", 0, 0, false, java.util.List.of(), "no worksite configured");
        if (advance && scan == null && current.layer() >= current.lastLayer()) {
            scan = new WorksiteScan(current);
            verification = "verifying current layer and all terrain above it; query again after a few seconds";
        }
        return current.status(verification);
    }

    /** 每刻最多4096次方块读取,没有待核查请求时完全不扫描。 */
    public void tick(MinecraftServer server) {
        if (scan == null || !problem.isEmpty()) return;
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(site.dimension())));
        if (level == null) { verification = "worksite dimension unavailable"; scan = null; return; }
        scan.step(level, level::hasChunkAt, p -> level.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX(), p.getZ()), 4096);
        if (!scan.done()) return;
        verification = scan.problem();
        scan = null;
        if (!verification.isEmpty()) return;
        site = site.atLayer(site.layer() - 1);
        JsonObject saved = new JsonObject();
        saved.add("contract", contract.deepCopy());
        saved.addProperty("layer", site.layer());
        progress.write(saved);
        verification = site.layer() < site.lastLayer() ? "excavation finished; retain ground at Y=" + (site.lastLayer() - 1)
                : "verified; all bodies may now excavate shared layer Y=" + site.layer();
        Constants.LOG.info("[numen-worksite] {}", verification);
    }

    public String runtime() {
        if (!problem.isEmpty()) return "<worksite>Excavation locked: repair worksite.json.</worksite>";
        Worksite current = site;
        if (current == null) return "";
        return "<worksite>Authoritative server excavation contract overrides obsolete mountain rectangles/arrays in memories/modules. Only report a layer-wide remaining count from a completed site verification message, never from a partial batch or a requested dig count. For excavation dispatch numen.work.excavate(1,3), (2,3), (3,3) to the three bodies; it reads only actual remaining targets. A pass is bounded: if complete=false, resume that body with {cursor=result.next,layer=result.layer}; this is not a finished sector. Do not walk to raw row coordinates, do not generate your own rectangle loops, do not swallow dig failures or count a requested batch as dug. For resupply use numen.gui.container(pos), read window.slots or numen.gui.count(item); a failed/obstructed click does not prove a chest is empty. "
                + "Only approved coast/obsidian mask, shared layer Y=" + current.layer() + ", last excavation layer=" + current.lastLayer()
                + "; retain Y=" + (current.lastLayer() - 1) + ". Query numen.work.site() for exact rows; use those rows to partition "
                + "the SAME layer among ALL available bodies, never a bounding rectangle. After all bodies finish, call "
                + "numen.work.site({advance=true}), wait for verification, then query status. A remaining coordinate means finish "
                + "that layer first. Trees, base/support columns and non-terrain are protected; resupply from chests is allowed. "
                + "Use copper or better picks for stone and shovels for soil, carry 4-5 spares of each, replace broken tools. "
                + "Do not dig below your feet. Stop after excavation; replacing the ground with grass/dirt is a later task. "
                + verification.replace("<", "&lt;").replace(">", "&gt;") + "</worksite>";
    }
}
