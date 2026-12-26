package com.understory.music;

import com.understory.attachment.PlayerChapterStates;
import com.understory.chapter.ChapterProgressData;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.network.MusicDirectionSyncPayload;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * MUS-01：docs/80 §8 のserver音楽意味状態サービス。boss/抑制を毎tick、探索を20tickごとに評価し、
 * 変化時即時・heartbeat 100tickで `MusicDirectionSyncPayload` を送る。serverは音を直接発火しない。
 */
public final class MusicDirectionService {
    private static final int HEARTBEAT_TICKS = 100;
    private static final int EXPLORATION_EVAL_TICKS = 20;
    private static final int ENTRY_START_WINDOW_TICKS = 2;
    private static final int POST_BOSS_EXPLORATION_DELAY_TICKS = 200;
    private static final int UPPER_REGION_ADVANCE_TICKS = 100;
    private static final double MOONWOLF_WITNESS_RADIUS = 60.0D;

    public enum Scene {
        NONE,
        EXPLORATION,
        BOSS_COMBAT,
        BOSS_INTERMISSION,
        BOSS_OUTRO
    }

    public enum Suppression {
        NONE,
        SILENCE_ZONE,
        UNSCORED_BOSS,
        ENDING_BLACKOUT
    }

    public enum EntryMode {
        START,
        RESUME
    }

    /** playerごとの送信・episode runtime。saveしない（docs/80 §7.4）。 */
    private static final class PlayerMusic {
        int nextSerial;
        long lastSentAt = Long.MIN_VALUE;
        Scene sentScene = Scene.NONE;
        Suppression sentSuppression = Suppression.NONE;
        Optional<ResourceLocation> sentTrack = Optional.empty();
        int sentSerial;
        EntryMode sentEntry = EntryMode.RESUME;
        boolean everSent;

        // boss episode runtime——combatへ入るたびに新しいserialを引き、継続中は使い回す
        int bossEpisodeSerial = -1;

        // outro episode runtime——outro instanceごとに1度だけ引く
        int outroSerial = -1;
        long outroStartedAtSeen = Long.MIN_VALUE;
        // suppressionで中断されたoutro instanceのstartedAt——解除後も同じepisodeを提示しない（docs/80 §8.8）
        long outroInterruptedAt = Long.MIN_VALUE;

        // 探索episode runtime
        boolean explorationEpisodeActive;
        ResourceLocation explorationTrack;
        long explorationEpisodeEndsAt;
        int explorationEpisodeSerial;
        long explorationEpisodeStartedAt;
        long nextExplorationCandidateAt = Long.MIN_VALUE;
        boolean initialDelaySet;
        boolean explorationEpisodeEverStarted;
        boolean wasInDimension;
        int lastRegionPriority;
    }

    /** bossごとのoutro runtime。saveしない（docs/80 §8.4）。 */
    private static final class BossOutro {
        long startedAt;
        long endsAt;
    }

    /** bossごとのcombat epoch runtime。server restartでは「過去完了」として初期化する。 */
    private static final class BossEpoch {
        boolean combatObserved;
        long epochStartedAt = Long.MIN_VALUE;
        boolean everCompleted;
        boolean initialized;
    }

    private static final Map<UUID, PlayerMusic> players = new HashMap<>();
    private static final Map<String, BossEpoch> bossEpochs = new HashMap<>();
    private static final Map<String, BossOutro> bossOutros = new HashMap<>();
    // outro遷移検出のための直前状態。初回観測はbaselineで発火しない（docs/80 §8.4）
    private static final Map<String, String> bossLastStates = new HashMap<>();

    private MusicDirectionService() {
    }

