package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.MoonWolfService;
import com.understory.item.UnderstoryItems;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.CarrySchema;
import com.understory.village.VillageNpcService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** VS-25 自動検証——月欠狼ボス骨格。実行：-Dunderstory.vs25verify=true */
public final class Vs25MoonWolfVerification {
    private static boolean tickStarted = false;

    private Vs25MoonWolfVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs25verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        BlockPos center = MoonWolfService.arenaCenter();
        setArenaChunksForced(level, true);
        level.getChunkSource().getChunk(314 >> 4, 16 >> 4, true);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs25verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-25", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs25");
            return;
        }
        MoonWolfData data = MoonWolfService.data(server);
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        CompoundTag dataBefore = data.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag cycleBefore = cycle.save(new CompoundTag(), server.overworld().registryAccess());
        Map<CompoundTag, Boolean> wolfSnapshots = captureAndDiscardWolves(level);
        Map<Villager, double[]> elderPositions = captureElders(level);
        List<ServerPlayer> players = new ArrayList<>();
        List<ItemEntity> temporaryItems = new ArrayList<>();
        try {
            data.resetForTest();
            cycle.resetForTest();
            BlockPos center = MoonWolfService.arenaCenter();
            ServerPlayer player = VerificationPlayers.realPlayer(level, "vs25_player");
            players.add(player);
            level.addNewPlayer(player);
            player.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);

            verifyNumericStaticValues(check);
            MoonWolfService.tickEncounter(server);
            MoonWolfEntity wolf = findWolf(level);
            check.expect(wolf != null, "月欠狼が摘み取りの丘へ実体化する");
            check.expect(data.state() == MoonWolfData.CombatState.PATROL && !cycle.active(),
                    "摘み籠を持たない接近では戦闘開始しない");
            if (wolf == null) {
                throw new IllegalStateException("moon wolf did not materialize");
            }

            // TX-01-SER02（BD-01-039）：対峙前の接近で、ノミの様子見が正典本文で1度だけ出る。
            com.understory.attachment.PlayerNomiState.Editor ser02State =
                    player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).edit();
            ser02State.setMet(true);
            player.setData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get(), ser02State.build());
            com.understory.nomi.NomiService.evaluatePlayer(player, 900L);
            check.expect("ノミ「……あの獣は、あんたを待ってるみたいだよ。襲ってはこない」".equals(
                    player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage()),
                    "対峙前の接近でTX-01-SER02の正典本文が出る actual="
                            + player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage());
            java.util.Optional<net.minecraft.network.chat.Component> preRescueLine =
                    com.understory.village.MoonForestContentService.elderInteractionLine(player, net.minecraft.util.RandomSource.create(42L));
            check.expect(preRescueLine.isPresent()
                            && preRescueLine.get().getString().equals("月見翁「摘みに来る人へ　もうすぐですよ」"),
                    "救出前の翁は待ちの台詞を返す");

            player.getInventory().add(new ItemStack(UnderstoryItems.PICKING_BASKET.get()));
            int[] elapsed = new int[]{0};
            advance(server, 1, elapsed);
            check.expect(data.state() == MoonWolfData.CombatState.ENGAGED && cycle.active(),
                    "摘み籠を持って大実の木のある丘中心へ近づくと対峙が始まる");
            // MUS-04：開幕一拍——開戦遷移の1回だけ鳴る（docs/80 §11）
            check.expect(soundCount(player, "event.moon.cue_open") == 1,
                    "PATROL→ENGAGEDの開戦遷移でmoon cue_openが1回だけ鳴る count="
                            + soundCount(player, "event.moon.cue_open"));

            // SER02の否定例——対峙開始後に近づいたプレイヤーへは様子見が出ない（BD-01-039は対峙前の行）。
            // 評価後すぐ除去する——アリーナ近傍に残すと後続の参加者カウント・幕間中断の検証入力を汚す。
            ServerPlayer latecomer = VerificationPlayers.realPlayer(level, "vs25_ser02_late");
            level.addNewPlayer(latecomer);
            com.understory.attachment.PlayerNomiState.Editor lateState =
                    latecomer.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).edit();
            lateState.setMet(true);
            latecomer.setData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get(), lateState.build());
            latecomer.setPos(center.getX() + 30.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
            com.understory.nomi.NomiService.evaluatePlayer(latecomer, 950L);
            check.expect(!latecomer.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).said("wolf_first_sight"),
                    "対峙開始後の接近ではSER02が発火しない");
            latecomer.discard();
            check.expect(wolf.getMaxHealth() == 200.0F, "月欠狼の換算HPは正典値200");
            verifyAttackDamageBands(check, wolf);
            verifyAttackStateMachine(check, level, player, wolf, center);

            verifyInterruptionAndRewind(check, server, level, data, cycle, player, wolf, center);

            player.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
            elapsed[0] = 0;
            advance(server, 1, elapsed);
            check.expect(data.state() == MoonWolfData.CombatState.ENGAGED, "巻き戻し後に同じ対峙を再開できる");
            check.expect(soundCount(player, "event.moon.cue_open") == 2,
                    "死亡巻き戻し後の再戦は新しい開幕——cue_openはintroと同じく鳴り直す count="
                            + soundCount(player, "event.moon.cue_open"));

            ServerPlayer second = VerificationPlayers.realPlayer(level, "vs25_second");
            players.add(second);
            level.addNewPlayer(second);
            second.setPos(center.getX() + 2.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
            advance(server, 1, elapsed);
            check.expect(data.participantCount() == 2 && wolf.getMaxHealth() == 300.0F,
                    "2人参加でHPが×(1+0.5n)の300へスケールする");

            verifyArenaControls(check, server, level, player, wolf, center, temporaryItems);
            verifyHpZeroIsNotDefeat(check, level, data, player, wolf);
            verifyPickupSuppression(check, player, center);

            verifyMoonGateAndCompletion(check, server, level, data, cycle, player, second, wolf, elapsed);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-25] verification exception", e);
        } finally {
            try {
                setArenaChunksForced(level, false);
                for (ItemEntity item : temporaryItems) {
                    item.discard();
                }
                for (ServerPlayer fake : players) {
                    fake.discard();
                }
                restoreElders(elderPositions);
                data.restoreFrom(dataBefore, server.overworld().registryAccess());
                cycle.restoreFrom(cycleBefore, server.overworld().registryAccess());
                restoreWolves(level, wolfSnapshots);
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-25] restore exception", e);
            }
        }
        check.finish("vs25");
    }

    private static void verifyNumericStaticValues(VerificationChecker check) {
        check.expect(MoonWolfEntity.CHARGE_WINDUP_TICKS == 30, "突進の予備は1.5秒");
        check.expect(MoonWolfEntity.CLAW_WINDUP_TICKS == 30, "引っ掻き連撃の予備は1.5秒");
        check.expect(MoonWolfEntity.ROAR_WINDUP_TICKS == 44, "月の咆哮の予備は2.2秒");
        check.expect(MoonWolfEntity.BASE_MAX_HEALTH == 200.0F, "基準HP200が実装値へ入っている");
        check.expect(MoonWolfService.scaledMaxHealth(1) == 200.0F, "1人HP係数は200");
        check.expect(MoonWolfService.scaledMaxHealth(4) == 500.0F, "4人HP係数は500");
        check.expect(MoonWolfService.damageCoefficient(MoonlightCycleData.Phase.WANING) == 0.3F, "欠け相のダメ係数は0.3");
        check.expect(MoonWolfService.damageCoefficient(MoonlightCycleData.Phase.HALF) == 0.5F, "半月相のダメ係数は0.5");
        check.expect(MoonWolfService.damageCoefficient(MoonlightCycleData.Phase.WAXING) == 0.8F, "満ち相のダメ係数は0.8");
        check.expect(MoonWolfService.damageCoefficient(MoonlightCycleData.Phase.FULL_MOON_WINDOW) == 2.5F, "満月窓のダメ係数は2.5");
    }

    private static void verifyAttackDamageBands(VerificationChecker check, MoonWolfEntity wolf) {
        boolean charge = true;
        boolean claw = true;
        boolean roar = true;
        for (int i = 0; i < 64; i++) {
            float chargeDamage = wolf.chargeDamage();
            float clawDamage = wolf.clawDamage();
            float roarDamage = wolf.roarDamage();
            charge &= chargeDamage >= 3.0F && chargeDamage <= 4.0F;
            claw &= clawDamage >= 2.0F && clawDamage <= 3.0F;
            roar &= roarDamage >= 5.0F && roarDamage <= 6.0F;
        }
        check.expect(charge, "突進ダメージは3〜4HP帯");
        check.expect(claw, "引っ掻きダメージは2〜3HP帯");
        check.expect(roar, "月の咆哮ダメージは5〜6HP帯");
    }

    private static void verifyAttackStateMachine(VerificationChecker check, ServerLevel level, ServerPlayer player,
                                                 MoonWolfEntity wolf, BlockPos center) {
        resetAttackFields(wolf, 0);
        wolf.setPos(center.getX() + 8.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        player.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        player.setHealth(20.0F);
        VerificationWorld.clearInvulnerability(player);
        wolf.tick();
        check.expect(wolf.attackKind() == 1 && wolf.attackTicks() == MoonWolfEntity.CHARGE_WINDUP_TICKS,
                "突進が実状態機械で1.5秒の予備へ入る");
        tickWolf(wolf, MoonWolfEntity.CHARGE_WINDUP_TICKS + 10);
        check.expect(player.getHealth() < 20.0F, "突進の予備後に実ダメージが入る");

        resetAttackFields(wolf, 1);
        wolf.setPos(center.getX() + 2.0D, center.getY() + 1.0D, center.getZ() + 0.5D);
        player.setHealth(20.0F);
        VerificationWorld.clearInvulnerability(player);
        wolf.tick();
        check.expect(wolf.attackKind() == 2 && wolf.attackTicks() == MoonWolfEntity.CLAW_WINDUP_TICKS,
                "引っ掻き連撃が実状態機械で1.5秒の予備へ入る");
        tickWolf(wolf, MoonWolfEntity.CLAW_WINDUP_TICKS);
        float afterFirstClaw = player.getHealth();
        // 検証用プレイヤーはサーバー tick で自然減少しないため、20tick経過分の被撃無敵だけを明示的に消す。
        tickWolf(wolf, 20);
        VerificationWorld.clearInvulnerability(player);
        tickWolf(wolf, 3);
        check.expect(afterFirstClaw < 20.0F && player.getHealth() < afterFirstClaw,
                "引っ掻き連撃が2回の実ダメージへ繋がる");

        resetAttackFields(wolf, 2);
        wolf.setPos(center.getX() + 4.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        player.setHealth(20.0F);
        VerificationWorld.clearInvulnerability(player);
        wolf.tick();
        check.expect(wolf.attackKind() == 3 && wolf.attackTicks() == MoonWolfEntity.ROAR_WINDUP_TICKS,
                "月の咆哮が実状態機械で2.2秒の予備へ入る");
        tickWolf(wolf, MoonWolfEntity.ROAR_WINDUP_TICKS);
        check.expect(player.getHealth() < 20.0F, "月の咆哮の予備後に実ダメージが入る");
        player.setHealth(20.0F);
        resetAttackFields(wolf, 0);
        wolf.setPos(center.getX() + 8.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
    }

    private static void tickWolf(MoonWolfEntity wolf, int ticks) {
        for (int i = 0; i < ticks; i++) {
            wolf.tick();
        }
    }

    private static void resetAttackFields(MoonWolfEntity wolf, int attackCounter) {
        try {
            setIntField(wolf, "attackKind", 0);
            setIntField(wolf, "attackTicks", 0);
            setIntField(wolf, "attackCooldownTicks", 0);
            setIntField(wolf, "attackCounter", attackCounter);
            setIntField(wolf, "pendingClawHits", 0);
            setIntField(wolf, "clawHitDelayTicks", 0);
            setIntField(wolf, "chargeDashTicks", 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("attack state reset failed", e);
        }
        wolf.setDeltaMovement(0.0D, 0.0D, 0.0D);
        wolf.getNavigation().stop();
    }

    private static void setIntField(Object target, String name, int value) throws ReflectiveOperationException {
        java.lang.reflect.Field field = MoonWolfEntity.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(target, value);
    }

    private static void verifyInterruptionAndRewind(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                                    MoonWolfData data, MoonlightCycleData cycle, ServerPlayer player,
                                                    MoonWolfEntity wolf, BlockPos center) {
        MoonlightCycleData.Phase beforePhase = cycle.phase();
        int beforeTicks = cycle.phaseTicks();
        player.setPos(center.getX() + 48.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        data.emptySinceGameTime(level.getGameTime() - 41L);
        MoonWolfService.tickEncounter(server);
        check.expect(data.state() == MoonWolfData.CombatState.INTERLUDE && cycle.active() && cycle.paused(),
                "全員離脱で戦闘が幕間中断になり月齢表示を同じ相へ止める");
        check.expect(cycle.phase() == beforePhase && cycle.phaseTicks() >= beforeTicks,
                "幕間中断では月齢を巻き戻さない");
        player.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        MoonWolfService.tickEncounter(server);
        check.expect(data.state() == MoonWolfData.CombatState.ENGAGED && cycle.active() && !cycle.paused(),
                "再進入で同じ幕が上がり直す");
        check.expect(soundCount(player, "event.moon.cue_open") == 1,
                "INTERLUDEからの機械的復帰ではcue_openが鳴り直らない（巻き戻しは幕ではない——docs/80 §11） count="
                        + soundCount(player, "event.moon.cue_open"));

        MoonWolfService.rewindForPlayerDeath(player);
        check.expect(data.state() == MoonWolfData.CombatState.PATROL && data.chargeStage() == 0
                        && !cycle.active() && wolf.getHealth() == wolf.getMaxHealth(),
                "死亡でHP・充填・月齢が戦闘前へ巻き戻る");
    }

    private static void verifyArenaControls(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer player,
                                            MoonWolfEntity wolf, BlockPos center, List<ItemEntity> temporaryItems) {
        wolf.setPos(center.getX() + 42.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        MoonWolfService.tickEncounter(server);
        double bossDistance = Math.sqrt(MoonWolfService.horizontalDistanceSqrPublic(wolf.blockPosition(), center));
        check.expect(bossDistance <= 32.1D, "アリーナ外周の締め付けでボスが流出しない distance=" + bossDistance
                + " pos=" + wolf.position());

        ItemEntity thrown = new ItemEntity(level, center.getX() + 40.5D, center.getY() + 1.0D, center.getZ() + 0.5D,
                new ItemStack(UnderstoryItems.MOON_FRAGMENT.get()));
        level.addFreshEntity(thrown);
        temporaryItems.add(thrown);
        MoonWolfService.tickEncounter(server);
        double itemDistance = Math.sqrt(MoonWolfService.horizontalDistanceSqrPublic(thrown.blockPosition(), center));
        check.expect(itemDistance <= 32.1D, "進行素材がアリーナ領域の外へ流出しない distance=" + itemDistance);
    }

    private static void verifyHpZeroIsNotDefeat(VerificationChecker check, ServerLevel level, MoonWolfData data,
                                                ServerPlayer player, MoonWolfEntity wolf) {
        VerificationWorld.clearInvulnerability(wolf);
        boolean hurt = wolf.hurt(level.damageSources().playerAttack(player), 1000.0F);
        check.expect(hurt && wolf.getHealth() == 1.0F && data.state() == MoonWolfData.CombatState.ENGAGED,
                "HP削り切りは疲弊補助に留まり撃破にならない");
        check.expect(data.chargeStage() == 0, "満月窓外の着弾では充填が進まない");
    }

    private static int soundCount(ServerPlayer player, String soundId) {
        VerificationPlayers.CapturingPackets packets = (VerificationPlayers.CapturingPackets) player.connection;
        return packets.soundPacketCount(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", soundId));
    }

    private static void verifyPickupSuppression(VerificationChecker check, ServerPlayer player, BlockPos center) {
        SalvageObjectEntity object = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), player.serverLevel());
        object.configure("understory:vs25_test_pickup", SalvageObjectData.WORLD_UNIQUE,
                Optional.empty(), Optional.empty(), new ItemStack(UnderstoryItems.MOON_CRYSTAL_SHARD.get()));
        object.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        boolean picked = SalvagePickupService.tryPickup(player, object);
        object.discard();
        check.expect(!picked, "戦闘中のアリーナ内では拾得・断片収穫が抑止される");
    }

    private static void verifyMoonGateAndCompletion(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                                    MoonWolfData data, MoonlightCycleData cycle,
                                                    ServerPlayer player, ServerPlayer second, MoonWolfEntity wolf,
                                                    int[] elapsed) {
        advanceToNextFullWindow(server, cycle, elapsed);
        check.expect(cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW
                        && elapsed[0] >= 795 && elapsed[0] <= 805,
                "1窓目が戦闘開始から約40秒で開く");
        check.expect(soundCount(player, "event.moon.cue_pose") == 1,
                "満月窓の開きでmoon cue_poseが1回鳴る（見得——通常攻撃すべてへは付けない） count="
                        + soundCount(player, "event.moon.cue_pose"));
        VerificationWorld.clearInvulnerability(wolf);
        boolean firstHit = wolf.hurt(level.damageSources().playerAttack(player), 4.0F);
        check.expect(firstHit && data.chargeStage() == 1, "満月窓の着弾で空の月が1段充填する");
        MoonWolfService.registerFullWindowHit(level, wolf, player);
        check.expect(data.chargeStage() == 1, "同じ満月窓では1窓1段まで");

        advanceToNextFullWindow(server, cycle, elapsed);
        VerificationWorld.clearInvulnerability(wolf);
        boolean secondHit = wolf.hurt(level.damageSources().playerAttack(player), 4.0F);
        check.expect(secondHit && data.chargeStage() == 2, "2窓目の着弾で2段充填する");

        advanceUntilPhase(server, cycle, MoonlightCycleData.Phase.WAXING, elapsed);
        Villager elder = findElder(level);
        var elderPlacement = com.understory.content.UnderstoryContentManager.placements().get(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/moon_viewing_elder"));
        boolean elderPosPresent = elderPlacement != null
                && com.understory.salvage.ContentPlacementService.resolvePosition(elderPlacement).isPresent();
        int villagerCount = level.getEntitiesOfClass(Villager.class, new AABB(220, 45, -60, 420, 110, 110)).size();
        BlockPos entrance = MoonWolfService.elderEntrancePosition(level);
        boolean elderNearEntrance = elder != null
                && Math.abs(elder.getX() - (entrance.getX() + 0.5D)) <= 2.0D
                && Math.abs(elder.getZ() - (entrance.getZ() + 0.5D)) <= 2.0D;
        check.expect(cycle.cyclesCompleted() == 2 && data.elderStage() != MoonWolfData.ElderStage.NONE && elderNearEntrance,
                "3ループ目の満ち相開始時に月見翁が径の入口へ現れる stage=" + data.elderStage() + " elder="
                        + (elder == null ? "null" : elder.position().toString())
                       );
        BlockPos edge = MoonWolfService.elderEdgePosition(level);
        advanceToNextFullWindow(server, cycle, elapsed);
        elder = findElder(level);
        boolean elderAtEdge = elder != null
                && Math.abs(elder.getX() - (edge.getX() + 0.5D)) <= 1.5D
                && Math.abs(elder.getZ() - (edge.getZ() + 0.5D)) <= 1.5D;
        check.expect(data.elderStage() == MoonWolfData.ElderStage.EDGE && elderAtEdge,
                "月見翁が満月窓までに丘の縁へ立つ stage=" + data.elderStage() + " elder=" + (elder == null ? "null" : elder.position().toString()) + " edge=" + edge);
        check.expect(elapsed[0] >= 2595 && elapsed[0] <= 2605,
                "3窓目は約130秒に開き、窓内着弾なら135秒前後の標準攻略帯へ収まる");

        advance(server, 95, elapsed);
        check.expect(elapsed[0] / 20.0D >= 134.0D && elapsed[0] / 20.0D <= 136.0D,
                "満月窓を読んだ単独攻略が135秒前後になる");
        VerificationWorld.clearInvulnerability(wolf);
        boolean finalHit = wolf.hurt(level.damageSources().playerAttack(player), 4.0F);
        check.expect(finalHit && data.state() == MoonWolfData.CombatState.RETURNING_LIGHT,
                "3段目を満たす満月窓着弾だけが撃破確定になる");
        check.expect(cycle.active() && cycle.paused() && cycle.phase() == MoonlightCycleData.Phase.WAXING,
                "撃破後の月は満ちる一歩手前で止まる");
        check.expect(wolf.isInvisible(), "狼は崩れず光へ還る演出へ入る");

        advance(server, 40, elapsed);
        check.expect(data.state() == MoonWolfData.CombatState.COMPLETED,
                "光の帰還が完了すると撃破状態が共有台帳へ確定する");
        check.expect(findWolf(level) == null, "撃破後もアリーナと台座を殻として残し狼だけは残らない");
        check.expect(data.chargeStage() == 3, "空の月の充填は3段へ達する");

        // TX-01-SER01＋TX-01-NOMI01（BD-01-052）：救出後に翁へ近づくと、会話が3段で逐次発火する。
        Villager rescuedElder = findElder(level);
        check.expect(rescuedElder != null, "救出後の翁が丘の縁にいる");
        if (rescuedElder != null) {
            player.moveTo(rescuedElder.getX() + 1.0D, rescuedElder.getY(), rescuedElder.getZ() + 1.0D, 0.0F, 0.0F);
            long exchangeStart = 5000L;
            com.understory.nomi.NomiService.evaluatePlayer(player, exchangeStart);
            String firstLine = player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage();
            check.expect("月見翁「……ああ。摘みに来る人じゃなかった。だが、来てくれた。」".equals(firstLine),
                    "救出後の接近で翁の一行が先に出る actual=" + firstLine);
            // 間の否定側——3秒（60tick）経たないうちは応答へ進まない。会話の間は情感の要件で、飾りではない。
            com.understory.nomi.NomiService.evaluatePlayer(player, exchangeStart + 30L);
            check.expect(!player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).said("ser01_nomi"),
                    "間が足りないうちはノミの応答へ進まない");
            com.understory.nomi.NomiService.evaluatePlayer(player, exchangeStart + 61L);
            String secondLine = player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage();
            check.expect("ノミ「待っていたのは、あんた一人じゃないよ。みんなだよ」".equals(secondLine),
                    "間を置いてノミの応答が出る actual=" + secondLine);
            com.understory.nomi.NomiService.evaluatePlayer(player, exchangeStart + 61L + 81L);
            String thirdLine = player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage();
            check.expect("ノミ「摘みに来る人、じゃなかったね。……でも、会えてよかったと思うよ」".equals(thirdLine),
                    "さらに間を置いてTX-01-NOMI01の正典本文が出る actual=" + thirdLine);

            // TX-VIL-SER03——救出後の翁は同じ口癖の転位形か農園の実りの行を返す。救出前の待ちの台詞のままではない。
            java.util.Optional<net.minecraft.network.chat.Component> postRescueLine =
                    com.understory.village.MoonForestContentService.elderInteractionLine(player, net.minecraft.util.RandomSource.create(42L));
            boolean postRescueCanon = postRescueLine.isPresent()
                    && (postRescueLine.get().getString().equals("月見翁「もうすぐですよ。——今度は、ほんとうにもうすぐですよ。」")
                    || postRescueLine.get().getString().equals("月見翁「この実は、あんたが届けてくれた種でできました。」")
                    || postRescueLine.get().getString().equals("月見翁「待つのは得意でねえ。……ああ、得意です。」"));
            check.expect(postRescueCanon,
                    "救出後の翁はTX-VIL-SER03の転位した口癖か実りの行を返す actual="
                            + postRescueLine.map(net.minecraft.network.chat.Component::getString).orElse("empty"));

            // TX-VIL-SER01・物語反応——救出後はRESCUEDゲートが開き、村の長のローテーションへ灯り行が合流する。
            check.expect(com.understory.village.VillagerDialogueService.unlocked(
                    com.understory.village.VillagerDialogueService.Gate.RESCUED, player),
                    "救出後はRESCUEDゲートが開く");
            java.util.Set<String> elderSamples = new java.util.LinkedHashSet<>();
            net.minecraft.util.RandomSource elderRandom = net.minecraft.util.RandomSource.create(42L);
            for (int i = 0; i < 200; i++) {
                com.understory.village.VillagerDialogueService.rotationLine("village_elder", player,
                        elderRandom).ifPresent(elderSamples::add);
            }
            check.expect(elderSamples.stream().anyMatch(line -> line.contains("灯りがひとつ増えるんだよ")),
                    "救出後の村の長のローテーションにTX-VIL-SER01の物語反応が合流する samples=" + elderSamples.size());
            com.understory.village.MoonForestContentService.onEntityInteract(
                    new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                            player, net.minecraft.world.InteractionHand.MAIN_HAND, rescuedElder));
        }

        boolean firstPouch = hasItem(player, UnderstoryItems.SALVAGE_POUCH.get());
        boolean firstFragment = hasItem(player, UnderstoryItems.MOON_FRAGMENT.get());
        boolean firstBasketRemoved = !hasItem(player, UnderstoryItems.PICKING_BASKET.get());
        boolean secondPouch = hasItem(second, UnderstoryItems.SALVAGE_POUCH.get());
        boolean secondFragment = hasItem(second, UnderstoryItems.MOON_FRAGMENT.get());
        check.expect(firstPouch && firstFragment && firstBasketRemoved,
                "籠を持った参加者へ中身を受け継ぐ容量6の携行品と月の欠片が出る pouch=" + firstPouch + " fragment=" + firstFragment + " basketRemoved=" + firstBasketRemoved);
        check.expect(secondPouch && secondFragment,
                "籠を持たない参加者にも個別層の携行品と月の欠片が出る pouch=" + secondPouch + " fragment=" + secondFragment);
        ItemStack pouch = findStack(player, UnderstoryItems.SALVAGE_POUCH.get());
        check.expect(!pouch.isEmpty() && CarrySchema.portableContainerCapacity(pouch) == 6,
                "報酬の拾得の携行品容量は6");

        SalvageObjectEntity after = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), player.serverLevel());
        after.configure("understory:vs25_test_pickup_after", SalvageObjectData.INDIVIDUAL,
                Optional.empty(), Optional.of(player.getUUID()), new ItemStack(UnderstoryItems.MOON_CRYSTAL_SHARD.get()));
        after.setPos(player.getX(), player.getY(), player.getZ());
        boolean pickedAfter = SalvagePickupService.tryPickup(player, after);
        after.discard();
        check.expect(pickedAfter, "撃破後の殻アリーナでは拾得抑止が解除される");
    }

    private static void setArenaChunksForced(ServerLevel level, boolean forced) {
        BlockPos center = MoonWolfService.arenaCenter();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                level.setChunkForced((center.getX() >> 4) + dx, (center.getZ() >> 4) + dz, forced);
            }
        }
        level.setChunkForced(314 >> 4, 16 >> 4, forced);
    }

    private static void advanceToNextFullWindow(MinecraftServer server, MoonlightCycleData cycle, int[] elapsed) {
        boolean leftWindow = cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW;
        for (int i = 0; i < 1000; i++) {
            advance(server, 1, elapsed);
            if (cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                leftWindow = true;
            }
            if (leftWindow && cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                return;
            }
        }
    }

    private static void advanceUntilPhase(MinecraftServer server, MoonlightCycleData cycle,
                                          MoonlightCycleData.Phase target, int[] elapsed) {
        for (int i = 0; i < 1000 && cycle.phase() != target; i++) {
            advance(server, 1, elapsed);
        }
    }

    private static void advance(MinecraftServer server, int ticks, int[] elapsed) {
        for (int i = 0; i < ticks; i++) {
            MoonWolfService.tickEncounter(server);
            elapsed[0]++;
        }
    }

    private static MoonWolfEntity findWolf(ServerLevel level) {
        return level.getEntitiesOfClass(MoonWolfEntity.class,
                        new AABB(MoonWolfService.arenaCenter()).inflate(52.0D, 14.0D, 52.0D),
                        entity -> !entity.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static Villager findElder(ServerLevel level) {
        return level.getEntitiesOfClass(Villager.class,
                        new AABB(220, 45, -60, 420, 110, 110),
                        villager -> "moon_viewing_elder".equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static boolean hasItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        return player.getInventory().contains(stack -> stack.is(item));
    }

    private static ItemStack findStack(ServerPlayer player, net.minecraft.world.item.Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }


    private static Map<CompoundTag, Boolean> captureAndDiscardWolves(ServerLevel level) {
        Map<CompoundTag, Boolean> snapshots = new HashMap<>();
        for (MoonWolfEntity wolf : level.getEntitiesOfClass(MoonWolfEntity.class,
                new AABB(MoonWolfService.arenaCenter()).inflate(64.0D, 20.0D, 64.0D))) {
            CompoundTag tag = new CompoundTag();
            wolf.saveWithoutId(tag);
            snapshots.put(tag, Boolean.TRUE);
        }
        return snapshots;
    }

    private static void restoreWolves(ServerLevel level, Map<CompoundTag, Boolean> snapshots) {
        for (MoonWolfEntity wolf : level.getEntitiesOfClass(MoonWolfEntity.class,
                new AABB(MoonWolfService.arenaCenter()).inflate(64.0D, 20.0D, 64.0D))) {
            wolf.discard();
        }
        for (CompoundTag tag : snapshots.keySet()) {
            MoonWolfEntity restored = new MoonWolfEntity(com.understory.foreign.UnderstoryEntities.MOON_WOLF.get(), level);
            restored.load(tag);
            level.addFreshEntity(restored);
        }
    }

    private static Map<Villager, double[]> captureElders(ServerLevel level) {
        Map<Villager, double[]> positions = new HashMap<>();
        Villager elder = findElder(level);
        if (elder != null) {
            positions.put(elder, new double[]{elder.getX(), elder.getY(), elder.getZ()});
        }
        return positions;
    }

    private static void restoreElders(Map<Villager, double[]> positions) {
        for (Map.Entry<Villager, double[]> entry : positions.entrySet()) {
            if (!entry.getKey().isRemoved()) {
                entry.getKey().removeTag("understory_npc_manual_position");
                entry.getKey().setPos(entry.getValue()[0], entry.getValue()[1], entry.getValue()[2]);
            }
        }
    }

}
