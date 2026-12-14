package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.nomi.NomiEntity;
import com.understory.nomi.NomiService;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** VS-19 自動検証——ノミ骨格。実行：-Dunderstory.vs19verify=true */
public final class Vs19NomiVerification {
    private static final UUID PLAYER_A = UUID.fromString("19190000-0000-4000-8000-00000000000a");
    private static final UUID PLAYER_B = UUID.fromString("19190000-0000-4000-8000-00000000000b");
    private static final UUID PLAYER_C = UUID.fromString("19190000-0000-4000-8000-00000000000c");
    private static final UUID PLAYER_D = UUID.fromString("19190000-0000-4000-8000-00000000000d");

    private Vs19NomiVerification() {
    }

    private static boolean tickStarted = false;
    private static Map<Long, Boolean> forcedBefore = new HashMap<>();

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs19verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            forcedBefore = forceTestChunks(level);
        }
    }

    /** 実体問い合わせはチャンクが full になるまで visible にならないため、20 tick 後に検証する。 */
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs19verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        VerificationChecker check = new VerificationChecker("VS-19", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }

        var navigationRoutes = com.understory.navigation.NavigationRouteContent.routes();
        check.expect(navigationRoutes.containsKey("drift_beach")
                        && navigationRoutes.containsKey("moon_forest")
                        && navigationRoutes.containsKey("moonlit_islet"),
                "navigation_routesが第1章のreefごとに読み込まれる");
        check.expect(navigationRoutes.values().stream().allMatch(route ->
                        route.corridorRadius() > 0.0D
                                && !route.paths().isEmpty()
                                && route.paths().stream().allMatch(path -> !path.id().isEmpty() && path.anchors().size() >= 2))
                        && navigationRoutes.get("drift_beach").siltEncounters().equals(List.of(
                                new com.understory.navigation.NavigationRouteContent.SiltEncounter(
                                        "stagnant_hollow", "understory_small_encounter"))),
                "navigation_routesのschemaはcorridor半径と2点以上のanchor列・淀みencounter表を持ち拡張できる");

        ServerPlayer playerA = FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "vs19_a"));
        ServerPlayer playerB = FakePlayerFactory.get(level, new GameProfile(PLAYER_B, "vs19_b"));
        ServerPlayer playerC = FakePlayerFactory.get(level, new GameProfile(PLAYER_C, "vs19_c"));
        ServerPlayer playerD = FakePlayerFactory.get(level, new GameProfile(PLAYER_D, "vs19_d"));
        List<ServerPlayer> players = List.of(playerA, playerB, playerC, playerD);
        Map<UUID, PlayerNomiState> nomiBefore = new HashMap<>();
        Map<UUID, PlayerDiscards> discardsBefore = new HashMap<>();
        for (ServerPlayer player : players) {
            nomiBefore.put(player.getUUID(), player.getData(UnderstoryAttachments.PLAYER_NOMI.get()));
            discardsBefore.put(player.getUUID(), player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()));
            player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), PlayerNomiState.EMPTY);
            player.getInventory().clearContent();
        }
        com.understory.encounter.SmallEncounterData sharedEncounter =
                com.understory.encounter.MolderMassService.data(server);
        CompoundTag sharedEncounterSnapshot = sharedEncounter.save(new CompoundTag(), server.registryAccess());
        removeTestNomi(level);
        try {
            verifyMeetingAndCompanion(check, level, playerA, playerB, playerC);
            verifyInvulnerabilityAndNaming(check, level, playerA, playerB);
            verifySniffingAndPickupLog(check, server, level, playerA);
            verifyPlaceAndProgressLines(check, playerA);
            verifyStationaryRecovery(check, playerC);
            verifyTimerPausesAndPrimaryCorridor(check, playerB);
            verifyLoopRecovery(check, playerD);
            verifyLegacyGridTrailDoesNotCountAsZoneLoop(check, playerD);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-19] 検証で例外: FAIL", e);
        } finally {
            try {
                removeTestNomi(level);
                for (ServerPlayer player : players) {
                    player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiBefore.get(player.getUUID()));
                    player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discardsBefore.get(player.getUUID()));
                    player.getInventory().clearContent();
                    NomiService.clearObservedActivity(player);
                }
                sharedEncounter.restoreFrom(sharedEncounterSnapshot, server.registryAccess());
                restoreForcedChunks(level, forcedBefore);
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-19] 検証状態の復元で例外: FAIL", e);
            }
        }
        finish(server, check);
    }

    private static void verifyMeetingAndCompanion(VerificationChecker check, ServerLevel level, ServerPlayer playerA, ServerPlayer playerB, ServerPlayer playerC) {
        BlockPos seat = NomiService.anchor("nomi_seat_rock");
        BlockPos stagnation = NomiService.anchor("stagnant_hollow");
        check.expect(seat != null && stagnation != null, "座り岩と淀みの窪地アンカーを解決できる");
        if (seat == null) {
            return;
        }
        playerC.moveTo(seat.getX() + 33.5, seat.getY() + 1.0, seat.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 50L);
        NomiEntity waitingNomi = NomiService.currentNomi(playerC);
        check.expect(waitingNomi != null
                        && !playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).met()
                        && waitingNomi.isNoAi()
                        && waitingNomi.distanceToSqr(playerC) > 32.0 * 32.0,
                "座り岩へ近づくとノミが岩で待ち、未出会いのまま引き寄せない");
        playerA.moveTo(seat.getX() + 0.5, seat.getY() + 1.0, seat.getZ() + 0.5, 0.0F, 0.0F);
        playerB.moveTo(seat.getX() + 2.5, seat.getY() + 1.0, seat.getZ() + 2.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerA, 100L);
        NomiService.evaluatePlayer(playerB, 100L);
        PlayerNomiState stateA = playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        PlayerNomiState stateB = playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(stateA.met() && "meeting".equals(stateA.lastMessageKey()),
                "座り岩で初回出会いの短い台詞が一度だけ出る");
        NomiEntity nomiA = NomiService.currentNomi(playerA);
        NomiEntity nomiB = NomiService.currentNomi(playerB);
        check.expect(nomiA != null && PLAYER_A.equals(nomiA.getOwnerUUID()), "プレイヤーAにAのノミが随伴する");
        check.expect(nomiB != null && PLAYER_B.equals(nomiB.getOwnerUUID()) && nomiA != null && !nomiA.getUUID().equals(nomiB.getUUID()),
                "2人接続でノミが1人1体ずつ分かれる");
        check.expect(nomiA != null && nomiB != null && !nomiA.getUUID().equals(nomiB.getOwnerUUID()),
                "他人のノミへ所有者が混ざらない");
        playerA.moveTo(seat.getX() + 0.5, seat.getY() + 1.0, seat.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerA, 120L);
        NomiService.evaluatePlayer(playerA, 140L);
        check.expect(countOwnedNomi(level, PLAYER_A) == 1, "評価を繰り返してもAのノミは1体だけ");
        check.expect(nomiA != null && !nomiA.isNoAi(), "出会い後はノミの追従AIが有効になる");

        if (nomiA != null) {
            playerA.moveTo(playerA.getX() + 40.0, playerA.getY(), playerA.getZ(), 0.0F, 0.0F);
            NomiService.evaluatePlayer(playerA, 160L);
            check.expect(nomiA.distanceToSqr(playerA) < 32.0 * 32.0,
                    "離れたプレイヤーへノミが引き寄せられる");
        }
    }

    private static void verifyInvulnerabilityAndNaming(VerificationChecker check, ServerLevel level, ServerPlayer playerA, ServerPlayer playerB) {
        NomiEntity nomi = NomiService.currentNomi(playerA);
        check.expect(nomi != null, "無敵・命名検証の対象ノミが存在する");
        if (nomi == null) {
            return;
        }
        boolean hurt = nomi.hurt(level.damageSources().generic(), 1000.0F);
        check.expect(!hurt && nomi.isAlive(), "ノミは通常ダメージで死亡しない");
        check.expect(!nomi.canBeLeashed() && !nomi.canBeSeenAsEnemy(), "他人がリードで持ち去れず戦闘対象にもならない");
        check.expect(!nomi.canAttack(playerA) && !nomi.doHurtTarget(playerA), "ノミは戦闘へ参加しない");

        ItemStack ownerTag = new ItemStack(Items.NAME_TAG);
        ownerTag.set(DataComponents.CUSTOM_NAME, Component.literal("ホタル"));
        playerA.setItemInHand(InteractionHand.MAIN_HAND, ownerTag);
        InteractionResult ownerResult = nomi.mobInteract(playerA, InteractionHand.MAIN_HAND);
        check.expect(ownerResult.consumesAction()
                        && "ホタル".equals(nomi.getCustomName() == null ? "" : nomi.getCustomName().getString())
                        && playerA.getItemInHand(InteractionHand.MAIN_HAND).isEmpty(),
                "本人はバニラ名札でノミを命名できる");

        ItemStack guestTag = new ItemStack(Items.NAME_TAG);
        guestTag.set(DataComponents.CUSTOM_NAME, Component.literal("横取り"));
        playerB.setItemInHand(InteractionHand.MAIN_HAND, guestTag);
        nomi.mobInteract(playerB, InteractionHand.MAIN_HAND);
        check.expect(playerB.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 1
                        && "ホタル".equals(nomi.getCustomName() == null ? "" : nomi.getCustomName().getString()),
                "他人は名札を消費せず命名できない");

        String oldUuid = nomi.getUUID().toString();
        nomi.discard();
        NomiService.evaluatePlayer(playerA, 180L);
        NomiEntity recreated = NomiService.currentNomi(playerA);
        check.expect(recreated != null
                        && !oldUuid.equals(recreated.getUUID().toString())
                        && "ホタル".equals(recreated.getCustomName() == null ? "" : recreated.getCustomName().getString())
                        && "ホタル".equals(playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get()).customName()),
                "ノミ再構成でも命名が個人層から復元される");
    }

    private static void verifySniffingAndPickupLog(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer playerA) {
        playerA.getInventory().clearContent();
        PlayerNomiState.Editor reset = playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        reset.setSalvageLogStarted(false);
        reset.removeSniffed("own");
        reset.removeSniffed("other");
        playerA.setData(UnderstoryAttachments.PLAYER_NOMI.get(), reset.build());

        pickOrigin(check, server, level, playerA, "vs19_own_origin", OriginData.of(PLAYER_A, "vs19_a", "test", "origin_object", ""));
        PlayerNomiState afterOwn = playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(afterOwn.salvageLogStarted(), "序章の拾得でノミの記録開始フラグが立つ");
        PlayerNomiState.SalvageRecord paperRecord = afterOwn.salvageRecord("minecraft:paper");
        check.expect(paperRecord.count() > 0 && "own".equals(paperRecord.lastOriginKind()),
                "拾得物の種類・個数・由来区分が個人層へ記録される");
        check.expect(afterOwn.sniffed("own"), "自分の由来物を拾うと自分の物と嗅ぎ分ける");
        pickOrigin(check, server, level, playerA, "vs19_other_origin", OriginData.of(PLAYER_B, "vs19_b", "test", "origin_object", ""));
        PlayerNomiState afterOther = playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(afterOther.sniffed("other"), "他人の由来物を拾うと誰かの宝物と嗅ぎ分ける");
        check.expect(afterOther.salvageRecord("minecraft:paper").count() >= 2,
                "冊子の器がなくても拾得記録が件数へ積み上がる");
    }

    private static void pickOrigin(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer player, String placementId, OriginData origin) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(UnderstoryDataComponents.ORIGIN.get(), origin);
        SalvageObjectEntity entity = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        entity.configure(placementId, SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty(), stack);
        entity.moveTo(player.getX(), player.getY(), player.getZ(), 0.0F, 0.0F);
        level.addFreshEntity(entity);
        boolean picked = SalvagePickupService.tryPickup(player, entity);
        check.expect(picked, "由来物を接触拾得できる: " + placementId);
        ContentPlacementService.placementData(server).clearPlacement(placementId);
        entity.discard();
    }

    private static void verifyPlaceAndProgressLines(VerificationChecker check, ServerPlayer playerA) {
        BlockPos stagnation = NomiService.anchor("stagnant_hollow");
        if (stagnation != null) {
            playerA.moveTo(stagnation.getX() + 0.5, stagnation.getY() + 1.0, stagnation.getZ() + 0.5, 0.0F, 0.0F);
        }
        PlayerDiscards discards = playerA.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        playerA.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards.withDiscardSiteGenerated(true));
        NomiService.evaluatePlayer(playerA, 300L);
        check.expect(playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get()).said("stagnation"),
                "淀みの窪地へ近づくと場所反応の短い台詞が出る");
        NomiService.evaluatePlayer(playerA, 320L);
        check.expect(playerA.getData(UnderstoryAttachments.PLAYER_NOMI.get()).said("discard_site"),
                "自分の捨て場生成済みという進行へ反応する");
    }

    private static void resetMotionIsolation(ServerPlayer player) {
        NomiService.clearObservedActivity(player);
        PlayerNomiState.Editor reset = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        reset.setMotionInitialized(false);
        reset.setAnchor(0.0D, 0.0D);
        reset.setStillSince(0L);
        reset.setLastCell("");
        reset.setVisitedCells(List.of());
        reset.setTrailStarted(0L);
        reset.setLoopReentries(0);
        reset.setLostSince(0L);
        reset.setRecoveryStage(0);
        reset.setLostPosition(0.0D, 0.0D);
        reset.setLostZone("");
        reset.setLostTrigger("");
        reset.setTimerGameTime(0L);
        reset.setLastRecoveryVia("");
        reset.clearLostZoneCounts();
        reset.setMet(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), reset.build());
    }

    private static void verifyStationaryRecovery(VerificationChecker check, ServerPlayer playerC) {
        resetMotionIsolation(playerC);
        playerC.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 0L);
        NomiService.evaluatePlayer(playerC, 1800L);
        PlayerNomiState first = playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(first.motion().recoveryStage() == 1 && first.lostZoneCount("country:unzoned") == 0,
                "一次導線の勾配圏外で90秒滞留すると環境再提示が最初に発火する");
        NomiService.evaluatePlayer(playerC, 3600L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 2,
                "環境再提示の次に没腐コンパスが発火する");
        NomiService.evaluatePlayer(playerC, 5400L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 3,
                "没腐コンパスの次にノミ最小語りが発火する");
        NomiService.evaluatePlayer(playerC, 7000L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 3,
                "270秒前で同一zone2回もない滞留では明示増強しない");
        NomiService.evaluatePlayer(playerC, 7200L);
        PlayerNomiState explicit = playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(explicit.motion().recoveryStage() == 4 && explicit.said("recover_explicit"),
                "270秒滞留後に明示増強が最後に発火する");
        playerC.moveTo(playerC.getX() + 30.0, playerC.getY(), playerC.getZ(), 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 7400L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() != 0L,
                "滞留迷子では一次導線へ戻らず遠ざかるだけでは回復とみなさない");
        playerC.moveTo(20.5, 66.0, -100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 7600L);
        PlayerNomiState recovered = playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(recovered.motion().lostSince() == 0L && recovered.motion().recoveryStage() == 0
                        && "final_stage".equals(recovered.lastRecoveryVia())
                        && recovered.lostZoneCount("country:unzoned") == 0,
                "最終段から一次導線へ復帰するとviaを残しつつ案内状態だけをリセットする");

        resetMotionIsolation(playerC);
        playerC.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 0L);
        NomiService.evaluatePlayer(playerC, 1800L);
        NomiService.evaluatePlayer(playerC, 3600L);
        playerC.moveTo(20.5, 66.0, -100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 3700L);
        check.expect("device_compass".equals(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastRecoveryVia()),
                "装置段で一次導線へ戻るとviaをdevice_compassとして残す");

        resetMotionIsolation(playerC);
        playerC.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 0L);
        NomiService.evaluatePlayer(playerC, 1800L);
        NomiService.evaluatePlayer(playerC, 3600L);
        NomiService.evaluatePlayer(playerC, 5400L);
        playerC.moveTo(20.5, 66.0, -100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 5500L);
        check.expect("nomi_voice".equals(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastRecoveryVia()),
                "ノミ最小語り段で一次導線へ戻るとviaをnomi_voiceとして残す");
    }

    private static void verifyTimerPausesAndPrimaryCorridor(VerificationChecker check, ServerPlayer playerB) {
        resetMotionIsolation(playerB);
        playerB.moveTo(20.5, 66.0, -100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 0L);
        NomiService.evaluatePlayer(playerB, 1800L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "一次導線の勾配圏内では90秒滞留しても迷子へ進まない");

        resetMotionIsolation(playerB);
        playerB.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 0L);
        NomiService.noteCombatActivity(playerB, 0L);
        for (long time = 20L; time <= 100L; time += 20L) {
            NomiService.evaluatePlayer(playerB, time);
        }
        NomiService.evaluatePlayer(playerB, 1800L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "戦闘中は迷子タイマーが停止する");
        NomiService.evaluatePlayer(playerB, 1900L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 1900L,
                "戦闘停止分を除いて90秒へ達すると迷子へ進む");

        resetMotionIsolation(playerB);
        playerB.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 0L);
        NomiService.noteMiningActivity(playerB, 0L);
        for (long time = 20L; time <= 60L; time += 20L) {
            NomiService.evaluatePlayer(playerB, time);
        }
        NomiService.evaluatePlayer(playerB, 1800L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "採掘中は迷子タイマーが停止する");
        NomiService.evaluatePlayer(playerB, 1880L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 1880L,
                "採掘停止分を除いて90秒へ達すると迷子へ進む");

        resetMotionIsolation(playerB);
        playerB.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 0L);
        NomiService.noteReadingObserved(playerB);
        NomiService.evaluatePlayer(playerB, 1800L);
        NomiService.evaluatePlayer(playerB, 3600L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "serverが観測できる読書中は迷子タイマーが停止する");
        NomiService.noteReadingClosed(playerB);
        NomiService.evaluatePlayer(playerB, 5400L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 5400L,
                "読書close観測の解除後は停止分を除いて迷子判定へ戻る");
        NomiService.noteCombatActivity(playerB, 5400L);
        NomiService.evaluatePlayer(playerB, 5460L);
        NomiService.evaluatePlayer(playerB, 10800L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 4,
                "戦闘・採掘・読書で止まるのは滞留90秒の判定時計だけで最終段までの継続時間は止めない");

        resetMotionIsolation(playerB);
        playerB.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 0L);
        NomiService.noteReadingObserved(playerB);
        NomiService.noteCombatActivity(playerB, 0L);
        NomiService.evaluatePlayer(playerB, 3600L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "戦闘と重なっても書物器を開いている間は滞留時計を止めたままにする");
        NomiService.clearObservedActivity(playerB);

        resetMotionIsolation(playerB);
        playerB.moveTo(900.5, 64.0, 900.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 0L);
        NomiService.evaluatePlayer(playerB, 1800L);
        check.expect(playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 1800L,
                "場所系列へ属さない海上でも一次導線圏外90秒滞留は迷子へ進む");
        playerB.moveTo(20.5, 66.0, -100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 1900L);
        playerB.moveTo(900.5, 64.0, 900.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerB, 2000L);
        NomiService.evaluatePlayer(playerB, 3800L);
        PlayerNomiState unzonedSecond = playerB.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(unzonedSecond.motion().lostSince() == 3800L
                        && unzonedSecond.motion().recoveryStage() < 4
                        && unzonedSecond.lostZoneCount("country:unzoned") == 0,
                "country:unzonedは場所系列の区画IDではないため二度目final判定へ数えない");
        resetMotionIsolation(playerB);
    }

    private static void verifyLoopRecovery(VerificationChecker check, ServerPlayer playerD) {
        resetMotionIsolation(playerD);
        com.understory.encounter.SmallEncounterData sharedEncounter =
                com.understory.encounter.MolderMassService.data(playerD.getServer());
        sharedEncounter.transition(com.understory.encounter.EncounterStateMachine.Phase.COMPLETED);
        sharedEncounter.unfinished(false);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 0L);
        playerD.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 20L);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 40L);
        check.expect(playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "共有世界で消化済みの淀み地点を周回迷子の条件へ使わない");
        sharedEncounter.transition(com.understory.encounter.EncounterStateMachine.Phase.WAITING);
        sharedEncounter.unfinished(false);

        resetMotionIsolation(playerD);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 0L);
        playerD.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 20L);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 40L);
        PlayerNomiState lost = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(lost.motion().lostSince() == 40L && lost.motion().recoveryStage() == 1
                        && "loop_silt".equals(lost.motion().lostTrigger())
                        && lost.lostZoneCount("moon_forest:moon_view_hut") == 1,
                "未消化の淀みが残る状態での同一zone周回で迷子判定が始まる");
        playerD.moveTo(314.5, 66.0, 60.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 50L);
        check.expect(playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 40L,
                "周回迷子では一次導線圏外へ遠ざかるだけでは回復とみなさない");
        playerD.moveTo(344.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 60L);
        PlayerNomiState recovered = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(recovered.motion().lostSince() == 0L && "env_represent".equals(recovered.lastRecoveryVia())
                        && recovered.lostZoneCount("moon_forest:moon_view_hut") == 1,
                "周回迷子からの回復で環境再提示viaを残しzone発火回数は消えない");

        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 80L);
        playerD.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 100L);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 120L);
        PlayerNomiState second = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(second.motion().lostSince() == 120L && second.motion().recoveryStage() == 4
                        && second.lostZoneCount("moon_forest:moon_view_hut") == 2,
                "回復後の同一zone2回目発火では段階1から3を経ず最終段へ進む");
        playerD.moveTo(344.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 140L);
        PlayerNomiState finalRecovered = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(finalRecovered.motion().lostSince() == 0L
                        && "final_stage".equals(finalRecovered.lastRecoveryVia())
                        && finalRecovered.lostZoneCount("moon_forest:moon_view_hut") == 2,
                "最終段viaと同一zone発火回数が回復後も残る");

        resetMotionIsolation(playerD);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 1000L);
        playerD.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 3001L);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 3100L);
        check.expect(playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 3100L,
                "90秒を超える大きな周回も場所系列の出戻りとして迷子判定へ入る");
    }

    private static void verifyLegacyGridTrailDoesNotCountAsZoneLoop(VerificationChecker check, ServerPlayer playerD) {
        resetMotionIsolation(playerD);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        PlayerNomiState.Editor legacy = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        legacy.setMotionInitialized(true);
        legacy.setAnchor(playerD.getX(), playerD.getZ());
        legacy.setStillSince(0L);
        legacy.setLastCell("1:2");
        legacy.setVisitedCells(List.of("0:2", "1:2", "0:2"));
        legacy.setLoopReentries(2);
        legacy.setTrailStarted(0L);
        playerD.setData(UnderstoryAttachments.PLAYER_NOMI.get(), legacy.build());
        NomiService.evaluatePlayer(playerD, 0L);
        PlayerNomiState migrated = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(migrated.motion().lostSince() == 0L && migrated.motion().loopReentries() == 0,
                "旧16block格子の周回履歴をzone周回へ捏造せず即時迷子へしない");
        playerD.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 20L);
        playerD.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 40L);
        check.expect(playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 40L,
                "移行後の新しいcanonical zone周回は通常どおり迷子判定へ入る");
    }

    private static int countOwnedNomi(ServerLevel level, UUID owner) {
        return level.getEntitiesOfClass(
                NomiEntity.class,
                new AABB(-512.0, -64.0, -512.0, 1024.0, 320.0, 1024.0),
                nomi -> owner.equals(nomi.getOwnerUUID())).size();
    }

    private static void removeTestNomi(ServerLevel level) {
        List<NomiEntity> entities = level.getEntitiesOfClass(
                NomiEntity.class,
                new AABB(-512.0, -64.0, -512.0, 1024.0, 320.0, 1024.0),
                nomi -> PLAYER_A.equals(nomi.getOwnerUUID())
                        || PLAYER_B.equals(nomi.getOwnerUUID())
                        || PLAYER_C.equals(nomi.getOwnerUUID())
                        || PLAYER_D.equals(nomi.getOwnerUUID()));
        for (Entity entity : entities) {
            entity.discard();
        }
    }

    private static Map<Long, Boolean> forceTestChunks(ServerLevel level) {
        Map<Long, Boolean> forced = new HashMap<>();
        for (BlockPos pos : List.of(
                new BlockPos(18, 66, -90),
                new BlockPos(-5, 62, 55),
                new BlockPos(58, 66, -90),
                new BlockPos(200, 70, 200),
                new BlockPos(900, 64, 900),
                new BlockPos(20, 66, -100),
                new BlockPos(314, 66, 16),
                new BlockPos(318, 66, 4),
                new BlockPos(344, 66, 16))) {
            long key = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            forced.putIfAbsent(key, level.getForcedChunks().contains(key));
            level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
        }
        return forced;
    }

    private static void restoreForcedChunks(ServerLevel level, Map<Long, Boolean> forcedBefore) {
        for (Map.Entry<Long, Boolean> entry : forcedBefore.entrySet()) {
            level.setChunkForced(ChunkPos.getX(entry.getKey()), ChunkPos.getZ(entry.getKey()), entry.getValue());
        }
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        TheUnderstory.LOGGER.info("[VS-19] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs19halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

}
