package com.understory.moonlight;

import com.understory.block.UnderstoryBlocks;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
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

/** VS-24：月光の筋・没腐の根・待ちぼうけの獣・45秒月齢のサーバー権威サービス。 */
public final class MoonlightEnvironmentService {
    private static final String ROOT_PREFIX = "understory:vs24_molder_root_";
    private static final String BEAST_PREFIX = "understory:vs24_waiting_beast_";
    private static final long ROOT_CLOSE_DELAY_TICKS = 60L;
    private static final Map<String, Long> EMPTY_DYNAMIC_ROOT_SINCE = new HashMap<>();

    private MoonlightEnvironmentService() {
    }

    public static MoonlightCycleData cycleData(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(MoonlightCycleData.factory(), MoonlightCycleData.DATA_NAME);
    }

    /** 月光の筋は主径へ沿って実光源ブロックとして置く。間隔は骨格の読み取り優先で約4m。 */
    public static List<BlockPos> streakPositions() {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        if (reef == null) {
            return List.of();
        }
        List<Position> spine = List.of(
                anchorPosition(reef, "letter_path_entrance"),
                anchorPosition(reef, "approach_path"),
                anchorPosition(reef, "main_turn_before_orchard"),
                anchorPosition(reef, "unwritten_orchard"),
                anchorPosition(reef, "main_turn_before_hut"),
                anchorPosition(reef, "moon_view_hut"),
                anchorPosition(reef, "main_turn_before_reading"),
                anchorPosition(reef, "moon_reading_hill"),
                anchorPosition(reef, "picking_hill"));
        Set<BlockPos> positions = new LinkedHashSet<>();
        for (int i = 0; i + 1 < spine.size(); i++) {
            Position from = spine.get(i);
            Position to = spine.get(i + 1);
            double distance = Math.sqrt(Math.pow(to.x() - from.x(), 2) + Math.pow(to.y() - from.y(), 2) + Math.pow(to.z() - from.z(), 2));
            int steps = Math.max(1, (int) Math.floor(distance / 4.0D));
            for (int step = 0; step <= steps; step++) {
                double t = step / (double) steps;
                int x = (int) Math.round(from.x() + (to.x() - from.x()) * t);
                int y = (int) Math.round(from.y() + (to.y() - from.y()) * t) + 1;
                int z = (int) Math.round(from.z() + (to.z() - from.z()) * t);
                positions.add(new BlockPos(x, y, z));
            }
        }
        return List.copyOf(positions);
    }

    private static Position anchorPosition(ReefLayoutDefinition reef, String name) {
        LayoutAnchor anchor = reef.anchor(name);
        if (anchor == null) {
            throw new IllegalStateException("月の林アンカーが不足: " + name);
        }
        return anchor.position();
    }

