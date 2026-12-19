package com.understory.measurement;

/** server起動時に固定する三段計測gate。/reloadでconfigを読み直さない。 */
public final class MeasurementGate {
    private static MeasurementGate instance;

    private final MeasurementConfig config;
    private final boolean propertyEnabled;
    private final boolean playtestBuild;
    private final boolean active;

    private MeasurementGate(MeasurementConfig config, boolean propertyEnabled, boolean playtestBuild) {
        this.config = config;
        this.propertyEnabled = propertyEnabled;
        this.playtestBuild = playtestBuild;
        this.active = config.enabled() && propertyEnabled && playtestBuild;
    }

    public static synchronized MeasurementGate get() {
        if (instance == null) {
            boolean property = Boolean.parseBoolean(System.getProperty("understory.measurement.playtest", "false"));
            boolean playtest = com.understory.MeasurementRuntime.get().playtestBuild();
            MeasurementConfig config = MeasurementConfig.disabled("");
            if (property && playtest) {
                config = MeasurementConfig.load(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("understory-measurement.json"));
            }
            instance = new MeasurementGate(config, property, playtest);
        }
        return instance;
    }

    /** server停止後だけ次回起動でconfigを読み直せるようにする。稼働中の/reloadでは呼ばない。 */
    public static synchronized void resetAfterServerStop() {
        instance = null;
    }

    public MeasurementConfig config() {
        return config;
    }

    public boolean propertyEnabled() {
        return propertyEnabled;
    }

    public boolean playtestBuild() {
        return playtestBuild;
    }

    public boolean active() {
        return active;
    }
}
