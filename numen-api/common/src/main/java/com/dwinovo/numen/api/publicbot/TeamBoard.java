package com.dwinovo.numen.api.publicbot;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 群组每具身体最近一件委派任务;旧回执不能覆盖新任务,同一工具调用不能重复开工。 */
public final class TeamBoard {
    public record Job(String id, UUID body, String objective, String resource, String state, String receipt) {
        public boolean running() { return state.equals("running"); }
    }
    private final Map<UUID, Job> jobs = new LinkedHashMap<>();
    public List<Job> jobs() { return List.copyOf(jobs.values()); }
    public Job current(UUID body) { return jobs.get(body); }
    public Job byId(String id) { return jobs.values().stream().filter(j -> j.id().equals(id)).findFirst().orElse(null); }

    public void start(String id, UUID body, String objective, String resource) {
        if (byId(id) != null) throw new IllegalArgumentException("job id already recorded");
        if (current(body) != null && current(body).running()) throw new IllegalArgumentException("body already working");
        if (!resource.isBlank() && jobs.values().stream().anyMatch(j -> j.running() && resource.equals(j.resource()))) {
            throw new IllegalArgumentException("resource reserved by another body: " + resource);
        }
        jobs.put(body, new Job(id, body, objective, resource, "running", ""));
    }

    public boolean finish(UUID body, String id, String state, String receipt) {
        Job old = jobs.get(body);
        if (old == null || !old.id().equals(id) || !old.running()) return false;
        String bounded = receipt.length() > 6000 ? receipt.substring(0, 6000) + "…" : receipt;
        jobs.put(body, new Job(id, body, old.objective(), old.resource(), state, bounded));
        return true;
    }

    /** 程序不能跨进程续跑;原版任务槽可能重放动作,所以必须现场核对而不是自动重派脚本。 */
    public void recovered() {
        for (Job j : List.copyOf(jobs.values())) {
            if (j.running()) jobs.put(j.body(), new Job(j.id(), j.body(), j.objective(), "", "needs_review",
                    "Server restarted; program ended. Check the body's actual current task and inventory before replanning."));
        }
    }

    public JsonArray toJson() {
        JsonArray out = new JsonArray();
        for (Job j : jobs.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", j.id()); o.addProperty("body", j.body().toString());
            o.addProperty("objective", j.objective()); o.addProperty("resource", j.resource());
            o.addProperty("state", j.state()); o.addProperty("receipt", j.receipt()); out.add(o);
        }
        return out;
    }

    public static TeamBoard fromJson(JsonArray array) {
        TeamBoard out = new TeamBoard();
        for (var e : array) {
            JsonObject o = e.getAsJsonObject();
            Job j = new Job(o.get("id").getAsString(), UUID.fromString(o.get("body").getAsString()),
                    o.get("objective").getAsString(), o.get("resource").getAsString(),
                    o.get("state").getAsString(), o.get("receipt").getAsString());
            if (out.jobs.put(j.body(), j) != null) throw new IllegalArgumentException("duplicate body in team board");
        }
        return out;
    }
}
