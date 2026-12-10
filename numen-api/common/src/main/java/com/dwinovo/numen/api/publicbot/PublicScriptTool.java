package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.tool.*;
import net.minecraft.server.MinecraftServer;
import java.util.Map;

/** 公共协调者自己的程序也进身体后台队列,不能挡住其他身体的派工和聊天。 */
public final class PublicScriptTool implements NumenTool {
    private final MinecraftServer server;
    private final ScriptTool script = new ScriptTool();
    public PublicScriptTool(MinecraftServer server) { this.server = server; }
    @Override public String name() { return script.name(); }
    @Override public Map<String,Object> parameterSchema() { return script.parameterSchema(); }
    @Override public ToolHints hints() { return script.hints(); }
    @Override public String description() {
        return "In a shared public team, Lua is dispatched ASYNCHRONOUSLY to the coordinator body. "
                + "Returns only a job receipt immediately; printed data and actual completion arrive as team_job_finished. "
                + "Use team action=run for other bodies, or for the coordinator with an explicit objective. "
                + "Never wait or poll; dispatch all independent bodies before waiting for results. " + script.description();
    }
    @Override public void invoke(ToolCall call) {
        var team = PublicTeam.of(server);
        if (!call.ctx().entityUuid().equals(team.brainId()))
            throw new IllegalArgumentException("only the public coordinator can dispatch this program");
        call.complete(ToolOutcome.success(team.run(team.brainId(), "team-lua-"+call.id(),
                "协调者程序", "", ScriptTool.code(call.rawArgs()))));
    }
}
