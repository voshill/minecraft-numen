package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.tool.*;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import java.util.Map;

/** 协调脑派发独立身体的程序;动作本身仍走ServerPrograms和统一权限。 */
public final class TeamTool implements NumenTool {
    @Override public String name() { return "team"; }
    @Override public String description() {
        return "Dispatches a Lua program to one explicitly named public body, asynchronously. "
                + "Use action=run with body UUID, objective and code; returns a job_id immediately, not work completion. "
                + "Other bodies can work concurrently. Completion arrives once as team_job_finished. "
                + "action=list reads bodies/jobs. action=stop explicitly cancels one body's job before replacing it. "
                + "Use resource to reserve a shared chest/mine/build site while the job runs. Never poll for completion.";
    }
    @Override public Map<String,Object> parameterSchema() {
        return Schema.object().string("action", "list, run or stop")
                .optionalString("body", "Exact body UUID from team_state; name accepted only if unambiguous")
                .optionalString("objective", "Short description of actual work")
                .optionalString("resource", "Optional shared resource/site identifier")
                .optionalString("code", "Lua program using existing numen APIs, bound only to this body") .build();
    }
    private static String text(ToolCall c, String key) {
        var value=c.args().get(key); return value==null ? "" : value.getAsString().strip();
    }
    @Override public void invoke(ToolCall call) {
        var server = ServerLifecycle.running();
        if (server == null) { call.complete(ToolOutcome.failure("server not running")); return; }
        var team = PublicTeam.of(server);
        if (!call.ctx().entityUuid().equals(team.brainId())) {
            call.complete(ToolOutcome.failure("only the public coordinator can dispatch this team")); return;
        }
        String action=text(call,"action");
        if (action.equals("list")) { call.complete(ToolOutcome.success(team.runtime())); return; }
        var body=team.resolve(text(call,"body"));
        if (action.equals("stop")) { team.stop(body); call.complete(ToolOutcome.success("stop requested for " + body)); return; }
        if (!action.equals("run")) throw new IllegalArgumentException("action must be list, run or stop");
        String objective=text(call,"objective"),code=text(call,"code");
        if (objective.isBlank() || code.isBlank()) throw new IllegalArgumentException("objective and code are required");
        call.complete(ToolOutcome.success(team.run(body,"team-"+call.id(),objective,text(call,"resource"),code)));
    }
}
