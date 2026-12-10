package com.understory.moonlight;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;

/** VS-24：月光の筋・没腐の根・獣の配置状態と開閉状態の共有台帳。 */
public class MoonlightEnvironmentData extends SavedData {
    public static final String DATA_NAME = "understory_moonlight_env";

    private final Set<String> beamsPlaced = new HashSet<>();
    private final Set<String> gatesPlaced = new HashSet<>();
    private final Set<String> gatesOpen = new HashSet<>();
    private final Set<String> beastsPlaced = new HashSet<>();

    public static SavedData.Factory<MoonlightEnvironmentData> factory() {
        return new SavedData.Factory<>(MoonlightEnvironmentData::new, MoonlightEnvironmentData::load, null);
    }

    public static MoonlightEnvironmentData load(CompoundTag tag, HolderLookup.Provider registries) {
        MoonlightEnvironmentData data = new MoonlightEnvironmentData();
        data.beamsPlaced.addAll(Set.of(tag.getString("beams").split(";")));
        data.beamsPlaced.remove("");
        data.gatesPlaced.addAll(Set.of(tag.getString("gates").split(";")));
        data.gatesPlaced.remove("");
        data.gatesOpen.addAll(Set.of(tag.getString("open").split(";")));
        data.gatesOpen.remove("");
        data.beastsPlaced.addAll(Set.of(tag.getString("beasts").split(";")));
        data.beastsPlaced.remove("");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("beams", String.join(";", beamsPlaced));
        tag.putString("gates", String.join(";", gatesPlaced));
        tag.putString("open", String.join(";", gatesOpen));
        tag.putString("beasts", String.join(";", beastsPlaced));
        return tag;
    }

    public boolean markBeamPlaced(String id) {
        boolean added = beamsPlaced.add(id);
        if (added) {
            setDirty();
        }
        return added;
    }

    public boolean markGatePlaced(String id) {
        boolean added = gatesPlaced.add(id);
        if (added) {
            setDirty();
        }
        return added;
    }

    public boolean markBeastPlaced(String id) {
        boolean added = beastsPlaced.add(id);
        if (added) {
            setDirty();
        }
        return added;
    }

    public void markGateOpen(String id) {
        if (gatesOpen.add(id)) {
            setDirty();
        }
    }

    public boolean isGatePlaced(String id) {
        return gatesPlaced.contains(id);
    }

    public boolean isGateOpen(String id) {
        return gatesOpen.contains(id);
    }

    public int beamCount() {
        return beamsPlaced.size();
    }

    public int beastCount() {
        return beastsPlaced.size();
    }

    /** 検証用——状態を初期化する。 */
    public void reset() {
        beamsPlaced.clear();
        gatesPlaced.clear();
        gatesOpen.clear();
        beastsPlaced.clear();
        setDirty();
    }
}
