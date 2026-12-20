package com.understory.foreign;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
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
    private static final int CENTER_INDEX_CELL_SIZE = 64;

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, ForeignSite> sites = new LinkedHashMap<>();
    private transient long nextInsertionOrder;
    private transient long structureVersion;
    private transient long indexedStructureVersion = -1L;
    private transient Map<Long, List<ForeignSite>> centerIndex = Map.of();
    private transient int indexedMaxSiteRadius;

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
        private transient long insertionOrder;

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

    public static ForeignWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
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
            site.insertionOrder = data.nextInsertionOrder++;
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
        nextInsertionOrder = 0L;
        for (ForeignSite site : snapshot.sites.values()) {
            site.insertionOrder = nextInsertionOrder++;
            sites.put(site.id, site);
        }
        structureVersion++;
        setDirty();
    }

    /** 読み取り専用で返す。中心indexを stale にしないため、siteの追加/削除はputSite/removeSite/clearSitesを使う。 */
    public Map<String, ForeignSite> sites() {
        return Collections.unmodifiableMap(sites);
    }

    public Optional<ForeignSite> site(String id) {
        return Optional.ofNullable(sites.get(id));
    }

    /** site台帳の追加・削除・復元をまたぐ変更世代。measurementのprime cacheだけが使う。 */
    public long siteStructureVersion() {
        return structureVersion;
    }

    public ForeignSite putSite(String id, String kind, BlockPos center, int radius, int variant, UUID owner) {
        return putSite(id, kind, center, radius, variant, owner, GENERATION_RUNTIME_IMMEDIATE);
    }

    public ForeignSite putSite(String id, String kind, BlockPos center, int radius, int variant, UUID owner, String generationMode) {
        ForeignSite existing = sites.get(id);
        long insertionOrder = existing == null ? nextInsertionOrder++ : existing.insertionOrder;
        ForeignSite site = new ForeignSite(id, kind, center.immutable().asLong(), radius, variant, owner, false, generationMode, 0);
        site.insertionOrder = insertionOrder;
        sites.put(id, site);
        structureVersion++;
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
            structureVersion++;
            setDirty();
        }
    }

    public void clearSites() {
        if (!sites.isEmpty()) {
            sites.clear();
            structureVersion++;
            setDirty();
        }
    }

    /**
     * 中心までの水平距離が半径以内のsiteを、既存台帳の挿入順で返す。
     * 64B cellの中心indexを使い、player tickごとの全件scanを避ける。
     */
    public List<ForeignSite> sitesNear(BlockPos pos, double horizontalRadius) {
        if (horizontalRadius < 0.0D) {
            return List.of();
        }
        ensureCenterIndex();
        int cellRange = Math.max(1, (int) Math.ceil(horizontalRadius / CENTER_INDEX_CELL_SIZE));
        int centerCellX = Math.floorDiv(pos.getX(), CENTER_INDEX_CELL_SIZE);
        int centerCellZ = Math.floorDiv(pos.getZ(), CENTER_INDEX_CELL_SIZE);
        double radiusSqr = horizontalRadius * horizontalRadius;
        Map<String, ForeignSite> candidates = new LinkedHashMap<>();
        for (int dx = -cellRange; dx <= cellRange; dx++) {
            for (int dz = -cellRange; dz <= cellRange; dz++) {
                List<ForeignSite> bucket = centerIndex.get(indexKey(centerCellX + dx, centerCellZ + dz));
                if (bucket == null) {
                    continue;
                }
                for (ForeignSite site : bucket) {
                    BlockPos center = site.centerPos();
                    double horizontal = horizontalDistanceSqr(pos, center);
                    if (horizontal <= radiusSqr) {
                        candidates.putIfAbsent(site.id, site);
                    }
                }
            }
        }
        List<ForeignSite> ordered = new ArrayList<>(candidates.values());
        ordered.sort(Comparator.comparingLong(site -> site.insertionOrder));
        return List.copyOf(ordered);
    }

    /** 中心までの水平距離が半径以内のforeign siteだけを、既存台帳の挿入順で返す。 */
    public List<ForeignSite> foreignSitesNear(BlockPos pos, double horizontalRadius) {
        List<ForeignSite> result = new ArrayList<>();
        for (ForeignSite site : sitesNear(pos, horizontalRadius)) {
            if (site.isForeign()) {
                result.add(site);
            }
        }
        return List.copyOf(result);
    }

    /**
     * 中心が `max(minimumRadius, site.radius)` 以内にあるforeign siteを返す。
     * 候補はindex内の最大site半径で広く取り、厳密な半径はsiteごとに判定する。
     */
    public List<ForeignSite> foreignSitesWithinOwnRadius(BlockPos pos, int minimumRadius) {
        if (minimumRadius < 0) {
            return List.of();
        }
        ensureCenterIndex();
        List<ForeignSite> result = new ArrayList<>();
        for (ForeignSite site : foreignSitesNear(pos, Math.max(minimumRadius, indexedMaxSiteRadius))) {
            double allowedRadius = Math.max(minimumRadius, site.radius);
            if (horizontalDistanceSqr(pos, site.centerPos()) <= allowedRadius * allowedRadius) {
                result.add(site);
            }
        }
        return List.copyOf(result);
    }

    /** index構築時点のsite半径の最大値。候補queryの保守半径に使う。 */
    public int maxSiteRadius() {
        ensureCenterIndex();
        return indexedMaxSiteRadius;
    }

    private void ensureCenterIndex() {
        if (indexedStructureVersion == structureVersion) {
            return;
        }
        Map<Long, List<ForeignSite>> index = new LinkedHashMap<>();
        int maxRadius = 0;
        for (ForeignSite site : sites.values()) {
            BlockPos center = site.centerPos();
            int cellX = Math.floorDiv(center.getX(), CENTER_INDEX_CELL_SIZE);
            int cellZ = Math.floorDiv(center.getZ(), CENTER_INDEX_CELL_SIZE);
            index.computeIfAbsent(indexKey(cellX, cellZ), key -> new ArrayList<>()).add(site);
            maxRadius = Math.max(maxRadius, site.radius);
        }
        centerIndex = index;
        indexedMaxSiteRadius = maxRadius;
        indexedStructureVersion = structureVersion;
    }

    private static long indexKey(int cellX, int cellZ) {
        return ((long) cellX << 32) | (cellZ & 0xffffffffL);
    }

    private static double horizontalDistanceSqr(BlockPos pos, BlockPos center) {
        double dx = center.getX() - pos.getX();
        double dz = center.getZ() - pos.getZ();
        return dx * dx + dz * dz;
    }

    private static int siteTagSchemaVersion(CompoundTag tag) {
        return tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
    }

    public static Factory<ForeignWorldData> factory() {
        return new Factory<>(ForeignWorldData::create, ForeignWorldData::load);
    }
}
