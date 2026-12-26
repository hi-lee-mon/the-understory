package com.understory.moonlight;

import com.understory.block.UnderstoryBlocks;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.PlacementIndex;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.UnderstoryEntities;
import com.understory.network.MoonlightCycleSyncPayload;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;



/** 月光の獣の生命周期。MoonlightEnvironmentServiceからの責務分割（Issue #633）。 */
final class MoonlightBeast {
    private MoonlightBeast() {
    }

    public static boolean materializeBeast(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        return materializeBeast(level, placementId, pos, state, pos);
    }

    public static boolean materializeBeast(
            ServerLevel level,
            String placementId,
            Position pos,
            ContentPlacementData state,
            Position legacyPos) {
        if (state.isDefeated(placementId)) {
            // 撃破は欠損ではない。一度だけ出る契約の終端なので、deferred修復も閉じる。
            PersistentEntityLifecycleService.clearDeferred(level, beastLifecycleKey(placementId));
            return false;
        }
        BlockPos base = new BlockPos(pos.x(), pos.y() + 1, pos.z());
        PersistentEntityLifecycleService.SearchArea area = beastSearchArea(base);
        if (!pos.equals(legacyPos)) {
            BlockPos legacyBase = new BlockPos(legacyPos.x(), legacyPos.y() + 1, legacyPos.z());
            area = PersistentEntityLifecycleService.SearchArea.union(area, beastSearchArea(legacyBase));
        }
        Optional<Long> materializedPos = state.materializedPosition(placementId);
        if (materializedPos.isPresent()) {
            BlockPos ledgerBase = BlockPos.of(materializedPos.orElseThrow());
            if (!ledgerBase.equals(base)) {
                area = PersistentEntityLifecycleService.SearchArea.union(area, beastSearchArea(ledgerBase));
            }
        }
        PersistentEntityLifecycleService.Resolution<WaitingBeastEntity> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                WaitingBeastEntity.class,
                area,
                entity -> placementId.equals(entity.placementId()),
                true,
                // 獣は移動する身体が正本なので、拾得表示より厳しく、初回でも未ロードsectionでは作らない。
                true,
                () -> new WaitingBeastEntity(UnderstoryEntities.WAITING_BEAST.get(), level),
                entity -> {
                    entity.setPos(base.getX() + 0.5D, base.getY(), base.getZ() + 0.5D);
                    entity.configure(placementId, patrolPoints(base, placementId));
                });
        String lifecycleKey = beastLifecycleKey(placementId);
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, base,
                    () -> materializeCurrentBeast(level, placementId, legacyPos, lifecycleKey));
            return true;
        }
        if (resolution.entity().isEmpty()) {
            // addFreshEntityがjoin競合で失敗しても、既存身体を後続scanで採用できることがある。
            // 台帳だけ立てて修復を止めず、同じlifecycle keyでbackoff再試行する。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, base,
                    () -> materializeCurrentBeast(level, placementId, legacyPos, lifecycleKey));
            return true;
        }
        // 既存実体の身体位置と巡回進行は正本なので移動・巻き戻しをせず、巡回網だけ必要時に合わせる。
        if (resolution.action() != PersistentEntityLifecycleService.LifecycleAction.SPAWNED) {
            resolution.entity().orElseThrow().configureIfChanged(placementId, patrolPoints(base, placementId));
        }
        // mobileな獣は配置アンカーではなく最後に確認した身体位置を台帳へ残す。
        // 旧位置や巡回外で採用した身体を、次回のbounded scanでも見失わないようにする。
        BlockPos ledgerPos = resolution.entity().map(WaitingBeastEntity::blockPosition).orElse(base);
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, ledgerPos.asLong());
        if (!resolution.scan().sectionsLoaded()) {
            // 1体採用できても、未読sectionへ別の身体が残っている可能性は残る。
            // 読み切れた後にもう一度reconcileし、後出しの重複まで畳む。
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, base,
                    () -> materializeCurrentBeast(level, placementId, legacyPos, lifecycleKey));
        } else {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        }
        return true;
    }

    public static int dedupeLoadedWaitingBeasts(ServerLevel level) {
        int discarded = 0;
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex().ofType(dimension, "waiting_beast")) {
            PlacementDefinition placement = indexed.definition();
            if (!ContentPlacementService.isPlacementActive(level, placement)) {
                continue;
            }
            String placementId = indexed.id().toString();
            if (state.isDefeated(placementId)) {
                // 撃破終端後にhiddenへ残った重複だけは、読めている範囲で除去する。
                Position pos = indexed.position();
                PersistentEntityLifecycleService.scan(
                        level,
                        WaitingBeastEntity.class,
                        beastSearchArea(new BlockPos(pos.x(), pos.y() + 1, pos.z())),
                        entity -> placementId.equals(entity.placementId()))
                        .matches().forEach(match -> match.entity().discard());
                continue;
            }
            Position pos = indexed.position();
            BlockPos base = new BlockPos(pos.x(), pos.y() + 1, pos.z());
            PersistentEntityLifecycleService.SearchArea area = beastSearchArea(base);
            Optional<Long> materializedPos = state.materializedPosition(placementId);
            if (materializedPos.isPresent()) {
                BlockPos ledgerBase = BlockPos.of(materializedPos.orElseThrow());
                if (!ledgerBase.equals(base)) {
                    area = PersistentEntityLifecycleService.SearchArea.union(area, beastSearchArea(ledgerBase));
                }
            }
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> scan = PersistentEntityLifecycleService.scan(
                    level,
                    WaitingBeastEntity.class,
                    area,
                    entity -> indexed.id().toString().equals(entity.placementId()));
            for (int i = 1; i < scan.matches().size(); i++) {
                scan.matches().get(i).entity().discard();
                discarded++;
            }
        }
        return discarded;
    }

    public static PersistentEntityLifecycleService.SearchArea searchAreaForBeast(BlockPos base) {
        return PersistentEntityLifecycleService.SearchArea.aroundBlock(base, 32);
    }

    static PersistentEntityLifecycleService.SearchArea beastSearchArea(BlockPos base) {
        return searchAreaForBeast(base);
    }

    static String beastLifecycleKey(String placementId) {
        return "waiting_beast:placement:" + placementId;
    }

    static void materializeCurrentBeast(ServerLevel level, String placementId, Position legacyPos, String fallbackLifecycleKey) {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition current = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        boolean usable = current != null
                && "waiting_beast".equals(current.type())
                && ContentPlacementService.isPlacementActive(level, current);
        Optional<Position> currentPos = usable ? ContentPlacementService.resolvePosition(current) : Optional.empty();
        String currentLifecycleKey = usable && currentPos.isPresent() ? beastLifecycleKey(placementId) : "";
        if (!fallbackLifecycleKey.equals(currentLifecycleKey)) {
            PersistentEntityLifecycleService.clearDeferred(level, fallbackLifecycleKey);
        }
        if (!usable || currentPos.isEmpty()) {
            return;
        }
        materializeBeast(level, placementId, currentPos.get(), ContentPlacementService.placementData(level.getServer()), legacyPos);
    }

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof WaitingBeastEntity joining)
                || event.getLevel().isClientSide()
                || !(event.getLevel() instanceof ServerLevel level)
                || joining.placementId().isEmpty()) {
            return;
        }
        if (ContentPlacementService.placementData(level.getServer()).isDefeated(joining.placementId())) {
            // 撃破終端より古いhidden重複が後から読まれても復活させない。
            event.setCanceled(true);
            return;
        }
        PersistentEntityLifecycleService.SearchArea area = joinSearchArea(level, joining);
        PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> scan = PersistentEntityLifecycleService.scan(
                level,
                WaitingBeastEntity.class,
                area,
                entity -> entity != joining && joining.placementId().equals(entity.placementId()));
        if (!scan.hasMatches() || scan.matches().stream().noneMatch(PersistentEntityLifecycleService.EntityMatch::visible)) {
            // hidden一致があるうちはlast-seenを後着bodyへ上書きしない。join前後の両位置を抱えた
            // bounded監査で1体へ畳み、残した正本の位置だけを台帳へ進める。
            java.util.function.Consumer<WaitingBeastEntity> ledgerPreferred = preferred ->
                    ContentPlacementService.placementData(level.getServer()).markMaterializedAt(
                            joining.placementId(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                            preferred.blockPosition().asLong());
            Map<java.util.UUID, Long> knownCandidateChunks = scan.matches().stream()
                    .collect(java.util.stream.Collectors.toMap(
                            match -> match.entity().getUUID(),
                            match -> new net.minecraft.world.level.ChunkPos(match.entity().blockPosition()).toLong()));
            if (scan.hasMatches()) {
                PersistentEntityLifecycleService.deferDuplicateResolution(
                        level,
                        beastLifecycleKey(joining.placementId()) + ":join",
                        area,
                        joining.blockPosition(),
                        WaitingBeastEntity.class,
                        entity -> joining.placementId().equals(entity.placementId()),
                        joining.getUUID(),
                        knownCandidateChunks,
                        ledgerPreferred);
            } else {
                ContentPlacementService.placementData(level.getServer()).markMaterializedAt(
                        joining.placementId(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION, joining.blockPosition().asLong());
                if (!scan.sectionsLoaded()) {
                    PersistentEntityLifecycleService.deferDuplicateResolution(
                            level,
                            beastLifecycleKey(joining.placementId()) + ":join",
                            area,
                            joining.blockPosition(),
                            WaitingBeastEntity.class,
                            entity -> joining.placementId().equals(entity.placementId()),
                            joining.getUUID(),
                            Map.of(),
                            ledgerPreferred);
                }
            }
            return;
        }
        event.setCanceled(true);
        for (int i = 1; i < scan.matches().size(); i++) {
            scan.matches().get(i).entity().discard();
        }
    }

    static PersistentEntityLifecycleService.SearchArea joinSearchArea(ServerLevel level, WaitingBeastEntity joining) {
        PersistentEntityLifecycleService.SearchArea area = beastSearchArea(joining.blockPosition());
        ResourceLocation placementKey = ResourceLocation.tryParse(joining.placementId());
        PlacementDefinition placement = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        if (placement != null && placement.dimension().equals(level.dimension().location().toString())) {
            Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
            if (resolved.isPresent()) {
                Position pos = resolved.orElseThrow();
                area = PersistentEntityLifecycleService.SearchArea.union(
                        area, beastSearchArea(new BlockPos(pos.x(), pos.y() + 1, pos.z())));
            }
        }
        Optional<Long> materializedPos = ContentPlacementService.placementData(level.getServer())
                .materializedPosition(joining.placementId());
        if (materializedPos.isPresent()) {
            area = PersistentEntityLifecycleService.SearchArea.union(
                    area, beastSearchArea(BlockPos.of(materializedPos.orElseThrow())));
        }
        return area;
    }

    public static void onLivingDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        if (!(event.getEntity() instanceof WaitingBeastEntity beast)
                || event.getEntity().level().isClientSide()
                || !(event.getEntity().level() instanceof ServerLevel level)
                || beast.placementId().isEmpty()) {
            return;
        }
        ContentPlacementService.placementData(level.getServer()).markDefeated(
                beast.placementId(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
        PersistentEntityLifecycleService.clearDeferred(level, beastLifecycleKey(beast.placementId()));
    }

    static List<BlockPos> patrolPoints(BlockPos base, String placementId) {
        int variant = Math.floorMod(com.understory.content.PlacementIdMigration.deterministicGameplayKey(placementId).hashCode(), 3);
        return switch (variant) {
            case 0 -> List.of(base.offset(-4, 0, -2), base.offset(4, 0, 2), base.offset(1, 0, -4));
            case 1 -> List.of(base.offset(3, 0, -3), base.offset(-3, 0, 3), base.offset(4, 0, 1));
            default -> List.of(base.offset(-3, 0, 3), base.offset(3, 0, -3), base.offset(0, 0, 4));
        };
    }

    static void updatePassiveProvocation(ServerLevel level) {
        updatePassiveProvocation(level, level.players());
    }

    public static void updatePassiveProvocation(ServerLevel level, List<ServerPlayer> players) {
        List<WaitingBeastEntity> beasts = level.getEntitiesOfClass(WaitingBeastEntity.class, MoonlightEnvironmentService.moonForestBox(),
                entity -> !entity.isRemoved() && !entity.isProvoked());
        for (WaitingBeastEntity beast : beasts) {
            Optional<ServerPlayer> nearest = players.stream()
                    .filter(player -> MoonlightEnvironmentService.isInMoonForest(player.blockPosition()) && player.isAlive() && !player.isSpectator())
                    .filter(beast::isBlockingPatrol)
                    .min(Comparator.comparingDouble(player -> player.distanceToSqr(beast)));
            nearest.ifPresent(player -> beast.provoke(player, "path_passage"));
        }
    }

    public static void onEveFruitPicked(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level) || !MoonlightEnvironmentService.isInMoonForest(player.blockPosition())) {
            return;
        }
        level.getEntitiesOfClass(WaitingBeastEntity.class,
                        AABB.ofSize(player.position(), 48.0D, 12.0D, 48.0D),
                        entity -> !entity.isRemoved() && !entity.isProvoked())
                .stream()
                .min(Comparator.comparingDouble(entity -> entity.distanceToSqr(player)))
                .ifPresent(beast -> beast.provoke(player, "fruit_pick"));
    }

}
