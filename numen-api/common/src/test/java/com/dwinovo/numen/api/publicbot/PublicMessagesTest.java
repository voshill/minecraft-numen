package com.dwinovo.numen.api.publicbot;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PublicMessagesTest {
    @Test void threeBodiesHearOneBroadcastButDifferentMessagesAndTicksSurvive() {
        var messages = new PublicMessages();
        var a = UUID.randomUUID(); var b = UUID.randomUUID(); var c = UUID.randomUUID();
        assertTrue(messages.accepts(a, "server says hello", false, 1));
        assertFalse(messages.accepts(b, "server says hello", false, 1));
        assertFalse(messages.accepts(c, "server says hello", false, 1));
        assertTrue(messages.accepts(b, "different receipt", false, 1));
        assertTrue(messages.accepts(b, new String("server says hello"), false, 1));
        assertTrue(messages.accepts(b, "server says hello", true, 1));
        assertTrue(messages.accepts(b, "server says hello", false, 2));
    }
    @Test void repeatedMessagesToTheSameBodyAreNotLost() {
        var messages = new PublicMessages(); var a = UUID.randomUUID();
        assertTrue(messages.accepts(a, "again", false, 1));
        assertTrue(messages.accepts(a, "again", false, 1));
    }
    @Test void ownSpeechAndPanelEchoNeverFeedBackAndMuteIsExceptionSafe() {
        var messages = new PublicMessages(); var a = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> messages.withoutFeedback(() -> {
            assertFalse(messages.accepts(a, "my reply", false, 1));
            messages.withoutFeedback(() -> assertFalse(messages.accepts(a, "panel echo", false, 1)));
            throw new IllegalStateException("test");
        }));
        assertTrue(messages.accepts(a, "real server message", false, 1));
    }
}
