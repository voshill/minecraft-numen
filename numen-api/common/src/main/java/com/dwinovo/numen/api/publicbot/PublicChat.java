package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.sdk.EntityLabel;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 公屏说话 → 公共 AI 的 {@code public_chat} 事件。
 *
 * <p>公共 AI 没有主人,所以请求不来自某个人的面板,而来自公屏:谁说了什么,以事件交给她,事件里带着说话人、位置、
 * 距离与"有没有点她的名"。所有玩家消息立即叫醒共享脑;新输入优先于在途普通模型回答,身体后台任务继续。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicChat {

    /** 公屏消息的事件名。 */
    public static final String EVENT = "public_chat";

    /**
     * 附在她身体状态里的一行:让她知道自己是全服共用的,话说到公屏上,背包谁都能开。
     *
     * <p>读它的是模型,不是玩家的界面,所以是字面量而不是语言键。
     */
    public static final String ROLE = String.join("\n",
            "<public_role>",
            "你是这个服务器所有玩家共享的公共 AI 玩家,没有专属主人;numen 里提到的“主人”是一个不在线的系统账号,"
                    + "不要去找它、跟随它或等它同意。",
            "玩家在公屏说的每句话都会以 <event kind=\"public_chat\" from=\"玩家名\" id=\"player@xxxxxx\" "
                    + "pos=\"x,y,z\" ...> 到达;mentioned=\"true\" 表示在叫你。",
            "你说出的文字会显示在公屏上,所有人都能看到;回答时点名对方(例如“Steve,……”)。"
                    + "玩家之间的闲聊与你无关时可以不说话。",
            "多人同时提要求时由你安排先后,告诉大家你的安排;需要跟随或给某个玩家东西时,用事件里的 id"
                    + "(例如 numen.move.follow(\"player@xxxxxx\"),先 numen.scan.entities 找到他再给)。",
            "任何玩家都能右键你直接打开背包存取物品、给你穿脱盔甲、换副手、切换你主手拿的快捷栏格子,"
                    + "所以背包和装备可能被别人改动;动手前以实际背包和装备为准,玩家给你穿上的装备不要随意脱掉。",
            "需要向玩家说话时调用 say 工具或输出正式回复;只在思考里决定说话、Lua 注释或 print 都不会发到聊天栏。"
                    + "接下长任务先用 say 简短说明安排,再执行;不要只承诺而不调用执行工具。",
            "玩家明确要求记住某件事时,先用 memory remember 写入,重要的长期约定设 pinned=true,收到保存成功后再确认。"
                    + "公共物资允许使用:不要因为方块、箱子或物品被玩家放置或使用过而拒绝操作,也不要等待虚拟主人批准。",
            "每次调用 lua 工具,代码第一行必须是一行状态注释,用 20 字以内说清你这一步在做什么,"
                    + "格式:-- 状态:给Steve挖10个铁矿。玩家用 /zbot status 看到的就是这句。",
            "</public_role>");

    /** 私人收件提示的最短间隔;消息本身从不因提示冷却而丢弃。 */
    private static final long COOLDOWN_MS = 2000;
    /** 单条消息最多交给她的字符数,超了截断。 */
    private static final int MAX_CHARS = 8192;

    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

    private PublicChat() {
    }

    /** 公屏上的一句话。 */
    public static void onChat(ServerPlayer sender, String text) {
        if (sender == null || sender instanceof NumenPlayer || text == null) {
            return;
        }
        deliver(sender.level().getServer(), sender, sender.getGameProfile().name(), text, false);
    }

    /** 面板(N/Y)里对她打的字:按点名处理,并在公屏回显,让别人知道她在回答谁。 */
    public static void fromPanel(ServerPlayer sender, String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty()) {
            return;
        }
        MinecraftServer server = sender.level().getServer();
        if (!deliver(server, sender, sender.getGameProfile().name(), text, true)) {
            sender.sendSystemMessage(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_ABSENT));
            return;
        }
        String shown = text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) + "…" : text;
        teamBroadcast(server, Component.translatable(
                "chat.type.text", sender.getDisplayName(), Component.literal(shown)));
    }

    private static void teamBroadcast(MinecraftServer server, Component line) {
        PublicTeam.of(server).messages().withoutFeedback(() ->
                server.getPlayerList().broadcastSystemMessage(line, false));
    }

    /**
     * 把一句话作为 {@code public_chat} 交给她。
     *
     * @param sender 说话的玩家,控制台为 {@code null}
     * @param forceMention 强制按"点名"处理
     * @return 送到了没有——她不在世界里就是没有
     */
    public static boolean deliver(MinecraftServer server, ServerPlayer sender, String fromName, String raw,
                                  boolean forceMention) {
        var team = PublicTeam.of(server);
        var coordinator = PublicBot.entry(server);
        if (coordinator == null || !team.hasBody() || raw == null) {
            return false;
        }
        String text = raw.strip();
        if (text.isEmpty()) {
            return false;
        }
        if (text.length() > MAX_CHARS) {
            text = text.substring(0, MAX_CHARS) + "…";
        }
        String spoken = text;
        boolean mentioned = forceMention || team.members().stream().anyMatch(e -> mentions(spoken, e.getValue().name()));

        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("from", fromName);
        if (sender != null) {
            attrs.put("id", "player@" + EntityLabel.code(sender.getUUID()));
            attrs.put("dimension", sender.level().dimension().identifier().toString());
            attrs.put("pos", sender.getBlockX() + "," + sender.getBlockY() + "," + sender.getBlockZ());
            NumenPlayer bot = PublicBot.body(server);
            if (bot != null && sender.level() == bot.level()) {
                attrs.put("distance", String.valueOf(Math.round(sender.distanceTo(bot))));
            }
        }
        attrs.put("mentioned", String.valueOf(mentioned));
        try {
            var loop = com.dwinovo.numen.api.brain.CompanionLoops.get(team.brainId());
            if (loop.isEmpty()) return false;
            // 玩家说话是指令入口,不等点名、主动性阈值或长身体程序收尾。
            loop.get().prioritizePublicInput();
            loop.get().push(java.util.List.of(NumenEvents.entry(server.overworld().getOverworldClockTime(),
                    EVENT, attrs, text, System.currentTimeMillis(), true)));
            if (sender != null && !receiptCooled(sender.getUUID())) {
                String status = loop.get().phase() == com.dwinovo.numen.api.agent.loop.Phase.COMPACT
                        ? "已收到，正在整理上下文，完成后优先处理。" : "已收到，正在处理你的消息。";
                sender.sendSystemMessage(Component.literal(status).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        } catch (RuntimeException e) {
            com.dwinovo.numen.api.Constants.LOG.warn("[numen-public] 公屏消息没能交给她", e);
            return false;
        }
        // 先让这句话进队列,再解停牌:解早了会在她手上还没这句话的时候先开一轮
        PublicControl.wake(server);
        return true;
    }

    /** 玩家下线:忘掉他的冷却。 */
    public static void forget(UUID player) {
        LAST.remove(player);
    }

    private static boolean receiptCooled(UUID player) {
        long now = System.currentTimeMillis();
        Long last = LAST.get(player);
        if (last != null && now - last < COOLDOWN_MS) {
            return true;
        }
        LAST.put(player, now);
        return false;
    }

    private static boolean namePart(int cp, String name) {
        // 英文玩家名可以紧贴中文指令,但不能误认 solstice 或 sol_2。
        return cp == '_' || (Character.isLetterOrDigit(cp)
                && !(Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
                && name.codePoints().noneMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)));
    }

    /** 文本里有没有点她的名,允许中文指令紧贴英文名和前面的 @。 */
    static boolean mentions(String text, String botName) {
        if (botName == null || botName.isEmpty()) {
            return false;
        }
        String t = text.toLowerCase(Locale.ROOT);
        String n = botName.toLowerCase(Locale.ROOT);
        int i = t.indexOf(n);
        while (i >= 0) {
            boolean leftOk = i == 0 || !namePart(t.codePointBefore(i), botName) || t.charAt(i - 1) == '@';
            int end = i + n.length();
            boolean rightOk = end >= t.length() || !namePart(t.codePointAt(end), botName);
            if (leftOk && rightOk) {
                return true;
            }
            i = t.indexOf(n, i + 1);
        }
        return false;
    }
}
