package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.agent.request.BodySnapshot;
import com.dwinovo.numen.api.agent.request.Nearby;
import com.dwinovo.numen.api.agent.request.RuntimeState;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.network.payload.RequestStatePayload;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import com.dwinovo.numen.api.program.LocalPrograms;
import com.dwinovo.numen.api.program.ServerPrograms;
import com.dwinovo.numen.api.store.JsonDoc;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** 一个公共模型循环,多具独立身体。brainId沿用旧Bot的UUID和家,不重建其历史与记忆。 */
public final class PublicTeam {
    public static final int MAX_BODIES = 3;
    public static final String FINISHED = com.dwinovo.numen.api.agent.inbox.EventTypes.TEAM_JOB_FINISHED;
    public static final String ROLE = """
            <shared_brain>
            你是一个公共团队唯一的协调大脑,共用人格、对话和memory,而不是几个独立的AI。
            team_state列出每具身体的UUID、名字、状态、背包装备和任务。不同身体的位置和物品不能混用。
            用team工具的run为指定body派发Lua程序,立即得到委派回执,身体在后台执行,你可以继续安排其他身体。
            所有长任务包括协调者自己的活都优先用team run并显式用body UUID,先派齐独立身体再等待结果。
            多身体模式的普通lua也异步派给协调者身体,只立即回委派回执,stdout和实际结果稍后到team_job_finished。
            不同身体任务可同时进行,同一身体忙时沿用已有任务;只在确实换目标时先stop再换任务,不能因暂未看到进度反复重启。
            工作前先say说明分工,不要只在思考中计划。已有后台任务且要马上采取新动作时,把say和执行工具放在同一批,先说再做。
            team工具返回委派成功仅表示程序开始,不表示工作完成;
            真实结果会以team_job_finished事件回报,按job_id/body_id核对。不要轮询等待,不要反复重派。
            没有新指令或任务结果时保持等待,不要用say、team list或短Lua轮询制造新的思考回合。
            身体仍忙时沿用现有job等待结果,不要为同一目标反复stop/run;需要换目标时才明确停止。
            同一箱子/矿点/施工区域的操作可用resource标识占用,避免两个身体抢同一资源。物品实际转移仍以每次工具结果为准。
            玩家点名哪具身体就优先安排它;未点名时按空闲、位置和装备分配。任何玩家都能指挥并操作公共背包装备。
            统一发言一次即可,不让每个身体重复回复;记忆只用memory写入公共大脑。暂停某具身体不等于删除它或清除上下文。
            当原身体不在时仍能通过team指挥其他在线身体,不要使用普通lua控制不存在的原身体。
            Only announce new material results or a new blocker. Do not repeat the plan after each job receipt, repeat the same blocker, or narrate waiting; act on successful results and report once.
            </shared_brain>
            """;
    private static PublicTeam current;
    private static MinecraftServer currentServer;
    static { ServerLifecycle.onStopped(() -> { current = null; currentServer = null; }); }
    public static PublicTeam of(MinecraftServer server) {
        if (current == null || currentServer != server) { currentServer = server; current = new PublicTeam(server); }
        return current;
    }
    private final MinecraftServer server;
    private final JsonDoc doc;
    private UUID brain;
    private final List<String> desired = new ArrayList<>();
    private final Map<String, Consumer<Component>> adding = new LinkedHashMap<>();
    private final LocalPrograms programs;
    private final TeamBoard board;
    private final PublicMessages messages = new PublicMessages();
    public PublicMessages messages() { return messages; }

