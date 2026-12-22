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



/** 構造物とloot chestの実体化・環境文字の修復。ContentPlacementServiceからの責務分割（Issue #620）。 */
final class StructurePlacement {
    private StructurePlacement() {
    }

    static boolean materializeStructure(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.subject().isEmpty()) {
            return false;
        }
        String kind = placement.subject().orElseThrow();
        if (state.isMaterialized(placementId)) {
            if (!kind.startsWith("moon_")
                    && state.materializedSchemaVersion(placementId) < ContentPlacementService.PLACEMENT_SCHEMA_VERSION
                    && com.understory.village.TemplateStructureBuilder.supports(kind)) {
                com.understory.village.TemplateStructureBuilder.upgradeExisting(level, ContentPlacementService.blockPos(pos), kind);
                state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, ContentPlacementService.blockPos(pos).asLong());
            }
            return true;
        }
        long startNanos = System.nanoTime();
        BlockPos built;
        if (kind.startsWith("moon_")) {
            built = com.understory.village.MoonForestStructureBuilder.build(level, ContentPlacementService.blockPos(pos), kind);
        } else if (com.understory.village.HarborStructureBuilder.supports(kind)) {
            built = com.understory.village.HarborStructureBuilder.build(level, ContentPlacementService.blockPos(pos), kind);
        } else if (com.understory.village.TemplateStructureBuilder.supports(kind)) {
            built = com.understory.village.TemplateStructureBuilder.build(level, ContentPlacementService.blockPos(pos), kind);
        } else {
            built = com.understory.village.VillageStructureBuilder.build(level, ContentPlacementService.blockPos(pos), kind);
        }
        repairEnvironmentTextsNear(level, built, 10);
        SalvageObjectPlacement.reseatBuriedSalvageObjects(level, built, 10);
        com.understory.measurement.MeasurementGameplayService.recordGenerationWall(
                level.getServer(), "structure_materialize_wall", "structure_materialize", System.nanoTime() - startNanos);
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, built.asLong());
        return true;
    }

    static boolean materializeLootChest(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            Optional<Long> savedPosition = state.materializedPosition(placementId);
            if (savedPosition.isPresent() && level.getBlockState(BlockPos.of(savedPosition.get())).is(net.minecraft.world.level.block.Blocks.CHEST)) {
                return true;
            }
            // 構造物の後発実体化や手動破壊で chest block だけ欠けたときは、台帳済みでもcanonical配置へ修復する。
            // 中身はブロックへ置かず開封者ごとの個別層なので、修復で他人の取得済み戦利品が復活することはない。
        }
        BlockPos intended = state.materializedPosition(placementId)
                .map(BlockPos::of)
                .orElseGet(() -> new BlockPos(pos.x(), pos.y() + 1, pos.z()));
        BlockPos chestPos = seatLootChestPosition(level, intended);
        level.setBlock(chestPos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, chestPos.asLong());
        return true;
    }

    static BlockPos seatLootChestPosition(ServerLevel level, BlockPos intended) {
        if (canSeatLootChest(level, intended)) {
            return intended;
        }
        for (int distance = 1; distance <= 6; distance++) {
            BlockPos down = intended.below(distance);
            if (canSeatLootChest(level, down)) {
                return down;
            }
            BlockPos up = intended.above(distance);
            if (canSeatLootChest(level, up)) {
                return up;
            }
        }
        return intended;
    }

    static boolean canSeatLootChest(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.isAir() && !state.canBeReplaced() && !state.is(Blocks.WATER)) {
            return false;
        }
        var below = level.getBlockState(pos.below());
        return !below.isAir() && !below.canBeReplaced() && !below.is(Blocks.WATER) && !below.is(Blocks.LAVA);
    }

    static void repairEnvironmentTextsNear(ServerLevel level, BlockPos center, int horizontalRadius) {
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex()
                .nearHorizontally(dimension, center.getX(), center.getZ(), horizontalRadius)) {
            PlacementDefinition candidate = indexed.definition();
            Position pos = indexed.position();
            if (!"environment_text".equals(candidate.type()) || !ContentPlacementService.shouldHandle(level, candidate)
                    || ContentPlacementService.isGateSuppressed(level, candidate, pos)) {
                continue;
            }
            if (Math.abs(pos.x() - center.getX()) <= horizontalRadius
                    && Math.abs(pos.z() - center.getZ()) <= horizontalRadius
                    && Math.abs(pos.y() - center.getY()) <= horizontalRadius + 4) {
                EnvironmentTextPlacement.materializeEnvironmentText(level, indexed.id().toString(), candidate, pos, state);
            }
        }
    }

}
