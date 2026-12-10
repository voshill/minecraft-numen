package com.dwinovo.numen.api.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.nio.file.Files;
import static org.junit.jupiter.api.Assertions.*;

class PersistentDifficultyTest {
    @Test void everyDifficultyIsPreservedWithoutChangingOtherProperties(@TempDir Path dir) throws Exception {
        var p=dir.resolve("server.properties");
        Files.writeString(p,"# config\r\ndifficulty=easy\r\nserver-port=25565\r\n");
        for (String value:java.util.List.of("hard","normal","peaceful","easy")) {
            PersistentDifficulty.save(p,value);
            assertEquals("# config\r\ndifficulty="+value+"\r\nserver-port=25565\r\n",Files.readString(p));
        }
    }
}