    // ===== イベント入口 =====

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        observeBossEpochs(server, now);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            evaluatePlayer(player, level, now);
        }
        players.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        players.remove(event.getEntity().getUUID());
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        players.clear();
        bossEpochs.clear();
        bossOutros.clear();
        bossLastStates.clear();
    }

    // ===== boss epoch観測 =====

    private static void observeBossEpochs(MinecraftServer server, long now) {
        MoonWolfData wolf = MoonWolfService.data(server);
        updateEpoch(bossEpochs.computeIfAbsent("moonwolf", id -> new BossEpoch()),
                wolf.state() == MoonWolfData.CombatState.ENGAGED,
                wolf.state() == MoonWolfData.CombatState.INTERLUDE,
                wolf.state() == MoonWolfData.CombatState.COMPLETED,
                wolf.state() == MoonWolfData.CombatState.PATROL,
                now);
        observeWolfOutro(wolf.state(), now);
        UnreadShipEncounterData ship = UnreadShipEncounterService.data(server);
        updateEpoch(bossEpochs.computeIfAbsent("unread_ship", id -> new BossEpoch()),
                ship.state().combatActive(),
                ship.state() == UnreadShipEncounterData.EncounterState.INTERMISSION,
                ship.state() == UnreadShipEncounterData.EncounterState.COMPLETED,
                ship.state() == UnreadShipEncounterData.EncounterState.IDLE,
                now);
        observeShipOutro(ship.state(), now);
    }

    /** Chapter 1——RETURNING_LIGHTへの遷移でoutroを開始する（docs/80 §8.4）。PATROLリセットでruntimeを破棄。 */
    private static void observeWolfOutro(MoonWolfData.CombatState state, long now) {
        String prev = bossLastStates.get("moonwolf");
        bossLastStates.put("moonwolf", state.name());
        if (prev == null) {
            return;
        }
        if (!MoonWolfData.CombatState.RETURNING_LIGHT.name().equals(prev)
                && state == MoonWolfData.CombatState.RETURNING_LIGHT) {
            startOutro("moonwolf", now);
        }
        if (state == MoonWolfData.CombatState.PATROL) {
            bossOutros.remove("moonwolf");
        }
    }

    /** Chapter 2——combat active状態またはintermissionからCOMPLETEDへの遷移でoutroを開始する（docs/80 §8.4）。 */
    private static void observeShipOutro(UnreadShipEncounterData.EncounterState state, long now) {
        String prev = bossLastStates.get("unread_ship");
        bossLastStates.put("unread_ship", state.name());
        if (prev == null) {
            return;
        }
        boolean prevCombatLike = !UnreadShipEncounterData.EncounterState.COMPLETED.name().equals(prev)
                && !UnreadShipEncounterData.EncounterState.IDLE.name().equals(prev);
        if (prevCombatLike && state == UnreadShipEncounterData.EncounterState.COMPLETED) {
            startOutro("unread_ship", now);
        }
        if (state == UnreadShipEncounterData.EncounterState.IDLE) {
            bossOutros.remove("unread_ship");
        }
    }

    /** catalogにoutro segmentがあるbossだけruntimeを作る。ない場合は完了後そのまま探索へ戻る（docs/80 §8.4）。 */
    private static void startOutro(String bossKey, long now) {
        int duration = outroDurationTicks(bossKey);
        if (duration <= 0) {
            return;
        }
        BossOutro outro = new BossOutro();
        outro.startedAt = now;
        outro.endsAt = now + duration;
        bossOutros.put(bossKey, outro);
    }

    private static int outroDurationTicks(String bossKey) {
        ResourceLocation track = switch (bossKey) {
            case "moonwolf" -> BOSS01_TRACK;
            case "unread_ship" -> BOSS02_TRACK;
            default -> null;
        };
        if (track == null) {
            return -1;
        }
        return MusicTrackCatalog.track(track)
                .flatMap(entry -> entry.segment(MusicTrackCatalog.SegmentKey.OUTRO))
                .map(MusicTrackCatalog.Segment::durationTicks)
                .orElse(-1);
    }


    private static void updateEpoch(BossEpoch epoch, boolean combat, boolean midEngagement, boolean completed, boolean resetState, long now) {
        if (!epoch.initialized) {
            // サービス起動後の最初の観測はrestart後の進行中状態かもしれない——過去完了として扱い、
            // entry=STARTへ誤って戻さない（docs/80 §8.3）。実用上server起動直後の開戦はありえない。
            // combatまたはintermissionの途中で初回観測した場合は進行中engagementの証拠なので、
            // resetまでepoch開始を抑止する——抑止しないとintermission明けのcombat復帰が
            // rising edgeへ見えてintroが鳴り直る（combatObservedはintermission中falseへ戻るため）
            epoch.initialized = true;
            epoch.combatObserved = combat;
            if (combat || midEngagement) {
                epoch.everCompleted = true;
            }
            return;
        }
        if (combat && !epoch.combatObserved && !epoch.everCompleted && epoch.epochStartedAt == Long.MIN_VALUE) {
            epoch.epochStartedAt = now;
        }
        epoch.combatObserved = combat;
        if (completed) {
            epoch.everCompleted = true;
        }
        if (resetState) {
            // 非戦闘への巻き戻しでepochは終わる（docs/80 §8.3）——完了の有無に関わらず閉じる。
            // 敗北・全滅で再戦になったときも新しいepochとして開戦し、introが鳴る
            epoch.epochStartedAt = Long.MIN_VALUE;
            epoch.everCompleted = false;
        }
    }

    static long epochStartedAt(String bossKey) {
        BossEpoch epoch = bossEpochs.get(bossKey);
        return epoch == null ? Long.MIN_VALUE : epoch.epochStartedAt;
    }

    // ===== player評価 =====

    private static void evaluatePlayer(ServerPlayer player, ServerLevel level, long now) {
        UUID id = player.getUUID();
        PlayerMusic music = players.computeIfAbsent(id, key -> new PlayerMusic());

        boolean inDimension = player.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL;
        boolean justEnteredDimension = inDimension && !music.wasInDimension;
        music.wasInDimension = inDimension;

        Suppression suppression = Suppression.NONE;
        if (inDimension && !player.isSpectator()) {
            if (isBlackoutAudience(player, now)) {
                suppression = Suppression.ENDING_BLACKOUT;
            } else if (silenceZoneProvider != null && silenceZoneProvider.inSilenceZone(player)) {
                suppression = Suppression.SILENCE_ZONE;
            }
        }

        Scene scene;
        Optional<ResourceLocation> trackId = Optional.empty();
        EntryMode entry = EntryMode.RESUME;
        int serial = music.sentSerial;
        int elapsed = 0;

        if (!inDimension || player.isSpectator()) {
            scene = Scene.NONE;
            endExplorationEpisode(music, now);
        } else {
            BossAssessment boss = assessBoss(player, level, now);
            if (boss != null && boss.scene() == Scene.BOSS_OUTRO) {
                BossOutro outro = bossOutros.get(boss.bossKey());
                if (outro != null && music.outroInterruptedAt == outro.startedAt) {
                    // suppressionで中断されたoutroはserver側でも終了扱い——解除後のdirectionで提示しない（docs/80 §8.8）
                    boss = null;
                }
            }
            if (boss != null) {
                endExplorationEpisode(music, now);
                scene = boss.scene();
                trackId = boss.trackId();
                if (scene == Scene.BOSS_OUTRO && suppression != Suppression.NONE) {
                    BossOutro outro = bossOutros.get(boss.bossKey());
                    if (outro != null) {
                        music.outroInterruptedAt = outro.startedAt;
                    }
                }
                if (scene == Scene.BOSS_COMBAT) {
                    // intermissionは同じengagementの一部——combatへ戻るだけではserialを更新しない。
                    // 新しいserialを引くのは探索/NONEなどengagement外からの進入だけ（docs/80 §8.3）。
                    // ただしintermission中に初めてwitnessになったplayerはserialを持たない——
                    // そのplayerにとっての最初のboss episodeなのでここで採番する
                    boolean outsideEngagement = music.sentScene != Scene.BOSS_COMBAT
                            && music.sentScene != Scene.BOSS_INTERMISSION;
                    if (outsideEngagement || music.bossEpisodeSerial < 0) {
                        music.bossEpisodeSerial = music.nextSerial++;
                    }
                    serial = music.bossEpisodeSerial;
                    long epochStart = epochStartedAt(boss.bossKey());
                    if (epochStart != Long.MIN_VALUE && now - epochStart <= ENTRY_START_WINDOW_TICKS) {
                        entry = EntryMode.START;
                    }
                } else if (scene == Scene.BOSS_OUTRO) {
                    // outroはinstanceごとに1度だけserialを引く。boss loopと同じepisodeではない——
                    // 有限episodeとしてclientの冪等・中断規則へ載せる（docs/80 §8.3/§8.4）
                    BossOutro outro = bossOutros.get(boss.bossKey());
                    if (outro != null) {
                        if (music.outroSerial < 0 || music.outroStartedAtSeen != outro.startedAt) {
                            music.outroSerial = music.nextSerial++;
                            music.outroStartedAtSeen = outro.startedAt;
                        }
                        serial = music.outroSerial;
                        elapsed = (int) Math.min(Integer.MAX_VALUE, now - outro.startedAt);
                    } else {
                        serial = music.sentSerial;
                    }
                } else {
                    serial = music.bossEpisodeSerial >= 0 ? music.bossEpisodeSerial : music.sentSerial;
                }
            } else {
                // bossを抜けた直後の探索再開は余韻を切らないよう遅らせる（docs/80 §8.5）
                if ((music.sentScene == Scene.BOSS_COMBAT || music.sentScene == Scene.BOSS_INTERMISSION
                        || music.sentScene == Scene.BOSS_OUTRO) && music.everSent) {
                    music.nextExplorationCandidateAt = Math.max(music.nextExplorationCandidateAt,
                            now + POST_BOSS_EXPLORATION_DELAY_TICKS);
                }
                scene = Scene.EXPLORATION;
                ExplorationOutcome outcome = assessExploration(player, level, music, now, suppression, justEnteredDimension);
                trackId = outcome.trackId();
                serial = outcome.serial(music);
                elapsed = outcome.elapsedTicks();
            }
        }

        boolean changed = !music.everSent
                || scene != music.sentScene
                || suppression != music.sentSuppression
                || !trackId.equals(music.sentTrack)
                || serial != music.sentSerial
                || entry != music.sentEntry;
        boolean heartbeatDue = now - music.lastSentAt >= HEARTBEAT_TICKS;
        if (changed || heartbeatDue) {
            PacketDistributor.sendToPlayer(player, new MusicDirectionSyncPayload(
                    scene.ordinal(), suppression.ordinal(), trackId, serial, entry.ordinal(), elapsed));
            music.everSent = true;
            music.lastSentAt = now;
            music.sentScene = scene;
            music.sentSuppression = suppression;
            music.sentTrack = trackId;
            music.sentSerial = serial;
            music.sentEntry = entry;
        }
    }

    // ===== boss audience =====

    private record BossAssessment(Scene scene, Optional<ResourceLocation> trackId, String bossKey) {
    }

    private static final ResourceLocation BOSS01_TRACK = ResourceLocation.fromNamespaceAndPath("understory", "boss01");
    private static final ResourceLocation BOSS02_TRACK = ResourceLocation.fromNamespaceAndPath("understory", "boss02");

    private static BossAssessment assessBoss(ServerPlayer player, ServerLevel level, long now) {
        MinecraftServer server = level.getServer();
        MoonWolfData wolf = MoonWolfService.data(server);
        UnreadShipEncounterData ship = UnreadShipEncounterService.data(server);

        boolean wolfParticipant = wolf.isParticipant(player.getUUID());
        double wolfDistanceSqr = player.distanceToSqr(Vec3.atCenterOf(MoonWolfService.arenaCenter()));
        boolean wolfWitness = wolfDistanceSqr <= MOONWOLF_WITNESS_RADIUS * MOONWOLF_WITNESS_RADIUS;

        // participantは次元内ならarena外一時離脱でも対象（docs/80 §8.2）——ただし機械的intermissionではwitness境界で切る
        if (wolf.state() == MoonWolfData.CombatState.ENGAGED && (wolfParticipant || wolfWitness)) {
            return new BossAssessment(Scene.BOSS_COMBAT, Optional.of(BOSS01_TRACK), "moonwolf");
        }
        if (wolf.state() == MoonWolfData.CombatState.INTERLUDE && wolfWitness) {
            return new BossAssessment(Scene.BOSS_INTERMISSION, Optional.empty(), "moonwolf");
        }
        // outro——observer境界はcombatと同じ（docs/80 §8.2）。状態はcombat/intermissionと排他
        BossOutro wolfOutro = bossOutros.get("moonwolf");
        if (wolfOutro != null && now < wolfOutro.endsAt && (wolfParticipant || wolfWitness)) {
            return new BossAssessment(Scene.BOSS_OUTRO, Optional.of(BOSS01_TRACK), "moonwolf");
        }
        // 未読の座礁船——MUS-03で正式track接続。空track移行形は削除した（docs/80 §10.3）
        boolean shipParticipant = ship.isParticipant(player.getUUID());
        boolean shipWitness = UnreadShipEncounterService.insideBossArena(player.blockPosition());
        if (ship.state().combatActive() && (shipParticipant || shipWitness)) {
            return new BossAssessment(Scene.BOSS_COMBAT, Optional.of(BOSS02_TRACK), "unread_ship");
        }
        if (ship.state() == UnreadShipEncounterData.EncounterState.INTERMISSION && shipWitness) {
            return new BossAssessment(Scene.BOSS_INTERMISSION, Optional.empty(), "unread_ship");
        }
        BossOutro shipOutro = bossOutros.get("unread_ship");
        if (shipOutro != null && now < shipOutro.endsAt && (shipParticipant || shipWitness)) {
            return new BossAssessment(Scene.BOSS_OUTRO, Optional.of(BOSS02_TRACK), "unread_ship");
        }
        return null;
    }

    // ===== 探索episode scheduler =====

    private record ExplorationOutcome(Optional<ResourceLocation> trackId, int serialOverride, int elapsedTicks) {
        int serial(PlayerMusic music) {
            return serialOverride >= 0 ? serialOverride : music.sentSerial;
        }
    }

    private static ExplorationOutcome assessExploration(ServerPlayer player, ServerLevel level, PlayerMusic music, long now,
                                                        Suppression suppression, boolean justEnteredDimension) {
        if (!music.initialDelaySet) {
            music.initialDelaySet = true;
            music.nextExplorationCandidateAt = now + 160L + ThreadLocalRandom.current().nextInt(241);
        }

        int regionPriority = regionPriority(player, level);
        if (!music.explorationEpisodeActive && suppression == Suppression.NONE) {
            // 無音待ち中に上位の探索領域へ入った場合だけ次回開始を100tick後へ繰り上げる（docs/80 §8.5）。
            // 次元外からの進入は「無領域から上位領域への進入」とみなす。login直後の初回遅延へは適用しない。
            boolean upperEntry = justEnteredDimension || regionPriority > music.lastRegionPriority;
            if (upperEntry && music.explorationEpisodeEverStarted
                    && music.nextExplorationCandidateAt - now > UPPER_REGION_ADVANCE_TICKS) {
                music.nextExplorationCandidateAt = now + UPPER_REGION_ADVANCE_TICKS;
            }
        }
        music.lastRegionPriority = regionPriority;

        if (music.explorationEpisodeActive) {
            if (now >= music.explorationEpisodeEndsAt || suppression != Suppression.NONE) {
                endExplorationEpisode(music, now);
            } else {
                int elapsed = (int) Math.min(Integer.MAX_VALUE, now - music.explorationEpisodeStartedAt);
                return new ExplorationOutcome(Optional.ofNullable(music.explorationTrack), music.explorationEpisodeSerial, elapsed);
            }
        }

        boolean due = now >= music.nextExplorationCandidateAt;
        // 開始評価は20tick境界へ揃える。本番ではnow=gameTimeなので境界は同じ——検証では指定時刻で決定的に進む
        if (due && suppression == Suppression.NONE && now % EXPLORATION_EVAL_TICKS == 0) {
            MusicTrackCatalog.Track track = chooseExplorationTrack(player, level, regionPriority);
            if (track != null) {
                int serial = music.nextSerial++;
                int duration = track.segment(MusicTrackCatalog.SegmentKey.BODY)
                        .map(MusicTrackCatalog.Segment::durationTicks).orElse(0);
                music.explorationEpisodeActive = true;
                music.explorationEpisodeEverStarted = true;
                music.explorationTrack = track.id();
                music.explorationEpisodeSerial = serial;
                music.explorationEpisodeStartedAt = now;
                music.explorationEpisodeEndsAt = now + duration;
                return new ExplorationOutcome(Optional.of(track.id()), serial, 0);
            }
        }
        return new ExplorationOutcome(Optional.empty(), -1, 0);
    }

    /** 村=3、章テーマ（港/月の林）=2、共通=1、次元外/無領域=0。 */
    private static int regionPriority(ServerPlayer player, ServerLevel level) {
        boolean chapterRescued = ChapterProgressData.get(level.getServer())
                .chapter(ChapterProgressData.CHAPTER01_CANONICAL).worldEffectsApplied;
        if (chapterRescued && nearVillage(player.blockPosition())) {
            return 3;
        }
        String reefId = ZoneResolver.resolveReefId(level.getServer(), level.dimension(), player.blockPosition());
        if ("unread_harbor".equals(reefId) || "moon_forest".equals(reefId)) {
            return 2;
        }
        return 1;
    }

    private static void endExplorationEpisode(PlayerMusic music, long now) {
        if (!music.explorationEpisodeActive) {
            return;
        }
        music.explorationEpisodeActive = false;
        music.explorationTrack = null;
        music.nextExplorationCandidateAt = Math.max(music.nextExplorationCandidateAt,
                now + 600L + ThreadLocalRandom.current().nextInt(1201));
    }

    /** docs/80 §8.5——村 > 章テーマ > 共通環境曲。村優先は現行のrescued条件と42ブロック判定を変えない。 */
    private static MusicTrackCatalog.Track chooseExplorationTrack(ServerPlayer player, ServerLevel level, int regionPriority) {
        ResourceLocation id = switch (regionPriority) {
            case 3 -> ResourceLocation.fromNamespaceAndPath("understory", "village");
            case 2 -> {
                String reefId = ZoneResolver.resolveReefId(level.getServer(), level.dimension(), player.blockPosition());
                yield ResourceLocation.fromNamespaceAndPath("understory",
                        "unread_harbor".equals(reefId) ? "theme02" : "theme01");
            }
            default -> ResourceLocation.fromNamespaceAndPath("understory", "amb00");
        };
        return MusicTrackCatalog.track(id).orElse(null);
    }

    private static boolean nearVillage(BlockPos pos) {
        int dx = pos.getX() + 76;
        int dz = pos.getZ() - 8;
        return dx * dx + dz * dz <= 42 * 42;
    }

    // ===== blackout audience =====

    /** docs/80 §8.7——いずれかの章でblackout窓が残り、かつその章でrecordWrittenのplayerだけを抑制する。 */
    private static boolean isBlackoutAudience(ServerPlayer player, long now) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        for (Map.Entry<String, ChapterProgressData.ChapterRecord> entry : progress.chaptersView().entrySet()) {
            String chapterId = entry.getKey();
            ChapterProgressData.ChapterRecord record = entry.getValue();
            boolean windowOpen = record.blackoutTicksRemaining > 0 || (record.blackoutEndsAt >= 0L && now < record.blackoutEndsAt);
            if (windowOpen && PlayerChapterStates.get(player).chapter(chapterId).recordWritten()) {
                return true;
            }
        }
        return false;
    }

    // ===== theme02占有の問い合わせ（港bed交代、docs/80 §8.6） =====

    /** theme02のepisodeが有効な間はtrue。AmbientAudioServiceが港bed発火前に問い合わせる。 */
    public static boolean theme02EpisodeOccupied(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music != null && music.explorationEpisodeActive
                && ResourceLocation.fromNamespaceAndPath("understory", "theme02").equals(music.explorationTrack);
    }

    // ===== silence zone provider（MUS-06で実区画を接続するinterfaceの形だけ） =====

    public interface SilenceZoneProvider {
        boolean inSilenceZone(ServerPlayer player);
    }

    private static SilenceZoneProvider silenceZoneProvider;

    public static void registerSilenceZoneProvider(SilenceZoneProvider provider) {
        silenceZoneProvider = provider;
    }

    // ===== 検証用 =====

    public static int lastSentSerialForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music == null ? -1 : music.sentSerial;
    }

    public static Scene lastSceneForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music == null ? null : music.sentScene;
    }

    public static Suppression lastSuppressionForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music == null ? null : music.sentSuppression;
    }

    public static Optional<ResourceLocation> lastTrackForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music == null ? Optional.empty() : music.sentTrack;
    }

    public static long explorationEpisodeEndsAtForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music == null || !music.explorationEpisodeActive ? Long.MIN_VALUE : music.explorationEpisodeEndsAt;
    }

    /** 検証用——runtimeを初期化する。本番経路では使わない。 */
    public static void clearVerificationState() {
        players.clear();
        bossEpochs.clear();
        bossOutros.clear();
        // 検証ではシナリオ側が意図的にcombat状態を作る——最初の観測をpast-completeへ倒さず、
        // rising edgeを本物の開戦として扱えるよう初期化済みの空epochを置く
        for (String key : java.util.List.of("moonwolf", "unread_ship")) {
            BossEpoch epoch = new BossEpoch();
            epoch.initialized = true;
            bossEpochs.put(key, epoch);
        }
        // outro遷移検出のbaselineを迂回——非発火状態を直前として置き、
        // シナリオが直接RETURNING_LIGHT/COMPLETEDへ置いても遷移として検出できるようにする
        bossLastStates.put("moonwolf", MoonWolfData.CombatState.PATROL.name());
        bossLastStates.put("unread_ship", UnreadShipEncounterData.EncounterState.IDLE.name());
    }

    /** 検証用——restart後の未初期化epochを再現する。 */
    public static void uninitializeEpochForVerification(String bossKey) {
        bossEpochs.remove(bossKey);
    }

    /** 検証用——outro runtimeの観測。 */
    public static long outroEndsAtForVerification(String bossKey) {
        BossOutro outro = bossOutros.get(bossKey);
        return outro == null ? Long.MIN_VALUE : outro.endsAt;
    }

    public static long outroStartedAtForVerification(String bossKey) {
        BossOutro outro = bossOutros.get(bossKey);
        return outro == null ? Long.MIN_VALUE : outro.startedAt;
    }

    public static long nextExplorationCandidateAtForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music == null ? Long.MIN_VALUE : music.nextExplorationCandidateAt;
    }

    /** 検証用——送信seriesの観測。heartbeat冪等性のため直近送信内容を返す。 */
    public static boolean everSentForVerification(UUID playerId) {
        PlayerMusic music = players.get(playerId);
        return music != null && music.everSent;
    }

    /** 検証用——次回探索candidateを強制的に近づける。乱数待ちを検証tickへ圧縮するためだけに使う。 */
    public static void bringForwardExplorationCandidateForVerification(UUID playerId, long candidateAt) {
        PlayerMusic music = players.computeIfAbsent(playerId, key -> new PlayerMusic());
        music.nextExplorationCandidateAt = candidateAt;
        music.initialDelaySet = true;
    }

    /** 検証用——指定playerを1回だけ評価する。20tick境界を待たずに同じ評価を指定時刻で進める。boss epochも観測する。 */
    public static void tickPlayerForVerification(ServerPlayer player, ServerLevel level, long now) {
        observeBossEpochs(level.getServer(), now);
        evaluatePlayer(player, level, now);
    }
}
