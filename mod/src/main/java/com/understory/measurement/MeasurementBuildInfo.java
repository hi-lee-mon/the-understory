package com.understory.measurement;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Gradle生成resourceから読むbuild識別子。resource欠落時はdevとして扱う。 */
public final class MeasurementBuildInfo {
    private static final String BUILD_RESOURCE = "/META-INF/understory-build.properties";
    private static final String MARKER_RESOURCE = "/META-INF/understory-measurement-build.properties";

    private static final MeasurementBuildInfo INSTANCE = load();

    private final String modVersion;
    private final String commitSha;
    private final boolean playtestBuild;

    private MeasurementBuildInfo(String modVersion, String commitSha, boolean playtestBuild) {
        this.modVersion = modVersion;
        this.commitSha = commitSha;
        this.playtestBuild = playtestBuild;
    }

    public static MeasurementBuildInfo get() {
        return INSTANCE;
    }

    public String modVersion() {
        return modVersion;
    }

    public String commitSha() {
        return commitSha;
    }

    public String build() {
        if ("dev".equals(commitSha)) {
            return modVersion + "-dev";
        }
        return modVersion + "-" + commitSha;
    }

    public boolean playtestBuild() {
        return playtestBuild;
    }

    private static MeasurementBuildInfo load() {
        Properties build = read(BUILD_RESOURCE);
        Properties marker = read(MARKER_RESOURCE);
        String modVersion = build.getProperty("mod_version", "dev");
        String commitSha = build.getProperty("commit_sha", "dev");
        boolean playtest = Boolean.parseBoolean(marker.getProperty("playtest", "false"));
        return new MeasurementBuildInfo(modVersion, commitSha, playtest);
    }

    private static Properties read(String resource) {
        Properties properties = new Properties();
        try (InputStream input = MeasurementBuildInfo.class.getResourceAsStream(resource)) {
            if (input != null) {
                properties.load(input);
            }
        } catch (IOException ignored) {
            // 欠落resourceはdev/false側へ倒す。ここで落とすと本番起動を壊すため握りつぶす。
        }
        return properties;
    }
}
