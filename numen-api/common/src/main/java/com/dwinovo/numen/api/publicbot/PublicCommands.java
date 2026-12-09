package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;

/**
 * {@code /zbot}:全服所有人对着同一位公共 AI 用的那几条命令。
 *
 * <p>{@code status} 谁都能看;{@code setup} / {@code stop} / {@code ask} / {@code remove} 要管理员。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicCommands {

    private PublicCommands() {
    }

    /** 挂进命令树:这几格和玩家的管理指令同住在 {@code /zbot} 下。公共模式没开时,它们只会回一句"本服没有公共 AI"。 */
    public static void graft(CommandDispatcher<CommandSourceStack> dispatcher) {
        TeamCommands.graft(dispatcher);
        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher,
                Commands.literal("status").executes(PublicCommands::status));
        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher,
                Commands.literal("memory")
                        .executes(ctx -> memory(ctx, "list", null, null))
                        .then(Commands.literal("list").executes(ctx -> memory(ctx, "list", null, null)))
                        .then(Commands.literal("reload").executes(ctx -> memory(ctx, "reload", null, null)))
                        .then(Commands.literal("read").then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> memory(ctx, "read", StringArgumentType.getString(ctx, "name"), null))))
                        .then(Commands.literal("delete").then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> memory(ctx, "delete", StringArgumentType.getString(ctx, "name"), null))))
                        .then(Commands.literal("pin").then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> memory(ctx, "pin", StringArgumentType.getString(ctx, "name"), null))))
                        .then(Commands.literal("unpin").then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> memory(ctx, "unpin", StringArgumentType.getString(ctx, "name"), null))))
                        .then(Commands.literal("remember").then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("text", StringArgumentType.greedyString())
                                        .executes(ctx -> memory(ctx, "remember", StringArgumentType.getString(ctx, "name"),
                                                StringArgumentType.getString(ctx, "text")))))));

        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher,
                Commands.literal("setup").requires(PublicCommands::admin).executes(PublicCommands::setup));
        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher,
                Commands.literal("stop").requires(PublicCommands::admin)
                        .executes(ctx -> stop(ctx, ""))
                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                .executes(ctx -> stop(ctx, StringArgumentType.getString(ctx, "reason")))));
        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher,
                Commands.literal("remove").requires(PublicCommands::admin).executes(PublicCommands::remove));
        com.dwinovo.numen.api.entity.NumenCommands.graft(dispatcher,
                Commands.literal("ask").requires(PublicCommands::admin)
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> ask(ctx, StringArgumentType.getString(ctx, "text")))));
    }

    /** 公共记忆也属于所有玩家;只开放这一只 bot 的札记,不放宽私有同伴或其他库的权限。 */
    private static int memory(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx,
                              String op, String name, String text) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        var entry = enabled(server) ? PublicBot.entry(server) : null;
        if (entry == null) {
            src.sendFailure(Component.literal("没有公共 AI，无法操作公共记忆。"));
            return 0;
        }
        var book = com.dwinovo.numen.api.agent.memory.NoteBook.of(entry.getKey());
        if ("list".equals(op)) {
            src.sendSuccess(() -> Component.literal(book.index().isEmpty() ? "公共记忆为空。" : book.formatXml()), false);
            return 1;
        }
        if ("reload".equals(op)) {
            memoryResult(src, book.reload(), "公共记忆已从 Markdown 重新加载，下一轮思考生效。");
            return 1;
        }
        var note = book.read(name);
        if ("read".equals(op)) {
            if (note == null) { src.sendFailure(Component.literal("没有这条记忆：" + name)); return 0; }
            src.sendSuccess(() -> Component.literal(note.name() + (note.pinned() ? " [固定]" : "")
                    + "\n" + note.description() + "\n" + note.content()), false);
            return 1;
        }
        try {
            if ("remember".equals(op)) {
                // 玩家明确写入的规则默认固定,模型整理不可覆盖;同名替换由玩家明确完成。
                book.write(name, text, "owner", text, true);
            } else {
                if (note == null) { src.sendFailure(Component.literal("没有这条记忆：" + name)); return 0; }
                if ("delete".equals(op)) book.forget(name);
                else book.write(note.name(), note.description(), note.type(), note.content(), "pin".equals(op));
            }
        } catch (IllegalArgumentException error) {
            src.sendFailure(Component.literal(error.getMessage()));
            return 0;
        }
        memoryResult(src, book.persisted(), "公共记忆已保存：" + op + " " + name);
        return 1;
    }

    private static void memoryResult(CommandSourceStack src, java.util.concurrent.CompletableFuture<Void> saved,
                                     String success) {
        saved.whenComplete((ok, error) -> src.getServer().execute(() -> {
            if (error == null) src.sendSuccess(() -> Component.literal(success), false);
            else src.sendFailure(Component.literal("记忆操作失败，未确认保存：" + error.getMessage()));
        }));
    }

    private static boolean admin(CommandSourceStack source) {
        return Services.permissions().isGameMaster(source);
    }

    private static boolean enabled(MinecraftServer server) {
        return com.dwinovo.numen.api.brain.ModelServices.of(server).settings().publicMode();
    }

    private static int status(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        if (!enabled(server)) {
            src.sendSuccess(() -> Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_OFF), false);
            return 1;
        }
        Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null) {
            src.sendSuccess(() -> Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_NONE), false);
            return 1;
        }
        NumenPlayer body = PublicBot.body(server);
        String name = e.getValue().name();
        if (body == null) {
            src.sendSuccess(() -> Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_AWAY, name), false);
            return 1;
        }
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_HERE, name,
                PublicStatus.describe(server)), false);
        return 1;
    }

    private static int setup(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        if (!enabled(server)) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_OFF));
            return 0;
        }
        ServerPlayer player = src.getPlayer();
        ServerLevel level = player != null ? player.level() : server.overworld();
        Vec3 at = player != null ? player.position() : Vec3.atBottomCenterOf(level.getRespawnData().pos());
        PublicControl.setup(server, level, at, msg -> src.sendSuccess(() -> msg, true));
        return 1;
    }

    private static int stop(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, String reason) {
        CommandSourceStack src = ctx.getSource();
        if (!PublicControl.stop(src.getServer(), src.getTextName(), reason)) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_NONE));
            return 0;
        }
        return 1;
    }

    private static int remove(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        NumenPlayer body = PublicBot.body(server);
        if (body == null) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_NONE));
            return 0;
        }
        PublicTeam.of(server).pause(body.getUUID());
        PublicPanel.refreshAll(server);
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_REMOVED), true);
        return 1;
    }

    private static int ask(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, String text) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        boolean ok = PublicChat.deliver(src.getServer(), player, src.getTextName(), text, true);
        if (!ok) {
            src.sendFailure(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_ABSENT));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_ASKED), false);
        return 1;
    }
}
