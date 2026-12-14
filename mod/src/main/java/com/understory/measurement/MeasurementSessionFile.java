package com.understory.measurement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 既存JSONLの先頭meta・terminal event・partial lineを読むだけのscanner。行を書き換えない。 */
public final class MeasurementSessionFile {
    private MeasurementSessionFile() {
    }

    public record Probe(
            boolean exists,
            boolean empty,
            boolean valid,
            boolean closed,
            boolean endsWithNewline,
            long sizeBytes) {
    }

    public static Probe probe(Path path) {
        if (!Files.isRegularFile(path)) {
            return new Probe(false, true, true, false, true, 0L);
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            if (bytes.length == 0) {
                return new Probe(true, true, true, false, true, 0L);
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            boolean endsWithNewline = text.endsWith("\n");
            String[] lines = text.split("\n", -1);
            String firstValidEvent = null;
            boolean closed = false;
            int limit = endsWithNewline ? lines.length : lines.length - 1;
            for (int i = 0; i < limit; i++) {
                String line = lines[i].trim();
                if (line.isEmpty()) {
                    continue;
                }
                try {
                    JsonObject object = JsonParser.parseString(line).getAsJsonObject();
                    if (!object.has("event")) {
                        continue;
                    }
                    String event = object.get("event").getAsString();
                    if (firstValidEvent == null) {
                        firstValidEvent = event;
                    }
                    if (MeasurementEvents.SESSION_END.equals(event) || MeasurementEvents.PLAYER_QUIT.equals(event)) {
                        closed = true;
                    }
                } catch (Exception ignored) {
                    // 壊れたcomplete lineは欠測としてanalyzer側が数える。再開判定だけは最後まで読む。
                }
            }
            boolean valid = MeasurementEvents.SESSION_META.equals(firstValidEvent);
            return new Probe(true, false, valid, closed, endsWithNewline, bytes.length);
        } catch (IOException e) {
            return new Probe(true, false, false, false, false, -1L);
        }
    }
}
