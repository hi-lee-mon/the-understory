package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.moonlight.MoonlightEnvironmentService;
import com.understory.moonlight.WaitingBeastEntity;
import com.understory.network.MoonlightCycleSyncPayload;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** VS-24 自動検証——月光環境基盤。実行：-Dunderstory.vs24verify=true */
public final class Vs24MoonlightEnvironmentVerification {
    private static boolean tickStarted = false;
    private static final int VISIBLE_CHUNK_TICKET_RADIUS = 0;
    private static final TicketType<ChunkPos> VISIBILITY_TICKET = TicketType.create(
            "understory_vs24_visibility",
            java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final List<ChunkPos> VISIBLE_CHUNKS = new ArrayList<>();
    private static final Set<String> VERIFICATION_PLACEMENT_TYPES = Set.of(
            "moonlight_streak", "molder_root", "waiting_beast");

    private Vs24MoonlightEnvironmentVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs24verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        VISIBLE_CHUNKS.clear();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/moon_forest/")) {
                continue;
            }
            Optional<Position> position = ContentPlacementService.resolvePosition(entry.getValue());
            position.ifPresent(pos -> {
                level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
                if ("waiting_beast".equals(entry.getValue().type())) {
                    BlockPos base = new BlockPos(pos.x(), pos.y() + 1, pos.z());
                    for (long chunkKey : com.understory.moonlight.MoonlightEnvironmentService
                            .searchAreaForBeast(base).chunkKeys()) {
                        addVisibilityTicket(level, new ChunkPos(chunkKey));
                    }
                } else {
                    addVisibilityTicket(level, new ChunkPos(pos.x() >> 4, pos.z() >> 4));
                }
            });
        }
    }


    private static void addVisibilityTicket(ServerLevel level, ChunkPos chunkPos) {
        if (!VISIBLE_CHUNKS.contains(chunkPos)) {
            level.getChunkSource().addRegionTicket(VISIBILITY_TICKET, chunkPos, VISIBLE_CHUNK_TICKET_RADIUS, chunkPos);
            VISIBLE_CHUNKS.add(chunkPos);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs24verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-24", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs24");
            return;
        }
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        MoonlightCycleData cycle = MoonlightEnvironmentService.cycleData(server);
        CompoundTag placementsBefore = placements.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag cycleBefore = cycle.save(new CompoundTag(), server.overworld().registryAccess());
        Map<BlockPos, BlockState> rootPassageBefore = new HashMap<>();
        Map<String, double[]> beastPositionsBefore = new HashMap<>();
        Map<String, Float> beastHealthBefore = new HashMap<>();
        List<ServerPlayer> players = new ArrayList<>();
        try {
            captureRootPassages(level, rootPassageBefore);
            for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
                if (entry.getKey().getPath().startsWith("chapter01/moon_forest/")
                        && VERIFICATION_PLACEMENT_TYPES.contains(entry.getValue().type())) {
                    placements.clearPlacement(entry.getKey().toString());
                }
            }
            cycle.resetForTest();
            materializeAll(level);
            for (WaitingBeastEntity beast : waitingBeasts(level)) {
                beastPositionsBefore.put(beast.placementId(), new double[]{beast.getX(), beast.getY(), beast.getZ()});
                beastHealthBefore.put(beast.placementId(), beast.getHealth());
            }
            verifyDefinitions(check);
            verifyMoonlightStreak(check, level);
            verifyMolderRoots(check, level, placements, players);
            verifyWaitingBeasts(check, level, players);
            verifyMoonlightCycle(check, server, level, cycle, players);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-24] verification exception", e);
        } finally {
            try {
                for (Map.Entry<BlockPos, BlockState> entry : rootPassageBefore.entrySet()) {
                    level.setBlock(entry.getKey(), entry.getValue(), 3);
                }
                for (WaitingBeastEntity beast : waitingBeasts(level)) {
                    beast.resetToPatrol();
                    double[] position = beastPositionsBefore.get(beast.placementId());
                    if (position != null) {
                        beast.setPos(position[0], position[1], position[2]);
                    }
                    Float health = beastHealthBefore.get(beast.placementId());
                    if (health != null) {
                        beast.setHealth(health);
                    }
                }
                for (ServerPlayer player : players) {
                    player.discard();
                }
                placements.restoreFrom(placementsBefore, server.overworld().registryAccess());
                cycle.restoreFrom(cycleBefore, server.overworld().registryAccess());
                materializeAll(level);
                for (ChunkPos chunkPos : VISIBLE_CHUNKS) {
                    level.getChunkSource().removeRegionTicket(VISIBILITY_TICKET, chunkPos, VISIBLE_CHUNK_TICKET_RADIUS, chunkPos);
                }
                VISIBLE_CHUNKS.clear();
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-24] restore exception", e);
            }
        }
        check.finish("vs24");
    }

    private static void materializeAll(ServerLevel level) {
        // VS-24が触るのは月光環境の3型だけ。構造物・宝箱・拾得物まで台帳を消して再生成すると、
        // 既存ワールドでプレイヤーが置いたブロックを検証が上書きする。
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/moon_forest/")
                    || !VERIFICATION_PLACEMENT_TYPES.contains(entry.getValue().type())) {
                continue;
            }
            ContentPlacementService.resolvePosition(entry.getValue()).ifPresent(pos -> {
                level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
                ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos);
            });
        }
    }

    private static void captureRootPassages(ServerLevel level, Map<BlockPos, BlockState> out) {
        for (String id : List.of("understory:chapter01/moon_forest/molder_root_forced", "understory:chapter01/moon_forest/molder_root_shortcut", "understory:chapter01/moon_forest/molder_root_detour")) {
            PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(id));
            if (placement == null) {
                continue;
            }
            Optional<Position> position = ContentPlacementService.resolvePosition(placement);
            if (position.isEmpty()) {
                continue;
            }
            Position pos = position.orElseThrow();
            BlockPos base = new BlockPos(pos.x(), pos.y(), pos.z());
            for (BlockPos wall : MoonlightEnvironmentService.rootWallPositions(base,
                    MoonlightEnvironmentService.rootAxis(placement), MoonlightEnvironmentService.rootRadius(placement))) {
                out.put(wall, level.getBlockState(wall));
            }
        }
    }

    private static void verifyDefinitions(VerificationChecker check) {
        long streak = placementsWithPrefix("chapter01/moon_forest/moonlight_streak");
        long roots = placementsWithPrefix("chapter01/moon_forest/molder_root");
        long beasts = placementsWithPrefix("chapter01/moon_forest/waiting_beast");
        check.expect(streak == 1, "月光の筋の配置定義がある");
        check.expect(roots == 3, "没腐の根が強制・近道・寄り道の3節定義されている");
        check.expect(beasts >= 4 && beasts <= 6, "待ちぼうけの獣が正典数の4〜6体定義されている");
    }

    private static long placementsWithPrefix(String prefix) {
        return UnderstoryContentManager.placements().keySet().stream()
                .filter(id -> id.getPath().startsWith(prefix))
                .count();
    }

    private static void verifyMoonlightStreak(VerificationChecker check, ServerLevel level) {
        List<BlockPos> positions = MoonlightEnvironmentService.streakPositions();
        int present = 0;
        boolean emitsLight = true;
        boolean passable = true;
        for (BlockPos pos : positions) {
            BlockState state = level.getBlockState(pos);
            if (state.is(com.understory.block.UnderstoryBlocks.MOONLIGHT_STREAK.get())) {
                present++;
                emitsLight &= state.getLightEmission() >= 14;
                passable &= state.getCollisionShape(level, pos).isEmpty();
            }
        }
        check.expect(positions.size() >= 24, "月光の筋が径口から摘み取りの丘まで連続する");
        check.expect(present >= 20, "月光の筋が光源ブロックとして実配置される");
        check.expect(emitsLight, "月光の筋がシェーダーOFFでも見える実光を発する");
        check.expect(passable, "月光の筋が歩行を塞がない");
    }

    private static void verifyMolderRoots(VerificationChecker check, ServerLevel level, ContentPlacementData placements, List<ServerPlayer> players) {
        Map<String, Optional<Long>> roots = new HashMap<>();
        roots.put("forced", placements.materializedPosition("understory:chapter01/moon_forest/molder_root_forced"));
        roots.put("shortcut", placements.materializedPosition("understory:chapter01/moon_forest/molder_root_shortcut"));
        roots.put("detour", placements.materializedPosition("understory:chapter01/moon_forest/molder_root_detour"));
        check.expect(roots.values().stream().allMatch(Optional::isPresent), "没腐の根3節が配置台帳へ記録される");
        PlacementDefinition forced = UnderstoryContentManager.placements().get(ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/molder_root_forced"));
        PlacementDefinition shortcut = UnderstoryContentManager.placements().get(ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/molder_root_shortcut"));
        PlacementDefinition detour = UnderstoryContentManager.placements().get(ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/molder_root_detour"));
        check.expect(forced != null && shortcut != null && detour != null
                        && MoonlightEnvironmentService.rootRadius(forced) == 4
                        && MoonlightEnvironmentService.rootRadius(shortcut) == 2
                        && MoonlightEnvironmentService.rootRadius(detour) == 2,
                "没腐の根3節は強制・近道・寄り道で幅の役割が分かれる");
        boolean wallsPresent = true;
        boolean initiallyClosed = true;
        for (Map.Entry<String, Optional<Long>> root : roots.entrySet()) {
            if (root.getValue().isEmpty()) {
                wallsPresent = false;
                initiallyClosed = false;
                continue;
            }
            BlockPos base = BlockPos.of(root.getValue().orElseThrow());
            ResourceLocation placementId = ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/molder_root_" + root.getKey());
            PlacementDefinition placement = UnderstoryContentManager.placements().get(placementId);
            for (BlockPos wall : MoonlightEnvironmentService.rootWallPositions(base,
                    MoonlightEnvironmentService.rootAxis(placement), MoonlightEnvironmentService.rootRadius(placement))) {
                wallsPresent &= level.getBlockState(wall).is(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get());
            }
            initiallyClosed &= !MoonlightEnvironmentService.rootIsOpen(level, base);
        }
        check.expect(wallsPresent, "没腐の根が遮光時に径を塞ぐ造形を持つ");
        BlockPos forcedBase = BlockPos.of(roots.get("forced").orElseThrow());
        check.expect(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState()
                        .getDestroySpeed(level, forcedBase) < 0.0F,
                "没腐の根は破壊で抜けられない");
        check.expect(initiallyClosed, "3節は初期状態では塞がっている");

        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs24_root");
        players.add(player);
        player.setPos(forcedBase.getX() + 0.5D, forcedBase.getY() + 1.0D, forcedBase.getZ() + 0.5D);
        MoonlightEnvironmentService.tryOpenRootsForPlayer(level, player);
        check.expect(MoonlightEnvironmentService.rootIsOpen(level, forcedBase),
                "強制通過teachの根は月光の筋へ近づくと開く");
        boolean passageCleared = MoonlightEnvironmentService.rootPassagePositions(forcedBase).stream()
                .allMatch(pos -> level.getBlockState(pos).isAir());
        boolean sideRootsRemain = level.getBlockState(forcedBase.offset(-1, 1, 0)).is(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get())
                && level.getBlockState(forcedBase.offset(1, 1, 0)).is(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get());
        check.expect(passageCleared && sideRootsRemain, "開いた根は通行可否が造形で読める");
        check.expect(!MoonlightEnvironmentService.rootIsOpen(level, BlockPos.of(roots.get("shortcut").orElseThrow()))
                        && !MoonlightEnvironmentService.rootIsOpen(level, BlockPos.of(roots.get("detour").orElseThrow())),
                "近道・寄り道の根は近づかない限り塞がったまま");
        boolean secondaryRootsOpen = true;
        for (String role : List.of("shortcut", "detour")) {
            BlockPos base = BlockPos.of(roots.get(role).orElseThrow());
            player.setPos(base.getX() + 0.5D, base.getY() + 1.0D, base.getZ() + 0.5D);
            MoonlightEnvironmentService.tryOpenRootsForPlayer(level, player);
            secondaryRootsOpen &= MoonlightEnvironmentService.rootIsOpen(level, base);
        }
        check.expect(secondaryRootsOpen, "近道・寄り道の根も月光の筋へ近づくと開く");
    }

    private static void verifyWaitingBeasts(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        List<WaitingBeastEntity> beasts = waitingBeasts(level);
        check.expect(beasts.size() >= 4 && beasts.size() <= 6, "待ちぼうけの獣4〜6体が実体化する");
        boolean hp18 = beasts.stream().allMatch(beast -> beast.getMaxHealth() == 18.0F);
        check.expect(hp18, "獣のHPは正典値18");
        check.expect(beasts.stream().noneMatch(WaitingBeastEntity::isProvoked), "獣は初期状態では襲わない中立準敵対");
        if (beasts.isEmpty()) {
            return;
        }
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs24_beast");
        players.add(player);
        for (int i = 0; i < 61; i++) {
            player.tick();
        }
        WaitingBeastEntity beast = beasts.getFirst();
        BlockPos patrolPoint = beast.currentPatrolPoint();
        double lineX = patrolPoint.getX() + 0.5D - beast.getX();
        double lineZ = patrolPoint.getZ() + 0.5D - beast.getZ();
        double lineLength = Math.max(1.0D, Math.sqrt(lineX * lineX + lineZ * lineZ));
        player.setPos(beast.getX() + (-lineZ / lineLength) * 2.1D, beast.getY(), beast.getZ() + (lineX / lineLength) * 2.1D);
        MoonlightEnvironmentService.updatePassiveProvocation(level, List.of(player));
        check.expect(!beast.isProvoked(), "巡回線を塞がない近接だけでは襲わない");
        player.setPos(beast.getX(), beast.getY(), beast.getZ());
        MoonlightEnvironmentService.updatePassiveProvocation(level, List.of(player));
        check.expect(beast.isProvoked() && "path_passage".equals(beast.provocationReason()),
                "径の通行で見回りの邪魔をすると応戦する");
        beast.resetToPatrol();
        com.understory.salvage.SalvageObjectEntity fruitObject = new com.understory.salvage.SalvageObjectEntity(
                com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        fruitObject.configure("understory:test/vs24/eve_fruit", com.understory.salvage.SalvageObjectData.WORLD_UNIQUE,
                java.util.Optional.empty(), java.util.Optional.empty(),
                new net.minecraft.world.item.ItemStack(com.understory.item.UnderstoryItems.EVE_FRUIT.get()));
        boolean fruitPicked = com.understory.salvage.SalvagePickupService.tryPickup(player, fruitObject);
        check.expect(fruitPicked && beast.isProvoked() && "fruit_pick".equals(beast.provocationReason()),
                "実の摘み取りで応戦する");
        beast.resetToPatrol();
        beast.hurt(level.damageSources().playerAttack(player), 1.0F);
        check.expect(beast.isProvoked() && "attack".equals(beast.provocationReason()),
                "攻撃した場合だけ応戦する");
        check.expect(beast.mobInteract(player, net.minecraft.world.InteractionHand.MAIN_HAND) == net.minecraft.world.InteractionResult.FAIL
                        && !beast.isTame() && !beast.canBeLeashed()
                        && !beast.isFood(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BONE))
                        && (beasts.size() < 2 || !beast.canMate(beasts.get(1))),
                "狼基盤の飼い慣らし・座り・餌やり・繁殖・リードは発生しない");
        player.setData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get(),
                com.understory.attachment.PlayerDiscards.EMPTY.withMolderDegree(5));
        float scaledDamage = (beast.moonlit() ? 2.0F : 3.0F) + 1.0F;
        check.expect(beast.growlingChargeDamage(player) == scaledDamage && beast.molderDegreeSpeedFactor(player) == 1.2F,
                "個人没腐度5以上では獣の速度+20%・実効+1になる");
        player.setData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get(),
                com.understory.attachment.PlayerDiscards.EMPTY);

        beast.resetToPatrol();
        player.setHealth(player.getMaxHealth());
        clearDamageInvulnerability(player);
        player.setPos(beast.getX(), beast.getY(), beast.getZ());
        float healthBeforeWindup = player.getHealth();
        beast.provoke(player, "attack");
        for (int i = 0; i < WaitingBeastEntity.WINDUP_TICKS - 1; i++) {
            beast.tick();
        }
        boolean noEarlyHit = player.getHealth() == healthBeforeWindup;
        beast.tick();
        check.expect(noEarlyHit && player.getHealth() < healthBeforeWindup,
                "唸り突進は1.2秒の予備が終わるまで当たらない");

        beast.resetToPatrol();
        BlockPos farFromPatrol = beast.currentPatrolPoint().offset(100, 0, 0);
        beast.setPos(farFromPatrol.getX() + 0.5D, farFromPatrol.getY(), farFromPatrol.getZ() + 0.5D);
        player.setPos(beast.getX(), beast.getY(), beast.getZ());
        beast.provoke(player, "attack");
        for (int i = 0; i < WaitingBeastEntity.WINDUP_TICKS; i++) {
            beast.tick();
        }
        check.expect(!beast.isProvoked(),
                "応戦中でも獣は固定巡回網から追い出されずpatrolへ戻る");

        BlockPos moonlit = MoonlightEnvironmentService.streakPositions().stream()
                .filter(pos -> level.getBlockState(pos).is(com.understory.block.UnderstoryBlocks.MOONLIGHT_STREAK.get()))
                .findFirst().orElse(null);
        if (moonlit != null) {
            beast.resetToPatrol();
            beast.setPos(moonlit.getX() + 0.5D, moonlit.getY(), moonlit.getZ() + 0.5D);
            beast.tick();
            check.expect(beast.moonlit() && beast.growlingChargeDamage() == 2.0F,
                    "月光下では獣の実効攻撃が2HPになる");
            check.expect(beast.moonlightMovementFactor() == 0.5F,
                    "月光下では獣の動作が半減する");
            beast.setPos(moonlit.getX() + 30.5D, moonlit.getY(), moonlit.getZ() + 30.5D);
            beast.tick();
            check.expect(!beast.moonlit() && beast.growlingChargeDamage() == 3.0F,
                    "月光の外では唸り突進が3HPへ戻る");
        } else {
            check.expect(false, "月光検証用の光源ブロックが見つかる");
        }
    }

    private static List<WaitingBeastEntity> waitingBeasts(ServerLevel level) {
        return level.getEntitiesOfClass(WaitingBeastEntity.class,
                new AABB(220, 45, -60, 420, 110, 110),
                entity -> entity.placementId().startsWith("understory:chapter01/moon_forest/waiting_beast") && !entity.isRemoved());
    }

    private static void verifyMoonlightCycle(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                            MoonlightCycleData cycle, List<ServerPlayer> players) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs24_cycle");
        players.add(player);
        player.setPos(370.5D, 70.0D, -15.5D);
        check.expect(!MoonlightEnvironmentService.shouldActivateCombatCycle(player),
                "摘み籠を持たない素通しでは止まった月を動かさない");
        player.getInventory().add(new net.minecraft.world.item.ItemStack(
                com.understory.item.UnderstoryItems.PICKING_BASKET.get()));
        check.expect(MoonlightEnvironmentService.shouldActivateCombatCycle(player),
                "摘み籠を持って摘み取りの丘へ入ると戦闘月齢を起こせる");
        cycle.activate();
        long gameTime = level.getGameTime();
        check.expect(cycle.phase() == MoonlightCycleData.Phase.WANING, "月齢は欠け相から始まる");
        advance(cycle, gameTime, 279);
        check.expect(cycle.phase() == MoonlightCycleData.Phase.WANING, "欠け相は14秒未満で転相しない");
        check.expect(cycle.tick(gameTime + 279) && cycle.phase() == MoonlightCycleData.Phase.HALF,
                "欠け14秒の境界で半月へ転相する");
        advance(cycle, gameTime + 280, 240);
        check.expect(cycle.phase() == MoonlightCycleData.Phase.WAXING, "半月12秒で満ち相へ転相する");
        advance(cycle, gameTime + 520, 280);
        check.expect(cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW,
                "満ち14秒で満月窓へ入る");
        check.expect(cycle.fullMoonWindowCount() == 1, "満月窓キューが共有状態へ記録される");
        advance(cycle, gameTime + 800, 100);
        check.expect(cycle.phase() == MoonlightCycleData.Phase.WANING && cycle.cyclesCompleted() == 1,
                "満月窓5秒を含む45秒周期で欠け相へ戻る");
        check.expect(cycle.transitionCount() == 4, "月齢転相がサーバー権威の共有イベントとして4回記録される");

        VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(server, player);
        MoonlightEnvironmentService.syncCycleToPlayer(player, cycle);
        MoonlightCycleSyncPayload payload = packets.lastMoonlightCycleSync();
        check.expect(payload != null && payload.active() && payload.phase() == cycle.phase().ordinal()
                        && payload.phaseTicks() == cycle.phaseTicks(),
                "月齢表示がVS-14へ重ねるための同期を受け取れる");
        int soundPacketsBefore = packets.soundPacketCount();
        MoonlightEnvironmentService.firePhaseCue(level, cycle, List.of(player));
        check.expect(packets.soundPacketCount() == soundPacketsBefore + 1,
                "月齢転相・満月窓の仮SEが共有イベントとして同期される");
    }

    private static void clearDamageInvulnerability(ServerPlayer player) {
        try {
            java.lang.reflect.Field invulnerableTime = net.minecraft.world.entity.Entity.class.getDeclaredField("invulnerableTime");
            invulnerableTime.setAccessible(true);
            invulnerableTime.setInt(player, 0);
            java.lang.reflect.Field spawnInvulnerableTime = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
            spawnInvulnerableTime.setAccessible(true);
            spawnInvulnerableTime.setInt(player, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("検証用プレイヤーの無敵時間を解除できませんでした", e);
        }
    }

    private static void advance(MoonlightCycleData cycle, long startGameTime, int ticks) {
        for (int i = 0; i < ticks; i++) {
            cycle.tick(startGameTime + i);
        }
    }

}
