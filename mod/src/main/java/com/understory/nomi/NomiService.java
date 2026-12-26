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
    static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");
    static final ResourceLocation UNREAD_HARBOR = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "unread_harbor");
    static final ResourceLocation MOONLIT_ISLET = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moonlit_islet");
    static final int STATIONARY_LOST_TICKS = 90 * 20;
    // docs/63 S-5：迷子最終段の発火閾値——standard 270秒・enhanced 180秒（63-U2-Q1承認）。
    // SERVER configで運営が早発化できる。固定値でなくaccessor経由にし、計測ログには実効値を残す。
    static final int STAGE_INTERVAL_TICKS = 90 * 20;
    static final int COMBAT_TIMER_GRACE_TICKS = 5 * 20;
    static final int MINING_TIMER_GRACE_TICKS = 3 * 20;
    static final String TRIGGER_DWELL_90S = "dwell_90s";
    static final String TRIGGER_LOOP_SILT = "loop_silt";
    static final Map<UUID, Long> COMBAT_TIMER_UNTIL = new ConcurrentHashMap<>();
    static final Map<UUID, Long> MINING_TIMER_UNTIL = new ConcurrentHashMap<>();
    static final Set<UUID> READING_OBSERVED = ConcurrentHashMap.newKeySet();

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
                NomiEntity nomi = NomiEntityLifecycle.ensureNomi(level, player, state, surfacePosition(level, seatRock).add(personalOffset(player.getUUID())), false);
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
            ensured = NomiEntityLifecycle.ensureNomi(level, player, state, player.position().add(1.2, 0.0, 1.2), true);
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
                if (!NomiRescueService.evaluateHarborKeeperRescueExchange(player, state, gameTime)
                        && !NomiRescueService.evaluateElderRescueExchange(player, state, gameTime)) {
                    emitPlaceAndProgressLines(player, state);
                }
            }
            NomiLostGuidance.evaluateLostState(player, state, gameTime);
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

    static void resetMotionWindow(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        state.setAnchor(player.getX(), player.getZ());
        state.setStillSince(gameTime);
        state.setLastCell(NomiLostGuidance.zoneKey(player));
        state.setVisitedCells(List.of(NomiLostGuidance.zoneKey(player)));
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

    /**
     * TX-01-SER01＋TX-01-NOMI01（BD-01-052）：救出後に翁へ近づいたときの会話。
     * 翁の一行、間を置いてノミの応答、さらに間を置いて救出後の語り、の3段を`said`キーで逐次発火する。
     * 経過時間はメモリだけに持つ——中断時はsaidキーから段階が復元でき、再接近で続きが出る。
     * 戻り値は「会話の発火または待機中」で、trueの間は場所語りを止める。
     */

    /** プレイヤーの近傍（8m）にいる月見翁を返す。林の丘の縁でも村の農園でも、同じ翁へ効く。 */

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

    static double horizontalDistanceSqr(ServerPlayer player, double x, double z) {
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        return dx * dx + dz * dz;
    }










    static boolean isAimingWeapon(ServerPlayer player) {
        if (!player.isUsingItem()) {
            return false;
        }
        return player.getUseItem().getItem() instanceof BowItem
                || player.getUseItem().getItem() instanceof CrossbowItem
                || player.getUseItem().getItem() instanceof TridentItem;
    }

    static boolean activeUntil(Map<UUID, Long> timers, UUID playerId, long gameTime) {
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
        NomiRescueService.RESCUE_LINE_TIMES.remove(id);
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
        // MUS-05：手持ちバニラWRITTEN_BOOKのreading context検出（docs/80 §12.2）。
        // componentを持たないarbitrary written bookでは鳴らない。writable/patchouliは対象外
        if (event.getItemStack().is(Items.WRITTEN_BOOK)) {
            com.understory.music.ReadingMusicService.noteWrittenBookOpened(player, event.getItemStack());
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

    /** S2-04：月下の小島と浅瀬では、装置ではなく林側の着岸点を復帰目標にする。 */


    /** 小島側の環境再提示。プレイヤーから魔法の線を引かず、浅瀬の標と林側の灯りそのものを瞬かせる。 */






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

    static void say(ServerPlayer player, PlayerNomiState.Editor state, String key, String line) {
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
        NomiEntity nomi = NomiEntityLifecycle.findNomi(player.serverLevel(), player, state);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
        return nomi;
    }

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static void showStagnationCue(ServerPlayer player, double length) {
        NomiLostGuidance.showStagnationCue(player, length);
    }

    public static BlockPos recoveryTarget(ServerPlayer player) {
        return NomiLostGuidance.recoveryTarget(player);
    }

    public static boolean isMoonlitTravelArea(ServerPlayer player) {
        return NomiLostGuidance.isMoonlitTravelArea(player);
    }
}
