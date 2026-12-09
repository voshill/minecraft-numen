package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.brain.CompanionLoop;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * 公共 AI 的一生:建、恢复、配置、说话、停下。
 *
 * <p>她的身体和私人同伴是同一套东西——召唤走 {@link Companions#summon},大脑走 {@link CompanionLoops}——区别只在她挂在
 * 虚拟主人名下,所以"谁在听她说话"要接到公屏上({@link #broadcast})。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicControl {

    /** 已经订阅过回合事件的循环。 */
    private static final Set<CompanionLoop> SUBSCRIBED = Collections.newSetFromMap(new WeakHashMap<>());

    private PublicControl() {
    }

    /** 服务器起来后调用:把公共 AI 放回世界。 */
    public static void restore(MinecraftServer server) {
        Map.Entry<java.util.UUID, com.dwinovo.numen.api.entity.CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null) {
            return;
        }
        Companions.respawnAllOwnedBy(server, PublicOwner.UUID);
        server.execute(() -> PublicTeam.of(server).restoreDesired());
    }

    /** 在 {@code at} 处建一位公共 AI;已经有一位就直接召回她。 */
    public static void setup(MinecraftServer server, ServerLevel level, Vec3 at, Consumer<Component> reply) {
        Map.Entry<java.util.UUID, com.dwinovo.numen.api.entity.CompanionRegistry.Entry> existing = PublicBot.entry(server);
        String name = existing != null ? existing.getValue().name() : "bot";
        Companions.summon(server, PublicOwner.UUID, name, level, at, arrival -> {
            NumenPlayer body = arrival.body();
            if (body == null) {
                reply.accept(Component.translatable(
                        com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_SETUP_FAILED,
                        arrival.refusal() == null ? "" : arrival.refusal().getString()));
                return;
            }
            configure(body);
            PublicPanel.refreshAll(server);
            reply.accept(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_SETUP_DONE, body.getName().getString()));
        });
    }

    /**
     * 有人对她说话:解开停止键留下的停牌,并确认面板与状态行还接着。
     *
     * <p>公屏上的一句话在世界里是一件 {@code public_chat},不是"主人那几行",{@link com.dwinovo.numen.api.agent.loop.Hold}
     * 不会自己认它;没有这一步,{@code /zbot stop} 之后她就再也开不了口。
     */
    public static void wake(MinecraftServer server) {
        var brain = PublicTeam.of(server).brainId();
        if (brain != null) CompanionLoops.get(brain).ifPresent(CompanionLoop::ownerSpoke);
    }

    /** 每具她的新身体都走一次,幂等。 */
    public static void configure(NumenPlayer body) {
        if (!PublicBot.is(body)) {
            return;
        }
        CompanionLoops.get(body.getUUID()).ifPresent(loop -> {
            if (!SUBSCRIBED.add(loop)) {
                return;
            }
            loop.subscribe(event -> {
                if (event instanceof LoopEvent.ToolStarted started) {
                    PublicStatus.onToolStarted(started.call());
                    return;
                }
            });
        });
    }

    /**
     * 她的话进公屏:所有玩家都看到。
     *
     * <p>发给玩家要经 {@link net.minecraft.server.players.PlayerList#broadcastSystemMessage};{@code MinecraftServer}
     * 自己那个 {@code sendSystemMessage} 只往控制台写一行日志,玩家收不到——面板里有、公屏没有就是这么来的。
     */
    static String chatText(String text) {
        return text == null ? "" : text.replaceAll("[\\r\\n\\u0085\\u2028\\u2029]+\\s*", " ").strip();
    }

    public static void broadcast(MinecraftServer server, String said) {
        said = chatText(said);
        if (said.isBlank()) return;
        var entry = PublicBot.entry(server);
        String name = entry == null ? "bot" : entry.getValue().name();
        // 公共广播沿用 ChatLines 的默认主题名色、粗体前缀与近白正文，所有玩家只接收这一份。
        Component line = Component.literal(name + ":")
                .withColor(0x1C7C9C)
                .withStyle(style -> style.withBold(true))
                .append(Component.literal(said).withColor(0xE8EBEF));
        PublicTeam.of(server).messages().withoutFeedback(() ->
                server.getPlayerList().broadcastSystemMessage(line, false));
        com.dwinovo.numen.api.Constants.LOG.info("[numen-public] 发言已广播:{} 字符,{} 位真人玩家", said.length(),
                server.getPlayerList().getPlayers().stream().filter(p -> !(p instanceof NumenPlayer)).count());
    }

    /**
     * 管理员用 {@code /zbot stop [理由]} 打断她:停下手头的事、清掉排着的消息,把"谁为什么"记进她的历史,
     * 然后立刻解开停止键留下的停牌。
     *
     * <p>打断不是关机:再在公屏上说一句就派新活。理由随 {@code server_message} 交给她,免得她原样重跑。
     */
    public static boolean stop(MinecraftServer server, String who, String reason) {
        var team = PublicTeam.of(server);
        NumenPlayer body = PublicBot.body(server);
        if (body == null) body = team.members().stream().map(e -> NumenPlayer.findByUuid(server, e.getKey()))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (body == null || team.brainId() == null) return false;
        java.util.Optional<CompanionLoop> brain = CompanionLoops.get(team.brainId());
        if (brain.isEmpty()) {
            return false;
        }
        CompanionLoop loop = brain.get();
        loop.abort();
        PublicTeam.of(server).stopAll();
        int dropped = loop.inbox()
                .takeEntries(System.currentTimeMillis(), server.overworld().getOverworldClockTime()).size();
        PublicStatus.clear();

        String why = reason == null || reason.isBlank() ? "" : "(" + reason.strip() + ")";
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("by", who);
        com.dwinovo.numen.api.event.NumenEvents.emit(body, "server_message", attrs,
                who + " 用 /zbot stop 打断了你" + why + ":刚才的 Lua 脚本、身体任务和还没处理的消息都已清掉。"
                        + "不要原样重跑刚才的脚本,也不要自己接着做被打断的事,除非有人明确让你继续;"
                        + "先想想刚才的做法哪里不对(例如死循环、反复做同一件事、动作太重让服务器卡顿),"
                        + "按玩家新的指示来。",
                false);
        loop.ownerSpoke();

        String name = body.getName().getString();
        Component line = Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_INTERRUPTED, who, name, why);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof NumenPlayer)) {
                p.sendSystemMessage(line);
            }
        }
        com.dwinovo.numen.api.Constants.LOG.info("[numen-public] {} 打断了 {}{},丢弃 {} 条待处理消息",
                who, name, why, dropped);
        return true;
    }
}
