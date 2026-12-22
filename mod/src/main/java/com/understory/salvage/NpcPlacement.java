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



/** NPCの実体化と役割名。ContentPlacementServiceからの責務分割（Issue #620）。 */
final class NpcPlacement {
    private NpcPlacement() {
    }

    static boolean materializeNpc(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            Position legacyPos,
            ContentPlacementData state) {
        if (placement.subject().isEmpty()) {
            return false;
        }
        String role = placement.subject().orElseThrow();
        String lifecycleKey = com.understory.village.VillageNpcService.lifecycleKey(placementId, role);
        if ("moon_viewing_elder".equals(role)
                && com.understory.chapter.ChapterProgressData.get(level.getServer())
                        .chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL).effectFlag("rescuer_move", "completed")) {
            // 救出後の翁は村側の共有状態が正本。林の配置アンカーへ二度目の身体を戻さず、
            // 救出前に残ったdeferred実体化も終端として閉じる。
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
            return false;
        }
        BlockPos currentPos = ContentPlacementService.blockPos(pos);
        PersistentEntityLifecycleService.SearchArea area = com.understory.village.VillageNpcService.searchAreaAcrossPositions(
                role, currentPos, ContentPlacementService.blockPos(legacyPos));
        Optional<Long> materializedPos = state.materializedPosition(placementId);
        if (materializedPos.isPresent()) {
            BlockPos ledgerPos = BlockPos.of(materializedPos.orElseThrow());
            if (!ledgerPos.equals(currentPos) && !ledgerPos.equals(ContentPlacementService.blockPos(legacyPos))) {
                area = PersistentEntityLifecycleService.SearchArea.union(area,
                        com.understory.village.VillageNpcService.searchAreaFor(role, ledgerPos));
            }
        }
        PersistentEntityLifecycleService.Resolution<net.minecraft.world.entity.npc.Villager> resolution =
                com.understory.village.VillageNpcService.materialize(
                        level,
                        placementId,
                        role,
                        displayNameForRole(role),
                        currentPos,
                        true,
                        area);
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, currentPos,
                    () -> materializeCurrentNpc(level, placementId, legacyPos, lifecycleKey));
            return true;
        }
        if (resolution.entity().isEmpty()) {
            // 生成要求がjoin競合などで失敗した場合も、台帳を立てずに終端へしない。
            // 次の再試行では既存身体を採用できることがあるため、同じbounded areaでbackoffへ乗せる。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, currentPos,
                    () -> materializeCurrentNpc(level, placementId, legacyPos, lifecycleKey));
            return true;
        }
        // mobile NPCは配置アンカーではなく最後に確認した身体位置を台帳へ残す。
        // 配置変更や巡回外legacy bodyをまたいでも、次回scanが同じ身体を採用できるようにする。
        BlockPos ledgerPos = resolution.entity().map(net.minecraft.world.entity.npc.Villager::blockPosition).orElse(currentPos);
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, ledgerPos.asLong());
        if (!resolution.scan().sectionsLoaded()) {
            // 1体採用できても、未読sectionへ別の身体が残っている可能性は残る。
            // 獣と同じく、読み切れた後のreconcileで後出しの重複まで畳む。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, currentPos,
                    () -> materializeCurrentNpc(level, placementId, legacyPos, lifecycleKey));
        } else {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        }
        return true;
    }

    static void materializeCurrentNpc(ServerLevel level, String placementId, Position legacyPos, String fallbackLifecycleKey) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "npc".equals(current.type())
                && ContentPlacementService.shouldHandle(level, current);
        Optional<Position> currentPos = usable ? ContentPlacementService.resolvePosition(current) : Optional.empty();
        String currentLifecycleKey = usable && currentPos.isPresent() && current.subject().isPresent()
                ? com.understory.village.VillageNpcService.lifecycleKey(placementId, current.subject().orElseThrow())
                : "";
        // retryは古いkeyの仕事として呼ばれる。同じkeyで続くときはbackoff状態を残し、
        // 役割や配置が変わったときだけ古い仕事を閉じて新しいkeyでdeferし直す。
        if (!fallbackLifecycleKey.equals(currentLifecycleKey)) {
            PersistentEntityLifecycleService.clearDeferred(level, fallbackLifecycleKey);
        }
        if (!usable || currentPos.isEmpty()) {
            return;
        }
        if (com.understory.village.EdgeResidentVisitService.isVisitorPlacement(current)) {
            if (com.understory.village.EdgeResidentVisitService.hasKnownCurrentVisitor(level)) {
                // 既存身体があるretryは新規出現ではないので、そのままhidden重複監査まで進める。
                ContentPlacementService.materialize(level, placementId, current, currentPos.get(), SalvageObjectPlacement.salvageSearchArea(currentPos.get()), legacyPos);
            } else {
                // 新規出現になりうるretryだけは、眼前pop-in遮断つきの入口へ戻す。
                com.understory.village.EdgeResidentVisitService.ensureVisitor(level);
            }
            return;
        }
        ContentPlacementService.materialize(level, placementId, current, currentPos.get(), SalvageObjectPlacement.salvageSearchArea(currentPos.get()), legacyPos);
    }

    static java.util.Optional<String> displayNameForRole(String role) {
        return switch (role) {
            case "village_elder" -> java.util.Optional.of("拾い人の翁");
            case "scrap_child" -> java.util.Optional.of("拾い子");
            case "moon_viewing_elder" -> java.util.Optional.of("月見翁");
            case com.understory.village.EdgeResidentVisitService.ROLE -> java.util.Optional.of("縁の民");
            case "nameless_resident" -> java.util.Optional.of("名を持たない住人");
            case "reef_resident_flee" -> java.util.Optional.of("逃げる住人");
            case "reef_resident_watch" -> java.util.Optional.of("眺める住人");
            case "reef_resident_pick" -> java.util.Optional.of("拾う住人");
            default -> java.util.Optional.empty();
        };
    }

}
