package com.understory.encounter;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterGateService;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.UnreadShipEncounterData.EncounterState;
import com.understory.encounter.UnreadShipEncounterData.P3LetterState;
import com.understory.item.UnderstoryItems;
import com.understory.letter.Chapter2LetterItems;
import com.understory.letter.SealedLetterEntity;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.network.OpenBookPayload;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Random;
import java.util.UUID;

/** C2-05：未読の座礁船 boss encounter。開封で装甲を剥がし、P3の差出人のない手紙を届けて完了する。 */
public final class UnreadShipEncounterService {
    public static final String CHAPTER_ID = "chapter02_unread_harbor";
    private static final String REEF_ID = "understory:unread_harbor";
    private static final int ENGAGED_TELEGRAPH_TICKS = 30;
    private static final int P3_OPEN_TICKS = 40;
    private static final int EMPTY_INTERMISSION_TICKS = 100;
    private static final int MAILBAG_DELAY_TICKS = 100;
    private static final int SWARM_DELAY_TICKS = 30;
    private static final int ARMOR_VISUAL_COUNT = 12;
    private static final int CARRIER_RESTART_GRACE_TICKS = 400;
    private static final long DEFAULT_WAVE_SEED = 20261218L;
    private static final Map<MinecraftServer, ServerBossEvent> ARMOR_BARS = new java.util.HashMap<>();

    private UnreadShipEncounterService() {
    }

