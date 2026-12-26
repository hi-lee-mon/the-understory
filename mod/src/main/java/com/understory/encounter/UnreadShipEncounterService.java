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
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** C2-05：未読の座礁船 boss encounter。開封で装甲を剥がし、P3の差出人のない手紙を届けて完了する。 */
public final class UnreadShipEncounterService {
    public static final String CHAPTER_ID = "chapter02_unread_harbor";
    static final String REEF_ID = "understory:unread_harbor";
    static final int ENGAGED_TELEGRAPH_TICKS = 30;
    static final int P3_OPEN_TICKS = 40;
    static final int EMPTY_INTERMISSION_TICKS = 100;
    static final int MAILBAG_DELAY_TICKS = 100;
    static final int SWARM_DELAY_TICKS = 30;
    static final int ARMOR_VISUAL_COUNT = 12;
    static final int CARRIER_RESTART_GRACE_TICKS = 400;
    static final long DEFAULT_WAVE_SEED = 20261218L;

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
        UnreadShipCargoService.reconcileCore(level, data);
        UnreadShipCargoService.reconcileCargoBlockade(level, data);
        updateParticipantsAndIntermission(server, level, data);
        tickState(server, level, data);
        UnreadShipCargoService.reconcileF11(level, data);
        UnreadShipSupplyService.reconcileBossSupply(level, data);
        UnreadShipEncounterPresentation.reconcileArmorVisuals(level, data);
        processPendingRewards(server, data);
        UnreadShipEncounterPresentation.updateBossBar(server, data);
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

