package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.NumenCommands;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/** 所有玩家都可召唤和暂停公共身体;不开放删除公共记忆的捷径。 */
public final class TeamCommands {
    private TeamCommands() {}
    public static void graft(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("team").executes(TeamCommands::list);
        root.then(Commands.literal("list").executes(TeamCommands::list));
        for (String action : java.util.List.of("summon", "resume", "pause", "stop")) {
            root.then(Commands.literal(action).then(Commands.argument("name", StringArgumentType.word())
                    .executes(ctx -> act(ctx, action, StringArgumentType.getString(ctx,"name")))));
        }
        root.then(Commands.literal("rename").then(Commands.argument("oldName", StringArgumentType.word())
                .then(Commands.argument("newName", StringArgumentType.word()).executes(ctx -> {
                    var source = ctx.getSource(); if (!enabled(source)) return 0;
                    var team = PublicTeam.of(source.getServer());
                    try {
                        team.rename(team.resolve(StringArgumentType.getString(ctx, "oldName")),
                                StringArgumentType.getString(ctx, "newName"), m -> source.sendSuccess(() -> m, false));
                        return 1;
                    } catch (IllegalArgumentException error) { source.sendFailure(Component.literal(error.getMessage())); return 0; }
                }))));
        NumenCommands.graft(dispatcher, root);
    }
    private static boolean enabled(CommandSourceStack s) {
        if (com.dwinovo.numen.api.brain.ModelServices.of(s.getServer()).settings().publicMode()) return true;
        s.sendFailure(Component.literal("公共AI模式未开启。")); return false;
    }
    private static int list(CommandContext<CommandSourceStack> ctx) {
        var s=ctx.getSource(); if (!enabled(s)) return 0;
        var team=PublicTeam.of(s.getServer());
        s.sendSuccess(() -> Component.literal("共享大脑: " + team.brainId()), false);
        for (var e : team.members()) {
            var body=com.dwinovo.numen.api.entity.NumenPlayer.findByUuid(s.getServer(), e.getKey());
            var job=team.board().current(e.getKey());
            s.sendSuccess(() -> Component.literal(e.getValue().name()+" ["+e.getKey()+"] "
                    +(body==null ? "已暂停/离线" : "在线")+(job==null ? "" : " / "+job.state()+": "+job.objective())),false);
        }
        return 1;
    }
    private static int act(CommandContext<CommandSourceStack> ctx,String action,String name) {
        var s=ctx.getSource(); if (!enabled(s)) return 0;
        var team=PublicTeam.of(s.getServer());
        try {
            if (action.equals("summon") || action.equals("resume")) {
                if (action.equals("resume")) team.resolve(name);
                var p=s.getPlayer(); var level=p==null ? s.getServer().overworld() : p.level();
                var at=p==null ? Vec3.atBottomCenterOf(level.getRespawnData().pos()) : p.position();
                team.add(name,level,at,m -> s.sendSuccess(() -> m,false)); return 1;
            }
            if (name.equalsIgnoreCase("all") && action.equals("stop")) {
                PublicControl.stop(s.getServer(), s.getTextName(), "公共团队全部停止");
            } else if (name.equalsIgnoreCase("all")) {
                for (var e:team.members()) { if (action.equals("pause")) team.pause(e.getKey()); else team.stop(e.getKey()); }
            } else {
                var id=team.resolve(name); if (action.equals("pause")) team.pause(id); else team.stop(id);
            }
            s.sendSuccess(() -> Component.literal(action+" "+name+" 已处理，记忆、身份和背包保留。"),false); return 1;
        } catch (IllegalArgumentException error) { s.sendFailure(Component.literal(error.getMessage())); return 0; }
    }
}
