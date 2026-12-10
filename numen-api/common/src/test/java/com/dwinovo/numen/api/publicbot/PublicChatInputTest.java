package com.dwinovo.numen.api.publicbot;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PublicChatInputTest {
    @Test void englishNamesCanTouchChineseInstructions() {
        assertTrue(PublicChat.mentions("sol先停下", "sol"));
        assertTrue(PublicChat.mentions("让terra去挖矿", "terra"));
        assertTrue(PublicChat.mentions("@LUNA，回来", "luna"));
        assertTrue(PublicChat.mentions("sol，收到吗", "sol"));
    }
    @Test void partialPlayerNamesAreNotMentions() {
        assertFalse(PublicChat.mentions("solstice", "sol"));
        assertFalse(PublicChat.mentions("console", "sol"));
        assertFalse(PublicChat.mentions("sol_2", "sol"));
        assertFalse(PublicChat.mentions("_sol", "sol"));
        assertFalse(PublicChat.mentions("", ""));
    }
}