    static void refreshRequirementCache(UnreadShipEncounterData data) {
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
            if (!arenaPlayers.isEmpty() && ChapterGateService.isUnlocked(server, UnreadShipEncounterService.CHAPTER_ID)) {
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
        UnreadShipAssaultService.playSailTelegraph(level, data);
        // MUS-04：開幕一拍——開戦遷移の1回だけ。resumeEncounter（機械的復帰）では鳴らない（docs/80 §11）
        for (ServerPlayer cuePlayer : audience(server, level, data)) {
            if (cuePlayer.level() != level) {
                continue;
            }
            cuePlayer.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_WAVE_CUE_OPEN.get(),
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.9F, 1.0F);
        }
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
        UnreadShipAssaultService.stopAttacks(level, true);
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
                    UnreadShipAssaultService.playSailTelegraphPulse(level);
                }
                if (data.stateTicks() >= ENGAGED_TELEGRAPH_TICKS) {
                    UnreadShipAssaultService.launchWave(server, level, data);
                    data.state(EncounterState.P1);
                    data.waveTicksRemaining(UnreadShipAssaultService.nextWaveInterval(data));
                }
            }
            case P1, P2 -> UnreadShipAssaultService.tickWaveState(server, level, data);
            case P3_OPEN -> {
                if (data.stateTicks() % 10 == 0) {
                    UnreadShipCargoService.cargoRoomCenter().ifPresent(center -> level.sendParticles(ParticleTypes.END_ROD,
                            center.getX() + 0.5D, center.getY() + 0.55D, center.getZ() + 0.5D,
                            8, 0.65D, 0.16D, 0.65D, 0.008D));
                    // 戦闘中「封じられていた扉」としてプレイヤーが既知のblockade位置でも開場を示す。
                    // 貨物室内の粒子は甲板から壁で遮られるため、開いた戸口そのものへ出す（#558）
                    UnreadShipCargoService.cargoDoorwayCenter().ifPresent(doorway -> level.sendParticles(ParticleTypes.END_ROD,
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
                    UnreadShipCargoService.cargoDoorwayCenter().ifPresent(doorway -> level.sendParticles(ParticleTypes.END_ROD,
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

    static void enterP2(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        data.state(EncounterState.P2);
        data.waveTicksRemaining(Math.max(90, data.waveTicksRemaining()));
        fireSharedMoment(server, data, "chapter02_boss_phase2_reached");
    }

    static void enterP3Open(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        data.state(EncounterState.P3_OPEN);
        UnreadShipAssaultService.clearCombatActors(level, data);
        UnreadShipCargoService.reconcileCargoBlockade(level, data);
        UnreadShipCargoService.spawnF11(level, data);
        UnreadShipCargoService.playCargoOpening(level);
        // MUS-04：幕間のツナギ——作者の置いた幕転換（P2→P3_OPEN貨物室開放）を繋ぐ。loopは切らない（docs/80 §11）
        for (ServerPlayer cuePlayer : audience(server, level, data)) {
            if (cuePlayer.level() != level) {
                continue;
            }
            cuePlayer.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_WAVE_CUE_BRIDGE.get(),
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.9F, 1.0F);
        }
        fireSharedMoment(server, data, "chapter02_boss_phase3_reached");
    }

    static void completeEncounter(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        data.p3LetterState(P3LetterState.DELIVERED);
        data.clearF11Carrier();
        data.clearF11EntityUuid();
        data.state(EncounterState.COMPLETED);
        data.completedAtGameTime(level.getGameTime());
        UnreadShipAssaultService.clearCombatActors(level, data);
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
            UnreadShipCargoService.returnF11(level, data, null);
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
            UnreadShipCargoService.returnF11(level, data, null);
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

    /** 途中参加で要求が増えても、完了済みphaseは巻き戻さず残り装甲比へ数える。 */
    static int effectiveArmorProgress(UnreadShipEncounterData data) {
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

    static boolean stateAtOrAfter(EncounterState state, EncounterState threshold) {
        return stateOrder(state) >= stateOrder(threshold);
    }

    static int stateOrder(EncounterState state) {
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

    /** integrated serverのworld閉じ直後へ旧player参照を残さない。 */
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        UnreadShipEncounterPresentation.clearArmorBar(event.getServer());
    }

    static void fireSharedMoment(MinecraftServer server, UnreadShipEncounterData data, String hook) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        for (ServerPlayer player : audience(server, level, data)) {
            MeasurementGameplayService.fireMomentsForHook(player, hook);
        }
    }

    static List<ServerPlayer> audience(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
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

    static ServerPlayer findPlayer(MinecraftServer server, UUID uuid) {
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

    static List<ServerPlayer> participantPlayers(ServerLevel level, UnreadShipEncounterData data) {
        List<ServerPlayer> result = new ArrayList<>();
        for (UUID uuid : data.participants()) {
            ServerPlayer player = findPlayer(level.getServer(), uuid);
            if (player != null && player.isAlive() && !player.isSpectator() && insideBossArena(player.blockPosition())) {
                result.add(player);
            }
        }
        return result;
    }

    static List<ServerPlayer> playersInArena(ServerLevel level) {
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

    static boolean insideRegionType(String type, BlockPos pos) {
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

    static LayoutRegion region(String type) {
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

    static ReefLayoutDefinition layout() {
        return UnderstoryContentManager.reefLayout(ResourceLocation.tryParse(REEF_ID));
    }

    static Optional<BlockPos> anchorPos(String name) {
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

    static AABB arenaBox() {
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

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====

    /** letter projectileは命中しても着地しても、boss供給手紙へ戻す。 */
    public static void convertProjectileToSupply(ServerLevel level, LetterProjectileEntity projectile) {
        UnreadShipSupplyService.convertProjectileToSupply(level, projectile);
    }

    public static void removeSupplyLedger(MinecraftServer server, UUID uuid) {
        UnreadShipSupplyService.removeSupplyLedger(server, uuid);
    }

    /** boss供給手紙の開封完了。 */
    public static boolean completeBossSupply(ServerPlayer player, SealedLetterEntity letter) {
        return UnreadShipSupplyService.completeBossSupply(player, letter);
    }

    public static boolean isPickupSuppressed(ServerPlayer player, BlockPos pos) {
        return UnreadShipSupplyService.isPickupSuppressed(player, pos);
    }

    public static boolean shouldSuppressNaturalLetter(SealedLetterEntity letter) {
        return UnreadShipSupplyService.shouldSuppressNaturalLetter(letter);
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        UnreadShipCargoService.onBlockBreak(event);
    }

    public static boolean interactSenderlessLetter(ServerPlayer player, SenderlessLetterEntity letter) {
        return UnreadShipCargoService.interactSenderlessLetter(player, letter);
    }

    public static boolean interactCore(ServerPlayer player, UnreadShipCoreEntity core) {
        return UnreadShipCargoService.interactCore(player, core);
    }

}
