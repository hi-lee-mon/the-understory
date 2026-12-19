package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerForeignLeftoversState;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.network.EdgeCompassTargetPayload;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.nomi.NomiService;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.TransferService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.trashbin.InvitationRewardService;
import com.understory.village.EdgeDumpKeeperService;
import com.understory.village.VillageNpcService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** S2-01 自動検証——異物チャンク・縁の地・縁の羅針盤・片道入口。実行：-Dunderstory.vs29verify=true */
public final class Vs29ForeignChunkVerification {
    private static boolean tickStarted = false;

    private Vs29ForeignChunkVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs29verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("S2-01", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel overworld = server.overworld();
        CompoundTag placementSnapshot = ContentPlacementService.placementData(server)
                .save(new CompoundTag(), server.registryAccess());
        CompoundTag foreignSnapshot = ForeignChunkService.data(server)
                .save(new CompoundTag(), server.registryAccess());
        long dayTimeSnapshot = overworld.getDayTime();
        UUID playerId = UUID.randomUUID();
        UUID observerId = UUID.randomUUID();
        ServerPlayer player = null;
        ServerPlayer observer = null;
        Map<BlockPos, VerificationWorld.BlockSnapshot> edgeBlocks = new LinkedHashMap<>();
        Map<BlockPos, ForeignWorldData.OverlayBlock> overlayOriginals = new LinkedHashMap<>();
        try {
            // 手動確認済みの開発ワールドでも、既存の縁の地/異物台帳に依存せず検証入力を作る。
            // 正本スナップショットは finally で復元する。
            ForeignChunkService.data(server).sites().clear();
            ForeignChunkService.data(server).setDirty();
            BlockPos plannedEdge = ForeignChunkService.plannedSharedEdgePosition(server);
            edgeBlocks = VerificationWorld.snapshotArea(overworld, plannedEdge, 9, -5, 9);
            player = VerificationPlayers.realPlayer(overworld, playerId, "VS29A");
            observer = VerificationPlayers.realPlayer(overworld, observerId, "VS29B");

            ForeignChunkService.ensureSharedSites(server);
            for (int i = 0; i < 80; i++) {
                ForeignChunkService.processWorldgenStaging(server);
            }
            ForeignWorldData data = ForeignChunkService.data(server);
            ForeignWorldData.ForeignSite edge = data.site("edge_spawn_guarantee").orElseThrow();
            ForeignWorldData.ForeignSite sharedForeign = data.site("foreign_shared_spawn").orElseThrow();
            check.expect(edge.isEdgeLand() && edge.edgeBuilt, "縁の地がスポーン圏内保証として論理台帳へ作られる");
            check.expect(sharedForeign.isForeign() && sharedForeign.overlayBlocks.size() >= 30,
                    "共有異物チャンクが複数チャンク規模の偽表示を持つ");
            check.expect(distanceXZ(edge.centerPos(), overworld.getSharedSpawnPos()) <= 160.0
                            && distanceXZ(sharedForeign.centerPos(), overworld.getSharedSpawnPos()) <= 160.0,
                    "縁の地と共有異物が初期圏内へ保証生成される");
            verifyEdgeLandPhysicality(check, overworld, edge.centerPos());
            verifyEdgeDumpKeeper(check, overworld, player, edge);

            ForeignWorldData.ForeignSite personal = ForeignChunkService.ensurePersonalForeign(server, player);
            for (Map.Entry<BlockPos, ForeignWorldData.OverlayBlock> entry : personal.overlayBlocks.entrySet()) {
                overlayOriginals.put(entry.getKey(), entry.getValue());
            }
            check.expect(ForeignChunkService.isDiscoverer(player, personal)
                            && player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get())
                                    .discoveredForeignObjects().contains(personal.id)
                            && !ForeignChunkService.isDiscoverer(observer, personal),
                    "個人保証異物の発見者だけが本人の個別層永続状態へ紐付く");
            check.expect(!ForeignChunkService.isDiscoverer(observer, sharedForeign),
                    "共有異物は近接発見前に第三者の発見者集合へ入らない");

            VerificationPlayers.CapturingPackets playerPackets = packets(player);
            VerificationPlayers.CapturingPackets observerPackets = packets(observer);
            Map.Entry<BlockPos, ForeignWorldData.OverlayBlock> firstOverlay = personal.overlayBlocks.entrySet().iterator().next();
            check.expect(playerPackets.blockUpdates().size() >= personal.overlayBlocks.size()
                            && hasBlockUpdate(playerPackets.blockUpdates(), firstOverlay.getKey(), firstOverlay.getValue().fakeState()),
                    "発見者へ偽表示ブロック更新が位置と見た目どおり送られる");
            check.expect(observerPackets.blockUpdates().isEmpty(),
                    "非発見者へ異物の偽表示ブロック更新は送られない");
            BlockPos plannedObserverForeign = ForeignChunkService.plannedPersonalForeignPosition(server, observerId);
            BlockPos cuePos = sharedForeign.centerPos().offset(60, 0, 0);
            double farthest = -1.0;
            for (BlockPos candidate : List.of(
                    sharedForeign.centerPos().offset(60, 0, 0),
                    sharedForeign.centerPos().offset(-60, 0, 0),
                    sharedForeign.centerPos().offset(0, 0, 60),
                    sharedForeign.centerPos().offset(0, 0, -60))) {
                double distance = distanceXZ(candidate, plannedObserverForeign);
                if (distance > farthest) {
                    farthest = distance;
                    cuePos = candidate;
                }
            }
            observer.moveTo(cuePos.getX() + 0.5, sharedForeign.centerPos().getY(), cuePos.getZ() + 0.5, 0.0F, 0.0F);
            observer.tickCount = 100;
            ForeignChunkService.onPlayerTick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(observer));
            var cueParticle = observerPackets.lastParticlePacket();
            check.expect(!ForeignChunkService.isDiscoverer(observer, sharedForeign)
                            && observerPackets.lastSoundEvent() == com.understory.sound.UnderstorySoundEvents.WORLD_FOREIGN_NOISE.get()
                            && observerPackets.lastSoundPacket() != null
                            && observerPackets.lastSoundPacket().getVolume() >= 0.4F
                            && cueParticle != null
                            && cueParticle.getParticle() == net.minecraft.core.particles.ParticleTypes.END_ROD
                            && cueParticle.isOverrideLimiter(),
                    "未発見の共有異物は地形を見せず、近接範囲では弱い光と音の気配だけを出す");
            observer.moveTo(sharedForeign.centerPos().getX() + 0.5, sharedForeign.centerPos().getY(),
                    sharedForeign.centerPos().getZ() + 0.5, 0.0F, 0.0F);
            observer.tickCount = 20;
            ForeignChunkService.onPlayerTick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(observer));
            check.expect(ForeignChunkService.isDiscoverer(observer, sharedForeign)
                            && observer.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get())
                                    .discoveredForeignObjects().contains(sharedForeign.id),
                    "共有異物は近接した最初のプレイヤーだけを個別層の発見者へ追加する");

            verifyRealBlockFollowAndSuppression(check, server, overworld, player, observer, personal);

            verifyCompassAcquisitionAndTarget(check, server, overworld, player, edge, personal);
            verifyForeignTransferRecoveryAndNomi(check, server, overworld, player, personal);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[S2-01] verification exception", e);
        } finally {
            try {
                cleanupEntities(overworld, playerId);
                if (!edgeBlocks.isEmpty()) {
                    VerificationWorld.restoreBlocks(overworld, edgeBlocks);
                }
                restoreOverlayBases(overworld, overlayOriginals);
                BlockPos keeperCleanupCenter = ForeignChunkService.data(server).site("edge_spawn_guarantee")
                        .map(ForeignWorldData.ForeignSite::centerPos)
                        .orElse(overworld.getSharedSpawnPos());
                discardEdgeDumpKeepers(overworld, keeperCleanupCenter);
                setDayTime(overworld, dayTimeSnapshot);
                ContentPlacementService.placementData(server).restoreFrom(placementSnapshot, server.registryAccess());
                ForeignChunkService.data(server).restoreFrom(foreignSnapshot, server.registryAccess());
                if (player != null) {
                    player.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, player);
                }
                if (observer != null) {
                    observer.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, observer);
                }
            } catch (Exception cleanupFailure) {
                TheUnderstory.LOGGER.warn("[S2-01] verification cleanup failure", cleanupFailure);
            }
        }
        check.finish("vs29");
    }

    private static void verifyEdgeLandPhysicality(VerificationChecker check, ServerLevel level, BlockPos center) {
        boolean chest = false;
        int ruinFloor = 0;
        int ruinWall = 0;
        int paleFragments = 0;
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -10; dy <= 10; dy++) {
                    BlockState state = level.getBlockState(center.offset(dx, dy, dz));
                    chest |= state.is(Blocks.CHEST);
                    if (state.is(Blocks.COARSE_DIRT) || state.is(Blocks.GRAVEL)) {
                        ruinFloor++;
                    }
                    if (state.is(Blocks.CRACKED_STONE_BRICKS) || state.is(Blocks.MOSSY_STONE_BRICKS)) {
                        ruinWall++;
                    }
                    if (state.is(Blocks.CALCITE) || state.is(Blocks.BONE_BLOCK)) {
                        paleFragments++;
                    }
                }
            }
        }
        check.expect(chest, "縁の地へ初期資材の小さな箱が実ブロックとして置かれる");
        check.expect(ruinFloor >= 12 && ruinWall >= 3 && paleFragments >= 4,
                "縁の地は色抜けした外周の気配から小さな廃墟の実地形として読める floor=" + ruinFloor + " wall=" + ruinWall + " pale=" + paleFragments);
    }

    // TX-VIL-SER12——番人は村の訪問客とは別に、現実側の縁の地で0〜1の稀滞在をする。
    private static void verifyEdgeDumpKeeper(
            VerificationChecker check,
            ServerLevel overworld,
            ServerPlayer player,
            ForeignWorldData.ForeignSite edge) {
        BlockPos center = edge.centerPos();
        loadEntityChunksAround(overworld, center, 1);
        discardEdgeDumpKeepers(overworld, center);
        check.expect(com.understory.content.ContentRegistries.NPC_ROLES.contains(EdgeDumpKeeperService.ROLE)
                        && !com.understory.village.VillagerDialogueService.speaksEventReactions(EdgeDumpKeeperService.ROLE),
                "番人はactive production roleだが村の投棄イベント定型反応へは混ぜない");
        check.expect(!EdgeDumpKeeperService.isPresentAt(500L)
                        && EdgeDumpKeeperService.isPresentAt(1_000L)
                        && EdgeDumpKeeperService.isPresentAt(10_999L)
                        && !EdgeDumpKeeperService.isPresentAt(11_000L)
                        && !EdgeDumpKeeperService.isPresentAt(24_000L + 6_000L)
                        && EdgeDumpKeeperService.isPresentAt(3L * 24_000L + 6_000L)
                        && !EdgeDumpKeeperService.isDepartureOverdueAt(11_599L)
                        && EdgeDumpKeeperService.isDepartureOverdueAt(11_600L),
                "捨て場の番人は3日相当周期の初日の朝だけ出て、退去猶予は短い");

        setDayTime(overworld, 500L);
        check.expect(!EdgeDumpKeeperService.ensureKeeper(overworld) && keepersNear(overworld, center).isEmpty(),
                "window外では捨て場の番人を新規生成しない");

        setDayTime(overworld, 1_000L);
        overworld.players().add(player);
        try {
            player.setPos(center.getX() + 2.0D, center.getY() + 1.0D, center.getZ() + 0.5D);
            check.expect(!EdgeDumpKeeperService.ensureKeeper(overworld) && keepersNear(overworld, center).isEmpty(),
                    "縁の地を見ている最中の突然出現は抑制される");
        } finally {
            overworld.players().remove(player);
        }

        check.expect(EdgeDumpKeeperService.ensureKeeper(overworld), "window内では捨て場の番人が実体化される");
        check.expect(!ContentPlacementService.placementData(overworld.getServer()).isMaterialized(EdgeDumpKeeperService.PLACEMENT_ID),
                "番人の内部postは静的配置台帳を汚染しない");
        List<Villager> keepers = keepersNear(overworld, center);
        check.expect(keepers.size() == 1, "捨て場の番人は1人だけ実体化される actual=" + keepers.size());
        if (keepers.isEmpty()) {
            return;
        }
        Villager keeper = keepers.getFirst();
        double dx = keeper.getX() - (center.getX() + 0.5D);
        double dz = keeper.getZ() - (center.getZ() + 0.5D);
        check.expect("捨て場の番人".equals(keeper.getCustomName() == null ? "" : keeper.getCustomName().getString())
                        && EdgeDumpKeeperService.ROLE.equals(VillageNpcService.roleOf(keeper))
                        && keeper.isInvulnerable()
                        && keeper.isNoAi()
                        && keeper.isPersistenceRequired()
                        && ("role:" + EdgeDumpKeeperService.ROLE).equals(VillageNpcService.uniqueKeyOf(keeper))
                        && dx * dx + dz * dz <= 4.0D,
                "番人は初期資材の箱に近い縁の地中央へ正しい表示名とroleで立つ");
        UUID firstUuid = keeper.getUUID();
        check.expect(EdgeDumpKeeperService.ensureKeeper(overworld)
                        && keepersNear(overworld, center).size() == 1
                        && keepersNear(overworld, center).getFirst().getUUID().equals(firstUuid),
                "同じ滞在windowでは既存の番人を再利用し重複させない");
        keeper.setPos(center.getX() + 2.5D, keeper.getY(), center.getZ() + 0.5D);
        check.expect(EdgeDumpKeeperService.ensureKeeper(overworld)
                        && Math.abs(keeper.getX() - (center.getX() + 0.5D)) < 0.01D
                        && Math.abs(keeper.getZ() - (center.getZ() + 0.5D)) < 0.01D,
                "固定postの番人は押し出されても縁の地中央へ戻る");

        VerificationPlayers.CapturingPackets packets = packets(player);
        var firstInteraction = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                player, net.minecraft.world.InteractionHand.MAIN_HAND, keeper);
        EdgeDumpKeeperService.onEntityInteract(firstInteraction);
        check.expect(firstInteraction.isCanceled(), "捨て場の番人の右クリックはバニラ取引UIへ流さない");
        check.expect("捨て場の番人「あんたの世界の捨て場を守ってるよ。——うちも、守ってもらったからね。」"
                        .equals(packets.lastSystemChatContent()),
                "初回の対話でTX-VIL-SER12の縁の地説明行が返る actual=" + packets.lastSystemChatContent());
        EdgeDumpKeeperService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                player, net.minecraft.world.InteractionHand.MAIN_HAND, keeper));
        String second = packets.lastSystemChatContent();
        java.util.Set<String> dailyPool = java.util.Set.of(
                "捨て場の番人「あんたの世界の捨て場を守ってるよ。——うちも、守ってもらったからね。」",
                "捨て場の番人「こっち側の捨て場は、お婆さんが見てる。安心してお行き。」");
        check.expect(second != null && dailyPool.contains(second),
                "二度目はTX-VIL-SER12の日常2行ローテーションから返る actual=" + second);

        var discardsBefore = player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get());
        check.expect(!com.understory.village.VillagerDialogueService.unlocked(
                        com.understory.village.VillagerDialogueService.Gate.DISCARD_SITE_GENERATED, player),
                "捨て場未生成では番人の物語反応行は解禁されない");
        player.setData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get(),
                discardsBefore.withDiscardSiteGenerated(true));
        String gated = null;
        for (int i = 0; i < 40 && gated == null; i++) {
            EdgeDumpKeeperService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                    player, net.minecraft.world.InteractionHand.MAIN_HAND, keeper));
            String line = packets.lastSystemChatContent();
            if ("捨て場の番人「捨て場に残ったものは、いつか持ち主のところへ戻るんだよ。」".equals(line)) {
                gated = line;
            }
        }
        check.expect(gated != null, "本人の捨て場生成後はTX-VIL-SER12の物語反応行がローテーションへ入る");
        player.setData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get(), discardsBefore);

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.NAME_TAG));
        var nameTagInteraction = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                player, net.minecraft.world.InteractionHand.MAIN_HAND, keeper);
        EdgeDumpKeeperService.onEntityInteract(nameTagInteraction);
        check.expect(nameTagInteraction.isCanceled()
                        && keeper.getCustomName() != null
                        && "捨て場の番人".equals(keeper.getCustomName().getString()),
                "番人はバニラ名札で即時改名できない");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        setDayTime(overworld, 11_100L);
        overworld.players().add(player);
        try {
            player.setPos(keeper.getX(), keeper.getY(), keeper.getZ() + 1.0D);
            EdgeDumpKeeperService.departUnwatchedKeepers(overworld, center);
            check.expect(!keeper.isRemoved(), "近くで見られている番人は眼前で消えない");
        } finally {
            overworld.players().remove(player);
        }
        setDayTime(overworld, 11_600L);
        EdgeDumpKeeperService.departUnwatchedKeepers(overworld, center);
        check.expect(keeper.isRemoved(), "30秒の退去猶予を過ぎた番人は観測中でも常駐化させず去る");

        setDayTime(overworld, 2_000L);
        check.expect(EdgeDumpKeeperService.ensureKeeper(overworld), "退去後でも同じ周期の朝には番人へ戻れる");
        Villager firstCycle = keepersNear(overworld, center).isEmpty() ? null : keepersNear(overworld, center).getFirst();
        net.minecraft.world.level.ChunkPos firstCycleChunk = firstCycle == null
                ? null
                : new net.minecraft.world.level.ChunkPos(firstCycle.blockPosition());
        if (firstCycleChunk != null) {
            // chunk未読へ見えるhidden section側に前周期bodyが残る形が常駐化の事故筋だった。
            // 新周期へ進める前に、この身体をhidden扱いへ落としておく。
            overworld.entityManager.updateChunkStatus(firstCycleChunk, net.minecraft.world.level.entity.Visibility.HIDDEN);
        }
        setDayTime(overworld, 3L * 24_000L + 1_000L);
        boolean rematerializedNextCycle = EdgeDumpKeeperService.ensureKeeper(overworld);
        List<Villager> nextCycleKeepers = keepersNear(overworld, center);
        check.expect(rematerializedNextCycle && firstCycle != null && firstCycle.isRemoved()
                        && nextCycleKeepers.size() == 1
                        && !nextCycleKeepers.getFirst().getUUID().equals(firstCycle.getUUID()),
                "前周期の番人の身体がhiddenに残っていても再利用せず新しい稀滞在へ畳み替える");
        if (firstCycleChunk != null) {
            overworld.entityManager.updateChunkStatus(firstCycleChunk, net.minecraft.world.level.entity.Visibility.TICKING);
            markChunkEntitiesLoaded(overworld, firstCycleChunk.toLong());
        }
        Villager nextCycle = nextCycleKeepers.isEmpty() ? null : nextCycleKeepers.getFirst();
        setDayTime(overworld, 3L * 24_000L + 11_100L);
        EdgeDumpKeeperService.departUnwatchedKeepers(overworld, center);
        check.expect(nextCycle != null && nextCycle.isRemoved() && keepersNear(overworld, center).isEmpty(),
                "滞在window外では見られていない番人が去る");
    }

    private static List<Villager> keepersNear(ServerLevel level, BlockPos center) {
        return PersistentEntityLifecycleService.scan(
                        level,
                        Villager.class,
                        PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 12),
                        villager -> EdgeDumpKeeperService.ROLE.equals(VillageNpcService.roleOf(villager)))
                .matches().stream()
                .map(PersistentEntityLifecycleService.EntityMatch::entity)
                .toList();
    }

    private static void discardEdgeDumpKeepers(ServerLevel level, BlockPos center) {
        PersistentEntityLifecycleService.ScanResult<Villager> scan = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 12),
                villager -> EdgeDumpKeeperService.ROLE.equals(VillageNpcService.roleOf(villager)));
        for (PersistentEntityLifecycleService.EntityMatch<Villager> match : scan.matches()) {
            match.entity().discard();
        }
    }

    private static void setDayTime(ServerLevel level, long dayTime) {
        if (!(level.getServer().overworld().getLevelData() instanceof net.minecraft.world.level.storage.ServerLevelData levelData)) {
            throw new IllegalStateException("overworld dayTimeを検証用に設定できません");
        }
        levelData.setDayTime(dayTime);
    }

    private static void verifyRealBlockFollowAndSuppression(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel overworld,
            ServerPlayer player,
            ServerPlayer observer,
            ForeignWorldData.ForeignSite site) {
        List<BlockPos> positions = new ArrayList<>(site.overlayBlocks.keySet());
        BlockPos followPos = positions.get(0);
        BlockState replacement = overworld.getBlockState(followPos).is(Blocks.DIRT)
                ? Blocks.STONE.defaultBlockState()
                : Blocks.DIRT.defaultBlockState();
        int beforeFollow = site.overlayBlocks.size();
        overworld.setBlock(followPos, replacement, 3);
        // 本番では接続済みプレイヤー一覧へ入っている。NeoForgeは公開一覧を読み取り専用へ包むため、
        // 検証だけ内部一覧を参照し、この呼び出しの間だけ載せて実際の送信経路を見る。
        List<ServerPlayer> onlinePlayers = mutableOnlinePlayers(server);
        onlinePlayers.add(player);
        ForeignChunkService.synchronizeRealBlocks(server);
        onlinePlayers.remove(player);
        check.expect(site.overlayBlocks.size() == beforeFollow - 1 && !site.overlayBlocks.containsKey(followPos),
                "実ブロックが変わった位置の偽表示が追従して外れる");
        check.expect(lastBlockUpdateAt(packets(player).blockUpdates(), followPos)
                        .map(update -> update.getBlockState().equals(replacement)).orElse(false),
                "追従後は発見者へ偽表示でなく現在の実ブロックが届く");

        BlockPos suppressedPos = site.overlayBlocks.keySet().stream()
                .filter(pos -> !pos.equals(followPos))
                .findFirst()
                .orElseThrow();
        check.expect(ForeignChunkService.shouldSuppressInteraction(player, suppressedPos)
                        && !ForeignChunkService.shouldSuppressInteraction(observer, suppressedPos),
                "偽表示位置の採掘/設置抑制は発見者だけへ適用される");
        BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(
                overworld, suppressedPos, overworld.getBlockState(suppressedPos), player);
        ForeignChunkService.onBlockBreak(breakEvent);
        check.expect(breakEvent.isCanceled(), "発見者が偽表示位置を掘る操作は実イベント上でキャンセルされる");
        BlockSnapshot snapshot = BlockSnapshot.create(Level.OVERWORLD, overworld, suppressedPos);
        BlockEvent.EntityPlaceEvent placeEvent = new BlockEvent.EntityPlaceEvent(
                snapshot, overworld.getBlockState(suppressedPos.below()), player);
        ForeignChunkService.onBlockPlace(placeEvent);
        check.expect(placeEvent.isCanceled(), "発見者が偽表示位置へ置く操作は実イベント上でキャンセルされる");
        BlockEvent.EntityMultiPlaceEvent multiPlaceEvent = new BlockEvent.EntityMultiPlaceEvent(
                List.of(snapshot), overworld.getBlockState(suppressedPos.below()), player);
        ForeignChunkService.onBlockMultiPlace(multiPlaceEvent);
        check.expect(multiPlaceEvent.isCanceled(), "複数ブロック設置でも偽表示位置への食い込みはキャンセルされる");
    }

    private static void verifyCompassAcquisitionAndTarget(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel overworld,
            ServerPlayer player,
            ForeignWorldData.ForeignSite edge,
            ForeignWorldData.ForeignSite personal) {
        BlockPos edgeCenter = edge.centerPos();
        String compassId = com.understory.salvage.ContentPlacementIds.edgeCompass(edge.id, player.getUUID());
        player.moveTo(edgeCenter.getX() + 0.5, edgeCenter.getY(), edgeCenter.getZ() + 0.5, 0.0F, 0.0F);
        loadEntityChunksAround(overworld, edgeCenter, 1);

        // hidden sectionへ残った羅針盤をvisible AABBだけで見落とすと、同じ本人向け表示が
        // chunk再読込/再起動のたびに増える。生成前にhidden側も採用できることを先へ固定する。
        SalvageObjectEntity hiddenOffer = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), overworld);
        hiddenOffer.configure(compassId, com.understory.salvage.SalvageObjectData.INDIVIDUAL,
                java.util.Optional.empty(), java.util.Optional.of(player.getUUID()), new ItemStack(UnderstoryItems.EDGE_COMPASS.get(), 1));
        hiddenOffer.setPos(edgeCenter.getX() + 0.5, edgeCenter.getY() + 0.2, edgeCenter.getZ() + 0.5);
        overworld.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(hiddenOffer));
        processPendingEntityLoads(overworld);
        overworld.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(edgeCenter), net.minecraft.world.level.entity.Visibility.HIDDEN);
        ForeignChunkService.ensureEdgeCompassOffer(player);
        PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> hiddenScan = PersistentEntityLifecycleService.scan(
                overworld,
                SalvageObjectEntity.class,
                PersistentEntityLifecycleService.SearchArea.aroundBlock(edgeCenter, 0),
                entity -> compassId.equals(entity.placementId()));
        check.expect(hiddenScan.matches().size() == 1
                        && hiddenScan.matches().getFirst().entity().getUUID().equals(hiddenOffer.getUUID()),
                "縁の羅針盤はhidden sectionの既存表示を採用し、近接生成で増やさない");
        hiddenOffer.discard();
        overworld.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(edgeCenter), net.minecraft.world.level.entity.Visibility.TICKING);
        markChunkEntitiesLoaded(overworld, net.minecraft.world.level.ChunkPos.asLong(edgeCenter.getX() >> 4, edgeCenter.getZ() >> 4));

        ForeignChunkService.ensureEdgeCompassOffer(player);
        List<SalvageObjectEntity> offers = overworld.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new AABB(edgeCenter).inflate(8.0),
                entity -> compassId.equals(entity.placementId()) && !entity.isRemoved());
        check.expect(offers.size() == 1
                        && offers.get(0).targetUuid().map(player.getUUID()::equals).orElse(false),
                "縁の地の初探索で本人だけへ見える縁の羅針盤が出る");
        boolean picked = !offers.isEmpty() && SalvagePickupService.tryPickup(player, offers.get(0));
        check.expect(picked && countItem(player, UnderstoryItems.EDGE_COMPASS.get().asItem().asItem()) >= 1,
                "縁の羅針盤を接触拾得して持てる");
        ForeignChunkService.syncCompassTarget(player);
        EdgeCompassTargetPayload edgePayload = packets(player).lastEdgeCompassTarget();
        check.expect(edgePayload != null
                        && edgePayload.hasTarget()
                        && edgePayload.targetType() == EdgeCompassTargetPayload.TYPE_EDGE_LAND
                        && edgePayload.target().equals(edgeCenter),
                "縁の地の近くでは羅針盤が縁の地型の指し先を示す");

        BlockPos foreignCenter = personal.centerPos();
        player.moveTo(foreignCenter.getX() + 0.5, foreignCenter.getY(), foreignCenter.getZ() + 0.5, 0.0F, 0.0F);
        ForeignChunkService.syncCompassTarget(player);
        EdgeCompassTargetPayload payload = packets(player).lastEdgeCompassTarget();
        check.expect(payload != null
                        && payload.hasTarget()
                        && payload.targetType() == EdgeCompassTargetPayload.TYPE_FOREIGN
                        && payload.target().equals(foreignCenter),
                "縁の羅針盤の指し先が本人の異物へ型つきで同期される");
        int compassSlot = -1;
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            if (player.getInventory().items.get(slot).is(UnderstoryItems.EDGE_COMPASS.get())) {
                compassSlot = slot;
                break;
            }
        }
        if (compassSlot >= 0) {
            ItemStack compass = player.getInventory().items.get(compassSlot).copy();
            player.getInventory().items.set(compassSlot, ItemStack.EMPTY);
            player.getInventory().offhand.set(0, compass);
            check.expect(ForeignChunkService.resolveCompassTarget(player)
                            .map(target -> target.pos().equals(foreignCenter)).orElse(false),
                    "縁の羅針盤はオフハンドでも指し先を解決する");
            player.getInventory().offhand.set(0, ItemStack.EMPTY);
            player.getInventory().items.set(compassSlot, compass);
        }
        check.expect(resourceExists("/assets/understory/models/item/edge_compass.json"),
                "縁の羅針盤の角度・対象型モデル資産が存在する");
        check.expect(edgeCompassModelPrioritizesForeign(),
                "縁の羅針盤モデルは異物型を通常角度より優先し、affinity型をさらに後段で優先して色・形を分ける");
    }

    private static void verifyForeignTransferRecoveryAndNomi(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel overworld,
            ServerPlayer player,
            ForeignWorldData.ForeignSite personal) {
        int compassSlot = -1;
        ItemStack carriedCompass = ItemStack.EMPTY;
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            if (player.getInventory().items.get(slot).is(UnderstoryItems.EDGE_COMPASS.get())) {
                compassSlot = slot;
                carriedCompass = player.getInventory().items.get(slot).copy();
                player.getInventory().items.set(slot, ItemStack.EMPTY);
                break;
            }
        }
        if (!carriedCompass.isEmpty()) {
            player.getInventory().items.set(8, carriedCompass);
        }
        int leaveSlot = -1;
        int keepSlot = -1;
        ItemStack probe = new ItemStack(Items.DIRT, 1);
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            if (slot == 8 || slot == compassSlot) {
                continue;
            }
            if (leaveSlot < 0 && ForeignChunkService.shouldLeaveBehind(player, personal, slot, probe)) {
                leaveSlot = slot;
            } else if (keepSlot < 0 && !ForeignChunkService.shouldLeaveBehind(player, personal, slot, probe)) {
                keepSlot = slot;
            }
        }
        int enderLeaveSlot = -1;
        for (int slot = 0; slot < player.getEnderChestInventory().getContainerSize(); slot++) {
            if (ForeignChunkService.shouldLeaveBehind(player, personal, 1000 + slot, probe)) {
                enderLeaveSlot = slot;
                break;
            }
        }
        check.expect(leaveSlot >= 0 && keepSlot >= 0 && enderLeaveSlot >= 0,
                "不安定減損がインベントリとエンダーチェストの両方で決定論的に選べる");
        player.getInventory().items.set(leaveSlot, new ItemStack(Items.DIRT, 5));
        player.getInventory().items.set(keepSlot, new ItemStack(Items.DIRT, 4));
        player.getEnderChestInventory().setItem(enderLeaveSlot, new ItemStack(Items.DIRT, 3));
        int equipmentSlot = firstSlotExcept(player, leaveSlot, keepSlot, -1);
        int registeredSlot = firstSlotExcept(player, leaveSlot, keepSlot, equipmentSlot);
        player.getInventory().items.set(equipmentSlot, new ItemStack(Items.IRON_SWORD, 1));
        ItemStack registered = new ItemStack(UnderstoryItems.MOON_FRAGMENT.get(), 1);
        registered.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new com.understory.salvage.SalvageObjectData(
                "vs29/registered_moon_fragment", com.understory.salvage.SalvageObjectData.WORLD_UNIQUE,
                java.util.Optional.empty(), java.util.Optional.empty()));
        com.understory.registry.SalvageRegistryService.register(player, registered);
        player.getInventory().items.set(registeredSlot, registered);

        int bundleSlot = -1;
        int bundleLeaveIndex = -1;
        int bundleKeepIndex = -1;
        ItemStack nestedLeaveProbe = new ItemStack(Items.REDSTONE, 1);
        ItemStack nestedKeepProbe = new ItemStack(Items.IRON_INGOT, 1);
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            if (!player.getInventory().items.get(slot).isEmpty()) {
                continue;
            }
            for (int leaveIndex = 0; leaveIndex < 6 && bundleSlot < 0; leaveIndex++) {
                for (int keepIndex = 0; keepIndex < 6; keepIndex++) {
                    if (keepIndex == leaveIndex) {
                        continue;
                    }
                    long leaveKey = ForeignChunkService.nestedUnstableSlotKey(slot, leaveIndex);
                    long keepKey = ForeignChunkService.nestedUnstableSlotKey(slot, keepIndex);
                    if (ForeignChunkService.shouldLeaveBehind(player, personal, leaveKey, nestedLeaveProbe)
                            && !ForeignChunkService.shouldLeaveBehind(player, personal, keepKey, nestedKeepProbe)) {
                        bundleSlot = slot;
                        bundleLeaveIndex = leaveIndex;
                        bundleKeepIndex = keepIndex;
                        break;
                    }
                }
            }
        }
        check.expect(bundleSlot >= 0, "携行器内で残る品と届く品を決定論的に選べる");
        if (bundleSlot >= 0) {
            int size = Math.max(bundleLeaveIndex, bundleKeepIndex) + 1;
            List<ItemStack> contents = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                contents.add(new ItemStack(Items.COBBLESTONE, 1));
            }
            contents.set(bundleLeaveIndex, new ItemStack(Items.REDSTONE, 3));
            contents.set(bundleKeepIndex, new ItemStack(Items.IRON_INGOT, 2));
            ItemStack bundle = new ItemStack(Items.BUNDLE, 1);
            bundle.set(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS,
                    new net.minecraft.world.item.component.BundleContents(contents));
            player.getInventory().items.set(bundleSlot, bundle);
        }
        ItemStack carried = new ItemStack(Items.GRAVEL, 2);
        ItemStack crafting = new ItemStack(Items.SAND, 2);
        player.containerMenu.setCarried(carried.copy());
        player.inventoryMenu.getCraftSlots().setItem(0, crafting.copy());
        boolean carriedLeaves = ForeignChunkService.isUnstableCandidate(carried)
                && ForeignChunkService.shouldLeaveBehind(player, personal, 2000, carried);
        boolean craftingLeaves = ForeignChunkService.isUnstableCandidate(crafting)
                && ForeignChunkService.shouldLeaveBehind(player, personal, 2010, crafting);

        BlockPos center = personal.centerPos();
        player.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0.0F, 0.0F);
        for (int i = 0; i < 10; i++) {
            ForeignChunkService.updateForeignContact(player);
        }
        check.expect(player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                "異物中心への接触継続で片道入口から国次元へ移る");
        ForeignChunkService.syncCompassTarget(player);
        EdgeCompassTargetPayload emptyCompass = packets(player).lastEdgeCompassTarget();
        check.expect(emptyCompass != null && !emptyCompass.hasTarget(),
                "国次元へ移った後は現実側の羅針盤目標を残さず空同期する");
        check.expect(countItem(player, Items.DIRT) == 4,
                "不安定な素材はスタック単位で一部だけ残置され、選ばれなかった素材は届く");
        check.expect(player.getEnderChestInventory().getItem(enderLeaveSlot).isEmpty(),
                "エンダーチェスト経由の持ち込み抜け道にも同じ不安定フィルタが効く");
        check.expect(countItem(player, Items.IRON_SWORD) == 1
                        && countItem(player, UnderstoryItems.MOON_FRAGMENT.get().asItem()) == 1
                        && countItem(player, UnderstoryItems.EDGE_COMPASS.get().asItem()) == 1,
                "装備・登録済み拾得物・縁の羅針盤は片道転移で失われない sword=" + countItem(player, Items.IRON_SWORD)
                        + " registered=" + countItem(player, UnderstoryItems.MOON_FRAGMENT.get().asItem())
                        + " compass=" + countItem(player, UnderstoryItems.EDGE_COMPASS.get().asItem()));
        int leftoverDirt = ForeignChunkService.countLeftoverItems(player, personal, Items.DIRT);
        check.expect(leftoverDirt == 8,
                "届かなかった素材は消えず異物の個別層残置として記録される leftover=" + leftoverDirt);
        check.expect(countItem(player, Items.GRAVEL) + ForeignChunkService.countLeftoverItems(player, personal, Items.GRAVEL) == 2
                        && countItem(player, Items.SAND) + ForeignChunkService.countLeftoverItems(player, personal, Items.SAND) == 2
                        && carriedLeaves == (ForeignChunkService.countLeftoverItems(player, personal, Items.GRAVEL) == 2)
                        && craftingLeaves == (ForeignChunkService.countLeftoverItems(player, personal, Items.SAND) == 2),
                "カーソル上と2x2クラフト欄の品も持ち込み抜け道にならず、残置か携行へ保全される");
        ItemStack bundleAfter = firstItem(player, Items.BUNDLE);
        check.expect(!bundleAfter.isEmpty()
                        && countContained(bundleAfter, Items.REDSTONE) == 0
                        && countContained(bundleAfter, Items.IRON_INGOT) == 2
                        && ForeignChunkService.countLeftoverItems(player, personal, Items.REDSTONE) == 3,
                "携行器そのものは届きつつ、中の素材だけが入れ子で残置/携行へ分かれる");
        check.expect(player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).foreignRoute(),
                "片道異物経由であることが個人進行へ残る");

        CompoundTag saved = ForeignChunkService.data(server).save(new CompoundTag(), server.registryAccess());
        ForeignWorldData loaded = ForeignWorldData.load(saved, server.registryAccess());
        PlayerForeignLeftoversState leftoverState = player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_FOREIGN_LEFTOVERS.get());
        check.expect(loaded.site(personal.id).map(site -> !site.overlayBlocks.isEmpty()).orElse(false)
                        && !leftoverState.site(personal.id).items().isEmpty(),
                "異物・偽表示は世界台帳へ、残置は本人の個別層プレイヤーデータへ保持される");

        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        BlockPos seatRock = NomiService.anchor("nomi_seat_rock");
        check.expect(seatRock != null, "ノミの座り岩アンカーを解決できる");
        if (seatRock != null) {
            country.getChunkSource().getChunk(seatRock.getX() >> 4, seatRock.getZ() >> 4, true);
            player.moveTo(seatRock.getX() + 0.5, seatRock.getY() + 1.0, seatRock.getZ() + 0.5, 0.0F, 0.0F);
            NomiService.evaluatePlayer(player, country.getGameTime());
        }
        check.expect(InvitationRewardService.hasInvitationAdvancement(player)
                        && player.getRecipeBook().contains(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                com.understory.TheUnderstory.MODID, "l2_trash_bin")),
                "異物片道経由者はノミとの初接点でデカいゴミ箱レシピ解禁へ直接つながる");

        BlockPos commonBin = VillageCommonBinService.anchorPos();
        boolean returned = commonBin != null && TransferService.enterVillageCommonBin(player, server, commonBin);
        check.expect(returned && player.serverLevel().dimension().equals(Level.OVERWORLD),
                "異物片道経由者も村の共同ゴミ箱から現実へ帰還でき、帰還不能にならない");
        // 再入そのものだけを見るため、二度目の不安定抽選で残置数が変わらないよう持ち物を空にする。
        player.getInventory().clearContent();
        player.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0.0F, 0.0F);
        for (int i = 0; i < 10; i++) {
            ForeignChunkService.updateForeignContact(player);
        }
        check.expect(player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                        && ForeignChunkService.data(server).site(personal.id).isPresent(),
                "使用後の異物は残存し、同じ発見者が再入できる");
        boolean returnedAgain = TransferService.enterVillageCommonBin(player, server, commonBin);
        check.expect(returnedAgain && player.serverLevel().dimension().equals(Level.OVERWORLD),
                "再入後も同じフォールバック帰還が成立する");

        player.moveTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0.0F, 0.0F);
        loadEntityChunksAround(overworld, center, 1);
        ForeignChunkService.ensureLeftoverEntities(player);
        int recovered = 0;
        for (int round = 0; round < 8; round++) {
            List<SalvageObjectEntity> leftovers = overworld.getEntitiesOfClass(
                    SalvageObjectEntity.class,
                    new AABB(center).inflate(10.0),
                    entity -> entity.placementId().startsWith("foreign_leftover:" + personal.id + ":")
                            && !entity.isRemoved());
            if (leftovers.isEmpty()) {
                break;
            }
            if (round == 0) {
                SalvageObjectEntity visible = leftovers.getFirst();
                BlockPos visiblePos = visible.blockPosition();
                double originalY = visible.getY();
                Map<BlockPos, VerificationWorld.BlockSnapshot> terrainColumn = VerificationWorld.snapshotBox(
                        overworld,
                        visiblePos.below(),
                        new BlockPos(visiblePos.getX(), visiblePos.getY() + 5, visiblePos.getZ()));
                for (int dy = 0; dy < 4; dy++) {
                    overworld.setBlock(visiblePos.above(dy), Blocks.STONE.defaultBlockState(), 3);
                }
                ForeignChunkService.ensureLeftoverEntities(player);
                double raisedY = visible.getY();
                VerificationWorld.restoreBlocks(overworld, terrainColumn);
                ForeignChunkService.ensureLeftoverEntities(player);
                double restoredY = visible.getY();
                check.expect(raisedY > originalY + 2.5 && Math.abs(restoredY - originalY) < 0.01,
                        "残置品は地形の上下で埋まらず現在の地表表示へ追従する original=" + originalY
                                + " raised=" + raisedY + " restored=" + restoredY);
                net.minecraft.world.level.ChunkPos duplicateChunk = new net.minecraft.world.level.ChunkPos(visible.blockPosition());
                SalvageObjectEntity visibleDuplicate = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), overworld);
                visibleDuplicate.configure(visible.placementId(), com.understory.salvage.SalvageObjectData.INDIVIDUAL,
                        java.util.Optional.empty(), java.util.Optional.of(player.getUUID()), visible.carriedItem());
                visibleDuplicate.setPos(visible.getX(), visible.getY(), visible.getZ());
                overworld.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(visibleDuplicate));
                processPendingEntityLoads(overworld);
                ForeignChunkService.ensureLeftoverEntities(player);
                PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> visibleDuplicateScan = PersistentEntityLifecycleService.scan(
                        overworld,
                        SalvageObjectEntity.class,
                        PersistentEntityLifecycleService.SearchArea.aroundBlock(visible.blockPosition(), 0),
                        entity -> visible.placementId().equals(entity.placementId()));
                check.expect(visibleDuplicateScan.matches().size() == 1,
                        "残置品はvisible重複を近接scanで1表示へ畳む count=" + visibleDuplicateScan.matches().size()
                                + " duplicateRemoved=" + visibleDuplicate.isRemoved());
                if (!visibleDuplicate.isRemoved()) {
                    visibleDuplicate.discard();
                }

                SalvageObjectEntity hiddenDuplicate = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), overworld);
                hiddenDuplicate.configure(visible.placementId(), com.understory.salvage.SalvageObjectData.INDIVIDUAL,
                        java.util.Optional.empty(), java.util.Optional.of(player.getUUID()), visible.carriedItem());
                hiddenDuplicate.setPos(visible.getX(), visible.getY(), visible.getZ());
                overworld.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(hiddenDuplicate));
                processPendingEntityLoads(overworld);
                overworld.entityManager.updateChunkStatus(duplicateChunk, net.minecraft.world.level.entity.Visibility.HIDDEN);
                ForeignChunkService.ensureLeftoverEntities(player);
                PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> hiddenDuplicateScan = PersistentEntityLifecycleService.scan(
                        overworld,
                        SalvageObjectEntity.class,
                        PersistentEntityLifecycleService.SearchArea.aroundBlock(visible.blockPosition(), 0),
                        entity -> visible.placementId().equals(entity.placementId()));
                check.expect(hiddenDuplicateScan.matches().size() == 1,
                        "残置品はhidden重複も近接scanで1表示へ畳む count=" + hiddenDuplicateScan.matches().size()
                                + " duplicateRemoved=" + hiddenDuplicate.isRemoved());
                overworld.entityManager.updateChunkStatus(duplicateChunk, net.minecraft.world.level.entity.Visibility.TICKING);
                markChunkEntitiesLoaded(overworld, duplicateChunk.toLong());
                if (!hiddenDuplicate.isRemoved()) {
                    hiddenDuplicate.discard();
                }
                leftovers = overworld.getEntitiesOfClass(
                        SalvageObjectEntity.class,
                        new AABB(center).inflate(10.0),
                        entity -> entity.placementId().startsWith("foreign_leftover:" + personal.id + ":")
                                && !entity.isRemoved());
            }
            for (SalvageObjectEntity leftover : leftovers) {
                if (SalvagePickupService.tryPickup(player, leftover)) {
                    recovered++;
                }
            }
            ForeignChunkService.ensureLeftoverEntities(player);
        }
        check.expect(recovered > 0
                        && ForeignChunkService.countLeftoverItems(player, personal, Items.DIRT) == 0
                        && countItem(player, Items.DIRT) == leftoverDirt,
                "異物へ再訪すると残置品が本人限定表示として復帰し、拾うと個別層記録から外れる");
    }



    private static void loadEntityChunksAround(ServerLevel level, BlockPos center, int chunkRadius) {
        int centerX = center.getX() >> 4;
        int centerZ = center.getZ() >> 4;
        Map<Long, Boolean> forcedBefore = new LinkedHashMap<>();
        for (int x = centerX - chunkRadius; x <= centerX + chunkRadius; x++) {
            for (int z = centerZ - chunkRadius; z <= centerZ + chunkRadius; z++) {
                long key = net.minecraft.world.level.ChunkPos.asLong(x, z);
                forcedBefore.put(key, level.getForcedChunks().contains(key));
                level.setChunkForced(x, z, true);
                level.getChunkSource().getChunk(x, z, true);
                // 実プレイヤー接近時にchunk systemが行うentity load完了を、同期検証内で deterministic に再現する。
                level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(x, z), net.minecraft.world.level.entity.Visibility.TICKING);
                markChunkEntitiesLoaded(level, key);
            }
        }
        processPendingEntityLoads(level);
        forcedBefore.forEach((key, forced) -> {
            int x = net.minecraft.world.level.ChunkPos.getX(key);
            int z = net.minecraft.world.level.ChunkPos.getZ(key);
            level.setChunkForced(x, z, forced);
        });
    }


    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void markChunkEntitiesLoaded(ServerLevel level, long chunkKey) {
        try {
            java.lang.reflect.Field statusesField = level.entityManager.getClass().getDeclaredField("chunkLoadStatuses");
            statusesField.setAccessible(true);
            Map<Long, Object> statuses = (Map<Long, Object>) statusesField.get(level.entityManager);
            Class<?> statusClass = Class.forName("net.minecraft.world.level.entity.PersistentEntitySectionManager$ChunkLoadStatus");
            statuses.put(chunkKey, Enum.valueOf((Class<? extends Enum>) statusClass, "LOADED"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("検証用にentity chunk読込完了状態を作れませんでした", e);
        }
    }

    private static void processPendingEntityLoads(ServerLevel level) {
        try {
            java.lang.reflect.Method process = level.entityManager.getClass().getDeclaredMethod("processPendingLoads");
            process.setAccessible(true);
            process.invoke(level.entityManager);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("検証用にentity pending loadを進められませんでした", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> mutableOnlinePlayers(MinecraftServer server) {
        try {
            java.lang.reflect.Field players = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            players.setAccessible(true);
            return (List<ServerPlayer>) players.get(server.getPlayerList());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("検証用プレイヤー一覧へアクセスできませんでした", e);
        }
    }

    private static VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
        return (VerificationPlayers.CapturingPackets) player.connection;
    }

    private static boolean hasBlockUpdate(List<ClientboundBlockUpdatePacket> updates, BlockPos pos, BlockState state) {
        return updates.stream().anyMatch(update -> update.getPos().equals(pos) && update.getBlockState().equals(state));
    }

    private static java.util.Optional<ClientboundBlockUpdatePacket> lastBlockUpdateAt(List<ClientboundBlockUpdatePacket> updates, BlockPos pos) {
        for (int i = updates.size() - 1; i >= 0; i--) {
            if (updates.get(i).getPos().equals(pos)) {
                return java.util.Optional.of(updates.get(i));
            }
        }
        return java.util.Optional.empty();
    }

    private static int firstSlotExcept(ServerPlayer player, int a, int b, int c) {
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            if (slot != a && slot != b && slot != c && player.getInventory().items.get(slot).isEmpty()) {
                return slot;
            }
        }
        return 0;
    }

    private static ItemStack firstItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static int countContained(ItemStack container, net.minecraft.world.item.Item item) {
        int count = 0;
        for (ItemStack inner : com.understory.transfer.CarrySchema.containedItems(container)) {
            if (inner.is(item)) {
                count += inner.getCount();
            }
        }
        return count;
    }

    private static int countItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static double distanceXZ(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }


    private static boolean edgeCompassModelPrioritizesForeign() {
        try (java.io.InputStream input = Vs29ForeignChunkVerification.class.getResourceAsStream("/assets/understory/models/item/edge_compass.json")) {
            if (input == null) {
                return false;
            }
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(
                    new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            com.google.gson.JsonArray overrides = root.getAsJsonArray("overrides");
            int lastPlainAngle = -1;
            int firstForeign = -1;
            int lastForeign = -1;
            int firstAffinity = -1;
            int foreignCount = 0;
            int affinityCount = 0;
            for (int i = 0; i < overrides.size(); i++) {
                com.google.gson.JsonObject entry = overrides.get(i).getAsJsonObject();
                com.google.gson.JsonObject predicate = entry.getAsJsonObject("predicate");
                String model = entry.get("model").getAsString();
                if (!predicate.has("understory:target_type")) {
                    if (predicate.has("angle")) {
                        lastPlainAngle = i;
                    }
                } else if (predicate.get("understory:target_type").getAsDouble() == 1.0D) {
                    firstForeign = firstForeign < 0 ? i : firstForeign;
                    lastForeign = i;
                    if (!model.contains("recovery_compass")) {
                        return false;
                    }
                    foreignCount++;
                } else if (predicate.get("understory:target_type").getAsDouble() == 3.0D) {
                    firstAffinity = firstAffinity < 0 ? i : firstAffinity;
                    if (!model.contains("affinity_compass")) {
                        return false;
                    }
                    affinityCount++;
                }
            }
            return lastPlainAngle >= 0
                    && firstForeign > lastPlainAngle
                    && firstAffinity > lastForeign
                    && foreignCount == 33
                    && affinityCount == 33;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    private static boolean resourceExists(String path) {
        return Vs29ForeignChunkVerification.class.getResource(path) != null;
    }

    private static void cleanupEntities(ServerLevel level, UUID playerId) {
        List<SalvageObjectEntity> objects = level.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new AABB(level.getSharedSpawnPos()).inflate(320.0, 80.0, 320.0),
                entity -> entity.placementId().contains(playerId.toString())
                        || entity.targetUuid().map(playerId::equals).orElse(false));
        for (SalvageObjectEntity object : objects) {
            object.discard();
        }
    }

    private static void restoreOverlayBases(ServerLevel level, Map<BlockPos, ForeignWorldData.OverlayBlock> overlays) {
        for (Map.Entry<BlockPos, ForeignWorldData.OverlayBlock> entry : overlays.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue().baseState(), 3);
        }
    }
}
