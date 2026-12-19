package com.understory.nomi;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** VS-19：ノミの出会い・随伴・嗅ぎ分け・迷子リカバリのサーバー権威サービス。 */
public final class NomiService {
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");
    private static final ResourceLocation UNREAD_HARBOR = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "unread_harbor");
    private static final ResourceLocation MOONLIT_ISLET = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moonlit_islet");
    private static final int STATIONARY_LOST_TICKS = 90 * 20;
    // docs/63 S-5：迷子最終段の発火閾値——standard 270秒・enhanced 180秒（63-U2-Q1承認）。
    // SERVER configで運営が早発化できる。固定値でなくaccessor経由にし、計測ログには実効値を残す。
    private static int explicitLostTicks() {
        return com.understory.config.UnderstoryConfig.lostFinalStageThresholdSeconds() * 20;
    }
    private static final int STAGE_INTERVAL_TICKS = 90 * 20;
    private static final int COMBAT_TIMER_GRACE_TICKS = 5 * 20;
    private static final int MINING_TIMER_GRACE_TICKS = 3 * 20;
    private static final String TRIGGER_DWELL_90S = "dwell_90s";
    private static final String TRIGGER_LOOP_SILT = "loop_silt";
    private static final Map<UUID, Long> COMBAT_TIMER_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> MINING_TIMER_UNTIL = new ConcurrentHashMap<>();
    private static final Set<UUID> READING_OBSERVED = ConcurrentHashMap.newKeySet();
    // 救出後会話の逐次発火だけに使う秒間隔の時計。永続化しない——段階はsaidキーが正本。
    private static final Map<UUID, Long> RESCUE_LINE_TIMES = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> HARBOR_RESCUE_LINE_TIMES = new ConcurrentHashMap<>();

    private NomiService() {
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (!player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        if (player.tickCount % 20 != 0) {
            return;
        }
        evaluatePlayer(player, player.serverLevel().getGameTime());
    }

    /** 検証ハーネスから時刻を進めて呼べるように、本体を tick イベントへ閉じ込めない。戻り値は今回確保できたノミで、通常のtick呼び出しでは使わない。 */
    public static NomiEntity evaluatePlayer(ServerPlayer player, long gameTime) {
        ServerLevel level = player.serverLevel();
        PlayerNomiState.Editor state = editState(player);
        initializeMotionState(player, state, gameTime);
        // 読書close echoが届かなかった場合の移動解除は、出会い前も含めて機能させる。
        // 出会い前に招待状を読む経路が正典の初手なので、met判定より先に置く。
        if (READING_OBSERVED.contains(player.getUUID())
                && horizontalDistanceSqr(player, state.motion().anchorX(), state.motion().anchorZ()) > 16.0) {
            READING_OBSERVED.remove(player.getUUID());
        }

        BlockPos seatRock = anchor("nomi_seat_rock");
        boolean justMet = false;
        NomiEntity ensured = null;
        if (!state.met()) {
            if (seatRock != null
                    && player.distanceToSqr(Vec3.atCenterOf(seatRock)) <= 48.0 * 48.0
                    && level.isLoaded(seatRock)) {
                // 座り岩が読み込まれてからだけ待たせる。未ロードの旧実体を見落として重ね湧きさせない。
                NomiEntity nomi = ensureNomi(level, player, state, surfacePosition(level, seatRock).add(personalOffset(player.getUUID())), false);
                ensured = nomi;
                if (nomi != null && player.distanceToSqr(Vec3.atCenterOf(seatRock)) <= 100.0) {
                    state.setMet(true);
                    justMet = true;
                    com.understory.measurement.MeasurementGameplayService.recordNomiFirstMet(player);
                    resetMotionWindow(player, state, gameTime);
                    player.sendSystemMessage(Component.literal("ノミ「拾い人が来た。」"));
                    say(player, state, "meeting", "ノミ「来たか。待っていた」");
                }
            }
        } else {
            ensured = ensureNomi(level, player, state, player.position().add(1.2, 0.0, 1.2), true);
        }

        if (state.met()) {
            // S2-01：異物片道経由者は招待状を受け取らないまま浜へ落ちる。
            // ノミとの初接点でレシピ解禁だけを直接渡し、戻るための回路を詰まらせない。
            if (state.foreignRoute() && state.foreignRecipePending()) {
                boolean granted = com.understory.trashbin.InvitationRewardService.hasInvitationAdvancement(player)
                        || com.understory.trashbin.InvitationRewardService.grantDirectRecipe(player);
                if (granted) {
                    state.setForeignRecipePending(false);
                    // TX-00-NOMI01②の正典本文どおり。機能（レシピ手渡し）の説明は行へ載せない。
                    say(player, state, "foreign_recipe", "ノミ「もう来てたか。ならこれが要るだろ。」");
                }
            }
            if (!justMet) {
                // 救出後の会話は場所語りより先に評価する。逐次発火の途中では場所語りを止め、
                // 会話の間を読めるようにする。完結後は場所語りの評価へ戻る。
                if (!evaluateHarborKeeperRescueExchange(player, state, gameTime)
                        && !evaluateElderRescueExchange(player, state, gameTime)) {
                    emitPlaceAndProgressLines(player, state);
                }
            }
            evaluateLostState(player, state, gameTime);
        }
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
        return ensured;
    }

    private static PlayerNomiState state(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
    }

    private static PlayerNomiState.Editor editState(ServerPlayer player) {
        return state(player).edit();
    }

    private static void initializeMotionState(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        if (state.motion().initialized()) {
            return;
        }
        state.setMotionInitialized(true);
        resetMotionWindow(player, state, gameTime);
    }

    private static void resetMotionWindow(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        state.setAnchor(player.getX(), player.getZ());
        state.setStillSince(gameTime);
        state.setLastCell(zoneKey(player));
        state.setVisitedCells(List.of(zoneKey(player)));
        state.setTrailStarted(gameTime);
    }

    private static void emitPlaceAndProgressLines(ServerPlayer player, PlayerNomiState.Editor state) {
        // 同じ tick に連投しない。高速移動や検証でも、1秒ごとの評価で順に読めるようにする。
        if (!state.said("beach_explanation") && nearAnchor(player, "nomi_seat_rock", 14.0)) {
            say(player, state, "beach_explanation", "ノミ「ここは浜だ。捨てられたものが流れ着く場所——あんたも、流れ着いたんだ。」");
            return;
        }
        if (!state.said("own_heap")
                && nearOwnDiscardArea(player)
                && player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).hasEverDiscarded()) {
            say(player, state, "own_heap", "ノミ「あんたの物は全部ここに集まってる。——ここが、あんたの捨て場のはじまりだ。」");
            return;
        }
        if (!state.said("village_direction") && (nearAnchor(player, "village_path", 12.0) || nearAnchor(player, "village_center", 14.0))) {
            say(player, state, "village_direction", "ノミ「あの灯りのある方に村があるよ。先に行ってみるといい。……分かるから。」");
            return;
        }
        // TX-00-NOMI01⑦：箱喪失・異物経由など稼働する個人帰還路が無いときのフォールバック誘導。
        // 閉じた口の前で気づいた瞬間と、村（共同ゴミ箱のある場所）へ来たときの両方で発火しうる。
        // ⑥より先に置く——不通なのに「口が開いてる」とは言わせない。
        if (!state.said("box_loss_fallback")
                && (nearAnchor(player, "return_point", 10.0) || nearAnchor(player, "landing_point", 10.0)
                    || nearAnchor(player, "village_common_bin", 10.0) || nearAnchor(player, "village_center", 12.0))
                && !com.understory.transfer.TransferService.hasWorkingPersonalReturnPath(player, player.getServer())) {
            say(player, state, "box_loss_fallback", "ノミ「箱が無くても、村の共同ゴミ箱から帰れる。——大丈夫だよ。」");
            return;
        }
        if (!state.said("return_mouth")
                && (nearAnchor(player, "return_point", 10.0) || nearAnchor(player, "landing_point", 10.0))
                && com.understory.transfer.TransferService.hasWorkingPersonalReturnPath(player, player.getServer())) {
            say(player, state, "return_mouth", "ノミ「あんたの箱は、そのまま置いていけ。口が開いてる——あれがあんたの帰り道だ。」");
            return;
        }
        if (!state.said("predecessor_shore") && nearAnchor(player, "predecessor_shore", 12.0)) {
            say(player, state, "predecessor_shore", "ノミ「……おれは、ここの話をするのは得意じゃないんだ。」");
            return;
        }
        if (!state.said("stagnation") && nearAnchor(player, "stagnant_hollow", 12.0)) {
            say(player, state, "stagnation", "ノミ「あっちは淀んでる。届かなかったものが溜まる場所だ。近づくなら——気をつけて。」");
            return;
        }
        if (!state.said("story_pull") && nearAnchor(player, "scenic_cape", 14.0)) {
            say(player, state, "story_pull", "ノミ「あそこは、物語が終わらないまま腐ってる。——行ってもいいし、行かなくてもいい。」");
            return;
        }
        if (!state.said("discard_site")
                && player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardSiteGenerated()) {
            say(player, state, "discard_site", "ノミ「あんたの捨て方が、あそこに形になっている」");
            return;
        }
        // TX-02-NOMI03：集配所の戻り郵便区画での語り。港の開放前後に関わらず、場所へ触れた一度だけ出る。
        if (!state.said("c2_nomi03_return_mail") && nearUnreadHarborAnchor(player, "sorting_return_mail_section", 8.0)) {
            say(player, state, "c2_nomi03_return_mail", "ノミ「届けるだけ、か。……そういう役目もあったね。あった」");
            return;
        }
        // TX-01-SER02（BD-01-039）：対峙前に丘外周へ近づいたとき、一度だけ狼の様子を伝える。
        // 正体は言わない最小語り。対峙開始後や完了後には発火しない。
        if (!state.said("wolf_first_sight") && nearWolfArenaBeforeEngagement(player)) {
            say(player, state, "wolf_first_sight", "ノミ「……あの獣は、あんたを待ってるみたいだよ。襲ってはこない」");
            return;
        }
        // TX-01-NOMI03：二度棄ての物置での語り。
        if (!state.said("twice_storage") && nearMoonAnchor(player, "twice_discarded_storage", 10.0)) {
            say(player, state, "twice_storage", "ノミ「……ここ、奥に行くほど、深く流れるみたいだよ」");
            return;
        }
        // TX-01-NOMI04：前任の露営での語り。
        if (!state.said("predecessor_camp") && nearMoonAnchor(player, "predecessor_camp", 12.0)) {
            say(player, state, "predecessor_camp", "ノミ「……ここ、誰かが泊まってたんだね」");
        }
    }

    /** ボスアリーナ（picking_hill）へ近づいたが、まだ対峙が始まっていない。完了後も発火しない。 */
    private static boolean nearWolfArenaBeforeEngagement(ServerPlayer player) {
        com.understory.encounter.MoonWolfData data = com.understory.encounter.MoonWolfService.data(player.getServer());
        if (data.state() != com.understory.encounter.MoonWolfData.CombatState.PATROL) {
            return false;
        }
        BlockPos center = com.understory.encounter.MoonWolfService.arenaCenter();
        return player.distanceToSqr(Vec3.atCenterOf(center)) <= 45.0 * 45.0;
    }

    /**
     * TX-02-SER01＋TX-02-NOMI01：救出された灯台守へ近づいたときの会話。
     * 船尾で会えなかった場合も村で同じ段階を踏めるよう、位置ではなく灯台守の身体への接近を条件にする。
     */
    private static boolean evaluateHarborKeeperRescueExchange(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        if (state.said("c2_nomi01_rescue")) {
            return false;
        }
        if (com.understory.encounter.UnreadShipEncounterService.data(player.getServer()).state()
                != com.understory.encounter.UnreadShipEncounterData.EncounterState.COMPLETED) {
            return false;
        }
        if (com.understory.village.LighthouseKeeperService.findKeeperNear(player, 10.0).isEmpty()) {
            return false;
        }
        Long lastAt = HARBOR_RESCUE_LINE_TIMES.get(player.getUUID());
        if (!state.said("c2_ser01_keeper")) {
            say(player, state, "c2_ser01_keeper", "灯台守「届けるのが役目です。……届けていた、はずです」");
            HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (!state.said("c2_ser01_nomi")) {
            if (lastAt == null) {
                HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
                return true;
            }
            if (gameTime - lastAt >= 60) {
                say(player, state, "c2_ser01_nomi", "ノミ「届いたよ。ちゃんと」");
                HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            }
            return true;
        }
        if (lastAt == null) {
            HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (gameTime - lastAt >= 80) {
            say(player, state, "c2_nomi01_rescue", "ノミ「……届けるだけの人、だったんだね。あんたが読んだから、届いた」");
            // 開放セレモニーは別serviceで評価される。開放後に3段目を読んだ時だけ、
            // chapter側が1回だけ評価を送れるsettle印を残す。結末前に船尾で読み終えた人へ
            // 残すと、村へ着いた初回評価が意味なく1回遅れる。
            if (com.understory.village.LighthouseKeeperService.officeOpened(player.server)
                    && !com.understory.village.LighthouseKeeperService.openingCeremonyDone(player.server)) {
                state.setSaid("c2_rescue_exchange_settle", true);
            }
            HARBOR_RESCUE_LINE_TIMES.remove(player.getUUID());
        }
        return true;
    }

    /**
     * TX-01-SER01＋TX-01-NOMI01（BD-01-052）：救出後に翁へ近づいたときの会話。
     * 翁の一行、間を置いてノミの応答、さらに間を置いて救出後の語り、の3段を`said`キーで逐次発火する。
     * 経過時間はメモリだけに持つ——中断時はsaidキーから段階が復元でき、再接近で続きが出る。
     * 戻り値は「会話の発火または待機中」で、trueの間は場所語りを止める。
     */
    private static boolean evaluateElderRescueExchange(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        if (state.said("nomi01_rescue")) {
            return false;
        }
        if (com.understory.encounter.MoonWolfService.data(player.getServer()).state()
                != com.understory.encounter.MoonWolfData.CombatState.COMPLETED) {
            return false;
        }
        if (findElderNear(player) == null) {
            return false;
        }
        Long lastAt = RESCUE_LINE_TIMES.get(player.getUUID());
        if (!state.said("ser01_elder")) {
            say(player, state, "ser01_elder", "月見翁「……ああ。摘みに来る人じゃなかった。だが、来てくれた。」");
            RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (!state.said("ser01_nomi")) {
            if (lastAt == null) {
                RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
                return true;
            }
            if (gameTime - lastAt >= 60) {
                say(player, state, "ser01_nomi", "ノミ「待っていたのは、あんた一人じゃないよ。みんなだよ」");
                RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            }
            return true;
        }
        if (lastAt == null) {
            RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (gameTime - lastAt >= 80) {
            say(player, state, "nomi01_rescue", "ノミ「摘みに来る人、じゃなかったね。……でも、会えてよかったと思うよ」");
            RESCUE_LINE_TIMES.remove(player.getUUID());
        }
        return true;
    }

    /** プレイヤーの近傍（8m）にいる月見翁を返す。林の丘の縁でも村の農園でも、同じ翁へ効く。 */
    private static net.minecraft.world.entity.npc.Villager findElderNear(ServerPlayer player) {
        for (net.minecraft.world.entity.npc.Villager villager : player.serverLevel().getEntitiesOfClass(
                net.minecraft.world.entity.npc.Villager.class, player.getBoundingBox().inflate(8.0))) {
            if ("moon_viewing_elder".equals(com.understory.village.VillageNpcService.roleOf(villager))) {
                return villager;
            }
        }
        return null;
    }

    private static boolean nearAnchor(ServerPlayer player, String anchorName, double radius) {
        BlockPos anchor = anchor(anchorName);
        return anchor != null && player.distanceToSqr(Vec3.atCenterOf(anchor)) <= radius * radius;
    }

    /** 読まれなかった港側のanchor版。layout参照をbeach/moonと混ぜない。 */
    private static boolean nearUnreadHarborAnchor(ServerPlayer player, String anchorName, double radius) {
        ReefLayoutDefinitions.ReefLayoutDefinition harbor = UnderstoryContentManager.reefLayout(UNREAD_HARBOR);
        if (harbor == null) {
            return false;
        }
        ReefLayoutDefinitions.LayoutAnchor anchor = harbor.anchor(anchorName);
        if (anchor == null) {
            return false;
        }
        return player.distanceToSqr(Vec3.atCenterOf(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()))) <= radius * radius;
    }

    /** 月の林側のanchor版。beachと同じ国の次元だがlayoutは別なので、参照元を分けて解決する。 */
    private static boolean nearMoonAnchor(ServerPlayer player, String anchorName, double radius) {
        ReefLayoutDefinitions.ReefLayoutDefinition forest = UnderstoryContentManager.reefLayout(MOON_FOREST);
        if (forest == null) {
            return false;
        }
        ReefLayoutDefinitions.LayoutAnchor anchor = forest.anchor(anchorName);
        if (anchor == null) {
            return false;
        }
        return player.distanceToSqr(Vec3.atCenterOf(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()))) <= radius * radius;
    }

    private static boolean nearOwnDiscardArea(ServerPlayer player) {
        var shared = com.understory.discard.DiscardSiteService.sharedData(player.getServer());
        Long site = shared.discardSiteAssignments().get(player.getUUID());
        Long plot = shared.communalPlotAssignments().get(player.getUUID());
        return nearPacked(player, site, 14.0) || nearPacked(player, plot, 14.0);
    }

    private static boolean nearPacked(ServerPlayer player, Long packed, double radius) {
        return packed != null && player.distanceToSqr(Vec3.atCenterOf(BlockPos.of(packed))) <= radius * radius;
    }

    private static double horizontalDistanceSqr(ServerPlayer player, double x, double z) {
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        return dx * dx + dz * dz;
    }

    private static void evaluateLostState(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        long previousTimerGameTime = state.motion().timerGameTime();
        if (previousTimerGameTime <= 0L || previousTimerGameTime > gameTime) {
            previousTimerGameTime = gameTime;
        }
        long elapsedTicks = Math.max(0L, gameTime - previousTimerGameTime);
        boolean timerPaused = isLostTimerPaused(player, gameTime);
        boolean insidePrimaryCorridor = com.understory.navigation.NavigationRouteContent.insidePrimaryCorridor(
                player.getServer(), player.level().dimension(), player.blockPosition());
        if (elapsedTicks > 0L) {
            if (timerPaused || insidePrimaryCorridor) {
                state.setStillSince(state.motion().stillSince() + elapsedTicks);
            }
        }
        state.setTimerGameTime(gameTime);

        boolean movedAway = horizontalDistanceSqr(player, state.motion().anchorX(), state.motion().anchorZ()) > 16.0;
        if (movedAway) {
            READING_OBSERVED.remove(player.getUUID());
            state.setAnchor(player.getX(), player.getZ());
            state.setStillSince(gameTime);
        }

        boolean undigestedStagnation = hasUndigestedStagnation(player);
        updateLoopTrail(player, state, gameTime, undigestedStagnation);
        boolean stationaryLost = !timerPaused && !insidePrimaryCorridor
                && gameTime - state.motion().stillSince() >= STATIONARY_LOST_TICKS;
        boolean circlingLost = undigestedStagnation && state.motion().loopReentries() >= 1;
        if ((stationaryLost || circlingLost) && state.motion().lostSince() == 0L) {
            String zone = zoneKey(player);
            state.setLostSince(gameTime);
            state.setRecoveryStage(0);
            state.setLostPosition(player.getX(), player.getZ());
            state.setLostZone(zone);
            state.setLostTrigger(circlingLost ? TRIGGER_LOOP_SILT : TRIGGER_DWELL_90S);
            if (trackableLoopZone(zone)) {
                // country:unzonedは場所系列の区画IDではないため、二度目判定の同一zoneへ数えない。
                state.incrementLostZoneCount(zone);
            }
            MeasurementGameplayService.recordNavigationLostStart(
                    player, zone, state.motion().lostTrigger(), state.lostZoneCount(zone));
        }
        if (state.motion().lostSince() == 0L) {
            return;
        }
        if (recoveredToMainline(player, state, insidePrimaryCorridor)) {
            resetLostState(player, state, gameTime);
            return;
        }

        long lostTicks = gameTime - state.motion().lostSince();
        boolean moonlit = isMoonlitTravelArea(player);
        // navigation.lost_assist_level=enhanced 自体は未実装のため、180秒早発化を偽装せずstandardの270秒だけを使う。
        boolean elapsedThreshold = lostTicks >= explicitLostTicks();
        int zoneFireCount = state.lostZoneCount(state.motion().lostZone());
        boolean sameZoneSecond = zoneFireCount >= 2;
        boolean finalStage = elapsedThreshold || sameZoneSecond;
        if (finalStage && state.motion().recoveryStage() < 4) {
            state.setRecoveryStage(4);
            say(player, state, "recover_explicit", explicitDirectionLine(player));
            showDirectionCue(player, recoveryTarget(player), 12.0);
            MeasurementGameplayService.recordNavigationLostFinalStage(
                    player, state.motion().lostZone(), state.motion().lostTrigger(), lostTicks, zoneFireCount,
                    elapsedThreshold, sameZoneSecond, explicitLostTicks());
            return;
        }
        if (state.motion().recoveryStage() >= 4) {
            return;
        }
        if (state.motion().recoveryStage() < 1) {
            state.setRecoveryStage(1);
            say(player, state, "recover_environment", moonlit
                    ? "浅瀬の漂着物と月が、林へ戻る方角をもう一度示す"
                    : "月の筋と岬の灯りが、来た方角をもう一度示す");
            if (moonlit) {
                showMoonlitEnvironmentCue(player, recoveryTarget(player), false);
            } else {
                showDirectionCue(player, recoveryTarget(player), 3.0);
            }
        }
        if (lostTicks >= STAGE_INTERVAL_TICKS && state.motion().recoveryStage() < 2) {
            state.setRecoveryStage(2);
            say(player, state, "recover_compass", moonlit
                    ? "浅瀬の標が、林側の灯りへ続く"
                    : "没腐コンパスが淀みの方角だけを指した");
            if (moonlit) {
                showMoonlitEnvironmentCue(player, recoveryTarget(player), true);
            } else {
                showDirectionCue(player, recoveryTarget(player), 7.0);
            }
        }
        if (lostTicks >= STAGE_INTERVAL_TICKS * 2L && state.motion().recoveryStage() < 3) {
            state.setRecoveryStage(3);
            say(player, state, "recover_nomi", moonlit
                    ? "ノミ「迷ったな。浅瀬はこっちだ。灯りまで泳げ」"
                    : "ノミ「迷ったな。淀みはこっちだ」");
            showDirectionCue(player, recoveryTarget(player), 9.0);
        }
    }

    private static boolean recoveredToMainline(ServerPlayer player, PlayerNomiState.Editor state, boolean insidePrimaryCorridor) {
        String trigger = state.motion().lostTrigger();
        if (TRIGGER_DWELL_90S.equals(trigger)) {
            return insidePrimaryCorridor;
        }
        if (TRIGGER_LOOP_SILT.equals(trigger)) {
            // 周回迷子は一次導線上で起きうるため、入線だけでは回復と言えない。
            // ただし圏外へ遠ざかるだけでは主線復帰ではない。圏外発火なら入線、圏内発火なら
            // 入線かつ局所円環を抜けたことを主線復帰の実装proxyとして使う。
            if (!insidePrimaryCorridor) {
                return false;
            }
            boolean startInside = com.understory.navigation.NavigationRouteContent.insidePrimaryCorridor(
                    player.getServer(), player.level().dimension(),
                    BlockPos.containing(state.motion().lostX(), player.getY(), state.motion().lostZ()));
            if (!startInside) {
                return true;
            }
            return horizontalDistanceSqr(player, state.motion().lostX(), state.motion().lostZ()) > 24.0 * 24.0;
        }
        // schema v1には発火種別がない。推測でdwellへ決めず、主線入線か旧来の局所離脱のどちらでも回復しうる互換挙動へ残す。
        return insidePrimaryCorridor
                || horizontalDistanceSqr(player, state.motion().lostX(), state.motion().lostZ()) > 24.0 * 24.0;
    }

    private static void resetLostState(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        String lostZone = state.motion().lostZone();
        String lostTrigger = state.motion().lostTrigger();
        long durationTicks = state.motion().lostSince() == 0L ? 0L : Math.max(0L, gameTime - state.motion().lostSince());
        int zoneFireCount = state.lostZoneCount(lostZone);
        String via = switch (state.motion().recoveryStage()) {
            case 1 -> "env_represent";
            case 2 -> "device_compass";
            case 3 -> "nomi_voice";
            case 4 -> "final_stage";
            default -> "";
        };
        if (!via.isEmpty()) {
            state.setLastRecoveryVia(via);
            MeasurementGameplayService.recordNavigationLostRecover(
                    player, lostZone, lostTrigger, via, durationTicks, zoneFireCount);
        }
        state.setLostSince(0L);
        state.setRecoveryStage(0);
        state.setLostZone("");
        state.setLostTrigger("");
        state.setLoopReentries(0);
        resetMotionWindow(player, state, gameTime);
    }

    private static void updateLoopTrail(ServerPlayer player, PlayerNomiState.Editor state, long gameTime,
            boolean undigestedStagnation) {
        String zone = zoneKey(player);
        if (isLegacyGridKey(state.motion().lastCell())
                || state.motion().visitedCells().stream().anyMatch(NomiService::isLegacyGridKey)) {
            // schema v1の16block履歴はzone周回へ換算しない。raw値は保存互換として読むが、
            // 初回評価で時計だけを張り替え、旧周回数で即時迷子へしない。
            state.setLastCell("");
            state.setVisitedCells(List.of());
            state.setLoopReentries(0);
            state.setTrailStarted(gameTime);
        }
        if (!undigestedStagnation) {
            // 周回履歴は「未消化の淀みが残る間」の行動としてだけ意味を持つ。
            // 消化後の移動を残すと、後の章で新しい淀みが出た瞬間に古い移動が発火へ化ける。
            state.setLastCell(zone);
            state.setVisitedCells(trackableLoopZone(zone) ? List.of(zone) : List.of());
            state.setLoopReentries(0);
            state.setTrailStarted(gameTime);
            return;
        }
        if (!trackableLoopZone(zone)) {
            // 未 zone 化の海上は履歴へ数えないが、境を挟んだ再入まで消さない。
            // ここで履歴を空にすると、区画境界をまたぐだけで周回検知を免れてしまう。
            state.setLastCell(zone);
            return;
        }
        // 周回は速さではなく場所系列の出戻りで見る。大きな環礁を90秒で回れなくても、
        // 直近24区画の中で同じzoneへ戻れば円環として数える。
        if (zone.equals(state.motion().lastCell())) {
            return;
        }
        List<String> visited = new ArrayList<>(state.motion().visitedCells());
        if (visited.contains(zone)) {
            state.incrementLoopReentries();
        } else {
            visited.add(zone);
            while (visited.size() > 24) {
                visited.remove(0);
            }
            state.setVisitedCells(visited);
        }
        state.setLastCell(zone);
    }

    private static String zoneKey(ServerPlayer player) {
        return com.understory.world.ZoneResolver.resolve(player);
    }

    private static boolean trackableLoopZone(String zone) {
        return zone != null && !zone.isEmpty() && !"country:unzoned".equals(zone);
    }

    private static boolean isLegacyGridKey(String value) {
        if (value == null) {
            return false;
        }
        int separator = value.indexOf(':');
        if (separator <= 0 || separator == value.length() - 1 || value.indexOf(':', separator + 1) >= 0) {
            return false;
        }
        try {
            Integer.parseInt(value.substring(0, separator));
            Integer.parseInt(value.substring(separator + 1));
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean hasUndigestedStagnation(ServerPlayer player) {
        for (com.understory.navigation.NavigationRouteContent.NavigationRoute route
                : com.understory.navigation.NavigationRouteContent.routes().values()) {
            for (com.understory.navigation.NavigationRouteContent.SiltEncounter encounter : route.siltEncounters()) {
                // 「淀み地点が残る」は共有世界の状態で見る。個人の未完頁は記録には残っても、
                // 誰かが世界の小遭遇を終わらせた後まで周回迷子の条件にはしない。
                com.understory.encounter.SmallEncounterData data = player.getServer().overworld().getDataStorage()
                        .get(com.understory.encounter.SmallEncounterData.factory(), encounter.dataName());
                // SavedData未生成は「未消化」ではなく未到達/未活性として扱う。将来の章の淀みを
                // route表へ足しただけで、序盤から全世界的に周回判定が有効化されないようにする。
                if (data == null) {
                    continue;
                }
                boolean digested = data.phase() == com.understory.encounter.EncounterStateMachine.Phase.COMPLETED
                        && !data.unfinished();
                if (!digested) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isLostTimerPaused(ServerPlayer player, long gameTime) {
        if (player.swinging || READING_OBSERVED.contains(player.getUUID()) || isAimingWeapon(player)) {
            return true;
        }
        return activeUntil(COMBAT_TIMER_UNTIL, player.getUUID(), gameTime)
                || activeUntil(MINING_TIMER_UNTIL, player.getUUID(), gameTime);
    }

    private static boolean isAimingWeapon(ServerPlayer player) {
        if (!player.isUsingItem()) {
            return false;
        }
        return player.getUseItem().getItem() instanceof BowItem
                || player.getUseItem().getItem() instanceof CrossbowItem
                || player.getUseItem().getItem() instanceof TridentItem;
    }

    private static boolean activeUntil(Map<UUID, Long> timers, UUID playerId, long gameTime) {
        Long until = timers.get(playerId);
        if (until == null) {
            return false;
        }
        if (gameTime >= until) {
            timers.remove(playerId, until);
            return false;
        }
        return true;
    }

    /** serverが攻撃・被弾として観測できた戦闘活動。client宣言や将来の交戦推定へは偽装しない。 */
    public static void noteCombatActivity(ServerPlayer player, long gameTime) {
        COMBAT_TIMER_UNTIL.put(player.getUUID(), gameTime + COMBAT_TIMER_GRACE_TICKS);
    }

    /** serverが破壊完了・採掘動作として観測できた採掘活動。 */
    public static void noteMiningActivity(ServerPlayer player, long gameTime) {
        MINING_TIMER_UNTIL.put(player.getUUID(), gameTime + MINING_TIMER_GRACE_TICKS);
    }

    /**
     * TX-00-NOMI01⑪：ノミへ直接手を伸ばした（話しかけた）ときの応答。
     * 問いの形をゲームは取らない——手を伸ばすこと自体が「何を待っていたのか」になる。
     * 核心は濁す正典なので、答えは1度だけ。二度目以降は何も言わない（正典に無い応答を捏造しない）。
     */
    public static void noteSpokenTo(ServerPlayer player) {
        PlayerNomiState current = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        if (!current.met() || current.said("waiting_core")) {
            return;
        }
        PlayerNomiState.Editor state = current.edit();
        say(player, state, "waiting_core", "ノミ「待ってたのは……まあ、あんたみたいな、誰かだよ。」");
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
    }

    /**
     * serverが開いたことを観測できた読書。mod/vanilla/Patchouliの書物画面はclient close echoで解除し、
     * echo未到着時も移動で解除する保守的な停止として扱う。戦闘・採掘と読書が重なっても読書停止を消さない。
     */
    public static void noteReadingObserved(ServerPlayer player) {
        READING_OBSERVED.add(player.getUUID());
    }

    public static void noteReadingClosed(ServerPlayer player) {
        READING_OBSERVED.remove(player.getUUID());
    }

    public static void clearObservedActivity(ServerPlayer player) {
        UUID id = player.getUUID();
        COMBAT_TIMER_UNTIL.remove(id);
        MINING_TIMER_UNTIL.remove(id);
        READING_OBSERVED.remove(id);
        RESCUE_LINE_TIMES.remove(id);
    }

    public static void onAttackEntity(net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            noteCombatActivity(player, player.serverLevel().getGameTime());
        }
    }

    public static void onLivingIncomingDamage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event) {
        // 落下・毒・仙人掌などの環境ダメージは戦闘停止へ混ぜない。getEntityは投射物でも責任主体を返す。
        boolean combatDamage = event.getSource().getEntity() != null
                && event.getSource().getEntity() != event.getEntity();
        if (!combatDamage) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer victim && !victim.level().isClientSide()) {
            noteCombatActivity(victim, victim.serverLevel().getGameTime());
        }
        if (event.getSource().getEntity() instanceof ServerPlayer attacker && !attacker.level().isClientSide()) {
            noteCombatActivity(attacker, attacker.serverLevel().getGameTime());
        }
    }

    public static void onBlockBreak(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && !player.level().isClientSide()) {
            noteMiningActivity(player, player.serverLevel().getGameTime());
        }
    }

    public static void onRightClickItem(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (event.getItemStack().is(Items.WRITTEN_BOOK) || event.getItemStack().is(Items.WRITABLE_BOOK)
                || isPatchouliBookItem(event.getItemStack())) {
            noteReadingObserved(player);
        }
        if (event.getItemStack().getItem() instanceof BowItem
                || event.getItemStack().getItem() instanceof CrossbowItem
                || event.getItemStack().getItem() instanceof TridentItem) {
            noteCombatActivity(player, player.serverLevel().getGameTime());
        }
    }

    private static boolean isPatchouliBookItem(net.minecraft.world.item.ItemStack stack) {
        // soft dependencyなのでclass参照ではなく名前だけを見る。Patchouli非導入でもItemクラス解決を増やさない。
        return "vazkii.patchouli.common.item.ItemModBook".equals(stack.getItem().getClass().getName());
    }

    public static void onArrowLoose(net.neoforged.neoforge.event.entity.player.ArrowLooseEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            noteCombatActivity(player, player.serverLevel().getGameTime());
        }
    }

    public static void onLeftClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide()) {
            noteMiningActivity(player, player.serverLevel().getGameTime());
        }
    }

    /** ServerPlayerGameModeが採掘継続中に毎tick進捗計算するため、長時間採掘もserver観測で止められる。 */
    public static void onBreakSpeed(net.neoforged.neoforge.event.entity.player.PlayerEvent.BreakSpeed event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.level().isClientSide() && event.getPosition().isPresent()) {
            noteMiningActivity(player, player.serverLevel().getGameTime());
        }
    }

    public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearObservedActivity(player);
        }
    }

    public static void onPlayerChangedDimension(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearObservedActivity(player);
        }
    }

    public static void onPlayerRespawn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearObservedActivity(player);
        }
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        COMBAT_TIMER_UNTIL.clear();
        MINING_TIMER_UNTIL.clear();
        READING_OBSERVED.clear();
    }

    /** VS-21：未完の小遭遇でも同じ没腐コンパス演出を再利用する。 */
    public static void showStagnationCue(ServerPlayer player, double length) {
        showDirectionCue(player, anchor("stagnant_hollow"), length);
    }

    /** S2-04：月下の小島と浅瀬では、装置ではなく林側の着岸点を復帰目標にする。 */
    public static BlockPos recoveryTarget(ServerPlayer player) {
        if (!isMoonlitTravelArea(player)) {
            return anchor("stagnant_hollow");
        }
        var forest = UnderstoryContentManager.reefLayout(MOON_FOREST);
        if (forest == null || forest.anchor("west_shallows_edge") == null) {
            return anchor("stagnant_hollow");
        }
        var pos = forest.anchor("west_shallows_edge").position();
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    public static boolean isMoonlitTravelArea(ServerPlayer player) {
        var islet = UnderstoryContentManager.reefLayout(MOONLIT_ISLET);
        if (islet == null) {
            return false;
        }
        var center = islet.center();
        double rx = Math.max(1, islet.terrain().radiusX() + 8);
        double rz = Math.max(1, islet.terrain().radiusZ() + 8);
        double dx = (player.getX() - center.x()) / rx;
        double dz = (player.getZ() - center.z()) / rz;
        boolean onOrNearIslet = dx * dx + dz * dz <= 1.2D;
        boolean inSwimShallows = player.getX() >= 282.0D && player.getX() <= 324.0D
                && player.getZ() >= 66.0D && player.getZ() <= 122.0D;
        return onOrNearIslet || inSwimShallows;
    }

    /** 小島側の環境再提示。プレイヤーから魔法の線を引かず、浅瀬の標と林側の灯りそのものを瞬かせる。 */
    private static void showMoonlitEnvironmentCue(ServerPlayer player, BlockPos target, boolean stronger) {
        ResourceLocation markerId = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moonlit_islet/shallows_marker");
        var markerPlacement = UnderstoryContentManager.placements().get(markerId);
        if (markerPlacement != null) {
            com.understory.salvage.ContentPlacementService.resolvePosition(markerPlacement)
                    .ifPresent(pos -> sendLandmarkParticles(player,
                            new BlockPos(pos.x(), pos.y(), pos.z()), stronger ? 5 : 3));
        }
        if (target != null) {
            sendLandmarkParticles(player, target, stronger ? 5 : 3);
        }
    }

    private static void sendLandmarkParticles(ServerPlayer player, BlockPos pos, int count) {
        for (int i = 0; i < count; i++) {
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
                    pos.getX() + 0.5D, pos.getY() + 0.7D + i * 0.65D, pos.getZ() + 0.5D,
                    1, 0.06D, 0.06D, 0.06D, 0.0D);
        }
    }

    private static void showDirectionCue(ServerPlayer player, BlockPos target, double length) {
        if (target == null) {
            return;
        }
        Vec3 start = player.position().add(0.0, 1.0, 0.0);
        Vec3 direction = Vec3.atCenterOf(target).subtract(player.position());
        direction = new Vec3(direction.x, 0.0, direction.z);
        if (direction.lengthSqr() < 1.0E-4) {
            return;
        }
        direction = direction.normalize();
        for (int i = 1; i <= 6; i++) {
            Vec3 point = start.add(direction.scale(length * i / 6.0));
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, false, point.x, point.y, point.z, 2, 0.05, 0.05, 0.05, 0.0);
        }
    }

    private static String explicitDirectionLine(ServerPlayer player) {
        BlockPos stagnation = recoveryTarget(player);
        if (stagnation == null) {
            return "ノミ「淀みへ向かえ。まっすぐだ」";
        }
        double dx = stagnation.getX() - player.getX();
        double dz = stagnation.getZ() - player.getZ();
        String eastWest = dx >= 0 ? "東" : "西";
        String northSouth = dz >= 0 ? "南" : "北";
        String dominant = Math.abs(dx) >= Math.abs(dz) ? eastWest : northSouth;
        return isMoonlitTravelArea(player)
                ? "ノミ「林は" + dominant + "だ。浅瀬を辿って戻れ」"
                : "ノミ「淀みは" + dominant + "だ。灯りを背にして進め」";
    }

    private static NomiEntity ensureNomi(ServerLevel level, ServerPlayer player, PlayerNomiState.Editor state, Vec3 spawnPosition, boolean pullToPlayer) {
        NomiEntity nomi = findNomi(level, player, state);
        if (nomi == null) {
            nomi = new NomiEntity(com.understory.foreign.UnderstoryEntities.NOMI.get(), level);
            nomi.moveTo(spawnPosition.x, spawnPosition.y, spawnPosition.z, player.getYRot(), 0.0F);
            // 演出NPCとして初期所有するだけなので、バニラの調教実績を誤発火させない。
            nomi.setTame(true, false);
            nomi.setOwnerUUID(player.getUUID());
            nomi.setOrderedToSit(false);
            nomi.setPersistenceRequired();
            if (!level.addFreshEntity(nomi)) {
                return null;
            }
            state.setEntityUuid(nomi.getUUID().toString());
        }
        if (nomi.getOwnerUUID() == null || !nomi.getOwnerUUID().equals(player.getUUID())) {
            nomi.discard();
            state.setEntityUuid("");
            return null;
        }
        nomi.setNoAi(!state.met());
        // 命名は個人層を正本にする。旧実体が残っていても、再構成した新しいノミへ同じ名を戻す。
        String storedName = state.customName();
        if (!storedName.isEmpty()) {
            nomi.setCustomName(Component.literal(storedName));
        } else if (nomi.getCustomName() != null) {
            state.setCustomName(nomi.getCustomName().getString());
        }
        if (pullToPlayer && nomi.distanceToSqr(player) > 32.0 * 32.0) {
            nomi.teleportTo(player.getX() + 1.0, player.getY(), player.getZ() + 1.0);
        }
        return nomi;
    }

    private static NomiEntity findNomi(ServerLevel level, ServerPlayer player, PlayerNomiState.Editor state) {
        if (!state.entityUuid().isEmpty()) {
            try {
                Entity entity = level.getEntity(UUID.fromString(state.entityUuid()));
                if (entity instanceof NomiEntity nomi && !nomi.isRemoved() && player.getUUID().equals(nomi.getOwnerUUID())) {
                    return nomi;
                }
            } catch (IllegalArgumentException ignored) {
                state.setEntityUuid("");
            }
        }
        List<NomiEntity> nearby = level.getEntitiesOfClass(
                NomiEntity.class,
                AABB.ofSize(player.position(), 96.0, 32.0, 96.0),
                nomi -> !nomi.isRemoved() && player.getUUID().equals(nomi.getOwnerUUID()));
        if (!nearby.isEmpty()) {
            NomiEntity first = nearby.get(0);
            state.setEntityUuid(first.getUUID().toString());
            for (int i = 1; i < nearby.size(); i++) {
                nearby.get(i).discard();
            }
            return first;
        }
        return null;
    }

    /** 拾得確定後の記録開始と由来の嗅ぎ分け。冊子の器自体は VS-22 へ残す。 */
    public static void onSalvagePicked(ServerPlayer player, ItemStack stack, OriginData origin) {
        onSalvagePicked(player, stack, origin, false);
    }

    /** VS-21：窪地で露出した由来物だけ、待ち続けた時間を終わらせた説明へ分岐する。 */
    public static void onSalvagePicked(ServerPlayer player, ItemStack stack, OriginData origin, boolean smallEncounterExposed) {
        PlayerNomiState.Editor state = editState(player);
        try {
            recordSalvage(player, state, stack, origin);
            if (!state.salvageLogStarted()) {
                state.setSalvageLogStarted(true);
            }
            if (state.met() && !state.said("salvage_log")) {
                say(player, state, "salvage_log", "ノミ「拾った物は、おれが覚えておく」");
            }
            if (!state.met()) {
                return;
            }
            long gameTime = player.serverLevel().getGameTime();
            boolean throttled = gameTime - state.lastSniffGameTime() < 100L;
            if (stack.is(UnderstoryItems.RUNE_FRAGMENT.get())) {
                if (!state.sniffed("rune_fragment")) {
                    state.setSniffed("rune_fragment", true);
                    state.setLastSniffGameTime(gameTime);
                    say(player, state, "sniff_rune_fragment", "ノミ「……おれも、読めない字だ。」");
                }
                return;
            }
            if (origin == null) {
                if (!state.sniffed("world_object") && !throttled) {
                    state.setSniffed("world_object", true);
                    state.setLastSniffGameTime(gameTime);
                    say(player, state, "sniff_world_object", "ノミ「それ、あんたの世界の物だね。……おれには、そういうのが分かるんだ。」");
                }
                return;
            }
            boolean own = origin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(false);
            if (smallEncounterExposed) {
                state.setLastSniffGameTime(gameTime);
                if (own) {
                    state.setSniffed("encounter_own", true);
                    say(player, state, "sniff_encounter_own", "ノミ「届くはずだった場所があったんだ。……あんたを、待ってた。」");
                } else {
                    state.setSniffed("encounter_other", true);
                    say(player, state, "sniff_encounter_other", "ノミ「届くはずだった場所があったんだ。……届くのを、ずっと待ってた。」");
                }
                return;
            }
            boolean firstOfKind = own ? !state.sniffed("own") : !state.sniffed("other");
            if (!firstOfKind && throttled) {
                return;
            }
            if (own) {
                state.setSniffed("own", true);
                state.setLastSniffGameTime(gameTime);
                say(player, state, "sniff_own", "ノミ「これ、あんたが捨てたやつだ。……覚えてるか？」");
            } else {
                state.setSniffed("other", true);
                state.setLastSniffGameTime(gameTime);
                say(player, state, "sniff_other", "ノミ「誰かの宝物だった」");
            }
        } finally {
            player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
        }
    }

    private static void recordSalvage(ServerPlayer player, PlayerNomiState.Editor state, ItemStack stack, OriginData origin) {
        if (stack.isEmpty()) {
            return;
        }
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        long gameTime = player.serverLevel().getGameTime();
        String originKind = "";
        if (origin != null) {
            boolean own = origin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(false);
            originKind = own ? "own" : "other";
        }
        state.recordSalvage(itemId, stack.getCount(), gameTime, originKind);
    }

    private static void say(ServerPlayer player, PlayerNomiState.Editor state, String key, String line) {
        player.sendSystemMessage(Component.literal(line));
        state.setLastMessage(key, line);
        state.setSaid(key, true);
    }

    private static Vec3 personalOffset(UUID owner) {
        double angle = Integer.toUnsignedLong(owner.hashCode()) % 256L / 256.0 * Math.PI * 2.0;
        return new Vec3(Math.cos(angle) * 0.9, 0.0, Math.sin(angle) * 0.9);
    }

    private static Vec3 surfacePosition(ServerLevel level, BlockPos column) {
        int surfaceY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        return new Vec3(column.getX() + 0.5, Math.max(column.getY(), surfaceY) + 0.1, column.getZ() + 0.5);
    }

    public static BlockPos anchor(String name) {
        ReefLayoutDefinitions.ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            return null;
        }
        ReefLayoutDefinitions.LayoutAnchor anchor = beach.anchor(name);
        if (anchor == null) {
            return null;
        }
        return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    /** 検証用に現在のノミを返す。実装の一般経路は ensureNomi 側で再構成する。 */
    public static NomiEntity currentNomi(ServerPlayer player) {
        PlayerNomiState.Editor state = editState(player);
        NomiEntity nomi = findNomi(player.serverLevel(), player, state);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
        return nomi;
    }
}
