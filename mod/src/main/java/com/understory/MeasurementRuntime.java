package com.understory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * measurement利用可否を製品側から判定する境界。
 * measurement packageを参照せず、build markerとclass resourceの実在だけを見る。
 */
public final class MeasurementRuntime {
    private static final String BUILD_RESOURCE = "/META-INF/understory-build.properties";
    private static final String MARKER_RESOURCE = "/META-INF/understory-measurement-build.properties";
    private static final String MEASUREMENT_MARKER_RESOURCE = "com/understory/measurement/MeasurementService.class";

    private static final MeasurementRuntime INSTANCE = load();

    private final String modVersion;
    private final String commitSha;
    private final boolean playtestBuild;

    private MeasurementRuntime(String modVersion, String commitSha, boolean playtestBuild) {
        this.modVersion = modVersion;
        this.commitSha = commitSha;
        this.playtestBuild = playtestBuild;
    }

    public static MeasurementRuntime get() {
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

    public static boolean measurementClassesPresent() {
        return MeasurementRuntime.class.getClassLoader().getResource(MEASUREMENT_MARKER_RESOURCE) != null;
    }

    /** 行動計測のlistener/network/client経路を登録してよいか。公開buildでは登録自体をしない。 */
    public static boolean measurementCollectionAvailable() {
        return get().playtestBuild() && measurementClassesPresent();
    }

    private static MeasurementRuntime load() {
        Properties build = read(BUILD_RESOURCE);
        Properties marker = read(MARKER_RESOURCE);
        String modVersion = build.getProperty("mod_version", "dev");
        String commitSha = build.getProperty("commit_sha", "dev");
        boolean playtest = Boolean.parseBoolean(marker.getProperty("playtest", "false"));
        return new MeasurementRuntime(modVersion, commitSha, playtest);
    }

    private static Properties read(String resource) {
        Properties properties = new Properties();
        try (InputStream input = MeasurementRuntime.class.getResourceAsStream(resource)) {
            if (input != null) {
                properties.load(input);
            }
        } catch (IOException ignored) {
            // 欠落resourceはdev/false側へ倒す。ここで落とすと本番起動を壊すため握りつぶす。
        }
        return properties;
    }
}