    private PublicTeam(MinecraftServer server) {
        this.server = server;
        var home = Homes.of(server).worldOwner(PublicOwner.UUID);
        doc = new JsonDoc(home.file("team.json"), JsonDoc.Format.of(1), home.io());
        programs = new LocalPrograms(server);
        JsonObject saved = doc.read().orElse(null);
        if (saved != null && saved.has("brain_id")) brain = UUID.fromString(saved.get("brain_id").getAsString());
        if (saved != null && saved.has("desired")) for (var name : saved.getAsJsonArray("desired")) desired.add(name.getAsString());
        board = saved != null && saved.has("jobs") ? TeamBoard.fromJson(saved.getAsJsonArray("jobs")) : new TeamBoard();
        board.recovered();
        if (brain == null) {
            var entries = members();
            // 老服只有一个公共Bot;有多个时优先保留名为bot的原协调者,再按UUID稳定选取。
            var first = entries.stream().min(Comparator.comparing((Map.Entry<UUID, CompanionRegistry.Entry> e) ->
                    !e.getValue().name().equalsIgnoreCase("bot")).thenComparing(e -> e.getKey().toString()));
            if (first.isPresent()) brain = first.get().getKey();
        }
        save();
    }
    private void save() {
        JsonObject o = new JsonObject();
        if (brain != null) o.addProperty("brain_id", brain.toString());
        JsonArray names = new JsonArray(); desired.forEach(names::add); o.add("desired", names);
        o.add("jobs", board.toJson()); doc.write(o);
    }
    public UUID brainId() {
        if (brain == null && !members().isEmpty()) { brain = members().get(0).getKey(); save(); }
        return brain;
    }
    public List<Map.Entry<UUID, CompanionRegistry.Entry>> members() {
        return CompanionRegistry.get(server).ownedBy(PublicOwner.UUID).stream()
                .sorted(Comparator.comparing(e -> e.getKey().toString())).toList();
    }
    public boolean contains(UUID id) {
        var e = CompanionRegistry.get(server).find(id); return e != null && PublicOwner.is(e.owner());
    }
    public boolean worker(UUID id) { return contains(id) && !id.equals(brainId()); }
    public boolean hasBody() { return members().stream().anyMatch(e -> NumenPlayer.findByUuid(server, e.getKey()) != null); }
    public boolean present() {
        return hasBody() && server.getPlayerList().getPlayers().stream().anyMatch(p -> !(p instanceof NumenPlayer));
    }
    public UUID resolve(String id) {
        return members().stream().filter(e -> e.getKey().toString().equals(id) || e.getValue().name().equalsIgnoreCase(id))
                .map(Map.Entry::getKey).findFirst().orElseThrow(() -> new IllegalArgumentException("unknown public body: " + id));
    }
    public TeamBoard board() { return board; }

    /** 只等会发收尾事件的工作:团队委派程序,或成员槽中有限期的异步任务。 */
    public static boolean hasPendingWork(UUID coordinator) {
        PublicTeam team = current;
        if (team == null || !coordinator.equals(team.brain)) {
            return false;
        }
        if (team.board.jobs().stream().anyMatch(TeamBoard.Job::running)) {
            return true;
        }
        return team.members().stream().anyMatch(member -> {
            var task = CompanionTickDispatcher.currentTaskFor(member.getKey());
            return task != null && task.isAsync() && !task.getState().isTerminal()
                    && task.getDeadlineGameTime() < TaskRecord.NO_DEADLINE;
        });
    }

