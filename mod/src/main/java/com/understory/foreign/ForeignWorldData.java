package com.understory.foreign;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * S2-01：現実側の縁の地・異物チャンクの論理台帳。
 * 可視化は実ブロックへ重ねる偽表示なので、表示位置ごとに生成時の実ブロック状態も保持し、
 * 現実側の変更を検出したら偽表示を外せるようにする。
 */
public class ForeignWorldData extends SavedData {
    public static final String DATA_NAME = "understory_foreign_world";
    public static final String KIND_FOREIGN = "foreign";
    public static final String KIND_EDGE_LAND = "edge_land";
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final String GENERATION_RUNTIME_LEGACY = "runtime_legacy";
    public static final String GENERATION_RUNTIME_IMMEDIATE = "runtime_immediate";
    public static final String GENERATION_WORLDGEN_STAGED = "worldgen_staged";
    public static final String GENERATION_WORLDGEN_READY = "worldgen_ready";
    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, ForeignSite> sites = new LinkedHashMap<>();

    public record OverlayBlock(BlockState baseState, BlockState fakeState) {
    }

    public static class ForeignSite {
        public final String id;
        public final String kind;
        public final long center;
        public final int radius;
        public final int variant;
        public final UUID owner;
        public boolean edgeBuilt;
        public String generationMode;
        public int overlayCursor;
        public final Map<BlockPos, OverlayBlock> overlayBlocks = new LinkedHashMap<>();

        ForeignSite(String id, String kind, long center, int radius, int variant, UUID owner, boolean edgeBuilt,
                    String generationMode, int overlayCursor) {
            this.id = id;
            this.kind = kind;
            this.center = center;
            this.radius = radius;
            this.variant = variant;
            this.owner = owner;
            this.edgeBuilt = edgeBuilt;
            this.generationMode = generationMode;
            this.overlayCursor = overlayCursor;
        }

        public boolean isWorldgenComplete() {
            return GENERATION_WORLDGEN_READY.equals(generationMode)
                    || GENERATION_RUNTIME_LEGACY.equals(generationMode)
                    || GENERATION_RUNTIME_IMMEDIATE.equals(generationMode);
        }

        public BlockPos centerPos() {
            return BlockPos.of(center);
        }

        public boolean isForeign() {
            return KIND_FOREIGN.equals(kind);
        }

        public boolean isEdgeLand() {
            return KIND_EDGE_LAND.equals(kind);
        }
    }

    public static ForeignWorldData create() {
        return new ForeignWorldData();
    }

    public static ForeignWorldData load(CompoundTag tag, HolderLookup.Provider registries) {
        ForeignWorldData data = new ForeignWorldData();
        data.schemaVersion = siteTagSchemaVersion(tag);
        ListTag siteList = tag.getList("sites", Tag.TAG_COMPOUND);
        for (int i = 0; i < siteList.size(); i++) {
            CompoundTag siteTag = siteList.getCompound(i);
            UUID owner = siteTag.hasUUID("owner") ? siteTag.getUUID("owner") : null;
            ForeignSite site = new ForeignSite(
                    siteTag.getString("id"),
                    siteTag.getString("kind"),
                    siteTag.getLong("center"),
                    siteTag.getInt("radius"),
                    siteTag.getInt("variant"),
                    owner,
                    siteTag.getBoolean("edge_built"),
                    siteTag.contains("generation_mode")
                            ? siteTag.getString("generation_mode")
                            : GENERATION_RUNTIME_LEGACY,
                    siteTag.getInt("overlay_cursor"));

            ListTag overlays = siteTag.getList("overlays", Tag.TAG_COMPOUND);
            for (int j = 0; j < overlays.size(); j++) {
                CompoundTag overlayTag = overlays.getCompound(j);
                site.overlayBlocks.put(
                        BlockPos.of(overlayTag.getLong("pos")),
                        new OverlayBlock(
                                NbtUtils.readBlockState(registries.lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), overlayTag.getCompound("base")),
                                NbtUtils.readBlockState(registries.lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), overlayTag.getCompound("fake"))));
            }
            data.sites.put(site.id, site);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = CURRENT_SCHEMA_VERSION;
        tag.putInt("schema_version", schemaVersion);
        ListTag siteList = new ListTag();
        for (ForeignSite site : sites.values()) {
            CompoundTag siteTag = new CompoundTag();
            siteTag.putString("id", site.id);
            siteTag.putString("kind", site.kind);
            siteTag.putLong("center", site.center);
            siteTag.putInt("radius", site.radius);
            siteTag.putInt("variant", site.variant);
            if (site.owner != null) {
                siteTag.putUUID("owner", site.owner);
            }
            siteTag.putBoolean("edge_built", site.edgeBuilt);
            siteTag.putString("generation_mode", site.generationMode);
            siteTag.putInt("overlay_cursor", site.overlayCursor);

            ListTag overlays = new ListTag();
            for (Map.Entry<BlockPos, OverlayBlock> entry : site.overlayBlocks.entrySet()) {
                CompoundTag overlayTag = new CompoundTag();
                overlayTag.putLong("pos", entry.getKey().asLong());
                overlayTag.put("base", NbtUtils.writeBlockState(entry.getValue().baseState()));
                overlayTag.put("fake", NbtUtils.writeBlockState(entry.getValue().fakeState()));
                overlays.add(overlayTag);
            }
            siteTag.put("overlays", overlays);
            siteList.add(siteTag);
        }
        tag.put("sites", siteList);
        return tag;
    }

    /** 検証が既存ワールドを汚さないよう、保存形式スナップショットから復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        ForeignWorldData snapshot = load(tag, registries);
        sites.clear();
        sites.putAll(snapshot.sites);
        setDirty();
    }

    public Map<String, ForeignSite> sites() {
        return sites;
    }

    public Optional<ForeignSite> site(String id) {
        return Optional.ofNullable(sites.get(id));
    }

    public ForeignSite putSite(String id, String kind, BlockPos center, int radius, int variant, UUID owner) {
        return putSite(id, kind, center, radius, variant, owner, GENERATION_RUNTIME_IMMEDIATE);
    }

    public ForeignSite putSite(String id, String kind, BlockPos center, int radius, int variant, UUID owner, String generationMode) {
        ForeignSite site = new ForeignSite(id, kind, center.immutable().asLong(), radius, variant, owner, false, generationMode, 0);
        sites.put(id, site);
        setDirty();
        return site;
    }

    public void markStagingProgress(ForeignSite site, int cursor) {
        site.overlayCursor = cursor;
        setDirty();
    }

    public void markWorldgenReady(ForeignSite site) {
        site.generationMode = GENERATION_WORLDGEN_READY;
        setDirty();
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public void removeSite(String id) {
        if (sites.remove(id) != null) {
            setDirty();
        }
    }

    private static int siteTagSchemaVersion(CompoundTag tag) {
        return tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
    }

    public static Factory<ForeignWorldData> factory() {
        return new Factory<>(ForeignWorldData::create, ForeignWorldData::load);
    }
}
