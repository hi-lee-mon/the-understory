package com.understory.moonlight;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;

/** VS-24：戦闘スコープの45秒月齢状態機械。ワールド時刻ではなく共有層の戦闘状態として保持する。 */
public class MoonlightCycleData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_moonlight_cycle";

    public enum Phase {
        WANING(280, 3, "欠け"),
        HALF(240, 6, "半月"),
        WAXING(280, 7, "満ち"),
        FULL_MOON_WINDOW(100, 0, "満月窓");

        private final int durationTicks;
        private final int displayMoonPhase;
        private final String label;

        Phase(int durationTicks, int displayMoonPhase, String label) {
            this.durationTicks = durationTicks;
            this.displayMoonPhase = displayMoonPhase;
            this.label = label;
        }

        public int durationTicks() { return durationTicks; }
        public int displayMoonPhase() { return displayMoonPhase; }
        public String label() { return label; }

        public Phase next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public static Phase byName(String name) {
            for (Phase phase : values()) {
                if (phase.name().equalsIgnoreCase(name)) {
                    return phase;
                }
            }
            return WANING;
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private boolean active;
    private Phase phase = Phase.WANING;
    private int phaseTicks;
    private int cyclesCompleted;
    private int transitionCount;
    private int fullMoonWindowCount;
    private long lastTransitionGameTime = -1L;
    private long lastFullMoonWindowGameTime = -1L;

    public static MoonlightCycleData create() {
        return new MoonlightCycleData();
    }

    public static MoonlightCycleData load(CompoundTag tag, HolderLookup.Provider registries) {
        MoonlightCycleData data = new MoonlightCycleData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;
        data.active = tag.getBoolean("active");
        data.phase = Phase.byName(tag.getString("phase"));
        data.phaseTicks = tag.getInt("phase_ticks");
        data.cyclesCompleted = tag.getInt("cycles_completed");
        data.transitionCount = tag.getInt("transition_count");
        data.fullMoonWindowCount = tag.getInt("full_moon_window_count");
        data.lastTransitionGameTime = tag.contains("last_transition_at") ? tag.getLong("last_transition_at") : -1L;
        data.lastFullMoonWindowGameTime = tag.contains("last_full_window_at") ? tag.getLong("last_full_window_at") : -1L;
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putBoolean("active", active);
        tag.putString("phase", phase.name().toLowerCase(java.util.Locale.ROOT));
        tag.putInt("phase_ticks", phaseTicks);
        tag.putInt("cycles_completed", cyclesCompleted);
        tag.putInt("transition_count", transitionCount);
        tag.putInt("full_moon_window_count", fullMoonWindowCount);
        if (lastTransitionGameTime >= 0L) {
            tag.putLong("last_transition_at", lastTransitionGameTime);
        }
        if (lastFullMoonWindowGameTime >= 0L) {
            tag.putLong("last_full_window_at", lastFullMoonWindowGameTime);
        }
        return tag;
    }

    public boolean active() { return active; }
    public Phase phase() { return phase; }
    public int phaseTicks() { return phaseTicks; }
    public int cyclesCompleted() { return cyclesCompleted; }
    public int transitionCount() { return transitionCount; }
    public int fullMoonWindowCount() { return fullMoonWindowCount; }
    public long lastTransitionGameTime() { return lastTransitionGameTime; }
    public long lastFullMoonWindowGameTime() { return lastFullMoonWindowGameTime; }

    public int cycleTicks() {
        int elapsed = phaseTicks;
        for (Phase value : Phase.values()) {
            if (value.ordinal() < phase.ordinal()) {
                elapsed += value.durationTicks();
            }
        }
        return elapsed;
    }

    public void activate() {
        if (!active) {
            active = true;
            setDirty();
        }
    }

    /** @return 転相が起きた場合 true。 */
    public boolean tick(long gameTime) {
        if (!active) {
            return false;
        }
        phaseTicks++;
        if (phaseTicks < phase.durationTicks()) {
            if (phaseTicks % 20 == 0) {
                setDirty();
            }
            return false;
        }
        Phase previous = phase;
        phase = phase.next();
        phaseTicks = 0;
        transitionCount++;
        lastTransitionGameTime = gameTime;
        if (phase == Phase.WANING && previous == Phase.FULL_MOON_WINDOW) {
            cyclesCompleted++;
        }
        if (phase == Phase.FULL_MOON_WINDOW) {
            fullMoonWindowCount++;
            lastFullMoonWindowGameTime = gameTime;
        }
        setDirty();
        return true;
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        MoonlightCycleData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        active = snapshot.active;
        phase = snapshot.phase;
        phaseTicks = snapshot.phaseTicks;
        cyclesCompleted = snapshot.cyclesCompleted;
        transitionCount = snapshot.transitionCount;
        fullMoonWindowCount = snapshot.fullMoonWindowCount;
        lastTransitionGameTime = snapshot.lastTransitionGameTime;
        lastFullMoonWindowGameTime = snapshot.lastFullMoonWindowGameTime;
        setDirty();
    }

    public void resetForTest() {
        schemaVersion = CURRENT_SCHEMA_VERSION;
        active = false;
        phase = Phase.WANING;
        phaseTicks = 0;
        cyclesCompleted = 0;
        transitionCount = 0;
        fullMoonWindowCount = 0;
        lastTransitionGameTime = -1L;
        lastFullMoonWindowGameTime = -1L;
        setDirty();
    }

    public static Factory<MoonlightCycleData> factory() {
        return new Factory<>(MoonlightCycleData::create, MoonlightCycleData::load);
    }
}
