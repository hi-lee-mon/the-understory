package com.understory.verify;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 自動検証で繰り返す世界操作の小さな共通部品。検証コード専用で、製品状態機械へは入れない。 */
final class VerificationWorld {
    private VerificationWorld() {
    }

    record MaterializeResult(int total, int materialized, List<String> failed, int skippedConditional) {
    }

    static MaterializeResult materializePlacements(ServerLevel level, String pathPrefix) {
        return materializePlacements(level, pathPrefix, false);
    }

    /** 静的配置の一括検証では、時間帯制御の配置を成否に関係なく対象外として数える。 */
    static MaterializeResult materializeStaticPlacements(ServerLevel level, String pathPrefix) {
        return materializePlacements(level, pathPrefix, true);
    }

    private static MaterializeResult materializePlacements(ServerLevel level, String pathPrefix, boolean skipConditional) {
        int total = 0;
        int materialized = 0;
        int skippedConditional = 0;
        List<String> failed = new ArrayList<>();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith(pathPrefix)) {
                continue;
            }
            if (skipConditional && com.understory.village.EdgeResidentVisitService.isVisitorPlacement(entry.getValue())) {
                skippedConditional++;
                continue;
            }
            total++;
            Optional<Position> position = ContentPlacementService.resolvePosition(entry.getValue());
            if (position.isEmpty()) {
                failed.add(entry.getKey().getPath() + ":unresolved");
                continue;
            }
            Position pos = position.get();
            level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
            if (ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos)) {
                materialized++;
            } else {
                failed.add(entry.getKey().getPath());
            }
        }
        return new MaterializeResult(total, materialized, List.copyOf(failed), skippedConditional);
    }

    static SalvageObjectEntity findSalvageObject(ServerLevel level, String placementId, AABB searchBox) {
        List<SalvageObjectEntity> matches = level.getEntitiesOfClass(SalvageObjectEntity.class, searchBox,
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        return matches.isEmpty() ? null : matches.getFirst();
    }


    /** 地形検証用の自然地表判定。後から乗る構造物・看板・木材・葉を地形高さへ誤認しない。 */
    static boolean isTerrainSurfaceBlock(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.DIRT)
                || state.is(Blocks.COARSE_DIRT)
                || state.is(Blocks.PODZOL)
                || state.is(Blocks.ROOTED_DIRT)
                || state.is(Blocks.SAND)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.STONE);
    }

    /**
     * 拾得物の視認性検証で使う共通ルール。実体のいる空間そのものが空気で、
     * 上または水平のどれか1方向へ開いていることだけを要求する。
     * 月光の筋は通過できるが見た目を隠すため、ここでは空気として扱わない。
     */
    static boolean isVisiblyExposed(ServerLevel level, BlockPos pos) {
        if (!level.isEmptyBlock(pos)) {
            return false;
        }
        return level.isEmptyBlock(pos.above())
                || level.isEmptyBlock(pos.north())
                || level.isEmptyBlock(pos.south())
                || level.isEmptyBlock(pos.east())
                || level.isEmptyBlock(pos.west());
    }

    static void clearInvulnerability(LivingEntity entity) {
        try {
            java.lang.reflect.Field invulnerable = net.minecraft.world.entity.Entity.class.getDeclaredField("invulnerableTime");
            invulnerable.setAccessible(true);
            invulnerable.setInt(entity, 0);
            java.lang.reflect.Field hurtTime = LivingEntity.class.getDeclaredField("hurtTime");
            hurtTime.setAccessible(true);
            hurtTime.setInt(entity, 0);
            if (entity instanceof ServerPlayer player) {
                java.lang.reflect.Field spawnInvulnerable = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
                spawnInvulnerable.setAccessible(true);
                spawnInvulnerable.setInt(player, 0);
            }
        } catch (ReflectiveOperationException ignored) {
            // 実時間を進める検証では自然解除される。解除できない場合だけ個別検証が落ちる。
        }
    }

    static List<Path> temporaryPlayerFiles(MinecraftServer server, ServerPlayer player) {
        return List.of(
                server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat"),
                server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(player.getUUID() + ".json"),
                server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player.getUUID() + ".json"));
    }

    static void deleteTemporaryPlayerFiles(MinecraftServer server, ServerPlayer player) {
        for (Path file : temporaryPlayerFiles(server, player)) {
            try {
                Files.deleteIfExists(file);
            } catch (java.io.IOException ignored) {
                // 検証後の掃除なので、残っても当回の判定は変えない。
            }
        }
    }

    record BlockSnapshot(BlockState state, CompoundTag blockEntityTag) {
    }

    static BlockSnapshot snapshotBlock(ServerLevel level, BlockPos pos) {
        level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, true);
        BlockEntity entity = level.getBlockEntity(pos);
        CompoundTag tag = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
        return new BlockSnapshot(level.getBlockState(pos), tag);
    }

    static void restoreBlocks(ServerLevel level, Map<BlockPos, BlockSnapshot> snapshots) {
        for (Map.Entry<BlockPos, BlockSnapshot> entry : snapshots.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue().state(), 3);
            if (entry.getValue().blockEntityTag() != null) {
                BlockEntity restored = BlockEntity.loadStatic(
                        entry.getKey(), entry.getValue().state(), entry.getValue().blockEntityTag(), level.registryAccess());
                if (restored != null) {
                    level.setBlockEntity(restored);
                }
            }
        }
    }

    static Map<BlockPos, BlockSnapshot> snapshotArea(ServerLevel level, BlockPos center, int horizontalRadius, int minDy, int maxDy) {
        java.util.Map<BlockPos, BlockSnapshot> snapshots = new java.util.LinkedHashMap<>();
        for (int dx = -horizontalRadius; dx <= horizontalRadius; dx++) {
            for (int dz = -horizontalRadius; dz <= horizontalRadius; dz++) {
                for (int dy = minDy; dy <= maxDy; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    snapshots.put(pos, snapshotBlock(level, pos));
                }
            }
        }
        return snapshots;
    }

    static Map<BlockPos, BlockSnapshot> snapshotBox(ServerLevel level, BlockPos min, BlockPos max) {
        java.util.Map<BlockPos, BlockSnapshot> snapshots = new java.util.LinkedHashMap<>();
        for (int chunkX = min.getX() >> 4; chunkX <= max.getX() >> 4; chunkX++) {
            for (int chunkZ = min.getZ() >> 4; chunkZ <= max.getZ() >> 4; chunkZ++) {
                level.getChunk(chunkX, chunkZ);
            }
        }
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    snapshots.put(pos, snapshotBlock(level, pos));
                }
            }
        }
        return snapshots;
    }

    static double percentile(List<Double> values, double percentile) {
        if (values.isEmpty()) {
            return -1.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Double::compareTo);
        int index = (int) Math.ceil(percentile * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, index)));
    }
}
