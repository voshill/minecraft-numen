package com.dwinovo.numen.api.publicbot;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
class TeamBoardTest {
    @Test void independentBodiesReserveResourcesAndOldReceiptsCannotOverwriteNewWork() {
        var board=new TeamBoard();var a=UUID.randomUUID();var b=UUID.randomUUID();
        board.start("a1",a,"mine","iron-vein");
        assertThrows(IllegalArgumentException.class,()->board.start("a2",a,"farm","field"));
        assertThrows(IllegalArgumentException.class,()->board.start("b1",b,"mine","iron-vein"));
        board.start("b1",b,"farm","field");
        assertTrue(board.finish(a,"a1","done","10 iron"));
        board.start("a2",a,"farm","");
        assertFalse(board.finish(a,"a1","failed","late result"));
        assertEquals("a2",board.current(a).id());assertEquals("running",board.current(b).state());
        assertThrows(IllegalArgumentException.class,()->board.start("b1",a,"duplicate",""));
    }
    @Test void restartPreservesTargetsAndRequiresReviewInsteadOfReplayingWorldEdits() {
        var original=new TeamBoard();var a=UUID.randomUUID();var b=UUID.randomUUID();
        original.start("a",a,"build house","site");original.start("b",b,"farm","");
        original.finish(b,"b","done","harvested");
        var loaded=TeamBoard.fromJson(original.toJson());loaded.recovered();
        assertEquals("needs_review",loaded.current(a).state());assertEquals("",loaded.current(a).resource());
        assertEquals("build house",loaded.current(a).objective());assertEquals(original.current(b),loaded.current(b));
        assertFalse(loaded.finish(a,"a","done","stale callback"));
    }
    @Test void publicChatKeepsTheNameAndReplyTogetherWithoutHardLineBreaks() {
        assertEquals("Kevin，收到。 我现在去。",PublicControl.chatText("\nKevin，收到。\r\n\n  我现在去。\n"));
        assertEquals("",PublicControl.chatText(null));
        assertEquals("<bot> hello",PublicControl.chatText("<bot> hello"));
    }
}
