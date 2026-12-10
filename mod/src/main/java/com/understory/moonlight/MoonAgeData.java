package com.understory.moonlight;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;

/** VS-24：戦闘スコープ月齢状態機械の共有状態。 */
public class MoonAgeData extends SavedData {
    private boolean active;
    private long startGameTime;
    private int lastPhase = -1;
    private int transitionCount;
    private long lastTransitionTick;

    public static SavedData.Factory<MoonAgeData> factory() {
        return new SavedData.Factory<>(MoonAgeData::new, MoonAgeData::load, null);
    }

    public static MoonAgeData load(CompoundTag tag, HolderLookup.Provider registries) {
        MoonAgeData data = new MoonAgeData();
        data.active = tag.getBoolean("active");
        data.startGameTime = tag.getLong("start");
        data.lastPhase = tag.getInt("last_phase");
        data.transitionCount = tag.getInt("transition_count");
        data.lastTransitionTick = tag.getLong("last_transition_tick");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("active", active);
        tag.putLong("start", startGameTime);
        tag.putInt("last_phase", lastPhase);
        tag.putInt("transition_count", transitionCount);
        tag.putLong("last_transition_tick", lastTransitionTick);
        return tag;
    }

    public void start(long gameTime) {
        active = true;
        startGameTime = gameTime;
        lastPhase = -1;
        transitionCount = 0;
        lastTransitionTick = gameTime;
        setDirty();
    }

    public void stop() {
        active = false;
        setDirty();
    }

    public void recordTransition(int phase, long gameTime) {
        lastPhase = phase;
        transitionCount++;
        lastTransitionTick = gameTime;
        setDirty();
    }

    public boolean active() {
        return active;
    }

    public long startGameTime() {
        return startGameTime;
    }

    public int lastPhase() {
        return lastPhase;
    }

    public int transitionCount() {
        return transitionCount;
    }

    public long lastTransitionTick() {
        return lastTransitionTick;
    }
}