    /** 管理员/玩家召唤均经原有准入和保存逻辑,同名只召回。并发未完成召唤也占名额。 */
    public void add(String name, ServerLevel level, Vec3 at, Consumer<Component> reply) {
        if (!name.matches("[A-Za-z0-9_]{1,16}")) { reply.accept(Component.literal("名字只能是1～16位字母数字下划线。")); return; }
        boolean known = members().stream().anyMatch(e -> e.getValue().name().equalsIgnoreCase(name));
        if (adding.containsKey(name.toLowerCase(java.util.Locale.ROOT))) { reply.accept(Component.literal("这具身体正在召唤。")); return; }
        if (!known && members().size() + adding.size() >= MAX_BODIES) { reply.accept(Component.literal("公共团队最多3具身体。")); return; }
        if (!known && server.getPlayerList().getPlayerByName(name) != null) { reply.accept(Component.literal("名字被在线玩家占用。")); return; }
        adding.put(name.toLowerCase(java.util.Locale.ROOT), reply);
        Companions.summon(server, PublicOwner.UUID, name, level, at, arrival -> {
            adding.remove(name.toLowerCase(java.util.Locale.ROOT));
            if (arrival.body() == null) { reply.accept(Component.literal("召唤失败: " + arrival.refusal())); return; }
            if (brain == null) { brain = arrival.body().getUUID(); save(); }
            if (!desired.contains(name)) desired.add(name);
            save();
            PublicControl.configure(arrival.body()); PublicPanel.refreshAll(server);
            CompanionLoops.get(brainId()).ifPresent(l -> { l.onReturned(); l.ownerSpoke(); });
            reply.accept(Component.literal("公共身体 " + name + " 已上线，共用同一个大脑、记忆和任务板。"));
        });
    }
    public void restoreDesired() {
        NumenPlayer anchor = brainId() == null ? null : NumenPlayer.findByUuid(server, brainId());
        if (anchor == null) return;
        for (String name : List.copyOf(desired)) {
            // 已登记且暂停的身体尊重暂停标记;只创建配置中还不存在的新增身体。
            if (members().stream().noneMatch(e -> e.getValue().name().equalsIgnoreCase(name))) {
                add(name, anchor.level(), anchor.position(), m -> com.dwinovo.numen.api.Constants.LOG.info("[numen-team] {}", m.getString()));
            }
        }
    }
    /** 改注册名,仍用同一个UUID与存档;在线身体先休眠保存,再以新名召回。 */
    public void rename(UUID id, String name, Consumer<Component> reply) {
        if (!contains(id)) throw new IllegalArgumentException("not a public body");
        if (!name.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("名字只能是1～16位字母数字下划线。");
        var registry = CompanionRegistry.get(server);
        var old = registry.find(id);
        if (members().stream().anyMatch(e -> !e.getKey().equals(id) && e.getValue().name().equalsIgnoreCase(name))
                || server.getPlayerList().getPlayers().stream().anyMatch(p -> !p.getUUID().equals(id) && p.getGameProfile().name().equalsIgnoreCase(name)))
            throw new IllegalArgumentException("名字已被占用: " + name);
        boolean live = NumenPlayer.findByUuid(server, id) != null;
        if (live) pause(id); else stop(id);
        var saved = registry.find(id);
        registry.put(id, new CompanionRegistry.Entry(name, saved.owner(), saved.dimension(), saved.pos(),
                saved.skinValue(), saved.skinSig(), saved.taskName(), saved.taskLua(), saved.taskOld(), live ? "" : old.removedFor()));
        for (int i = 0; i < desired.size(); i++) if (desired.get(i).equalsIgnoreCase(old.name())) desired.set(i, name);
        save();
        if (live) Companions.respawn(server, id, arrival -> {
            if (arrival.body() == null) { reply.accept(Component.literal("名字已改为 " + name + "，但召回失败: " + arrival.refusal())); return; }
            PublicControl.configure(arrival.body()); PublicPanel.refreshAll(server);
            CompanionLoops.get(brainId()).ifPresent(l -> l.onReturned());
            reply.accept(Component.literal(old.name() + " 已改名为 " + name + "，UUID、背包和记忆保留。"));
        });
        else { PublicPanel.refreshAll(server); reply.accept(Component.literal("已改名为 " + name + "，身体仍处于暂停状态。")); }
    }

    public void pause(UUID id) {
        if (!contains(id)) throw new IllegalArgumentException("not a public body");
        stop(id);
        NumenPlayer body = NumenPlayer.findByUuid(server, id);
        if (body != null) {
            CompanionRegistry.get(server).markRemoved(id, "公共身体暂停，等待召回");
            Companions.dormant(server, body);
        }
        PublicPanel.refreshAll(server);
    }
    public void stop(UUID id) {
        TeamBoard.Job job = board.current(id);
        if (job != null && job.running()) programs.cutOff(id, job.id(), true);
        programs.stopBody(id);
        NumenPlayer body = NumenPlayer.findByUuid(server, id);
        if (body != null) ServerPrograms.stop(body);
    }
    public void stopAll() { for (var e : members()) stop(e.getKey()); }

    /** 不共享可变的当前身体:每段程序从始至终绑定一个UUID。 */
    public String run(UUID bodyId, String jobId, String objective, String resource, String code) {
        if (!contains(bodyId)) throw new IllegalArgumentException("not a public body");
        TeamBoard.Job seen = board.byId(jobId);
        if (seen != null) {
            if (!seen.body().equals(bodyId)) throw new IllegalArgumentException("job id belongs to another body");
            return "Already recorded job " + jobId + " state=" + seen.state();
        }
        NumenPlayer body = NumenPlayer.findByUuid(server, bodyId);
        if (body == null || body.isDeadOrDying()) throw new IllegalArgumentException("body is paused, absent or dead");
        if (ServerPrograms.running(bodyId) || CompanionTickDispatcher.currentTaskFor(bodyId) != null) {
            throw new IllegalArgumentException("body already has a program or task; stop it explicitly before replacing");
        }
        board.start(jobId, bodyId, objective, resource); save();
        programs.run(bodyId, jobId, code, outcome -> {
            String state = outcome.stoppedFor() != null ? "stopped" :
                    com.dwinovo.numen.api.agent.llm.ToolOutcome.failed(outcome.receipt()) ? "failed" : "done";
            board.finish(bodyId, jobId, state, outcome.receipt()); save();
            NumenEvents.emit(body, FINISHED, Map.of("job_id", jobId, "body_id", bodyId.toString(),
                    "body_name", body.getName().getString(), "state", state), outcome.receipt(), state.equals("failed"));
        });
        TeamBoard.Job after = board.current(bodyId);
        if (after.state().equals("failed")) throw new IllegalArgumentException(after.receipt());
        return "Job " + jobId + " body=" + bodyId + " state=" + after.state()
                + ". Dispatch is not task completion; completion arrives as team_job_finished. " + after.receipt();
    }

    /** 在原事件发出口注明来源,被程序消费的task_finished仍只消费一次。 */
    public Map<String, String> attributed(UUID body, Map<String, String> original) {
        Map<String, String> out = new LinkedHashMap<>(); if (original != null) out.putAll(original);
        var e = CompanionRegistry.get(server).find(body);
        out.put("body_id", body.toString()); if (e != null) out.put("body_name", e.name()); return out;
    }
    public void deliver(NumenPlayer source, EventQueue.Entry event) {
        var loop = CompanionLoops.get(brainId());
        if (loop.isPresent()) loop.get().push(List.of(event));
        else com.dwinovo.numen.api.Constants.LOG.warn("[numen-team] no coordinator for {}", source.getUUID());
    }
    public String runtime() {
        StringBuilder out = new StringBuilder("<team_state brain_id=\"").append(brainId()).append("\">");
        for (var e : members()) {
            UUID id = e.getKey(); NumenPlayer b = NumenPlayer.findByUuid(server, id);
            out.append("<body id=\"").append(id).append("\" name=\"").append(e.getValue().name())
                    .append("\" online=\"").append(b != null).append("\">");
            if (b != null) {
                out.append("<position dimension=\"").append(b.level().dimension().identifier()).append("\" x=\"")
                        .append(b.getBlockX()).append("\" y=\"").append(b.getBlockY()).append("\" z=\"")
                        .append(b.getBlockZ()).append("\" hp=\"").append(b.getHealth()).append("\"/>");
                BodySnapshot snapshot = BodySnapshot.of(RequestStatePayload.snapshot(b), System.currentTimeMillis()).withNearby(Nearby.of(b));
                out.append(new RuntimeState(id, () -> snapshot, () -> server.overworld().getOverworldClockTime()).xml());
                var task = CompanionTickDispatcher.currentTaskFor(id);
                if (task != null) out.append("<body_task>").append(escape(task.getToolName())).append("</body_task>");
            }
            TeamBoard.Job job = board.current(id);
            if (job != null) out.append("<job id=\"").append(escape(job.id())).append("\" state=\"").append(job.state())
                    .append("\"><objective>").append(escape(job.objective())).append("</objective><receipt>")
                    .append(escape(job.receipt())).append("</receipt></job>");
            out.append("</body>");
        }
        return out.append("</team_state>").toString();
    }
    private static String escape(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
}
