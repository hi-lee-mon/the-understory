package com.understory.discard;

import com.mojang.serialization.DataResult;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ReefLayoutDefinitions.AllocationRegion;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * VS-12：自分の捨て場の位置割当・生成状態・着弾/届き先解決。
 *
 * 位置割当は共有層（SavedData）、生成履歴は個別層（AttachmentType）が本権威。
 * オフライン所有者でも、playerdata に保存された個別層を読んで生成状態を解決する。
 * 共有層の割当は国側に実在する区画の索引であり、生成状態そのものには使わない。
 */
public final class DiscardSiteService {
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final String ATTACHMENTS_KEY = "neoforge:attachments";
    private static final String PLAYER_DISCARDS_KEY = TheUnderstory.MODID + ":player_discards";

    public enum DiscardObjectKind {
        ORIGIN_OBJECT,
        GARBAGE,
        MOLDER_MATERIAL,
        UNCLASSIFIABLE,
        OVERSIZED,
        L1_BIN,
        L2_BIN
    }

    public enum DiscardRoute {
        CHAPTER_AFFINITY,
        SEAT_RECORD,
        AGGREGATE_DRIFT,
        PHYSICAL_DRIFT,
        SITE_GENERATION
    }

    public enum ArrivalZone {
        OWN_DISCARD_SITE,
        COMMUNAL_HEAP_PERSONAL_PLOT
    }

    public record ArrivalTarget(BlockPos position, ArrivalZone zone) {
    }

    public record GenerationResult(BlockPos position, boolean newlyGenerated, boolean siteChanged) {
    }

    private DiscardSiteService() {
    }

    public static SharedWorldStateData sharedData(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(SharedWorldStateData.factory(), SharedWorldStateData.DATA_NAME);
    }

    /** docs/23 §3.1/§6 の対象格——ゴミ箱類だけが捨て場生成トリガー。 */
    public static DiscardRoute routeFor(DiscardObjectKind kind) {
        return switch (kind) {
            case ORIGIN_OBJECT -> DiscardRoute.CHAPTER_AFFINITY;
            case OVERSIZED -> DiscardRoute.SEAT_RECORD;
            case GARBAGE -> DiscardRoute.AGGREGATE_DRIFT;
            case MOLDER_MATERIAL, UNCLASSIFIABLE -> DiscardRoute.PHYSICAL_DRIFT;
            case L1_BIN, L2_BIN -> DiscardRoute.SITE_GENERATION;
        };
    }

    public static boolean isSiteGenerationTrigger(DiscardObjectKind kind) {
        return routeFor(kind) == DiscardRoute.SITE_GENERATION;
    }

    /**
     * ゴミ箱類を捨てたドメインイベント。L1/L2 の実投入装置は VS-15/VS-02 がこの受け口へ結線する。
     */
    public static Optional<GenerationResult> onObjectDiscarded(MinecraftServer server, ServerPlayer owner, DiscardObjectKind kind) {
        if (!isSiteGenerationTrigger(kind)) {
            return Optional.empty();
        }
        GenerationResult result = generateSite(server, owner.getUUID());
        markGenerated(owner);
        if (result.newlyGenerated()) {
            com.understory.measurement.MeasurementGameplayService.recordDiscardGenerated(owner, result);
        }
        return Optional.of(result);
    }

    /**
     * 捨て場生成の共有層・実体側だけを行う低水準処理。
     * 実プレイヤーのイベントでは onObjectDiscarded(server, player, kind) を使い、個別層も更新する。
     */
    public static GenerationResult generateSite(MinecraftServer server, UUID owner) {
        long startNanos = System.nanoTime();
        try {
            return generateSiteInternal(server, owner);
        } finally {
            com.understory.measurement.MeasurementGameplayService.recordGenerationWall(
                    server, "discard_site_generation_wall", "discard_generation", System.nanoTime() - startNanos);
        }
    }

    private static GenerationResult generateSiteInternal(MinecraftServer server, UUID owner) {
        boolean alreadyGenerated = isSiteGenerated(server, owner);
        SharedWorldStateData data = sharedData(server);
        Long existing = data.discardSiteAssignments().get(owner);
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            throw new IllegalStateException("The Understory 次元が登録されていません");
        }

        if (existing != null) {
            BlockPos center = BlockPos.of(existing);
            boolean repaired = repairSite(country, center);
            return new GenerationResult(center, !alreadyGenerated, repaired);
        }

