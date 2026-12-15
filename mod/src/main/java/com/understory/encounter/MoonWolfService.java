package com.understory.encounter;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.moonlight.MoonlightEnvironmentService;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** VS-25：月欠狼の開始・中断・巻き戻し・撃破・報酬を束ねる共有サービス。 */
public final class MoonWolfService {
    private static final double START_RADIUS = 16.0D;
    private static final double ARENA_RADIUS = 32.0D;
    private static final double LEAVE_RADIUS = 38.0D;
    private static final int EMPTY_INTERRUPT_TICKS = 40;
    private static final int ELDER_MOVE_TICKS = 240;
    private static final int LIGHT_RETURN_TICKS = 40;

    private MoonWolfService() {
    }

    public static MoonWolfData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(MoonWolfData.factory(), MoonWolfData.DATA_NAME);
    }

    public static MoonlightCycleData cycleData(MinecraftServer server) {
        return MoonlightEnvironmentService.cycleData(server);
    }

    public static MoonWolfData.CombatState combatState(Level level) {
        if (!(level instanceof ServerLevel serverLevel) || serverLevel.getServer() == null) {
            return MoonWolfData.CombatState.PATROL;
        }
        return data(serverLevel.getServer()).state();
    }

    public static float scaledMaxHealth(int participantCount) {
        int additional = Math.max(0, participantCount - 1);
        // docs/63 S-2：ボスHP係数（SERVER config——modpack/サーバー運営の難度調整）。
        return (float) (MoonWolfEntity.BASE_MAX_HEALTH * (1.0F + 0.5F * additional) * com.understory.config.UnderstoryConfig.bossHpScale());
    }

    public static float damageCoefficient(MoonlightCycleData.Phase phase) {
        return switch (phase) {
            case WANING -> 0.3F;
            case HALF -> 0.5F;
            case WAXING -> 0.8F;
            case FULL_MOON_WINDOW -> 2.5F;
        };
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        tickEncounter(event.getServer());
    }

    /** 検証でも同じ周期処理を直接回せる公開入口。実サーバーでは1tickに1回だけ呼ぶ。 */
    public static void tickEncounter(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MoonWolfData data = data(server);
        MoonWolfEntity wolf = data.state() == MoonWolfData.CombatState.COMPLETED ? null : ensureWolf(level, data);
        updateCombatLifecycle(server, level, data, wolf);
        MoonlightCycleData currentCycle = cycleData(server);
        if (data.state() == MoonWolfData.CombatState.ENGAGED
                || (data.state() == MoonWolfData.CombatState.COMPLETED && currentCycle.active() && !currentCycle.paused())) {
            // 結末Aでは撃破後も月が満ち欠けへ戻る。結末B/未選択では paused のままなのでここへ入らない。
            tickMoonCycle(server, level, data);
        }
        if (wolf != null && !wolf.isRemoved()) {
            syncWolfHealth(data, wolf);
        }
        containWolves(level, wolf);
        updateElder(level, data);
        processLightReturn(level, data, wolf);
        containProgressItems(level, data);
        processPendingRewards(server, data);
    }

    private static void tickMoonCycle(MinecraftServer server, ServerLevel level, MoonWolfData data) {
        MoonlightCycleData cycle = cycleData(server);
        MoonlightCycleData.Phase previous = cycle.phase();
        if (cycle.tick(level.getGameTime())) {
            if (data.state() == MoonWolfData.CombatState.ENGAGED) {
                boolean opening = previous != MoonlightCycleData.Phase.FULL_MOON_WINDOW
                        && cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW;
                boolean closing = previous == MoonlightCycleData.Phase.FULL_MOON_WINDOW
                        && cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW;
                if (opening || closing) {
                    MeasurementGameplayService.recordBossWindowTransition(
                            server, data, opening, cycle.phase().name().toLowerCase(java.util.Locale.ROOT));
                }
            }
            MoonlightEnvironmentService.firePhaseCue(level, cycle, level.players());
            MoonlightEnvironmentService.syncCycle(server, level, cycle);
        }
    }

    private static MoonWolfEntity ensureWolf(ServerLevel level, MoonWolfData data) {
        BlockPos center = arenaCenter();
        MoonWolfEntity wolf = null;
        Optional<UUID> savedUuid = data.entityUuidParsed();
        if (savedUuid.isPresent()) {
            Entity entity = level.getEntity(savedUuid.get());
            if (entity instanceof MoonWolfEntity found && !found.isRemoved()) {
                wolf = found;
            }
        }
        List<MoonWolfEntity> nearby = level.getEntitiesOfClass(MoonWolfEntity.class, arenaBox(52.0D, 14.0D));
        if (!nearby.isEmpty()) {
            MoonWolfEntity keep = wolf == null ? nearby.getFirst() : wolf;
            for (MoonWolfEntity duplicate : nearby) {
                if (duplicate != keep) {
                    duplicate.discard();
                }
            }
            wolf = keep;
        }
        if (wolf == null && !level.isLoaded(center)) {
            return null;
        }
        if (wolf == null) {
            wolf = new MoonWolfEntity(com.understory.foreign.UnderstoryEntities.MOON_WOLF.get(), level);
            BlockPos spawn = patrolPoints(level).getFirst();
            wolf.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
            if (!level.isLoaded(spawn) || !level.addFreshEntity(wolf)) {
                return null;
            }
        }
        wolf.configurePatrol(patrolPoints(level));
        applyScaledMaxHealth(wolf, data.scaledMaxHealth(), data.savedHealth());
        data.entityUuid(wolf.getUUID());
        if (data.state() == MoonWolfData.CombatState.ENGAGED) {
            wolf.engageCombat();
        }
        return wolf;
    }

    private static void applyScaledMaxHealth(MoonWolfEntity wolf, float maxHealth, float health) {
        if (wolf.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH) != null) {
            wolf.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(maxHealth);
        }
        if (health > 0.0F) {
            wolf.setHealth(Math.min(maxHealth, health));
        } else {
            wolf.setHealth(maxHealth);
        }
    }

    private static void updateCombatLifecycle(MinecraftServer server, ServerLevel level, MoonWolfData data, MoonWolfEntity wolf) {
        long gameTime = level.getGameTime();
        MoonlightCycleData cycle = cycleData(server);
        if (data.state() == MoonWolfData.CombatState.PATROL) {
            Optional<ServerPlayer> starter = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .filter(MoonlightEnvironmentService::shouldActivateCombatCycle)
                    .filter(player -> horizontalDistanceSqr(player.blockPosition(), arenaCenter()) <= START_RADIUS * START_RADIUS)
                    .findFirst();
            if (starter.isPresent() && wolf != null) {
                data.state(MoonWolfData.CombatState.ENGAGED);
                data.combatStartedGameTime(gameTime);
                data.emptySinceGameTime(-1L);
                for (ServerPlayer player : playersInArena(level)) {
                    data.addParticipant(player.getUUID());
                }
                rescaleHealth(wolf, data, true);
                cycle.resetForCombat();
                cycle.activate();
                wolf.engageCombat();
                MoonlightEnvironmentService.syncCycle(server, level, cycle);
                MeasurementGameplayService.recordBossFightStarted(server, data, false, gameTime);
            }
            return;
        }

        if (data.state() == MoonWolfData.CombatState.INTERLUDE) {
            boolean resumed = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .anyMatch(player -> (data.isParticipant(player.getUUID()) && horizontalDistanceSqr(player.blockPosition(), arenaCenter()) <= ARENA_RADIUS * ARENA_RADIUS)
                            || MoonlightEnvironmentService.shouldActivateCombatCycle(player));
            if (resumed && wolf != null) {
                data.state(MoonWolfData.CombatState.ENGAGED);
                data.combatStartedGameTime(gameTime);
                data.emptySinceGameTime(-1L);
                cycle.activate();
                wolf.engageCombat();
                MoonlightEnvironmentService.syncCycle(server, level, cycle);
                MeasurementGameplayService.recordBossFightStarted(server, data, true, gameTime);
            }
            return;
        }

        if (data.state() != MoonWolfData.CombatState.ENGAGED) {
            return;
        }

        boolean changedParticipants = false;
        for (ServerPlayer player : playersInArena(level)) {
            if (horizontalDistanceSqr(player.blockPosition(), arenaCenter()) <= ARENA_RADIUS * ARENA_RADIUS) {
                changedParticipants |= data.addParticipant(player.getUUID());
            }
        }
        if (changedParticipants && wolf != null) {
            rescaleHealth(wolf, data, false);
        }

        boolean anyParticipantInside = !participantsInArena(level).isEmpty();
        if (anyParticipantInside) {
            data.emptySinceGameTime(-1L);
        } else {
            if (data.emptySinceGameTime() < 0L) {
                data.emptySinceGameTime(gameTime);
            }
            if (gameTime - data.emptySinceGameTime() >= EMPTY_INTERRUPT_TICKS && wolf != null) {
                long startedGameTime = data.combatStartedGameTime();
                data.state(MoonWolfData.CombatState.INTERLUDE);
                cycle.pause();
                wolf.pauseCombat();
                MoonlightEnvironmentService.syncCycle(server, level, cycle);
                MeasurementGameplayService.recordBossFightEnded(
                        server, data, "flee", "interlude", startedGameTime, gameTime);
            }
        }
    }

    private static void rescaleHealth(MoonWolfEntity wolf, MoonWolfData data, boolean resetToFull) {
        float oldMax = Math.max(1.0F, data.scaledMaxHealth());
        float damageDone = Math.max(0.0F, oldMax - wolf.getHealth());
        float newMax = scaledMaxHealth(data.participantCount());
        data.scaledMaxHealth(newMax);
        applyScaledMaxHealth(wolf, newMax, resetToFull ? newMax : Math.max(1.0F, newMax - damageDone));
        data.savedHealth(wolf.getHealth());
    }

    private static void syncWolfHealth(MoonWolfData data, MoonWolfEntity wolf) {
        if (data.state() == MoonWolfData.CombatState.ENGAGED && wolf.isAlive() && wolf.getHealth() > 0.0F) {
            data.savedHealth(wolf.getHealth());
        }
    }

    private static void containWolves(ServerLevel level, MoonWolfEntity authoritative) {
        List<MoonWolfEntity> wolves = new ArrayList<>(level.getEntitiesOfClass(MoonWolfEntity.class, arenaBox(58.0D, 16.0D)));
        if (authoritative != null && !wolves.contains(authoritative)) {
            wolves.add(authoritative);
        }
        for (MoonWolfEntity wolf : wolves) {
            containWolf(level, wolf);
        }
    }

    private static void containWolf(ServerLevel level, MoonWolfEntity wolf) {
        BlockPos center = arenaCenter();
        double dx = wolf.getX() - (center.getX() + 0.5D);
        double dz = wolf.getZ() - (center.getZ() + 0.5D);
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance <= ARENA_RADIUS) {
            return;
        }
        double scale = ARENA_RADIUS / Math.max(0.1D, distance);
        double x = center.getX() + 0.5D + dx * scale;
        double z = center.getZ() + 0.5D + dz * scale;
        wolf.setPos(x, wolf.getY(), z);
        wolf.getNavigation().moveTo(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 1.0D);
    }

    public static boolean canDamageWolf(MoonWolfEntity wolf) {
        if (!(wolf.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        MoonWolfData data = data(serverLevel.getServer());
        return data.state() == MoonWolfData.CombatState.ENGAGED;
    }

    public static void onWolfDamaged(MoonWolfEntity wolf, net.minecraft.world.damagesource.DamageSource source) {
        if (!(wolf.level() instanceof ServerLevel level)) {
            return;
        }
        MoonWolfData data = data(level.getServer());
        if (data.state() != MoonWolfData.CombatState.ENGAGED) {
            return;
        }
        ServerPlayer responsible = responsiblePlayer(source);
        if (responsible != null && data.addParticipant(responsible.getUUID())) {
            rescaleHealth(wolf, data, false);
        }
        if (wolf.getHealth() > 0.0F) {
            data.savedHealth(wolf.getHealth());
        }
        if (responsible != null && cycleData(level.getServer()).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            MeasurementGameplayService.recordAttackInWindow(level.getServer(), data, source);
            registerFullWindowHit(level, wolf, responsible);
        }
    }

    /** 直接打撃だけでなく、矢・投げ具の所有者も「着弾した参加者」として扱う。 */
    private static ServerPlayer responsiblePlayer(net.minecraft.world.damagesource.DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return player;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner) {
            return owner;
        }
        if (source.getEntity() instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner) {
            return owner;
        }
        return null;
    }

    /** 満月窓の着弾だけが空の月を一段満たす。同じ窓では1段まで。 */
    public static void registerFullWindowHit(ServerLevel level, MoonWolfEntity wolf, ServerPlayer player) {
        MoonWolfData data = data(level.getServer());
        MoonlightCycleData cycle = cycleData(level.getServer());
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                || cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            return;
        }
        int windowSerial = cycle.fullMoonWindowCount();
        if (windowSerial == data.lastChargedWindowSerial()) {
            return;
        }
        data.lastChargedWindowSerial(windowSerial);
        data.chargeStage(data.chargeStage() + 1);
        MeasurementGameplayService.fireBossMomentForAudience(level.getServer(), data, "moon_progress_visibility");
        level.playSound(null, wolf.blockPosition(), com.understory.sound.UnderstorySoundEvents.WORLD_MOON_PHASE.get(), SoundSource.AMBIENT, 0.85F, 1.0F);
        if (data.chargeStage() >= 3) {
            beginLightReturn(level, data, wolf);
        }
    }

    public static void onWolfFatigued(MoonWolfEntity wolf) {
        if (!(wolf.level() instanceof ServerLevel level)) {
            return;
        }
        MoonWolfData data = data(level.getServer());
        wolf.setHealth(1.0F);
        data.savedHealth(1.0F);
    }

    private static void beginLightReturn(ServerLevel level, MoonWolfData data, MoonWolfEntity wolf) {
        MeasurementGameplayService.recordBossFightEnded(
                level.getServer(), data, "victory", null, data.combatStartedGameTime(), level.getGameTime());
        MeasurementGameplayService.fireBossMomentForAudience(level.getServer(), data, "moon_wolf_light_return");
        if (cycleData(level.getServer()).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            MeasurementGameplayService.recordBossWindowTransition(level.getServer(), data, false, "waxing");
        }
        data.state(MoonWolfData.CombatState.RETURNING_LIGHT);
        data.returnLightTicks(0);
        data.returnStart(wolf.getX(), wolf.getY() + 0.8D, wolf.getZ());
        wolf.beginLightReturn();
        MoonlightCycleData cycle = cycleData(level.getServer());
        cycle.completeNearFullMoon();
        MoonlightEnvironmentService.syncCycle(level.getServer(), level, cycle);
        level.playSound(null, wolf.blockPosition(), com.understory.sound.UnderstorySoundEvents.WORLD_MOON_PHASE.get(), SoundSource.AMBIENT, 0.95F, 0.9F);
    }

    private static void processLightReturn(ServerLevel level, MoonWolfData data, MoonWolfEntity wolf) {
        if (data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return;
        }
        int ticks = data.returnLightTicks() + 1;
        data.returnLightTicks(ticks);
        Vec3 start = new Vec3(data.returnStartX(), data.returnStartY(), data.returnStartZ());
        if (start.lengthSqr() < 1.0E-4 && wolf != null) {
            start = wolf.position().add(0.0D, 0.8D, 0.0D);
        }
        Villager elder = findElder(level);
        Vec3 end = elder != null
                ? elder.position().add(0.0D, 1.0D, 0.0D)
                : bottomCenter(elderEdgePosition(level)).add(0.0D, 1.0D, 0.0D);
        double progress = Math.min(1.0D, ticks / (double) LIGHT_RETURN_TICKS);
        for (int i = 0; i < 5; i++) {
            double local = Math.min(1.0D, progress + i * 0.025D);
            Vec3 point = start.add(end.subtract(start).scale(local));
            level.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 2, 0.04D, 0.04D, 0.04D, 0.0D);
        }
        if (ticks < LIGHT_RETURN_TICKS) {
            return;
        }
        if (wolf != null && !wolf.isRemoved()) {
            wolf.discard();
        }
        data.clearEntityUuid();
        data.state(MoonWolfData.CombatState.COMPLETED);
        data.completedAtGameTime(level.getGameTime());
        data.elderStage(MoonWolfData.ElderStage.EDGE);
        for (UUID participant : data.participants()) {
            data.addPendingReward(participant);
        }
        level.sendParticles(ParticleTypes.END_ROD, end.x, end.y, end.z, 60, 0.35D, 0.45D, 0.35D, 0.02D);
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            rewindForPlayerDeath(player);
        }
    }

    /** 死亡は戦闘前への巻き戻し。幕間へ逃げ切った後の死亡では進行を消さない。 */
    public static void rewindForPlayerDeath(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || !player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        MoonWolfData data = data(server);
        if (data.state() != MoonWolfData.CombatState.ENGAGED || !data.isParticipant(player.getUUID())) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MoonWolfEntity wolf = ensureWolf(level, data);
        MeasurementGameplayService.recordBossFightEnded(
                server, data, "wipe", null, data.combatStartedGameTime(), level.getGameTime());
        if (cycleData(server).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            MeasurementGameplayService.recordBossWindowTransition(server, data, false, "waning");
        }
        data.rewindCombat();
        cycleData(server).resetForCombat();
        if (wolf != null) {
            wolf.rewindCombat();
            applyScaledMaxHealth(wolf, data.scaledMaxHealth(), data.scaledMaxHealth());
        }
        returnElderHome(level);
        MoonlightEnvironmentService.syncCycle(server, level, cycleData(server));
    }

    private static void updateElder(ServerLevel level, MoonWolfData data) {
        if (com.understory.chapter.ChapterProgressData.get(level.getServer())
                .chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL).effectFlag("rescuer_move", "completed")) {
            // VS-26で村へ救出した後は村側を正本にし、林側の戦闘演出が翁を探して再配置へ走らないようにする。
            return;
        }
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT
                && data.state() != MoonWolfData.CombatState.COMPLETED) {
            return;
        }
        MoonlightCycleData cycle = cycleData(level.getServer());
        Villager elder = ensureElder(level);
        if (elder == null) {
            return;
        }
        if (data.elderStage() == MoonWolfData.ElderStage.NONE
                && cycle.phase() == MoonlightCycleData.Phase.WAXING
                && cycle.cyclesCompleted() == 2) {
            BlockPos entrance = elderEntrancePosition(level);
            elder.addTag("understory_npc_manual_position");
            elder.setPos(entrance.getX() + 0.5D, entrance.getY(), entrance.getZ() + 0.5D);
            data.elderStage(MoonWolfData.ElderStage.MOVING);
            data.elderMoveTicks(0);
            MeasurementGameplayService.fireBossMomentForAudience(level.getServer(), data, "moon_wolf_elder_arrival");
        }
        if (data.elderStage() != MoonWolfData.ElderStage.MOVING
                && data.elderStage() != MoonWolfData.ElderStage.ENTRANCE) {
            return;
        }
        if (data.state() != MoonWolfData.CombatState.ENGAGED) {
            return;
        }
        int moveTicks = data.elderMoveTicks() + 1;
        data.elderMoveTicks(moveTicks);
        double progress = Math.min(1.0D, moveTicks / (double) ELDER_MOVE_TICKS);
        Vec3 start = bottomCenter(elderEntrancePosition(level));
        Vec3 end = bottomCenter(elderEdgePosition(level));
        Vec3 current = start.add(end.subtract(start).scale(progress));
        BlockPos ground = surfacePosition(level, net.minecraft.util.Mth.floor(current.x), net.minecraft.util.Mth.floor(current.z));
        elder.setPos(current.x, ground.getY(), current.z);
        if (progress >= 1.0D || cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            elder.setPos(end.x, end.y, end.z);
            data.elderStage(MoonWolfData.ElderStage.EDGE);
        }
    }

    private static Villager ensureElder(ServerLevel level) {
        Villager existing = findElder(level);
        if (existing != null) {
            return existing;
        }
        ResourceLocation placementId = ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/moon_viewing_elder");
        PlacementDefinition placement = UnderstoryContentManager.placements().get(placementId);
        if (placement == null) {
            return null;
        }
        Optional<Position> position = ContentPlacementService.resolvePosition(placement);
        if (position.isEmpty()) {
            return null;
        }
        Position pos = position.orElseThrow();
        level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
        ContentPlacementService.materialize(level, placementId.toString(), placement, pos);
        return findElder(level);
    }

    private static Villager findElder(ServerLevel level) {
        List<Villager> elders = new ArrayList<>(level.getEntitiesOfClass(Villager.class, moonForestBox(),
                villager -> "moon_viewing_elder".equals(com.understory.village.VillageNpcService.roleOf(villager)) && !villager.isRemoved()));
        elders.sort(Comparator.comparingDouble(villager -> villager.distanceToSqr(Vec3.atCenterOf(arenaCenter()))));
        for (int i = 1; i < elders.size(); i++) {
            elders.get(i).discard();
        }
        return elders.isEmpty() ? null : elders.getFirst();
    }

    private static void returnElderHome(ServerLevel level) {
        Villager elder = findElder(level);
        if (elder == null) {
            return;
        }
        PlacementDefinition placement = UnderstoryContentManager.placements().get(
                ResourceLocation.fromNamespaceAndPath("understory", "chapter01/moon_forest/moon_viewing_elder"));
        if (placement == null) {
            return;
        }
        Optional<Position> position = ContentPlacementService.resolvePosition(placement);
        elder.removeTag("understory_npc_manual_position");
        position.ifPresent(pos -> elder.setPos(pos.x() + 0.5D, pos.y() + 1.0D, pos.z() + 0.5D));
    }

    public static List<ServerPlayer> participantsInArena(ServerLevel level) {
        MoonWolfData data = data(level.getServer());
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || !data.isParticipant(player.getUUID())) {
                continue;
            }
            if (horizontalDistanceSqr(player.blockPosition(), arenaCenter()) <= LEAVE_RADIUS * LEAVE_RADIUS) {
                players.add(player);
            }
        }
        return players;
    }

    private static List<ServerPlayer> playersInArena(ServerLevel level) {
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator()
                    && horizontalDistanceSqr(player.blockPosition(), arenaCenter()) <= LEAVE_RADIUS * LEAVE_RADIUS) {
                players.add(player);
            }
        }
        return players;
    }

    private static void containProgressItems(ServerLevel level, MoonWolfData data) {
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.INTERLUDE
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return;
        }
        BlockPos center = arenaCenter();
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, arenaBox(58.0D, 16.0D));
        for (ItemEntity item : items) {
            if (!isProgressItem(item.getItem())) {
                continue;
            }
            double dx = item.getX() - (center.getX() + 0.5D);
            double dz = item.getZ() - (center.getZ() + 0.5D);
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance <= ARENA_RADIUS) {
                continue;
            }
            double scale = (ARENA_RADIUS - 1.5D) / Math.max(0.1D, distance);
            double x = center.getX() + 0.5D + dx * scale;
            double z = center.getZ() + 0.5D + dz * scale;
            item.setPos(x, center.getY() + 1.2D, z);
            item.setDeltaMovement(-dx / Math.max(1.0D, distance) * 0.08D, 0.0D, -dz / Math.max(1.0D, distance) * 0.08D);
        }
    }

    private static boolean isProgressItem(ItemStack stack) {
        return stack.is(UnderstoryItems.PICKING_BASKET.get())
                || stack.is(UnderstoryItems.SALVAGE_POUCH.get())
                || stack.is(UnderstoryItems.MOON_FRAGMENT.get());
    }

    /** HG-0106d：月欠狼の進行中に拾得抑止される領域のactive memoryを縮退候補から外す。 */
    private static final com.understory.discard.DeliveryProtectionProbe DELIVERY_PROTECTION_PROBE = MoonWolfService::isDeliveryMemoryProtected;

    public static void registerDeliveryProtection() {
        com.understory.discard.OriginDeliveryService.registerProtectionProbe(DELIVERY_PROTECTION_PROBE);
    }

    private static boolean isDeliveryMemoryProtected(
            MinecraftServer server,
            com.understory.discard.OriginDeliveryData.DeliveryRecord record) {
        MoonWolfData data = data(server);
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.INTERLUDE
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return false;
        }
        if (!record.hasPosition) {
            return false;
        }
        return horizontalDistanceSqr(BlockPos.of(record.position), arenaCenter())
                <= (ARENA_RADIUS + 3.0D) * (ARENA_RADIUS + 3.0D);
    }

    /** 急の内側では探索・断片収穫を発火させない。殻へ戻った完了後は再開する。 */
    public static boolean isPickupSuppressed(ServerPlayer player, BlockPos pos) {
        MinecraftServer server = player.getServer();
        if (server == null || !player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        MoonWolfData data = data(server);
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.INTERLUDE
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return false;
        }
        return horizontalDistanceSqr(pos, arenaCenter()) <= (ARENA_RADIUS + 3.0D) * (ARENA_RADIUS + 3.0D);
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            processPendingRewardFor(player, data(player.getServer()));
        }
    }

    private static void processPendingRewards(MinecraftServer server, MoonWolfData data) {
        if (data.pendingRewards().isEmpty()) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        for (UUID uuid : List.copyOf(data.pendingRewards())) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null && level != null) {
                player = level.players().stream()
                        .filter(candidate -> candidate.getUUID().equals(uuid))
                        .findFirst()
                        .orElse(null);
            }
            if (player != null) {
                processPendingRewardFor(player, data);
            }
        }
    }

    private static void processPendingRewardFor(ServerPlayer player, MoonWolfData data) {
        if (!data.pendingRewards().contains(player.getUUID())) {
            return;
        }
        if (grantReward(player, data)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("月の欠片と、翁に手入れされた拾得の携行品を受け取った。"));
        }
    }

    /** 報酬は参加者ごとの個別層骨格。籠は中身を保ったまま容量6の携行品へ変える。 */
    public static boolean grantReward(ServerPlayer player, MoonWolfData data) {
        if (data.isRewarded(player.getUUID())) {
            return true;
        }
        int basketSlot = -1;
        int emptySlots = 0;
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            ItemStack stack = player.getInventory().items.get(i);
            if (stack.is(UnderstoryItems.PICKING_BASKET.get()) && basketSlot < 0) {
                basketSlot = i;
            }
            if (stack.isEmpty()) {
                emptySlots++;
            }
        }
        int requiredEmptySlots = basketSlot >= 0 ? 1 : 2;
        if (emptySlots < requiredEmptySlots) {
            return false;
        }
        if (basketSlot >= 0) {
            ItemStack basket = player.getInventory().getItem(basketSlot);
            ItemStack pouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
            pouch.set(DataComponents.BUNDLE_CONTENTS, basket.get(DataComponents.BUNDLE_CONTENTS));
            if (basket.has(DataComponents.CUSTOM_NAME)) {
                pouch.set(DataComponents.CUSTOM_NAME, basket.get(DataComponents.CUSTOM_NAME));
            }
            player.getInventory().setItem(basketSlot, pouch);
        } else if (!player.getInventory().add(new ItemStack(UnderstoryItems.SALVAGE_POUCH.get()))) {
            return false;
        }
        if (!player.getInventory().add(new ItemStack(UnderstoryItems.MOON_FRAGMENT.get()))) {
            return false;
        }
        data.markRewarded(player.getUUID());
        return true;
    }

    public static BlockPos arenaCenter() {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        if (reef != null) {
            LayoutAnchor anchor = reef.anchor("picking_hill");
            if (anchor != null) {
                return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
            }
        }
        return new BlockPos(370, 70, -15);
    }

    public static BlockPos elderEntrancePosition(ServerLevel level) {
        BlockPos center = arenaCenter();
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        BlockPos hill = new BlockPos(340, 72, 0);
        if (reef != null && reef.anchor("moon_reading_hill") != null) {
            Position position = reef.anchor("moon_reading_hill").position();
            hill = new BlockPos(position.x(), position.y(), position.z());
        }
        double dx = hill.getX() - center.getX();
        double dz = hill.getZ() - center.getZ();
        double length = Math.max(1.0D, Math.sqrt(dx * dx + dz * dz));
        int x = (int) Math.round(center.getX() + dx / length * 31.0D);
        int z = (int) Math.round(center.getZ() + dz / length * 31.0D);
        return surfacePosition(level, x, z);
    }

    public static BlockPos elderEdgePosition(ServerLevel level) {
        BlockPos center = arenaCenter();
        BlockPos entrance = elderEntrancePosition(level);
        double dx = center.getX() - entrance.getX();
        double dz = center.getZ() - entrance.getZ();
        double length = Math.max(1.0D, Math.sqrt(dx * dx + dz * dz));
        int x = (int) Math.round(entrance.getX() + dx / length * 7.0D);
        int z = (int) Math.round(entrance.getZ() + dz / length * 7.0D);
        return surfacePosition(level, x, z);
    }

    private static Vec3 bottomCenter(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
    }

    private static BlockPos surfacePosition(ServerLevel level, int x, int z) {
        BlockPos center = arenaCenter();
        for (int y = center.getY() + 7; y >= center.getY() - 4; y--) {
            BlockPos ground = new BlockPos(x, y, z);
            if (!level.getBlockState(ground).getCollisionShape(level, ground).isEmpty()
                    && level.isEmptyBlock(ground.above())) {
                return ground.above();
            }
        }
        return new BlockPos(x, center.getY() + 1, z);
    }

    public static List<BlockPos> patrolPoints() {
        BlockPos center = arenaCenter();
        List<BlockPos> points = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            double angle = Math.toRadians(i * 60.0D);
            int x = center.getX() + (int) Math.round(Math.cos(angle) * 23.0D);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * 23.0D);
            points.add(new BlockPos(x, center.getY() + 1, z));
        }
        return points;
    }

    /** 生成地形の実表面へ合わせる。配置アンカーは設計座標で、国の丘の実高さと1〜数mずれることがある。 */
    public static List<BlockPos> patrolPoints(ServerLevel level) {
        List<BlockPos> points = new ArrayList<>();
        for (BlockPos point : patrolPoints()) {
            int surfaceY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    point.getX(), point.getZ());
            points.add(new BlockPos(point.getX(), surfaceY, point.getZ()));
        }
        return points;
    }

    private static double horizontalDistanceSqr(BlockPos pos, BlockPos center) {
        double dx = pos.getX() - center.getX();
        double dz = pos.getZ() - center.getZ();
        return dx * dx + dz * dz;
    }

    public static double horizontalDistanceSqrPublic(BlockPos pos, BlockPos center) {
        return horizontalDistanceSqr(pos, center);
    }

    private static AABB arenaBox(double horizontal, double vertical) {
        return new AABB(arenaCenter()).inflate(horizontal, vertical, horizontal);
    }

    private static AABB moonForestBox() {
        return new AABB(220, 45, -60, 420, 110, 110);
    }
}