    public static boolean materializeStreak(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            return true;
        }
        BlockState streak = UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState();
        for (BlockPos lightPos : streakPositions()) {
            BlockState current = level.getBlockState(lightPos);
            if (current.is(UnderstoryBlocks.MOONLIGHT_STREAK.get()) || yieldsToMoonlight(current)) {
                level.setBlock(lightPos, streak, 3);
            }
        }
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                new BlockPos(pos.x(), pos.y(), pos.z()).asLong());
        return true;
    }

    /** 根の節は床+1/+2の二段壁。開放時は中央列を抜き、左右の根残りで開いたことを造形で示す。 */
    public static boolean materializeRoot(ServerLevel level, String placementId, PlacementDefinition placement, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            return true;
        }
        BlockPos base = new BlockPos(pos.x(), pos.y(), pos.z());
        for (BlockPos rootPos : rootWallPositions(base, rootAxis(placement), rootRadius(placement))) {
            BlockState current = level.getBlockState(rootPos);
            if (current.is(UnderstoryBlocks.MOONLIGHT_STREAK.get()) || current.is(Blocks.CHEST) || current.is(Blocks.OAK_SIGN)) {
                continue;
            }
            level.setBlock(rootPos, UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState(), 3);
        }
        // 枝路の根は主径の月光の筋から外れる。根口へだけ落ちる小さな月光を添え、
        // 「光が鍵」のルールを保ちながら枝路全体へ誘導線を伸ばさない。
        BlockPos glint = rootGlintPosition(base, placement);
        BlockState glintCurrent = level.getBlockState(glint);
        if (yieldsToMoonlight(glintCurrent) || glintCurrent.is(Blocks.MANGROVE_ROOTS)) {
            level.setBlock(glint, UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState(), 3);
        }
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, base.asLong());
        return true;
    }

    /** 月光は主導線なので、葉・紙・蛍だけは1ブロックずつ透かす。幹や根の壁そのものは壊さない。 */
    private static boolean yieldsToMoonlight(BlockState state) {
        return state.isAir()
                || state.canBeReplaced()
                || state.is(Blocks.OAK_LEAVES)
                || state.is(UnderstoryBlocks.LETTER_LEAF.get())
                || state.is(UnderstoryBlocks.FIREFLY_GLOW.get());
    }

    public static String rootAxis(PlacementDefinition placement) {
        return placement.subject().orElse("x").endsWith("_z") ? "z" : "x";
    }

    /** 現行の月の林では根へ南/西側から近づく。根口の光は壁の手前へ置き、通過後に初めて見える光へしない。 */
    public static BlockPos rootGlintPosition(BlockPos base, PlacementDefinition placement) {
        return "z".equals(rootAxis(placement)) ? base.offset(-1, 1, 0) : base.offset(0, 1, 1);
    }

    /** teach の強制節は参道のクリア幅いっぱいへ張り、近道/寄り道は枝口らしい狭さへ留める。 */
    public static int rootRadius(PlacementDefinition placement) {
        return placement.subject().orElse("").startsWith("forced") ? 4 : 2;
    }

    public static List<BlockPos> rootWallPositions(BlockPos base, String axis, int radius) {
        List<BlockPos> positions = new ArrayList<>();
        for (int side = -radius; side <= radius; side++) {
            for (int dy = 1; dy <= 2; dy++) {
                positions.add("z".equals(axis)
                        ? new BlockPos(base.getX(), base.getY() + dy, base.getZ() + side)
                        : new BlockPos(base.getX() + side, base.getY() + dy, base.getZ()));
            }
        }
        return positions;
    }

    public static List<BlockPos> rootPassagePositions(BlockPos base) {
        return List.of(base.above(), base.above(2));
    }

    public static boolean rootIsOpen(ServerLevel level, BlockPos base) {
        return rootPassagePositions(base).stream().anyMatch(pos -> level.getBlockState(pos).isAir());
    }

    /** 獣は配置台帳を正本に欠損修復し、hidden既読sectionの身体は採用して重複を畳む。 */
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

    /** 配置された獣の活動域だけを、hidden既読sectionも含めて1体ずつへ畳む。 */
    public static int dedupeLoadedWaitingBeasts(ServerLevel level) {
        return dedupeLoadedWaitingBeasts(level, false);
    }

    /** verification-only配置は本番監査から外し、検証からは明示的に含められるようにする。 */
    public static int dedupeLoadedWaitingBeasts(ServerLevel level, boolean includeVerificationOnly) {
        int discarded = 0;
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        for (java.util.Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            PlacementDefinition placement = entry.getValue();
            if (!"waiting_beast".equals(placement.type())
                    || !placement.dimension().equals(level.dimension().location().toString())
                    || (placement.verificationOnly() && !includeVerificationOnly)) {
                continue;
            }
            String placementId = entry.getKey().toString();
            if (state.isDefeated(placementId)) {
                // 撃破終端後にhiddenへ残った重複だけは、読めている範囲で除去する。
                Optional<Position> defeatedPos = ContentPlacementService.resolvePosition(placement);
                if (defeatedPos.isPresent()) {
                    Position pos = defeatedPos.orElseThrow();
                    PersistentEntityLifecycleService.scan(
                            level,
                            WaitingBeastEntity.class,
                            beastSearchArea(new BlockPos(pos.x(), pos.y() + 1, pos.z())),
                            entity -> placementId.equals(entity.placementId()))
                            .matches().forEach(match -> match.entity().discard());
                }
                continue;
            }
            Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
            if (resolved.isEmpty()) {
                continue;
            }
            Position pos = resolved.orElseThrow();
            BlockPos base = new BlockPos(pos.x(), pos.y() + 1, pos.z());
            PersistentEntityLifecycleService.SearchArea area = beastSearchArea(base);
            Optional<Long> materializedPos = state.materializedPosition(entry.getKey().toString());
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
                    entity -> entry.getKey().toString().equals(entity.placementId()));
            for (int i = 1; i < scan.matches().size(); i++) {
                scan.matches().get(i).entity().discard();
                discarded++;
            }
        }
        return discarded;
    }

    /** 獣のlifecycle検査域。巡回網からの応戦 leash を含めても全域走査へならない範囲。 */
    public static PersistentEntityLifecycleService.SearchArea searchAreaForBeast(BlockPos base) {
        return PersistentEntityLifecycleService.SearchArea.aroundBlock(base, 32);
    }

    private static PersistentEntityLifecycleService.SearchArea beastSearchArea(BlockPos base) {
        return searchAreaForBeast(base);
    }

    private static String beastLifecycleKey(String placementId) {
        return "waiting_beast:placement:" + placementId;
    }

    /** deferred再試行では削除・種別変更を復活させず、現在の配置定義へ解決し直す。 */
    private static void materializeCurrentBeast(ServerLevel level, String placementId, Position legacyPos, String fallbackLifecycleKey) {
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


    /** 後からvisibleになった重複した獣は、既にvisibleな身体を残して入場させない。 */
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

    private static PersistentEntityLifecycleService.SearchArea joinSearchArea(ServerLevel level, WaitingBeastEntity joining) {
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

    /** 撃破はmissingではなく終端。同じ配置IDが後のchunk loadで欠損修復されないよう記録する。 */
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

    private static List<BlockPos> patrolPoints(BlockPos base, String placementId) {
        int variant = Math.floorMod(placementId.hashCode(), 3);
        return switch (variant) {
            case 0 -> List.of(base.offset(-4, 0, -2), base.offset(4, 0, 2), base.offset(1, 0, -4));
            case 1 -> List.of(base.offset(3, 0, -3), base.offset(-3, 0, 3), base.offset(4, 0, 1));
            default -> List.of(base.offset(-3, 0, 3), base.offset(3, 0, -3), base.offset(0, 0, 4));
        };
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MoonlightCycleData cycle = cycleData(server);
        // VS-25 が戦闘月齢の開始・幕間・巻き戻し・停止を所有する。
        // ここでは環境側の根・獣と、VS-14表示への定期補正だけを面倒見る。
        if (server.getTickCount() % 10 == 0) {
            updateRoots(level);
            updatePassiveProvocation(level);
        }
        if (server.getTickCount() % 20 == 0) {
            // chunkがメモリへ残ったままhidden→visibleへ変わる経路ではjoinが出ないことがある。
            // 獣の配置活動域だけを見るbounded監査で、後出しの重複を1秒以内に畳む。
            dedupeLoadedWaitingBeasts(level);
            updateStreakIntensity(level, cycle);
            syncCycle(server, level, cycle);
        }
    }

    private static void updateRoots(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (isInMoonForest(player.blockPosition())) {
                tryOpenRootsForPlayer(level, player);
            }
        }
        closeEmptyDynamicRoots(level, level.getServer().getTickCount());
    }

    /** 強制節はteachの証跡として開いたまま、近道/寄り道だけが利用後に静かへ戻る。 */
    public static void closeEmptyDynamicRoots(ServerLevel level, long now) {
        ContentPlacementData placements = ContentPlacementService.placementData(level.getServer());
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : com.understory.content.UnderstoryContentManager.placements().entrySet()) {
            String placementId = entry.getKey().toString();
            if (!placementId.startsWith(ROOT_PREFIX) || entry.getValue().subject().orElse("").startsWith("forced")) {
                continue;
            }
            Optional<Long> materialized = placements.materializedPosition(placementId);
            if (materialized.isEmpty()) {
                continue;
            }
            BlockPos base = BlockPos.of(materialized.orElseThrow());
            if (!level.isLoaded(base) || !rootIsOpen(level, base)) {
                EMPTY_DYNAMIC_ROOT_SINCE.remove(placementId);
                continue;
            }
            boolean occupied = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .anyMatch(player -> player.distanceToSqr(base.getCenter()) <= 6.0D * 6.0D);
            if (occupied) {
                EMPTY_DYNAMIC_ROOT_SINCE.remove(placementId);
                continue;
            }
            long emptySince = EMPTY_DYNAMIC_ROOT_SINCE.computeIfAbsent(placementId, ignored -> now);
            if (now - emptySince >= ROOT_CLOSE_DELAY_TICKS) {
                closeRoot(level, base);
                EMPTY_DYNAMIC_ROOT_SINCE.remove(placementId);
            }
        }
    }

    /** 月が止まっている骨格では、月光の筋へ乗った根へ近づくことを照射発火の再現として使う。 */
    public static void tryOpenRootsForPlayer(ServerLevel level, ServerPlayer player) {
        ContentPlacementData placements = ContentPlacementService.placementData(level.getServer());
        for (ResourceLocation id : com.understory.content.UnderstoryContentManager.placements().keySet()) {
            String placementId = id.toString();
            if (!placementId.startsWith(ROOT_PREFIX)) {
                continue;
            }
            Optional<Long> materialized = placements.materializedPosition(placementId);
            if (materialized.isEmpty()) {
                continue;
            }
            BlockPos base = BlockPos.of(materialized.orElseThrow());
            if (!level.isLoaded(base) || rootIsOpen(level, base) || player.distanceToSqr(base.getCenter()) > 4.0D * 4.0D) {
                continue;
            }
            if (!isMoonlit(level, base)) {
                continue;
            }
            openRoot(level, base);
        }
    }

    public static void openRoot(ServerLevel level, BlockPos base) {
        for (BlockPos passage : rootPassagePositions(base)) {
            if (level.getBlockState(passage).is(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get())) {
                level.setBlock(passage, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        level.playSound(null, base, com.understory.sound.UnderstorySoundEvents.WORLD_MOONROOT_OPEN.get(), SoundSource.BLOCKS, 0.8F, 1.0F);
    }

    public static void closeRoot(ServerLevel level, BlockPos base) {
        for (BlockPos passage : rootPassagePositions(base)) {
            if (level.getBlockState(passage).isAir()) {
                level.setBlock(passage, UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState(), 3);
            }
        }
        level.playSound(null, base, com.understory.sound.UnderstorySoundEvents.WORLD_MOONROOT_CLOSE.get(), SoundSource.BLOCKS, 0.75F, 1.0F);
    }

    /** 実体の月光だけを戦闘月齢へ追従させる。世界時刻・空描画・戦闘判定はここへ依存させない。 */
    public static void updateStreakIntensity(ServerLevel level, MoonlightCycleData cycle) {
        int intensity = !cycle.active() ? 1 : switch (cycle.phase()) {
            case WANING -> 0;
            case HALF, WAXING -> 1;
            case FULL_MOON_WINDOW -> 2;
        };
        for (BlockPos pos : dynamicMoonlightPositions()) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState current = level.getBlockState(pos);
            if (current.is(UnderstoryBlocks.MOONLIGHT_STREAK.get())
                    && current.getValue(MoonlightStreakBlock.INTENSITY) != intensity) {
                level.setBlock(pos, current.setValue(MoonlightStreakBlock.INTENSITY, intensity), 3);
            }
        }
    }

    /** 主径の筋と、枝路の根口へ落ちる一点だけの月光。誘導線そのものは枝路へ伸ばさない。 */
    public static List<BlockPos> dynamicMoonlightPositions() {
        Set<BlockPos> positions = new LinkedHashSet<>(streakPositions());
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().toString().startsWith(ROOT_PREFIX)) {
                continue;
            }
            Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
            if (resolved.isEmpty()) {
                continue;
            }
            Position pos = resolved.orElseThrow();
            BlockPos base = new BlockPos(pos.x(), pos.y(), pos.z());
            positions.add(rootGlintPosition(base, entry.getValue()));
        }
        return List.copyOf(positions);
    }


    public static long closeDelayTicksForVerification() {
        return ROOT_CLOSE_DELAY_TICKS;
    }

    private static void updatePassiveProvocation(ServerLevel level) {
        updatePassiveProvocation(level, level.players());
    }

    /** 検証では通常接続へ乗らない ServerPlayer を明示的に渡せるようにする。 */
    public static void updatePassiveProvocation(ServerLevel level, List<ServerPlayer> players) {
        List<WaitingBeastEntity> beasts = level.getEntitiesOfClass(WaitingBeastEntity.class, moonForestBox(),
                entity -> !entity.isRemoved() && !entity.isProvoked());
        for (WaitingBeastEntity beast : beasts) {
            Optional<ServerPlayer> nearest = players.stream()
                    .filter(player -> isInMoonForest(player.blockPosition()) && player.isAlive() && !player.isSpectator())
                    .filter(beast::isBlockingPatrol)
                    .min(Comparator.comparingDouble(player -> player.distanceToSqr(beast)));
            nearest.ifPresent(player -> beast.provoke(player, "path_passage"));
        }
    }

    public static void onEveFruitPicked(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level) || !isInMoonForest(player.blockPosition())) {
            return;
        }
        level.getEntitiesOfClass(WaitingBeastEntity.class,
                        AABB.ofSize(player.position(), 48.0D, 12.0D, 48.0D),
                        entity -> !entity.isRemoved() && !entity.isProvoked())
                .stream()
                .min(Comparator.comparingDouble(entity -> entity.distanceToSqr(player)))
                .ifPresent(beast -> beast.provoke(player, "fruit_pick"));
    }

    public static boolean isMoonlit(ServerLevel level, BlockPos pos) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (level.getBlockState(pos.offset(dx, dy, dz)).is(UnderstoryBlocks.MOONLIGHT_STREAK.get())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void firePhaseCue(ServerLevel level, MoonlightCycleData cycle) {
        firePhaseCue(level, cycle, level.players());
    }

    /** 月齢転相は戦闘スコープの共有イベントなので、国次元にいる全員へ同じ層で届ける。 */
    public static void firePhaseCue(ServerLevel level, MoonlightCycleData cycle, List<ServerPlayer> players) {
        boolean fullWindow = cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW;
        for (ServerPlayer player : players) {
            if (player.level() != level) {
                continue;
            }
            player.playNotifySound(
                    com.understory.sound.UnderstorySoundEvents.WORLD_MOON_PHASE.get(),
                    SoundSource.AMBIENT,
                    fullWindow ? 0.95F : 0.7F,
                    fullWindow ? 1.0F : 0.82F);
        }
    }

    public static void syncCycle(MinecraftServer server, ServerLevel level, MoonlightCycleData cycle) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() == level) {
                syncCycleToPlayer(player, cycle);
            }
        }
    }

    public static void syncCycleToPlayer(ServerPlayer player, MoonlightCycleData cycle) {
        PacketDistributor.sendToPlayer(player, new MoonlightCycleSyncPayload(
                cycle.active(), cycle.phase().ordinal(), cycle.phaseTicks(), cycle.cycleTicks()));
    }

    public static boolean isInMoonForest(BlockPos pos) {
        return pos.getX() >= 220 && pos.getX() <= 420 && pos.getZ() >= -60 && pos.getZ() <= 110;
    }

    /** VS-25 の対峙開始へ渡す骨格条件。素通しでは止まった月を動かさず、摘み籠を持った対峙だけが戦闘月齢を起こす。 */
    public static boolean shouldActivateCombatCycle(ServerPlayer player) {
        return isInPickingHillCombatScope(player.blockPosition()) && player.getInventory().contains(
                stack -> stack.is(com.understory.item.UnderstoryItems.PICKING_BASKET.get()));
    }

    public static boolean isInPickingHillCombatScope(BlockPos pos) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        if (reef == null) {
            return false;
        }
        Position hill = anchorPosition(reef, "picking_hill");
        return pos.distSqr(new BlockPos(hill.x(), hill.y(), hill.z())) <= 38.0D * 38.0D;
    }

    private static AABB moonForestBox() {
        return new AABB(220, 45, -60, 420, 110, 110);
    }
}