        // 実体化に失敗した段階では共有割当を残さない。成功後に割当を確定する。
        BlockPos center = findAvailableSite(data, owner);
        boolean repaired = materializeSite(country, center);
        data.assignDiscardSite(owner, center.asLong());
        return new GenerationResult(center, !alreadyGenerated, repaired);
    }

    /** UUID→捨て場座標の割当。既割当は共有層の値を常に優先し、未割当だけ決定論的 first-fit で採番する。 */
    public static BlockPos assignSite(MinecraftServer server, UUID owner) {
        SharedWorldStateData data = sharedData(server);
        Long existing = data.discardSiteAssignments().get(owner);
        if (existing != null) {
            return BlockPos.of(existing);
        }
        BlockPos candidate = findAvailableSite(data, owner);
        data.assignDiscardSite(owner, candidate.asLong());
        return candidate;
    }

    private static BlockPos findAvailableSite(SharedWorldStateData data, UUID owner) {
        AllocationRegion region = allocationRegion();
        Set<Long> occupied = new HashSet<>(data.discardSiteAssignments().values());
        int slotCount = region.slotCount();
        long mixed = owner.getMostSignificantBits()
                ^ Long.rotateLeft(owner.getLeastSignificantBits(), 32)
                ^ 0x9E3779B97F4A7C15L;
        int start = (int) Math.floorMod(mixed, slotCount);
        for (int offset = 0; offset < slotCount; offset++) {
            int index = (start + offset) % slotCount;
            Position position = region.slotCenter(index);
            BlockPos candidate = new BlockPos(position.x(), IslandSkeleton.firstAirYAt(position.x(), position.z()), position.z());
            if (!occupied.contains(candidate.asLong())) {
                return candidate;
            }
        }
        throw new IllegalStateException("自分の捨て場の割当領域が満杯です: " + region.name());
    }

    /** 所有者の捨て場が生成済みか。生成状態の本権威は個別層だけに置く。 */
    public static boolean isSiteGenerated(MinecraftServer server, UUID owner) {
        return readPlayerDiscards(server, owner).discardSiteGenerated();
    }

    /** 往路着弾先——箱所有者の捨て場が生成済みならその座標、未生成なら漂着浜の着弾点。 */
    public static BlockPos resolveTransferLanding(MinecraftServer server, UUID binOwner) {
        if (isSiteGenerated(server, binOwner)) {
            return assignSite(server, binOwner);
        }
        return requiredAnchor("landing_point");
    }

    /**
     * デカいゴミ箱へ入った場合の着弾先。侵入者 UUID は呼び出し側の事故文脈をAPI上で明示するためだけに受け取り、
     * 解決には使わない——正典どおり常に箱所有者側へ落ちる。
     */
    public static BlockPos resolveBinTransferLanding(MinecraftServer server, UUID intruder, UUID binOwner) {
        return resolveTransferLanding(server, binOwner);
    }

    /** ガラクタの届き先——生成済みなら自分の捨て場、未生成なら共同堆積の自分の区画側。 */
    public static ArrivalTarget resolveGarbageArrival(MinecraftServer server, UUID owner) {
        if (isSiteGenerated(server, owner)) {
            return new ArrivalTarget(assignSite(server, owner), ArrivalZone.OWN_DISCARD_SITE);
        }
        return new ArrivalTarget(requiredAnchor("communal_heap"), ArrivalZone.COMMUNAL_HEAP_PERSONAL_PLOT);
    }

    /**
     * 捨て場内の実着地点。割当座標は中心の箱の位置なので、プレイヤーは区画内の隣接位置へ置く。
     * 高さマップではなく割当座標の設計高を使い、上に屋根があっても区画内へ着弾する。
     */
    public static BlockPos resolveSiteArrival(ServerLevel level, BlockPos center) {
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        int maxY = level.getMaxBuildHeight() - 2;
        for (int y = center.getY(); y <= maxY; y++) {
            for (int radius = 1; radius <= 2; radius++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = new BlockPos(center.getX() + dx, y, center.getZ() + dz);
                        if (hasStandingSpace(level, candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        if (hasStandingSpace(level, center.above())) {
            return center.above();
        }
        // 床そのものが失われた異常状態でも、窒息させないことを優先して空き空間へ置く。
        for (int y = center.getY(); y <= maxY; y++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos candidate = new BlockPos(center.getX() + dx, y, center.getZ() + dz);
                    if (level.isEmptyBlock(candidate) && level.isEmptyBlock(candidate.above())) {
                        return candidate;
                    }
                }
            }
        }
        return center.above();
    }

    private static boolean hasStandingSpace(ServerLevel level, BlockPos pos) {
        return level.isEmptyBlock(pos)
                && level.isEmptyBlock(pos.above())
                && !level.isEmptyBlock(pos.below());
    }

    /** 57-U2-Q7 の3点優先順位——①自分の捨て場、②村成立時は村、③共同堆積。 */
    public static BlockPos resolveRespawnBase(MinecraftServer server, UUID owner) {
        if (isSiteGenerated(server, owner)) {
            return assignSite(server, owner);
        }
        if (sharedData(server).villageEstablished()) {
            return requiredAnchor("village_center");
        }
        return requiredAnchor("communal_heap");
    }

    /** 個別層の生成状態を本人データへ書く。2回目以降は増築段階を勝手に進めず、少なくとも生成済み段へ揃える。 */
    public static void markGenerated(ServerPlayer owner) {
        PlayerDiscards current = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards next = current
                .withDiscardSiteGenerated(true)
                .withExpansionStage(Math.max(1, current.expansionStage()));
        owner.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), next);
    }

    /** 生成後の補修——空いた場所だけを埋め、プレイヤーが置いたブロックは壊さない。 */
    private static boolean repairSite(ServerLevel level, BlockPos center) {
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        boolean changed = false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos floorPos = center.offset(dx, -1, dz);
                if (level.isEmptyBlock(floorPos)) {
                    changed |= level.setBlock(floorPos, floorMarker(dx, dz), 3);
                }
            }
        }
        if (level.isEmptyBlock(center)) {
            changed |= level.setBlock(center, UnderstoryBlocks.DISCARD_SITE_CORE.get().defaultBlockState(), 3);
        }
        return changed;
    }

    /** 最小区画の最小実体化——中心の箱と、将来の地形生成まで区画を読める目印だけを置く。 */
    public static boolean materializeSite(ServerLevel level, BlockPos center) {
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        boolean changed = false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos floorPos = center.offset(dx, -1, dz);
                BlockState floor = floorMarker(dx, dz);
                if (!level.getBlockState(floorPos).is(floor.getBlock())) {
                    changed |= level.setBlock(floorPos, floor, 3);
                }
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos airPos = center.offset(dx, dy, dz);
                        if (!airPos.equals(center) && !level.isEmptyBlock(airPos)) {
                            changed |= level.setBlock(airPos, Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
            }
        }
        BlockState core = UnderstoryBlocks.DISCARD_SITE_CORE.get().defaultBlockState();
        if (!level.getBlockState(center).is(core.getBlock())) {
            changed |= level.setBlock(center, core, 3);
        }
        return changed;
    }

    private static BlockState floorMarker(int dx, int dz) {
        if (Math.abs(dx) == 2 || Math.abs(dz) == 2) {
            return Blocks.GRAVEL.defaultBlockState();
        }
        return (dx + dz) % 2 == 0
                ? Blocks.COARSE_DIRT.defaultBlockState()
                : Blocks.MUD.defaultBlockState();
    }

    private static AllocationRegion allocationRegion() {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            throw new IllegalStateException("漂着浜の環礁アンカー配置表が読み込まれていません");
        }
        for (AllocationRegion region : beach.allocationRegions()) {
            if (region.purpose().equals("player_discard_site")) {
                return region;
            }
        }
        throw new IllegalStateException("漂着浜に player_discard_site 割当領域がありません");
    }

    /** 漂着浜配置表のアンカーを読む。村共同箱など、配置表を正とする機能接触点向け。 */
    public static BlockPos resolveDriftBeachAnchor(String name) {
        return requiredAnchor(name);
    }

    private static BlockPos requiredAnchor(String name) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            throw new IllegalStateException("漂着浜の環礁アンカー配置表が読み込まれていません");
        }
        LayoutAnchor anchor = beach.anchor(name);
        if (anchor == null) {
            throw new IllegalStateException("漂着浜の配置表にアンカーがありません: " + name);
        }
        return toBlockPos(anchor.position());
    }

    private static BlockPos toBlockPos(Position position) {
        return new BlockPos(position.x(), position.y(), position.z());
    }

    /** オンラインは現在値、オフラインは playerdata の保存値から個別層を読む。 */
    public static PlayerDiscards readPlayerDiscards(MinecraftServer server, UUID owner) {
        ServerPlayer online = server.getPlayerList().getPlayer(owner);
        if (online != null) {
            return online.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        }

        Path path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        if (!Files.exists(path)) {
            return PlayerDiscards.EMPTY;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            if (!root.contains(ATTACHMENTS_KEY, Tag.TAG_COMPOUND)) {
                return PlayerDiscards.EMPTY;
            }
            CompoundTag attachments = root.getCompound(ATTACHMENTS_KEY);
            if (!attachments.contains(PLAYER_DISCARDS_KEY)) {
                return PlayerDiscards.EMPTY;
            }
            DataResult<PlayerDiscards> parsed = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, attachments.get(PLAYER_DISCARDS_KEY));
            return parsed.result().orElse(PlayerDiscards.EMPTY);
        } catch (IOException | RuntimeException e) {
            TheUnderstory.LOGGER.warn("オフラインプレイヤーの個別層を読めませんでした: {}", owner, e);
            return PlayerDiscards.EMPTY;
        }
    }
}