    public static UnreadShipEncounterData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(UnreadShipEncounterData.factory(), UnreadShipEncounterData.DATA_NAME);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        tickEncounter(event.getServer());
    }

    /** 実サーバーでは1tickに1回。検証では同じ入口を直接回せる。 */
    public static void tickEncounter(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        UnreadShipEncounterData data = data(server);
        refreshRequirementCache(data);
        reconcileCore(level, data);
        reconcileCargoBlockade(level, data);
        updateParticipantsAndIntermission(server, level, data);
        tickState(server, level, data);
        reconcileF11(level, data);
        reconcileBossSupply(level, data);
        reconcileArmorVisuals(level, data);
        processPendingRewards(server, data);
        updateBossBar(server, data);
    }

    public record ArmorRequirements(int total, int p1, int p2) {
    }

    /** docs/79 §8.3：先に総量を倍率付きでceilし、4:6へ分ける。端数はP2へ寄る。 */
    public static ArmorRequirements armorRequirements(int participantCount) {
        int participants = Math.max(1, participantCount);
        int total = (int) Math.ceil(25.0D * (1.0D + 0.5D * (participants - 1)));
        int p1 = (int) Math.floor(total * 0.4D);
        return new ArmorRequirements(total, p1, total - p1);
    }

    private static void refreshRequirementCache(UnreadShipEncounterData data) {
        ArmorRequirements requirements = armorRequirements(data.maxParticipants());
        data.requirementCache(requirements.p1(), requirements.p2());
    }

    private static void updateParticipantsAndIntermission(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        List<ServerPlayer> arenaPlayers = playersInArena(level);
        if (data.state().combatActive()) {
            for (ServerPlayer player : arenaPlayers) {
                if (data.addParticipant(player.getUUID()) && data.markGuideShown(player.getUUID())) {
                    player.sendSystemMessage(Component.literal("動くものは敵、止まったものは読める。"));
                }
            }
        }
        if (data.state() == EncounterState.IDLE) {
            if (!arenaPlayers.isEmpty() && ChapterGateService.isUnlocked(server, CHAPTER_ID)) {
                startEncounter(server, level, data, arenaPlayers);
            }
            return;
        }
        if (data.state() == EncounterState.INTERMISSION) {
            if (!arenaPlayers.isEmpty()) {
                resumeEncounter(server, level, data, arenaPlayers);
            }
            return;
        }
        if (!data.state().combatActive()) {
            return;
        }

        int participantCountInArena = 0;
        for (ServerPlayer player : arenaPlayers) {
            if (data.isParticipant(player.getUUID())) {
                participantCountInArena++;
            }
        }
        if (participantCountInArena > 0) {
            data.emptySinceGameTime(-1L);
            // 全滅直後でなければ、生存者が戦線へ戻った時点でwipe予約は解除する。
            data.lastIntermissionCause("");
            return;
        }
        long now = level.getGameTime();
        if (data.emptySinceGameTime() < 0L) {
            data.emptySinceGameTime(now);
        } else if (now - data.emptySinceGameTime() >= EMPTY_INTERMISSION_TICKS) {
            enterIntermission(server, level, data);
        }
    }

    private static void startEncounter(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data, List<ServerPlayer> arenaPlayers) {
        for (ServerPlayer player : arenaPlayers) {
            if (data.addParticipant(player.getUUID()) && data.markGuideShown(player.getUUID())) {
                player.sendSystemMessage(Component.literal("動くものは敵、止まったものは読める。"));
            }
        }
        if (data.waveSeed() == DEFAULT_WAVE_SEED && data.waveIndex() == 0) {
            data.waveSeed(level.getSeed() ^ 0x52C2055L);
        }
        data.state(EncounterState.ENGAGED);
        data.incrementArmorVisualGeneration();
        data.waveTicksRemaining(ENGAGED_TELEGRAPH_TICKS);
        data.attemptStartedGameTime(level.getGameTime());
        data.attemptActive(true);
        playSailTelegraph(level, data);
        fireSharedMoment(server, data, "chapter02_boss_started");
        MeasurementGameplayService.recordBossFightStartedForAudience(server, audience(server, level, data),
                data.maxParticipants(), "unread_harbor:ship_arena", false, level.getGameTime());
    }

    private static void resumeEncounter(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data, List<ServerPlayer> arenaPlayers) {
        for (ServerPlayer player : arenaPlayers) {
            if (data.addParticipant(player.getUUID()) && data.markGuideShown(player.getUUID())) {
                player.sendSystemMessage(Component.literal("動くものは敵、止まったものは読める。"));
            }
        }
        EncounterState paused = data.pausedState();
        data.state(paused.combatActive() ? paused : EncounterState.P1);
        data.emptySinceGameTime(-1L);
        data.intermissionStartedGameTime(-1L);
        data.attemptStartedGameTime(level.getGameTime());
        data.attemptActive(true);
        fireSharedMoment(server, data, "chapter02_boss_resumed");
        MeasurementGameplayService.recordBossFightStartedForAudience(server, audience(server, level, data),
                data.maxParticipants(), "unread_harbor:ship_arena", true, level.getGameTime());
    }

    private static void enterIntermission(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        EncounterState before = data.state();
        data.pausedState(before);
        data.state(EncounterState.INTERMISSION);
        data.intermissionStartedGameTime(level.getGameTime());
        data.emptySinceGameTime(-1L);
        data.pendingMailbagTicks(-1);
        data.pendingSwarmTicks(-1);
        stopAttacks(level, true);
        String result = "wipe".equals(data.lastIntermissionCause()) ? "wipe" : "flee";
        fireSharedMoment(server, data, "chapter02_boss_intermission");
        MeasurementGameplayService.recordBossFightEndedForAudience(server, audience(server, level, data), data.maxParticipants(),
                result, before.name().toLowerCase(java.util.Locale.ROOT), data.attemptStartedGameTime(), level.getGameTime());
        data.attemptActive(false);
        data.lastIntermissionCause("");
    }

    private static void tickState(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        if (!data.state().combatActive()) {
            return;
        }
        data.incrementStateTicks();
        switch (data.state()) {
            case ENGAGED -> {
                if (data.stateTicks() < ENGAGED_TELEGRAPH_TICKS && data.stateTicks() % 5 == 0) {
                    playSailTelegraphPulse(level);
                }
                if (data.stateTicks() >= ENGAGED_TELEGRAPH_TICKS) {
                    launchWave(server, level, data);
                    data.state(EncounterState.P1);
                    data.waveTicksRemaining(nextWaveInterval(data));
                }
            }
            case P1, P2 -> tickWaveState(server, level, data);
            case P3_OPEN -> {
                if (data.stateTicks() % 10 == 0) {
                    cargoRoomCenter().ifPresent(center -> level.sendParticles(ParticleTypes.END_ROD,
                            center.getX() + 0.5D, center.getY() + 0.55D, center.getZ() + 0.5D,
                            8, 0.65D, 0.16D, 0.65D, 0.008D));
                    // 戦闘中「封じられていた扉」としてプレイヤーが既知のblockade位置でも開場を示す。
                    // 貨物室内の粒子は甲板から壁で遮られるため、開いた戸口そのものへ出す（#558）
                    cargoDoorwayCenter().ifPresent(doorway -> level.sendParticles(ParticleTypes.END_ROD,
                            doorway.getX() + 0.5D, doorway.getY() + 0.9D, doorway.getZ() + 0.5D,
                            10, 0.45D, 0.35D, 0.45D, 0.010D));
                }
                if (data.stateTicks() >= P3_OPEN_TICKS) {
                    data.state(EncounterState.DELIVERABLE);
                }
            }
            case DELIVERABLE -> {
                // F11が貨物室へ残っている間は、開いた戸口と手紙の上空へ弱い粒子を間欠的へ出し、
                // 一発限りの開場音・粒子を見逃したプレイヤーへ持続的な手がかりを残す（#558）
                if (data.p3LetterState() == P3LetterState.IN_CARGO && data.stateTicks() % 40 == 0) {
                    cargoDoorwayCenter().ifPresent(doorway -> level.sendParticles(ParticleTypes.END_ROD,
                            doorway.getX() + 0.5D, doorway.getY() + 0.9D, doorway.getZ() + 0.5D,
                            4, 0.35D, 0.30D, 0.35D, 0.006D));
                    anchorPos("ship_f11_spawn").ifPresent(spawn -> level.sendParticles(ParticleTypes.END_ROD,
                            spawn.getX() + 0.5D, spawn.getY() + 0.75D, spawn.getZ() + 0.5D,
                            3, 0.22D, 0.18D, 0.22D, 0.005D));
                }
            }
            default -> {
            }
        }
    }

    private static void tickWaveState(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        tickPendingAttacks(server, level, data);
        int ticks = data.waveTicksRemaining();
        if (isBackpressured(level, data)) {
            if (ticks < 90) {
                data.waveTicksRemaining(60);
            }
            return;
        }
        if (ticks <= 0) {
            return;
        }
        ticks--;
        data.waveTicksRemaining(ticks);
        if (ticks == ENGAGED_TELEGRAPH_TICKS) {
            playSailTelegraph(level, data);
        } else if (ticks < ENGAGED_TELEGRAPH_TICKS && ticks > 0 && ticks % 5 == 0) {
            playSailTelegraphPulse(level);
        }
        if (ticks == 0) {
            launchWave(server, level, data);
            data.waveTicksRemaining(nextWaveInterval(data));
        }
    }

    private static void tickPendingAttacks(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        if (data.pendingMailbagTicks() >= 0) {
            int next = data.pendingMailbagTicks() - 1;
            data.pendingMailbagTicks(next);
            if (next <= 0) {
                data.pendingMailbagTicks(-1);
                spawnMailbag(level, data);
            }
        }
        if (data.pendingSwarmTicks() >= 0) {
            if (data.pendingSwarmTicks() % 10 == 0) {
                Optional<BlockPos> swarmCenter = swarmCenter(data);
                if (swarmCenter.isPresent()) {
                    BlockPos center = swarmCenter.get();
                    level.sendParticles(ParticleTypes.ASH, center.getX() + 0.5D, center.getY() + 2.2D, center.getZ() + 0.5D,
                            18, 1.4D, 0.5D, 1.4D, 0.01D);
                    level.sendParticles(ParticleTypes.END_ROD, center.getX() + 0.5D, center.getY() + 0.35D, center.getZ() + 0.5D,
                            8, 0.7D, 0.08D, 0.7D, 0.004D);
                }
            }
            int next = data.pendingSwarmTicks() - 1;
            data.pendingSwarmTicks(next);
            if (next <= 0) {
                data.pendingSwarmTicks(-1);
                spawnSwarm(level, data);
            }
        }
    }

    private static boolean isBackpressured(ServerLevel level, UnreadShipEncounterData data) {
        int threshold = Math.max(1, scaledMaxWaveSize(data) * 2);
        int active = data.supplyLetters().size() + countBossProjectiles(level);
        return active >= threshold;
    }

    /** backpressureは実際に出た乱数枚数ではなく、現行倍率での最大1波4×係数を見る。 */
    private static int scaledMaxWaveSize(UnreadShipEncounterData data) {
        double factor = 1.0D + 0.5D * Math.max(0, data.maxParticipants() - 1);
        return Math.max(1, (int) Math.ceil(4.0D * factor));
    }

    private static int countBossProjectiles(ServerLevel level) {
        int count = 0;
        for (LetterProjectileEntity projectile : level.getEntitiesOfClass(LetterProjectileEntity.class, arenaBox().inflate(8.0D))) {
            if (projectile.bossOwned() && !projectile.isRemoved()) {
                count++;
            }
        }
        return count;
    }

    private static int nextWaveInterval(UnreadShipEncounterData data) {
        Random random = new Random(data.waveSeed() + data.waveIndex() * 104729L);
        return 400 + random.nextInt(100);
    }

    private static int scaledWaveSize(UnreadShipEncounterData data, Random random) {
        int base = 3 + random.nextInt(2);
        double factor = 1.0D + 0.5D * Math.max(0, data.maxParticipants() - 1);
        return Math.max(1, (int) Math.ceil(base * factor));
    }

    private static void launchWave(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        if (data.state() != EncounterState.ENGAGED && data.state() != EncounterState.P1 && data.state() != EncounterState.P2) {
            return;
        }
        int nextWave = data.waveIndex() + 1;
        Random random = new Random(data.waveSeed() + nextWave * 7919L);
        int count = scaledWaveSize(data, random);
        List<BlockPos> targets = waveTargets(level, data, count, random);
        if (targets.isEmpty()) {
            return;
        }
        Optional<BlockPos> mastPos = anchorPos("harbor_ship_mast_base");
        if (mastPos.isEmpty()) {
            return;
        }
        data.incrementWaveIndex();
        int wave = data.waveIndex();
        BlockPos mast = mastPos.get();
        Vec3 start = Vec3.atCenterOf(mast).add(0.0D, 6.0D, 0.0D);
        for (int i = 0; i < count; i++) {
            BlockPos target = targets.get(i % targets.size());
            LetterProjectileEntity projectile = new LetterProjectileEntity(
                    com.understory.foreign.UnderstoryEntities.LETTER_PROJECTILE.get(), level);
            projectile.configure(start, Vec3.atCenterOf(target), 40, 3.0F + random.nextInt(2), wave);
            projectile.moveTo(start.x, start.y, start.z, 0.0F, 0.0F);
            level.addFreshEntity(projectile);
        }
        level.playSound(null, mast, UnderstorySoundEvents.MOB_LETTER_STORM.get(), SoundSource.HOSTILE, 0.9F, 0.92F + random.nextFloat() * 0.12F);
        if (data.state() == EncounterState.P2) {
            data.pendingMailbagTicks(MAILBAG_DELAY_TICKS);
        }
        if ((wave & 1) == 1 && !hasBossSwarm(level)) {
            data.pendingSwarmTicks(SWARM_DELAY_TICKS);
        }
    }

    private static List<BlockPos> waveTargets(ServerLevel level, UnreadShipEncounterData data, int count, Random random) {
        List<BlockPos> anchors = waveLandingAnchors();
        if (anchors.isEmpty()) {
            anchorPos("ship_deck_core").ifPresent(anchors::add);
        }
        if (anchors.isEmpty()) {
            return List.of();
        }
        List<ServerPlayer> participants = participantPlayers(level, data);
        List<BlockPos> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            BlockPos target = anchors.get(random.nextInt(anchors.size()));
            if (!participants.isEmpty() && i % 3 == 0) {
                ServerPlayer player = participants.get(random.nextInt(participants.size()));
                target = nearestAnchorInRange(player.blockPosition(), anchors, 6.0D, 10.0D).orElse(target);
            }
            result.add(target);
        }
        return result;
    }

    private static Optional<BlockPos> nearestAnchorInRange(BlockPos player, List<BlockPos> anchors, double min, double max) {
        return anchors.stream()
                .filter(pos -> {
                    double distance = Math.sqrt(pos.distSqr(player));
                    return distance >= min && distance <= max;
                })
                .min(Comparator.comparingDouble(pos -> pos.distSqr(player)));
    }

    private static List<BlockPos> waveLandingAnchors() {
        ReefLayoutDefinition layout = layout();
        List<BlockPos> result = new ArrayList<>();
        if (layout == null) {
            return result;
        }
        for (LayoutAnchor anchor : layout.anchors()) {
            if (anchor.name().startsWith("ship_wave_landing_")) {
                Position p = anchor.position();
                result.add(new BlockPos(p.x(), p.y(), p.z()));
            }
        }
        result.sort(Comparator.comparingInt((BlockPos pos) -> pos.getX()).thenComparingInt(pos -> pos.getZ()));
        return result;
    }

    private static void spawnMailbag(ServerLevel level, UnreadShipEncounterData data) {
        List<ServerPlayer> participants = participantPlayers(level, data);
        Random random = new Random(data.waveSeed() + data.waveIndex() * 31L + 17L);
        BlockPos target;
        if (!participants.isEmpty()) {
            target = participants.get(random.nextInt(participants.size())).blockPosition();
        } else {
            Optional<BlockPos> core = anchorPos("ship_deck_core");
            if (core.isEmpty()) {
                return;
            }
            target = core.get();
        }
        MailbagProjectileEntity marker = new MailbagProjectileEntity(
                com.understory.foreign.UnderstoryEntities.MAILBAG_PROJECTILE.get(), level);
        marker.configure(data.waveIndex());
        marker.moveTo(target.getX() + 0.5D, target.getY() + 0.05D, target.getZ() + 0.5D, 0.0F, 0.0F);
        level.addFreshEntity(marker);
        level.playSound(null, target, UnderstorySoundEvents.MOB_MAILBAG_THROW.get(), SoundSource.HOSTILE, 0.9F, 0.88F);
        MeasurementGameplayService.recordBossTelegraphForAudience(level.getServer(), audience(level.getServer(), level, data), "mailbag_throw", MailbagProjectileEntity.TELEGRAPH_TICKS);
    }

    private static boolean hasBossSwarm(ServerLevel level) {
        for (UnreadCharacterEntity entity : level.getEntitiesOfClass(UnreadCharacterEntity.class, arenaBox().inflate(4.0D))) {
            if ("ship_arena_boss".equals(entity.zoneId()) && !entity.isRemoved()) {
                return true;
            }
        }
        return false;
    }

    private static Optional<BlockPos> swarmCenter(UnreadShipEncounterData data) {
        List<BlockPos> anchors = waveLandingAnchors();
        if (anchors.isEmpty()) {
            return Optional.empty();
        }
        Random random = new Random(data.waveSeed() + data.waveIndex() * 101L + 5L);
        return Optional.of(anchors.get(random.nextInt(anchors.size())));
    }

    private static void spawnSwarm(ServerLevel level, UnreadShipEncounterData data) {
        Optional<BlockPos> centerPos = swarmCenter(data);
        if (centerPos.isEmpty()) {
            return;
        }
        Random random = new Random(data.waveSeed() + data.waveIndex() * 101L + 5L);
        BlockPos center = centerPos.get();
        int count = 4 + random.nextInt(3);
        String group = "boss_wave_" + data.waveIndex();
        for (int i = 0; i < count; i++) {
            UnreadCharacterEntity character = new UnreadCharacterEntity(
                    com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            character.configureGroup("ship_arena_boss", group, false);
            character.setBossOwnedForC205(true);
            character.moveTo(center.getX() + 0.5D + (random.nextDouble() * 2.0D - 1.0D) * 1.4D,
                    center.getY() + 2.0D,
                    center.getZ() + 0.5D + (random.nextDouble() * 2.0D - 1.0D) * 1.4D,
                    random.nextFloat() * 360.0F, 0.0F);
            level.addFreshEntity(character);
        }
        level.playSound(null, center, UnderstorySoundEvents.MOB_LETTERS_SWARM.get(), SoundSource.HOSTILE, 0.8F, 0.95F);
    }

    /** letter projectileは命中しても着地しても、boss供給手紙へ戻す。敵性だった飛行時間だけが危険な対象。 */
    public static void convertProjectileToSupply(ServerLevel level, LetterProjectileEntity projectile) {
        convertProjectileToSupply(level, projectile, false);
    }

    private static void convertProjectileToSupply(ServerLevel level, LetterProjectileEntity projectile, boolean forceIntermissionConversion) {
        if (projectile.isRemoved()) {
            return;
        }
        UnreadShipEncounterData data = data(level.getServer());
        Vec3 current = projectile.position();
        projectile.discard();
        boolean supplyOpen = data.state().combatActive()
                && data.state() != EncounterState.P3_OPEN
                && data.state() != EncounterState.DELIVERABLE;
        if (!forceIntermissionConversion && !supplyOpen) {
            spawnLight(level, current);
            return;
        }
        if (forceIntermissionConversion && data.state() != EncounterState.INTERMISSION && !supplyOpen) {
            spawnLight(level, current);
            return;
        }
        // 既に供給手紙のあるanchorを避ける——同じ座標へ重なると開封しても見た目が変わらず、
        // プレイヤーには開封失敗に見える（boss戦実機検証で確認）。
        BlockPos targetPos = nearestWalkableLanding(level, BlockPos.containing(current), occupiedSupplyPositions(data))
                .orElse(BlockPos.containing(current));
        SealedLetterEntity letter = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
        letter.configureBossSupply(projectile.waveIndex());
        letter.moveTo(targetPos.getX() + 0.5D, targetPos.getY() + 0.02D, targetPos.getZ() + 0.5D, 0.0F, 0.0F);
        if (level.addFreshEntity(letter)) {
            data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(
                    letter.getUUID(), letter.blockPosition().getX(), letter.blockPosition().getY(), letter.blockPosition().getZ(), projectile.waveIndex()));
        }
    }

    private static Optional<BlockPos> nearestWalkableLanding(ServerLevel level, BlockPos reference) {
        return nearestWalkableLanding(level, reference, Set.of());
    }

    /** 占有済みのanchorを避けて最近接を選ぶ。全部が埋まっていれば重なりを許容して最近接へ倒す。 */
    private static Optional<BlockPos> nearestWalkableLanding(ServerLevel level, BlockPos reference, Set<BlockPos> occupied) {
        List<BlockPos> walkable = waveLandingAnchors().stream()
                .filter(pos -> insideBossArena(pos)
                        && level.getBlockState(pos).isAir()
                        && level.getBlockState(pos.above()).isAir()
                        && level.getBlockState(pos.below()).isSolid())
                .toList();
        Optional<BlockPos> vacant = walkable.stream()
                .filter(pos -> !occupied.contains(pos))
                .min(Comparator.comparingDouble(pos -> pos.distSqr(reference)));
        return vacant.isPresent() ? vacant
                : walkable.stream().min(Comparator.comparingDouble(pos -> pos.distSqr(reference)));
    }

    private static Set<BlockPos> occupiedSupplyPositions(UnreadShipEncounterData data) {
        Set<BlockPos> occupied = new HashSet<>();
        for (UnreadShipEncounterData.SupplyLetter row : data.supplyLetters().values()) {
            occupied.add(new BlockPos(row.x(), row.y(), row.z()));
        }
        return occupied;
    }

    public static void removeSupplyLedger(MinecraftServer server, UUID uuid) {
        data(server).removeSupplyLetter(uuid);
    }

    /** boss供給手紙の開封完了。通常の霧cell/素材dropとは分け、共有装甲だけを進める。 */
    public static boolean completeBossSupply(ServerPlayer player, SealedLetterEntity letter) {
        UnreadShipEncounterData data = data(player.getServer());
        if (!data.state().combatActive() || !data.isParticipant(player.getUUID()) || letter.opened()
                || !player.isAlive() || player.isSpectator()
                || !insideBossArena(player.blockPosition()) || !insideBossArena(letter.blockPosition())) {
            return false;
        }
        if (!letter.markOpened()) {
            return false;
        }
        data.removeSupplyLetter(letter.getUUID());
        if (data.state() == EncounterState.P1 || data.state() == EncounterState.P2) {
            data.incrementProgress(data.state());
        }
        ServerLevel level = player.serverLevel();
        level.sendParticles(ParticleTypes.END_ROD, letter.getX(), letter.getY() + 0.18D, letter.getZ(), 10, 0.10D, 0.06D, 0.10D, 0.012D);
        letter.discard();
        if (data.state() == EncounterState.P1 && data.p1Progress() >= data.p1RequirementCache()) {
            enterP2(player.getServer(), level, data);
        } else if (data.state() == EncounterState.P2 && data.p2Progress() >= data.p2RequirementCache()) {
            enterP3Open(player.getServer(), level, data);
        }
        return true;
    }

    private static void enterP2(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        data.state(EncounterState.P2);
        data.waveTicksRemaining(Math.max(90, data.waveTicksRemaining()));
        fireSharedMoment(server, data, "chapter02_boss_phase2_reached");
    }

    private static void enterP3Open(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        data.state(EncounterState.P3_OPEN);
        clearCombatActors(level, data);
        reconcileCargoBlockade(level, data);
        spawnF11(level, data);
        playCargoOpening(level);
        fireSharedMoment(server, data, "chapter02_boss_phase3_reached");
    }

    /** P3_OPENの40tickを、封鎖が崩れてF11へ視線が落ちる短い幕転換として読めるようにする。 */
    private static void playCargoOpening(ServerLevel level) {
        Optional<BlockPos> center = cargoRoomCenter().or(() -> anchorPos("ship_f11_spawn"));
        if (center.isEmpty()) {
            return;
        }
        BlockPos pos = center.get();
        level.playSound(null, pos, UnderstorySoundEvents.EVENT_LETTER_PEEL.get(), SoundSource.BLOCKS, 0.9F, 0.72F);
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
                new ItemStack(UnderstoryItems.UNREAD_LETTER.get())), pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                36, 1.0D, 0.35D, 1.0D, 0.025D);
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                24, 0.8D, 0.3D, 0.8D, 0.012D);
    }

    /** 封鎖されていた戸口（boss_cargo_blockade）の中心。開放後に「あの扉が開いた」と読める位置。 */
    private static Optional<BlockPos> cargoDoorwayCenter() {
        LayoutRegion region = region("boss_cargo_blockade");
        if (region == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(
                region.origin().x() + region.size().x() / 2,
                region.origin().y() + Math.max(1, region.size().y() / 2),
                region.origin().z() + region.size().z() / 2));
    }

    private static Optional<BlockPos> cargoRoomCenter() {
        LayoutRegion region = region("boss_cargo_room");
        if (region == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(
                region.origin().x() + region.size().x() / 2,
                region.origin().y() + Math.max(1, region.size().y() / 2),
                region.origin().z() + region.size().z() / 2));
    }

    private static void spawnLight(ServerLevel level, Vec3 pos) {
        level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.15D, pos.z, 5, 0.08D, 0.04D, 0.08D, 0.01D);
    }

    private static void stopAttacks(ServerLevel level, boolean convertLettersToSupply) {
        for (LetterProjectileEntity projectile : level.getEntitiesOfClass(LetterProjectileEntity.class, arenaBox().inflate(8.0D))) {
            if (projectile.bossOwned()) {
                if (convertLettersToSupply) {
                    convertProjectileToSupply(level, projectile, true);
                } else {
                    spawnLight(level, projectile.position());
                    projectile.discard();
                }
            }
        }
        for (MailbagProjectileEntity marker : level.getEntitiesOfClass(MailbagProjectileEntity.class, arenaBox().inflate(8.0D))) {
            if (marker.bossOwned()) {
                marker.discard();
            }
        }
        for (UnreadCharacterEntity character : level.getEntitiesOfClass(UnreadCharacterEntity.class, arenaBox().inflate(4.0D))) {
            if (!character.isRemoved()) {
                character.beginScatter();
            }
        }
    }

    private static void clearCombatActors(ServerLevel level, UnreadShipEncounterData data) {
        stopAttacks(level, false);
        for (SealedLetterEntity letter : level.getEntitiesOfClass(SealedLetterEntity.class, arenaBox().inflate(4.0D))) {
            if (letter.isBossSupply()) {
                spawnLight(level, letter.position());
                data.removeSupplyLetter(letter.getUUID());
                letter.discard();
            }
        }
        for (UnreadCharacterEntity character : level.getEntitiesOfClass(UnreadCharacterEntity.class, arenaBox().inflate(4.0D))) {
            if (!character.isRemoved()) {
                character.beginScatter();
            }
        }
        data.clearSupplyLetters();
    }

    private static void reconcileCore(ServerLevel level, UnreadShipEncounterData data) {
        Optional<BlockPos> corePos = anchorPos("ship_deck_core");
        if (corePos.isEmpty() || !level.isLoaded(corePos.get())) {
            return;
        }
        if (!ChapterGateService.isUnlocked(level.getServer(), CHAPTER_ID)) {
            for (UnreadShipCoreEntity stray : level.getEntitiesOfClass(UnreadShipCoreEntity.class, new AABB(corePos.get()).inflate(8.0D))) {
                stray.discard();
            }
            return;
        }
        UnreadShipCoreEntity core = null;
        if (data.coreEntityUuid().isPresent()) {
            Entity entity = level.getEntity(data.coreEntityUuid().get());
            if (entity instanceof UnreadShipCoreEntity found && !found.isRemoved()) {
                core = found;
            }
        }
        List<UnreadShipCoreEntity> nearby = level.getEntitiesOfClass(UnreadShipCoreEntity.class,
                new AABB(corePos.get()).inflate(8.0D));
        if (!nearby.isEmpty()) {
            UnreadShipCoreEntity keep = core == null ? nearby.getFirst() : core;
            for (UnreadShipCoreEntity duplicate : nearby) {
                if (duplicate != keep) {
                    duplicate.discard();
                }
            }
            core = keep;
        }
        if (core == null) {
            core = new UnreadShipCoreEntity(com.understory.foreign.UnderstoryEntities.UNREAD_SHIP_CORE.get(), level);
            core.moveTo(corePos.get().getX() + 0.5D, corePos.get().getY() + 0.35D, corePos.get().getZ() + 0.5D, 180.0F, 0.0F);
            if (!level.addFreshEntity(core)) {
                return;
            }
        }
        data.coreEntityUuid(core.getUUID());
    }

    private static void reconcileCargoBlockade(ServerLevel level, UnreadShipEncounterData data) {
        boolean shouldSeal = cargoShouldBeSealed(level.getServer(), data);
        LayoutRegion region = region("boss_cargo_blockade");
        if (region == null) {
            return;
        }
        if (!regionChunksLoaded(level, region)) {
            return;
        }
        boolean anyPlaced = false;
        boolean playerInside = anyPlayerInsideCargoRoom(level);
        boolean entityInsideBlockade = anyEntityInsideCargoBlockade(level, region);
        for (BlockPos pos : BlockPos.betweenClosed(region.origin().x(), region.origin().y(), region.origin().z(),
                region.origin().x() + region.size().x() - 1,
                region.origin().y() + region.size().y() - 1,
                region.origin().z() + region.size().z() - 1)) {
            var state = level.getBlockState(pos);
            if (shouldSeal) {
                if (playerInside || entityInsideBlockade) {
                    continue;
                }
                if (state.isAir()) {
                    level.setBlock(pos, com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get().defaultBlockState(), 3);
                    anyPlaced = true;
                } else if (state.is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                    anyPlaced = true;
                }
            } else if (state.is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        data.cargoBlockadePlaced(shouldSeal && anyPlaced);
    }

    private static boolean cargoShouldBeSealed(MinecraftServer server, UnreadShipEncounterData data) {
        if (!ChapterGateService.isUnlocked(server, CHAPTER_ID) || data.state() == EncounterState.COMPLETED
                || data.state() == EncounterState.P3_OPEN || data.state() == EncounterState.DELIVERABLE) {
            return false;
        }
        if (data.state() == EncounterState.INTERMISSION) {
            return data.pausedState() == EncounterState.ENGAGED || data.pausedState() == EncounterState.P1 || data.pausedState() == EncounterState.P2;
        }
        return true;
    }

    /** reconcileが未読chunkを生成して章contentの着弾判定を変えないよう、封鎖regionが既読のときだけ触る。 */
    private static boolean regionChunksLoaded(ServerLevel level, LayoutRegion region) {
        int minChunkX = region.origin().x() >> 4;
        int maxChunkX = (region.origin().x() + region.size().x() - 1) >> 4;
        int minChunkZ = region.origin().z() >> 4;
        int maxChunkZ = (region.origin().z() + region.size().z() - 1) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!level.hasChunk(chunkX, chunkZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 封鎖を実体へ重ねない。表示実体・住人・落ちている手紙が居る間はそのまま待つ。 */
    private static boolean anyEntityInsideCargoBlockade(ServerLevel level, LayoutRegion region) {
        return !level.getEntities(null, new AABB(
                region.origin().x(), region.origin().y(), region.origin().z(),
                region.origin().x() + region.size().x(),
                region.origin().y() + region.size().y(),
                region.origin().z() + region.size().z())).isEmpty();
    }

    private static boolean anyPlayerInsideCargoRoom(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator() && insideRegionType("boss_cargo_room", player.blockPosition())) {
                return true;
            }
        }
        return false;
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player.isCreative()) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level) || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        UnreadShipEncounterData data = data(player.getServer());
        if (cargoShouldBeSealed(player.getServer(), data)
                && event.getState().is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())
                && insideRegionType("boss_cargo_blockade", event.getPos())) {
            event.setCanceled(true);
        }
    }

    private static void spawnF11(ServerLevel level, UnreadShipEncounterData data) {
        if (data.p3LetterState() != P3LetterState.NOT_SPAWNED && data.p3LetterState() != P3LetterState.IN_CARGO) {
            return;
        }
        if (data.f11EntityUuid().isPresent()) {
            Entity existing = level.getEntity(data.f11EntityUuid().get());
            if (existing instanceof SenderlessLetterEntity letter && !letter.isRemoved()) {
                data.p3LetterState(P3LetterState.IN_CARGO);
                return;
            }
        }
        Optional<BlockPos> spawn = anchorPos("ship_f11_spawn");
        if (spawn.isEmpty() || !level.isLoaded(spawn.get())) {
            return;
        }
        SenderlessLetterEntity letter = new SenderlessLetterEntity(
                com.understory.foreign.UnderstoryEntities.SENDERLESS_LETTER.get(), level);
        letter.moveTo(spawn.get().getX() + 0.5D, spawn.get().getY() + 0.03D, spawn.get().getZ() + 0.5D, 0.0F, 0.0F);
        if (level.addFreshEntity(letter)) {
            data.f11EntityUuid(letter.getUUID());
            data.p3LetterState(P3LetterState.IN_CARGO);
        }
    }

    private static void reconcileF11(ServerLevel level, UnreadShipEncounterData data) {
        if (data.state() == EncounterState.P3_OPEN || data.state() == EncounterState.DELIVERABLE) {
            if (data.p3LetterState() == P3LetterState.NOT_SPAWNED || data.p3LetterState() == P3LetterState.IN_CARGO) {
                spawnF11(level, data);
            }
        }
        if (data.p3LetterState() != P3LetterState.CARRIED || data.f11Carrier().isEmpty()) {
            return;
        }
        UUID carrierId = data.f11Carrier().get();
        ServerPlayer carrier = findPlayer(level.getServer(), carrierId);
        if (carrier == null) {
            // 正常logoutではイベント側で即座に貨物室へ戻す。ここに残るoffline carrierは
            // crash/停止を挟んだ状態なので、再loginの猶予だけcarrier状態を保持し、
            // 戻らない場合は他の参加者が進めないままにしない。
            if (level.getServer().getTickCount() >= CARRIER_RESTART_GRACE_TICKS) {
                returnF11(level, data, null);
            }
            return;
        }
        if (!carrier.isAlive() || carrier.isSpectator()
                || !carrier.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || !insideBossArena(carrier.blockPosition())) {
            returnF11(level, data, carrier);
            return;
        }
        if (carrier.tickCount % 10 == 0) {
            level.sendParticles(ParticleTypes.END_ROD, carrier.getX(), carrier.getY() + 1.15D, carrier.getZ(),
                    2, 0.18D, 0.05D, 0.18D, 0.004D);
        }
        if (carrier.tickCount % 60 == 0) {
            carrier.displayClientMessage(Component.literal("差出人のない手紙を、座礁船の核心へ届けよう"), true);
        }
    }

    public static boolean interactSenderlessLetter(ServerPlayer player, SenderlessLetterEntity letter) {
        UnreadShipEncounterData data = data(player.getServer());
        // P3_OPENの40tickは開場演出として読み取り・持出しを止め、DELIVERABLEで操作可能にする。
        if (data.state() != EncounterState.DELIVERABLE) {
            return false;
        }
        if (!data.isParticipant(player.getUUID())) {
            return false;
        }
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean alreadyRead = letter.hasRead(player.getUUID())
                || current.acquiredLoreIds().contains("understory:chapter02_f11");
        if (!alreadyRead) {
            var lore = UnderstoryContentManager.lorePages().get(ResourceLocation.parse("understory:chapter02_f11"));
            List<String> pages = lore == null ? List.of() : lore.pageData().pages().isEmpty()
                    ? List.of(lore.pageData().body())
                    : lore.pageData().pages();
            if (pages.isEmpty()) {
                com.understory.TheUnderstory.LOGGER.warn("TX-02-F11 lore pageがありません");
                return false;
            }
            letter.markRead(player.getUUID());
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withAcquiredLore("understory:chapter02_f11"));
            PacketDistributor.sendToPlayer(player, new OpenBookPayload(pages));
            player.playNotifySound(UnderstorySoundEvents.UI_PAGE_TURN.get(), SoundSource.PLAYERS, 0.7F, 1.0F);
            return true;
        }
        if (data.p3LetterState() != P3LetterState.IN_CARGO) {
            return false;
        }
        data.p3LetterState(P3LetterState.CARRIED);
        data.f11Carrier(player.getUUID());
        data.clearF11EntityUuid();
        letter.discard();
        player.sendSystemMessage(Component.literal("差出人のない手紙を持った。核心へ届けよう。"));
        return true;
    }

    private static void returnF11(ServerLevel level, UnreadShipEncounterData data, ServerPlayer carrier) {
        if (carrier != null) {
            carrier.sendSystemMessage(Component.literal("差出人のない手紙は貨物室へ戻った。"));
        }
        data.clearF11Carrier();
        data.p3LetterState(P3LetterState.IN_CARGO);
        spawnF11(level, data);
    }

    public static boolean interactCore(ServerPlayer player, UnreadShipCoreEntity core) {
        UnreadShipEncounterData data = data(player.getServer());
        if (data.state() != EncounterState.DELIVERABLE || data.p3LetterState() != P3LetterState.CARRIED
                || data.f11Carrier().isEmpty() || !data.f11Carrier().get().equals(player.getUUID())) {
            return false;
        }
        completeEncounter(player.getServer(), player.serverLevel(), data);
        return true;
    }

    private static void completeEncounter(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        data.p3LetterState(P3LetterState.DELIVERED);
        data.clearF11Carrier();
        data.clearF11EntityUuid();
        data.state(EncounterState.COMPLETED);
        data.completedAtGameTime(level.getGameTime());
        clearCombatActors(level, data);
        fireSharedMoment(server, data, "chapter02_boss_completed");
        MeasurementGameplayService.recordBossFightEndedForAudience(server, audience(server, level, data), data.maxParticipants(),
                "victory", "completed", data.attemptStartedGameTime(), level.getGameTime());
        data.attemptActive(false);
        for (UUID participant : data.participants()) {
            ServerPlayer online = findPlayer(server, participant);
            if (online == null || !grantReward(online, data)) {
                data.addPendingReward(participant);
            }
        }
        for (ServerPlayer online : audience(server, level, data)) {
            online.playNotifySound(UnderstorySoundEvents.EVENT_LETTER_FINAL.get(), SoundSource.PLAYERS, 0.95F, 1.0F);
        }
        anchorPos("ship_deck_core").ifPresent(core -> level.sendParticles(ParticleTypes.END_ROD,
                core.getX() + 0.5D, core.getY() + 1.0D, core.getZ() + 0.5D,
                80, 2.5D, 1.0D, 2.5D, 0.02D));
    }

    private static boolean grantReward(ServerPlayer player, UnreadShipEncounterData data) {
        if (data.isRewarded(player.getUUID())) {
            data.removePendingReward(player.getUUID());
            return true;
        }
        if (!canFitDeliveredLetters(player, 2)) {
            return false;
        }
        ItemStack reward = bossRewardStack();
        // Inventory#addは一部だけ入ってもtrueを返しうる。失敗時は1通だけ消えないよう直前状態へ戻す。
        List<ItemStack> inventoryBefore = new ArrayList<>();
        for (ItemStack stack : player.getInventory().items) {
            inventoryBefore.add(stack.copy());
        }
        if (!player.getInventory().add(reward) || !reward.isEmpty()) {
            for (int slot = 0; slot < inventoryBefore.size() && slot < player.getInventory().items.size(); slot++) {
                player.getInventory().items.set(slot, inventoryBefore.get(slot));
            }
            return false;
        }
        data.markRewarded(player.getUUID());
        player.sendSystemMessage(Component.literal("届いた手紙を2通受け取った。"));
        return true;
    }

    /** 開封物と同じ由来を持つboss報酬。報酬だけが無由来の素材へ落ちないよう生成経路を一箇所へ寄せる。 */
    public static ItemStack bossRewardStack() {
        ItemStack reward = Chapter2LetterItems.deliveredLetter();
        reward.setCount(2);
        return reward;
    }

    /** 部分挿入で1通だけ消えないよう、同じcomponentへstackできる空きと空slotだけを先に数える。 */
    private static boolean canFitDeliveredLetters(ServerPlayer player, int count) {
        int space = 0;
        ItemStack probe = bossRewardStack();
        int max = probe.getMaxStackSize();
        for (ItemStack stack : player.getInventory().items) {
            if (stack.isEmpty()) {
                space += max;
            } else if (ItemStack.isSameItemSameComponents(stack, probe)) {
                space += Math.max(0, max - stack.getCount());
            }
        }
        return space >= count;
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            processPendingRewardFor(player, data(player.getServer()));
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UnreadShipEncounterData data = data(player.getServer());
        if (data.p3LetterState() == P3LetterState.CARRIED && data.f11Carrier().isPresent()
                && data.f11Carrier().get().equals(player.getUUID()) && player.level() instanceof ServerLevel level) {
            returnF11(level, data, null);
        }
    }

    private static void processPendingRewards(MinecraftServer server, UnreadShipEncounterData data) {
        if (data.pendingRewards().isEmpty()) {
            return;
        }
        for (UUID uuid : List.copyOf(data.pendingRewards())) {
            ServerPlayer player = findPlayer(server, uuid);
            if (player != null) {
                processPendingRewardFor(player, data);
            }
        }
    }

    private static void processPendingRewardFor(ServerPlayer player, UnreadShipEncounterData data) {
        if (!data.pendingRewards().contains(player.getUUID())) {
            return;
        }
        grantReward(player, data);
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UnreadShipEncounterData data = data(player.getServer());
        if (!data.state().combatActive() || !data.isParticipant(player.getUUID())) {
            return;
        }
        MeasurementGameplayService.fireMomentsForHook(player, "chapter02_boss_player_death");
        if (data.state() == EncounterState.P1 || data.state() == EncounterState.P2) {
            data.lastRewindPhase(data.state().name().toLowerCase(java.util.Locale.ROOT));
            data.rewindPhase(data.state());
        }
        if (data.p3LetterState() == P3LetterState.CARRIED && data.f11Carrier().isPresent()
                && data.f11Carrier().get().equals(player.getUUID()) && player.level() instanceof ServerLevel level) {
            returnF11(level, data, null);
        }
        if (allParticipantsDeadOrAbsent(player.getServer(), data)) {
            data.lastIntermissionCause("wipe");
        }
    }

    private static boolean allParticipantsDeadOrAbsent(MinecraftServer server, UnreadShipEncounterData data) {
        for (UUID uuid : data.participants()) {
            ServerPlayer player = findPlayer(server, uuid);
            if (player != null && player.isAlive() && !player.isSpectator()) {
                return false;
            }
        }
        return !data.participants().isEmpty();
    }

    private static void reconcileBossSupply(ServerLevel level, UnreadShipEncounterData data) {
        if (data.supplyLetters().isEmpty() || level.getGameTime() % 40L != 0L) {
            return;
        }
        for (UnreadShipEncounterData.SupplyLetter row : List.copyOf(data.supplyLetters().values())) {
            Entity entity = level.getEntity(row.uuid());
            if (!(entity instanceof SealedLetterEntity letter) || letter.isRemoved() || !letter.isBossSupply()) {
                // chunk unload/tracking喪失を消費と混同しない。実体が居なければ台帳は残す。
                continue;
            }
            if (insideBossArena(letter.blockPosition())) {
                continue;
            }
            // 戻し先も他の供給手紙と重ならないようにする。自分自身の台帳位置は占有判定から外す。
            Set<BlockPos> occupied = occupiedSupplyPositions(data);
            occupied.remove(new BlockPos(row.x(), row.y(), row.z()));
            Optional<BlockPos> returned = nearestWalkableLanding(level, new BlockPos(row.x(), row.y(), row.z()), occupied);
            if (returned.isEmpty()) {
                continue;
            }
            BlockPos pos = returned.get();
            letter.moveTo(pos.getX() + 0.5D, pos.getY() + 0.02D, pos.getZ() + 0.5D, letter.getYRot(), 0.0F);
            data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(
                    letter.getUUID(), pos.getX(), pos.getY(), pos.getZ(), letter.bossWaveIndex()));
        }
    }

    /** 途中参加で要求が増えても、完了済みphaseは巻き戻さず残り装甲比へ数える。 */
    private static int effectiveArmorProgress(UnreadShipEncounterData data) {
        EncounterState effectiveState = data.state() == EncounterState.INTERMISSION ? data.pausedState() : data.state();
        int progress = 0;
        progress += stateAtOrAfter(effectiveState, EncounterState.P2)
                ? data.p1RequirementCache()
                : Math.min(data.p1Progress(), data.p1RequirementCache());
        progress += stateAtOrAfter(effectiveState, EncounterState.P3_OPEN)
                ? data.p2RequirementCache()
                : Math.min(data.p2Progress(), data.p2RequirementCache());
        return progress;
    }

    private static boolean stateAtOrAfter(EncounterState state, EncounterState threshold) {
        return stateOrder(state) >= stateOrder(threshold);
    }

    private static int stateOrder(EncounterState state) {
        return switch (state) {
            case IDLE -> 0;
            case ENGAGED -> 1;
            case P1 -> 2;
            case P2 -> 3;
            case P3_OPEN -> 4;
            case DELIVERABLE -> 5;
            case COMPLETED -> 6;
            case INTERMISSION -> 0;
        };
    }

    private static void reconcileArmorVisuals(ServerLevel level, UnreadShipEncounterData data) {
        // 通常は40tick間隔だが、開始/phase遷移/再起動再構成直後は見た目の空白を作らず即時へ合わせる。
        if (level.getGameTime() % 40L != 0L && data.stateTicks() >= 40) {
            return;
        }
        int desired = 0;
        if (data.state() == EncounterState.ENGAGED || data.state() == EncounterState.P1 || data.state() == EncounterState.P2) {
            int total = data.p1RequirementCache() + data.p2RequirementCache();
            int progress = effectiveArmorProgress(data);
            double remaining = Math.max(0.0D, 1.0D - progress / (double) Math.max(1, total));
            desired = (int) Math.ceil(ARMOR_VISUAL_COUNT * remaining);
        }
        List<ShipArmorLetterEntity> existing = level.getEntitiesOfClass(ShipArmorLetterEntity.class, arenaBox());
        while (existing.size() > desired) {
            ShipArmorLetterEntity removed = existing.removeLast();
            spawnLight(level, removed.position());
            removed.discard();
        }
        if (existing.size() >= desired) {
            return;
        }
        Optional<BlockPos> corePos = anchorPos("ship_deck_core");
        List<BlockPos> hullAnchors = waveLandingAnchors();
        if (corePos.isEmpty() || hullAnchors.size() < 2 || !level.isLoaded(corePos.get())) {
            return;
        }
        BlockPos core = corePos.get();
        BlockPos bow = hullAnchors.get(0);
        BlockPos stern = hullAnchors.get(hullAnchors.size() - 1);
        double hullDx = stern.getX() - bow.getX();
        double hullDz = stern.getZ() - bow.getZ();
        double hullLength = Math.max(1.0D, Math.hypot(hullDx, hullDz));
        double sideX = -hullDz / hullLength;
        double sideZ = hullDx / hullLength;
        Random random = new Random(991L + data.armorVisualGeneration());
        while (existing.size() < desired) {
            int index = existing.size();
            double along = 0.16D + 0.68D * (index / (double) Math.max(1, ARMOR_VISUAL_COUNT - 1));
            double sideSign = index % 2 == 0 ? 1.0D : -1.0D;
            Vec3 position = hullArmorSurfacePosition(level, bow, core, hullDx, hullDz, sideX, sideZ,
                    along, sideSign, index, random);
            float hullYaw = (float) Math.toDegrees(Math.atan2(-hullDx, hullDz));
            ShipArmorLetterEntity visual = new ShipArmorLetterEntity(
                    com.understory.foreign.UnderstoryEntities.SHIP_ARMOR_LETTER.get(), level);
            visual.moveTo(position.x, position.y, position.z,
                    hullYaw + (random.nextFloat() - 0.5F) * 36.0F, 0.0F);
            if (!level.addFreshEntity(visual)) {
                break;
            }
            existing.add(visual);
        }
    }

    /**
     * 船腹の内側へ紙を埋めないよう、甲板中心線から横へ実blockをたどり、
     * 最初に外気へ出る位置へ装甲片を置く。構造が変わっても座標表を増やさない。
     */
    private static Vec3 hullArmorSurfacePosition(ServerLevel level, BlockPos bow, BlockPos core,
                                                 double hullDx, double hullDz, double sideX, double sideZ,
                                                 double along, double sideSign, int index, Random random) {
        double centerX = bow.getX() + hullDx * along + 0.5D;
        double centerZ = bow.getZ() + hullDz * along + 0.5D;
        int scanY = core.getY() - 1;
        boolean foundHull = false;
        for (double distance = 0.0D; distance <= 6.5D; distance += 0.5D) {
            double x = centerX + sideX * sideSign * distance;
            double z = centerZ + sideZ * sideSign * distance;
            BlockPos pos = BlockPos.containing(x, scanY, z);
            if (!level.isLoaded(pos) || !level.isLoaded(pos.above())) {
                continue;
            }
            boolean solid = level.getBlockState(pos).isSolid() || level.getBlockState(pos.above()).isSolid();
            if (solid) {
                foundHull = true;
                continue;
            }
            if (foundHull) {
                double y = scanY + 0.22D + (index % 3) * 0.48D + random.nextDouble() * 0.08D;
                return new Vec3(x + sideX * sideSign * 0.08D, y, z + sideZ * sideSign * 0.08D);
            }
        }
        // 構造未読sectionでは隠すのでなく甲板上面へ寄せ、次のreconcileで実側面へは付け替えない。
        // ここへ来るのはverificationの未構築worldか構造欠損だけなので、見える位置を優先する。
        return new Vec3(centerX + sideX * sideSign * (1.4D + random.nextDouble() * 0.6D),
                core.getY() + 1.04D,
                centerZ + sideZ * sideSign * (1.4D + random.nextDouble() * 0.6D));
    }

    private static ServerBossEvent armorBar(MinecraftServer server) {
        return ARMOR_BARS.computeIfAbsent(server, key -> new ServerBossEvent(
                Component.literal("未読の座礁船——手紙装甲"), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.NOTCHED_10));
    }

    /** integrated serverのworld閉じ直後へ旧player参照を残さない。 */
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        ServerBossEvent armorBar = ARMOR_BARS.remove(event.getServer());
        if (armorBar != null) {
            armorBar.setVisible(false);
            armorBar.removeAllPlayers();
        }
    }

    private static void updateBossBar(MinecraftServer server, UnreadShipEncounterData data) {
        boolean visible = data.state() == EncounterState.P1 || data.state() == EncounterState.P2;
        ServerBossEvent armorBar = armorBar(server);
        armorBar.setVisible(visible);
        if (!visible) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                armorBar.removePlayer(player);
            }
            return;
        }
        int total = data.p1RequirementCache() + data.p2RequirementCache();
        int progress = effectiveArmorProgress(data);
        armorBar.setProgress(Math.max(0.0F, 1.0F - progress / (float) Math.max(1, total)));
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        List<ServerPlayer> recipients = level == null ? List.of() : audience(server, level, data);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (recipients.contains(player)) {
                armorBar.addPlayer(player);
            } else {
                armorBar.removePlayer(player);
            }
        }
    }

    public static boolean isPickupSuppressed(ServerPlayer player, BlockPos pos) {
        // docs/15 §5：急の内側で序破は閉じる。戦闘状態へ依存せず、arena内の探索拾得は常に発火させない。
        return player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) && insideBossArena(pos);
    }

    /** arena内の自然mob_shared手紙はboss資源・霧資源へ混ぜず、開封開始を抑止する。 */
    public static boolean shouldSuppressNaturalLetter(SealedLetterEntity letter) {
        return letter.isMobShared() && insideBossArena(letter.blockPosition());
    }

    private static void playSailTelegraph(ServerLevel level, UnreadShipEncounterData data) {
        Optional<BlockPos> mastPos = anchorPos("harbor_ship_mast_base");
        if (mastPos.isEmpty()) {
            return;
        }
        BlockPos mast = mastPos.get();
        level.playSound(null, mast, UnderstorySoundEvents.MOB_SHIP_SAIL.get(), SoundSource.HOSTILE, 0.95F, 0.95F);
        level.sendParticles(ParticleTypes.CLOUD, mast.getX() + 0.5D, mast.getY() + 7.0D, mast.getZ() + 0.5D,
                28, 1.8D, 2.8D, 0.35D, 0.015D);
        // 帆panelを粒子で矩形に描く。音だけのtelegraphにせず、甲板から白い帆が張る形が見えるようにする。
        for (int row = 0; row < 6; row++) {
            double halfWidth = 1.8D - row * 0.22D;
            for (int col = -4; col <= 4; col++) {
                double xOffset = halfWidth * col / 4.0D;
                level.sendParticles(ParticleTypes.END_ROD,
                        mast.getX() + 0.5D + xOffset,
                        mast.getY() + 4.2D + row * 0.55D,
                        mast.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
        MeasurementGameplayService.recordBossTelegraphForAudience(level.getServer(), audience(level.getServer(), level, data), "letter_storm", ENGAGED_TELEGRAPH_TICKS);
    }

    /** 帆の見え始めだけでなく1.5秒の読み合い中も、帆panelと帆索が甲板から見え続けるようにする。 */
    private static void playSailTelegraphPulse(ServerLevel level) {
        Optional<BlockPos> mastPos = anchorPos("harbor_ship_mast_base");
        if (mastPos.isEmpty()) {
            return;
        }
        BlockPos mast = mastPos.get();
        for (int rope = -1; rope <= 1; rope++) {
            for (int segment = 0; segment < 5; segment++) {
                level.sendParticles(ParticleTypes.ASH,
                        mast.getX() + 0.5D + rope * 1.25D,
                        mast.getY() + 3.0D + segment * 0.9D,
                        mast.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
        for (int row = 0; row < 4; row++) {
            double halfWidth = 1.45D - row * 0.22D;
            for (int col = -3; col <= 3; col++) {
                level.sendParticles(ParticleTypes.END_ROD,
                        mast.getX() + 0.5D + halfWidth * col / 3.0D,
                        mast.getY() + 4.35D + row * 0.62D,
                        mast.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
    }

    private static void fireSharedMoment(MinecraftServer server, UnreadShipEncounterData data, String hook) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        for (ServerPlayer player : audience(server, level, data)) {
            MeasurementGameplayService.fireMomentsForHook(player, hook);
        }
    }

    private static List<ServerPlayer> audience(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        Map<UUID, ServerPlayer> result = new LinkedHashMap<>();
        for (UUID uuid : data.participants()) {
            ServerPlayer player = findPlayer(server, uuid);
            if (player != null) {
                result.put(uuid, player);
            }
        }
        for (ServerPlayer player : playersInArena(level)) {
            result.putIfAbsent(player.getUUID(), player);
        }
        return List.copyOf(result.values());
    }

    private static ServerPlayer findPlayer(MinecraftServer server, UUID uuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        if (player != null) {
            return player;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return null;
        }
        for (ServerPlayer candidate : level.players()) {
            if (candidate.getUUID().equals(uuid)) {
                return candidate;
            }
        }
        return null;
    }

    private static List<ServerPlayer> participantPlayers(ServerLevel level, UnreadShipEncounterData data) {
        List<ServerPlayer> result = new ArrayList<>();
        for (UUID uuid : data.participants()) {
            ServerPlayer player = findPlayer(level.getServer(), uuid);
            if (player != null && player.isAlive() && !player.isSpectator() && insideBossArena(player.blockPosition())) {
                result.add(player);
            }
        }
        return result;
    }

    private static List<ServerPlayer> playersInArena(ServerLevel level) {
        List<ServerPlayer> result = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator() && insideBossArena(player.blockPosition())) {
                result.add(player);
            }
        }
        return result;
    }

    public static boolean insideBossArena(BlockPos pos) {
        return insideRegionType("boss_arena", pos);
    }

    private static boolean insideRegionType(String type, BlockPos pos) {
        ReefLayoutDefinition layout = layout();
        if (layout == null) {
            return false;
        }
        Position position = new Position(pos.getX(), pos.getY(), pos.getZ());
        for (LayoutRegion region : layout.regions()) {
            if (!type.equals(region.regionType())) {
                continue;
            }
            Position origin = region.origin();
            Position size = region.size();
            if (position.x() >= origin.x() && position.x() < origin.x() + size.x()
                    && position.y() >= origin.y() && position.y() < origin.y() + size.y()
                    && position.z() >= origin.z() && position.z() < origin.z() + size.z()) {
                return true;
            }
        }
        return false;
    }

    private static LayoutRegion region(String type) {
        ReefLayoutDefinition layout = layout();
        if (layout == null) {
            return null;
        }
        for (LayoutRegion region : layout.regions()) {
            if (type.equals(region.regionType())) {
                return region;
            }
        }
        return null;
    }

    private static ReefLayoutDefinition layout() {
        return UnderstoryContentManager.reefLayout(ResourceLocation.tryParse(REEF_ID));
    }

    private static Optional<BlockPos> anchorPos(String name) {
        ReefLayoutDefinition layout = layout();
        if (layout == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = layout.anchor(name);
        if (anchor == null) {
            return Optional.empty();
        }
        Position p = anchor.position();
        return Optional.of(new BlockPos(p.x(), p.y(), p.z()));
    }

    private static AABB arenaBox() {
        ReefLayoutDefinition layout = layout();
        if (layout == null) {
            return new AABB(0.0D, -64.0D, 0.0D, 0.0D, -64.0D, 0.0D);
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        boolean found = false;
        for (LayoutRegion region : layout.regions()) {
            if (!"boss_arena".equals(region.regionType())) {
                continue;
            }
            found = true;
            minX = Math.min(minX, region.origin().x());
            minY = Math.min(minY, region.origin().y());
            minZ = Math.min(minZ, region.origin().z());
            maxX = Math.max(maxX, region.origin().x() + region.size().x());
            maxY = Math.max(maxY, region.origin().y() + region.size().y());
            maxZ = Math.max(maxZ, region.origin().z() + region.size().z());
        }
        return found ? new AABB(minX, minY, minZ, maxX, maxY, maxZ) : new AABB(0.0D, -64.0D, 0.0D, 0.0D, -64.0D, 0.0D);
    }

    /** VS-56がbossの論理tickを進めるための公開入口。通常playでは使わない。 */
    public static void advanceForVerification(MinecraftServer server, int ticks) {
        for (int i = 0; i < Math.max(0, ticks); i++) {
            tickEncounter(server);
        }
    }
}
