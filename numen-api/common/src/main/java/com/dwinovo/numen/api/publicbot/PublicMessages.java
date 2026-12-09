package com.dwinovo.numen.api.publicbot;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Main-thread shared-team broadcast filtering; private bots and command receipts are unaffected. */
public final class PublicMessages {
    private int muted;
    private int tick = Integer.MIN_VALUE;
    private record Message(Object content, boolean overlay) {
        @Override public boolean equals(Object other) {
            return other instanceof Message m && content == m.content && overlay == m.overlay;
        }
        @Override public int hashCode() { return 31 * System.identityHashCode(content) + Boolean.hashCode(overlay); }
    }
    private final Map<Message, UUID> heard = new HashMap<>();

    public void withoutFeedback(Runnable broadcast) {
        muted++;
        try { broadcast.run(); } finally { muted--; }
    }

    public boolean accepts(UUID body, Object content, boolean overlay, int now) {
        if (muted > 0) return false;
        if (tick != now) { heard.clear(); tick = now; }
        UUID first = heard.putIfAbsent(new Message(content, overlay), body);
        return first == null || first.equals(body);
    }
}
