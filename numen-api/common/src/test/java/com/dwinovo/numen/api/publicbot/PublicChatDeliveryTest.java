package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.brain.Feed;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PublicChatDeliveryTest {
    @Test
    void publicRepliesKeepTheirPayloadAfterTheDeliveryMarker() {
        List<Feed> events = List.of(new Feed.Delta("hello", "reason"), new Feed.Replied("hello", false));
        assertEquals(List.of(new Feed.ChatDelivery(true), events.get(0), events.get(1)),
                Feed.listFromJson(Feed.toJson(PublicPanel.publicFeed(events))));
        assertEquals(2, events.size());
    }

    @Test
    void anEmptySnapshotStillIdentifiesServerChatBeforeTheFirstInput() {
        assertEquals(List.of(new Feed.ChatDelivery(true)), PublicPanel.publicFeed(List.of()));
    }
}
