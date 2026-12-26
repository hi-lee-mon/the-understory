package com.understory.salvage;

import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.PlacementIndex;
import com.understory.content.TestPlacementActivation;
import com.understory.content.UnderstoryContentManager;
import com.understory.chapter.ChapterGateService;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.ChunkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;



/** 拾得物の実体化・座席・露出判定・retire。ContentPlacementServiceからの責務分割（Issue #620）。 */
final class SalvageObjectPlacement {
    private SalvageObjectPlacement() {
    }

    static void materializeCurrentSalvageObject(ServerLevel level, String placementId, Position legacyPos) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "salvage_object".equals(current.type())
                && ContentPlacementService.shouldHandle(level, current);
        Optional<Position> currentPos = usable ? ContentPlacementService.resolvePosition(current) : Optional.empty();
        if (!usable || currentPos.isEmpty()) {
            PersistentEntityLifecycleService.clearDeferred(level, salvageLifecycleKey(placementId));
            return;
        }
        PersistentEntityLifecycleService.SearchArea auditArea = salvageSearchArea(currentPos.get());
        if (!currentPos.get().equals(legacyPos)) {
            // datapack再読込で正典位置が動いても、旧位置へ保存済みの実体を見落として二重生成しない。
            // 位置移行の扱いは別課題にし、ここでは同一配置IDの実体を採用して一意性を守る。
            auditArea = PersistentEntityLifecycleService.SearchArea.union(auditArea, salvageSearchArea(legacyPos));
        }
        ContentPlacementService.materialize(level, placementId, current, currentPos.get(), auditArea, legacyPos);
    }

    static void configureSalvageEntity(SalvageObjectEntity entity, String placementId, PlacementDefinition placement) {
        var lorePage = placement.lorePageId()
                .map(ResourceLocation::parse)
                .map(UnderstoryContentManager::lorePage)
                .orElse(null);
        var stack = SalvageObjectFactory.createStack(placementId, placement, lorePage);
        entity.configure(placementId, placement.layer(), placement.lorePageId(), placement.targetUuid(), stack);
    }

    public static int retireSalvageObjectCopies(ServerLevel level, BlockPos center, String placementId, Optional<UUID> targetUuid) {
        return retireSalvageObjectCopiesInArea(
                level,
                PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 2),
                center,
                placementId,
                targetUuid);
    }

    static int retireSalvageObjectCopiesInArea(
            ServerLevel level,
            PersistentEntityLifecycleService.SearchArea area,
            BlockPos center,
            String placementId,
            Optional<UUID> targetUuid) {
        PersistentEntityLifecycleService.RetireResult<SalvageObjectEntity> retired = PersistentEntityLifecycleService.retire(
                level,
                SalvageObjectEntity.class,
                area,
                entity -> placementId.equals(entity.placementId()) && entity.targetUuid().equals(targetUuid));
        PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> scan = retired.scan();
        int discarded = retired.discardedCount();
        String lifecycleKey = salvageLifecycleKey(placementId);
        if (scan.sectionsLoaded()) {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        } else {
            // 未読sectionに残余がいるかはこの時点では分からない。終端状態でも確定するまで再開する。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, center,
                    () -> retireSalvageObjectCopiesInArea(level, area, center, placementId, targetUuid));
        }
        return discarded;
    }

    static void reseatBuriedSalvageObjects(ServerLevel level, BlockPos center, int radius) {
        AABB box = new AABB(center).inflate(radius, 6.0D, radius);
        for (SalvageObjectEntity object : level.getEntitiesOfClass(SalvageObjectEntity.class, box,
                entity -> !entity.isRemoved())) {
            BlockPos current = object.blockPosition();
            if (isVisiblyExposedPosition(level, current)) {
                continue;
            }
            BlockPos seated = seatSalvageObjectPosition(level, current);
            if (!seated.equals(current)) {
                object.setPos(seated.getX() + 0.5D, seated.getY(), seated.getZ() + 0.5D);
            }
        }
    }

    static BlockPos seatSalvageObjectPosition(ServerLevel level, BlockPos intended) {
        if (isVisiblyExposedPosition(level, intended)) {
            return intended;
        }
        List<BlockPos> candidates = new ArrayList<>();
        for (int dy = 1; dy <= 4; dy++) {
            candidates.add(intended.above(dy));
            candidates.add(intended.below(dy));
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                candidates.add(intended.offset(dx, 1, dz));
                candidates.add(intended.offset(dx, 0, dz));
                candidates.add(intended.offset(dx, -1, dz));
            }
        }
        return candidates.stream()
                .filter(pos -> isVisiblyExposedPosition(level, pos))
                .min(java.util.Comparator.comparingDouble(pos -> pos.distSqr(intended)))
                .orElse(intended);
    }

    static boolean isVisiblyExposedPosition(ServerLevel level, BlockPos pos) {
        if (!level.isEmptyBlock(pos)) {
            return false;
        }
        return level.isEmptyBlock(pos.above())
                || level.isEmptyBlock(pos.north())
                || level.isEmptyBlock(pos.south())
                || level.isEmptyBlock(pos.east())
                || level.isEmptyBlock(pos.west());
    }

    static PersistentEntityLifecycleService.SearchArea salvageSearchArea(Position pos) {
        return PersistentEntityLifecycleService.SearchArea.aroundBlock(ContentPlacementService.blockPos(pos), 2);
    }

    static String salvageLifecycleKey(String placementId) {
        return "salvage:" + placementId;
    }

}
