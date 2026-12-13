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
        removeTestNomi(level);
        try {
            verifyMeetingAndCompanion(check, level, playerA, playerB, playerC);
            verifyInvulnerabilityAndNaming(check, level, playerA, playerB);
            verifySniffingAndPickupLog(check, server, level, playerA);
            verifyPlaceAndProgressLines(check, playerA);
            verifyStationaryRecovery(check, playerC);
            verifyLoopRecovery(check, playerD);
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
                }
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

    private static void verifyStationaryRecovery(VerificationChecker check, ServerPlayer playerC) {
        PlayerNomiState.Editor reset = playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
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
        reset.setMet(true);
        playerC.setData(UnderstoryAttachments.PLAYER_NOMI.get(), reset.build());
        playerC.moveTo(200.5, 70.0, 200.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 0L);
        NomiService.evaluatePlayer(playerC, 1800L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 1,
                "90秒滞留で環境再提示が最初に発火する");
        NomiService.evaluatePlayer(playerC, 2000L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 2,
                "環境再提示の次に没腐コンパスが発火する");
        NomiService.evaluatePlayer(playerC, 2200L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 3,
                "没腐コンパスの次にノミ最小語りが発火する");
        NomiService.evaluatePlayer(playerC, 4000L);
        check.expect(playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 3,
                "270秒前で同一区画2回もない滞留では明示増強しない");
        NomiService.evaluatePlayer(playerC, 7200L);
        PlayerNomiState explicit = playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(explicit.motion().recoveryStage() == 4 && explicit.said("recover_explicit"),
                "270秒滞留後に明示増強が最後に発火する");
        playerC.moveTo(playerC.getX() + 30.0, playerC.getY(), playerC.getZ(), 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerC, 7400L);
        PlayerNomiState recovered = playerC.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(recovered.motion().lostSince() == 0L && recovered.motion().recoveryStage() == 0,
                "迷子状態から離脱したら案内状態をリセットする");
    }

    private static void verifyLoopRecovery(VerificationChecker check, ServerPlayer playerD) {
        PlayerNomiState.Editor reset = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        reset.setMet(true);
        playerD.setData(UnderstoryAttachments.PLAYER_NOMI.get(), reset.build());
        playerD.moveTo(100.5, 70.0, 100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 0L);
        playerD.moveTo(117.5, 70.0, 100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 20L);
        playerD.moveTo(100.5, 70.0, 100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 40L);
        PlayerNomiState lost = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(lost.motion().lostSince() == 40L && lost.motion().recoveryStage() == 1,
                "同一地点周回でも迷子判定が始まる");
        playerD.moveTo(117.5, 70.0, 100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 60L);
        playerD.moveTo(100.5, 70.0, 100.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(playerD, 80L);
        PlayerNomiState looping = playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(looping.motion().loopReentries() >= 2 && looping.motion().recoveryStage() == 1,
                "同一区画2回でも段階1と2を飛ばさない");
        NomiService.evaluatePlayer(playerD, 240L);
        NomiService.evaluatePlayer(playerD, 440L);
        NomiService.evaluatePlayer(playerD, 460L);
        check.expect(playerD.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 4,
                "同一区画2回の明示増強は4段目として発火する");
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
                new BlockPos(100, 70, 100),
                new BlockPos(117, 70, 100))) {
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
            TheUnderstory.LOGGER.info("[VS-19] verification complete — halting server");
            server.halt(false);
        }
    }

}
