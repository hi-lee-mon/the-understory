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



/** 封じられた手紙の実体化。ContentPlacementServiceからの責務分割（Issue #620）。 */
final class SealedLetterPlacement {
    private SealedLetterPlacement() {
    }

    static boolean materializeSealedLetter(
            ServerLevel level,
            String placementId,
            Position pos,
            PersistentEntityLifecycleService.SearchArea searchArea,
            Position legacyPos,
            ContentPlacementData state) {
        String lifecycleKey = sealedLetterLifecycleKey(placementId);
        PersistentEntityLifecycleService.Resolution<com.understory.letter.SealedLetterEntity> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                com.understory.letter.SealedLetterEntity.class,
                searchArea,
                entity -> placementId.equals(entity.placementId()) && entity.isAuthoredPersonal(),
                true,
                state.isMaterialized(placementId),
                () -> new com.understory.letter.SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level),
                entity -> {
                    entity.configureAuthored(placementId);
                    BlockPos seated = SalvageObjectPlacement.seatSalvageObjectPosition(level, ContentPlacementService.blockPos(pos));
                    entity.setPos(seated.getX() + 0.5D, seated.getY(), seated.getZ() + 0.5D);
                });
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, ContentPlacementService.blockPos(pos),
                    () -> materializeCurrentSealedLetter(level, placementId, legacyPos));
            return true;
        }
        if (resolution.presentOrDeferred()) {
            state.markMaterialized(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
            if (!resolution.scan().sectionsLoaded()) {
                PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, ContentPlacementService.blockPos(pos),
                        () -> materializeCurrentSealedLetter(level, placementId, legacyPos));
            } else {
                PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
            }
            return true;
        }
        PersistentEntityLifecycleService.defer(level, lifecycleKey, searchArea, ContentPlacementService.blockPos(pos),
                () -> materializeCurrentSealedLetter(level, placementId, legacyPos));
        return true;
    }

    static void materializeCurrentSealedLetter(ServerLevel level, String placementId, Position legacyPos) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "sealed_letter".equals(current.type())
                && ContentPlacementService.shouldHandle(level, current);
        Optional<Position> currentPos = usable ? ContentPlacementService.resolvePosition(current) : Optional.empty();
        if (!usable || currentPos.isEmpty()) {
            PersistentEntityLifecycleService.clearDeferred(level, sealedLetterLifecycleKey(placementId));
            return;
        }
        PersistentEntityLifecycleService.SearchArea auditArea = SalvageObjectPlacement.salvageSearchArea(currentPos.get());
        if (!currentPos.get().equals(legacyPos)) {
            auditArea = PersistentEntityLifecycleService.SearchArea.union(auditArea, SalvageObjectPlacement.salvageSearchArea(legacyPos));
        }
        ContentPlacementService.materialize(level, placementId, current, currentPos.get(), auditArea, legacyPos);
    }

    static String sealedLetterLifecycleKey(String placementId) {
        return "sealed_letter:" + placementId;
    }

}
