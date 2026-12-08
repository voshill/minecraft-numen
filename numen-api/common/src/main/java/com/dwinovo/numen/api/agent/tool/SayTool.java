package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.brain.CompanionLoops;
import java.util.Map;

/** 长任务之前也能说话:经同一份历史、面板与 Voice 出口送出,不把 print 当聊天。 */
public final class SayTool implements NumenTool {
    @Override public String name() { return "say"; }
    @Override public String description() {
        return "Says text aloud to the players now, even before starting a long-running lua program. "
                + "Use this for a reply or a short work announcement. Reasoning, Lua comments and print output "
                + "are not speech. Do not repeat the same words in your final response.";
    }
    @Override public ToolHints hints() { return new ToolHints("Speak to players", false, true, false, false); }
    @Override public Map<String, Object> parameterSchema() {
        return Schema.object().string("text", "The actual words players should hear.").build();
    }
    @Override public void invoke(ToolCall call) {
        var text = call.args().get("text");
        if (text == null || !text.isJsonPrimitive() || !text.getAsJsonPrimitive().isString()
                || text.getAsString().isBlank()) {
            call.complete(ToolOutcome.failure("text must be a nonempty string"));
            return;
        }
        var loop = CompanionLoops.get(call.ctx().entityUuid());
        if (loop.isEmpty()) {
            call.complete(ToolOutcome.failure("no brain is available to speak"));
            return;
        }
        loop.get().sayDuringTool(text.getAsString().strip());
        call.complete(ToolOutcome.success("spoken to players"));
    }
}
