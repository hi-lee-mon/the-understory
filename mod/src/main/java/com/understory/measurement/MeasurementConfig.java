package com.understory.measurement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** server起動時に一度だけ読む計測config。壊れたconfigは有効化せず警告だけ残す。 */
public record MeasurementConfig(
        boolean enabled,
        String outputDir,
        Map<UUID, TesterMapping> testers,
        List<String> warnings) {
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]+");
    public static final String DEFAULT_OUTPUT_DIR = "logs/understory/measurement";

    public record TesterMapping(String testerId, String sessionId) {
    }

    public static MeasurementConfig disabled(String warning) {
        return new MeasurementConfig(false, DEFAULT_OUTPUT_DIR, Map.of(), warning.isEmpty() ? List.of() : List.of(warning));
    }

    public static MeasurementConfig load(Path path) {
        if (!Files.isRegularFile(path)) {
            return disabled("");
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            boolean enabled = root.has("enabled") && root.get("enabled").getAsBoolean();
            String outputDir = root.has("output_dir") ? root.get("output_dir").getAsString() : DEFAULT_OUTPUT_DIR;
            if (!isSafeRelativeOutputDir(outputDir)) {
                return disabled("measurement config output_dir is unsafe: " + outputDir);
            }
            Map<UUID, TesterMapping> testers = new LinkedHashMap<>();
            java.util.Set<String> usedTesterSessions = new java.util.HashSet<>();
            if (root.has("testers") && !root.get("testers").isJsonObject()) {
                return disabled("measurement config testers must be an object");
            }
            if (root.has("testers") && root.get("testers").isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("testers").entrySet()) {
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(entry.getKey());
                    } catch (IllegalArgumentException e) {
                        return disabled("measurement config tester key is not a UUID");
                    }
                    JsonObject mapping = entry.getValue().getAsJsonObject();
                    String testerId = mapping.has("tester_id") ? mapping.get("tester_id").getAsString() : "";
                    String sessionId = mapping.has("session_id") ? mapping.get("session_id").getAsString() : "";
                    if (!isSafeId(testerId) || !isSafeId(sessionId) || "SERVER".equalsIgnoreCase(testerId) || "SERVER".equalsIgnoreCase(sessionId)) {
                        return disabled("measurement config contains unsafe or reserved tester/session id");
                    }
                    if (!usedTesterSessions.add(testerId + "|" + sessionId)) {
                        return disabled("measurement config contains duplicate tester/session mapping");
                    }
                    testers.put(uuid, new TesterMapping(testerId, sessionId));
                }
            }
            return new MeasurementConfig(enabled, outputDir, Map.copyOf(testers), List.of());
        } catch (IOException | RuntimeException e) {
            return disabled("measurement config could not be parsed: " + e.getClass().getSimpleName());
        }
    }

    public static boolean isSafeId(String value) {
        return value != null && !value.isEmpty() && value.length() <= 64 && SAFE_ID.matcher(value).matches();
    }

    public static boolean isSafeRelativeOutputDir(String value) {
        if (value == null || value.isEmpty() || value.length() > 160 || value.startsWith("/") || value.matches("^[A-Za-z]:.*")
                || !value.matches("[A-Za-z0-9_./-]+")) {
            return false;
        }
        String normalized = value;
        for (String part : normalized.split("/")) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                return false;
            }
        }
        return true;
    }

    public StringTester testerFor(UUID uuid, String seed) {
        TesterMapping mapping = testers.get(uuid);
        if (mapping != null) {
            return new StringTester(mapping.testerId(), mapping.sessionId(), false);
        }
        String digest = sha256(uuid + ":" + seed);
        String suffix = digest.substring(0, 10);
        return new StringTester("P-" + suffix, "P-" + suffix + "-S1", true);
    }

    public record StringTester(String testerId, String sessionId, boolean generated) {
    }

    private static String sha256(String value) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (byte b : bytes) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
