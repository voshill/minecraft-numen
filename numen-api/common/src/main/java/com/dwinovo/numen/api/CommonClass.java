package com.dwinovo.numen.api;

import com.dwinovo.numen.api.agent.tool.ToolRegistry;
import com.dwinovo.numen.api.platform.Services;

/**
 * Loader-agnostic mod init. Called once from each platform's mod entry point
 * after the loader has finished registry-registration (entity types, payloads,
 * etc.). Everything that depends on the {@code Services} surface or that is
 * pure data-side initialisation lives here.
 */
public class CommonClass {

    public static void init() {
        Constants.LOG.info("[numen] common init on {} ({})",
                Services.platform().getPlatformName(), Services.platform().getEnvironmentName());

        // 老版本落盘格式的搬运先行——必须在任何消费方读盘之前。
        java.nio.file.Path numenDir = NumenPaths.config();
        com.dwinovo.numen.api.config.ConfigMigrations.run(numenDir);

        registerTools();
        registerApi();
        wireTaskMachine();
        wirePublicBot();
        wireRegistrationChanges();
        com.dwinovo.numen.api.brain.ServerBrains.register();
    }

    /**
     * 公共模式的发动机身内接线:公屏的话作为一种世界事件交给她,她的身体状态里带上"我是公共的",每具新身体接上面板。
     *
     * <p>走宿主那扇门,和引擎自己的任务机器一样:进程一生都在,不进花名册——公共模式是服务器设置,不是插件。
     */
    private static void wirePublicBot() {
        com.dwinovo.numen.api.NumenPlugins.registerHost(numen -> {
            numen.registerEventType(com.dwinovo.numen.api.publicbot.PublicChat.EVENT, false);
            numen.registerEventType(com.dwinovo.numen.api.publicbot.PublicTeam.FINISHED, false);
            // 模型从这一行知道自己是全服共用的:公屏怎么到她、话说到哪、背包谁都能开
            numen.contributeBodyState(body -> com.dwinovo.numen.api.publicbot.PublicBot.is(body)
                    ? com.dwinovo.numen.api.publicbot.PublicChat.ROLE : "");
            // SPAWN 时大脑可能还没建好:下一 tick 再配置(幂等),并让所有人的面板名册里出现它
            numen.on(com.dwinovo.numen.api.CompanionEvent.SPAWN, body -> {
                if (!com.dwinovo.numen.api.publicbot.PublicBot.is(body)) {
                    return;
                }
                net.minecraft.server.MinecraftServer server = body.level().getServer();
                server.execute(() -> {
                    com.dwinovo.numen.api.publicbot.PublicControl.configure(body);
                    com.dwinovo.numen.api.publicbot.PublicPanel.refreshAll(server);
                });
            });
        });
    }

    /**
     * 排程机器的 Numen API 侧接线:生命周期与任务调度的对接,以及 Numen API 自带的姿态链进本能名册。
     * 链/任务执行器/工具是内容,由 Numen 或第三方在各自 init 注册
     * ({@link com.dwinovo.numen.api.task.BrainChains} /
     * {@link com.dwinovo.numen.api.task.TaskFactory})。
     */
    private static void wireTaskMachine() {
        // Numen API 自己也走同一扇门(宿主的作用域),和插件用的是同一套事件与指令登记——没有"内部另有一条捷径"。
        com.dwinovo.numen.api.NumenPlugins.registerHost(numen -> {
            numen.on(com.dwinovo.numen.api.CompanionEvent.DEATH,
                    com.dwinovo.numen.api.task.CompanionTickDispatcher::clearActiveTask);
            numen.on(com.dwinovo.numen.api.CompanionEvent.SPAWN,
                    com.dwinovo.numen.api.task.CompanionTickDispatcher::onCompanionSpawned);
            numen.on(com.dwinovo.numen.api.CompanionEvent.REMOVE,
                    com.dwinovo.numen.api.task.CompanionTickDispatcher::onCompanionRemoved);
            // 管理员查服主的 key 今天每个人用了多少
            numen.command(com.dwinovo.numen.api.brain.UsageCommand.node());
        });
        // Numen API 自带姿态链的名册文书:提示词总览里的一行。
        com.dwinovo.numen.api.task.reflex.ReflexRegistry.register(
                new com.dwinovo.numen.api.task.chain.SpeakingLookChain());
        com.dwinovo.numen.api.task.reflex.ReflexRegistry.register(
                new com.dwinovo.numen.api.task.chain.FloatChain());
    }

    /**
     * 登记变了(花名册装上或撤回了一个插件)之后:已经发给玩家的 {@code /zbot} 指令树是服务器发的一份拷贝,在服务器线程上重发。
     * 系统提示、帮助与脚本目录每次都从当前的表现算,不用跟着动。
     */
    private static void wireRegistrationChanges() {
        com.dwinovo.numen.api.plugin.Registrations.onChanged(() -> {
            net.minecraft.server.MinecraftServer server = com.dwinovo.numen.api.platform.ServerLifecycle.running();
            if (server != null) {
                server.execute(() -> com.dwinovo.numen.api.entity.NumenCommands.resend(server));
            }
        });
    }

    /**
     * Numen API 自己登记她的四个工具:跑一段程序(名字随脚本语言)、装技能、记计划、记札记。作用于世界的是程序里的 API 函数,不加工具;只管
     * 大脑自己的事、不碰世界的才是工具。
     */
    public static void registerTools() {
        ToolRegistry.register(new com.dwinovo.numen.api.agent.tool.ScriptTool());
        ToolRegistry.register(new com.dwinovo.numen.api.agent.tool.SkillTool());
        ToolRegistry.register(new com.dwinovo.numen.api.agent.tool.TodoTool());
        ToolRegistry.register(new com.dwinovo.numen.api.agent.tool.MemoryTool());
        ToolRegistry.register(new com.dwinovo.numen.api.agent.tool.SayTool());
        Constants.LOG.info("[numen] registered {} tool(s)", ToolRegistry.size());
    }

    /**
     * Numen API 自己的几组 API 函数,走宿主自己的登记({@code NumenPlugins.registerHost}),和 Numen 与插件登记进同一张表:{@code api}(帮助)、{@code mc}(原版与模组的
     * 指令)、{@code task}(手上的活与表)、{@code module}(Lua 模块)。它们属于 Numen API:谁登记了函数,谁都指望帮助与这几样在。
     */
    public static void registerApi() {
        com.dwinovo.numen.api.NumenPlugins.registerHost(numen -> {
            numen.api("api", "The API itself: the typed signatures of a group's or a module's functions, or one "
                    + "function in full.", com.dwinovo.numen.api.sdk.HelpApi.class);
            numen.api("mc", "Minecraft and mod commands, as a player types them in chat, with your owner's permission "
                    + "level.", com.dwinovo.numen.api.mc.McApi.class);
            numen.api("permission", "The rules that decide what you may do to the world: read them, tighten them "
                    + "yourself, ask your owner to loosen them.", com.dwinovo.numen.api.permission.PermissionApi.class);
            numen.api("task", "The background task and your pending timers.", com.dwinovo.numen.api.task.TaskApi.class);
            numen.api(com.dwinovo.numen.api.script.ModuleApi.GROUP, "Modules — functions written in "
                    + com.dwinovo.numen.script.ScriptEngine.IN_USE.language() + " that programs use by name, kept "
                    + "as files (numen/work.lua is numen.work): the built-in ones, your own, "
                    + "and how the programs that used them went.", com.dwinovo.numen.api.script.ModuleApi.class);
        });
    }
}
