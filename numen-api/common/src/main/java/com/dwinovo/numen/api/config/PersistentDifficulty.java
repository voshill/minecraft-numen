package com.dwinovo.numen.api.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.regex.Pattern;

/** Keep only the dedicated server difficulty property in sync with the live world's setting. */
public final class PersistentDifficulty {
    private static final Pattern LINE = Pattern.compile("(?m)^difficulty=[^\\r\\n]*");
    private PersistentDifficulty() {}
    public static void save(Path file, String difficulty) throws IOException {
        if (!java.util.Set.of("peaceful", "easy", "normal", "hard").contains(difficulty))
            throw new IllegalArgumentException("invalid difficulty");
        String old = Files.readString(file, StandardCharsets.ISO_8859_1);
        var match = LINE.matcher(old);
        String next = match.find() ? match.replaceAll("difficulty=" + difficulty)
                : old + (old.endsWith("\n") ? "" : "\n") + "difficulty=" + difficulty + "\n";
        if (!old.equals(next)) Files.writeString(file, next, StandardCharsets.ISO_8859_1);
    }
}
