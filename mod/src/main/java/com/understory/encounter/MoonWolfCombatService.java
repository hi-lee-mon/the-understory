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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;



/** 月欠狼の戦闘制御——生命周期・ダメージ・疲労・光の回帰。MoonWolfServiceからの責務分割（Issue #626）。 */
final class MoonWolfCombatService {
    private MoonWolfCombatService() {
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

    public static MoonWolfData.CombatState combatState(Level level) {
        if (!(level instanceof ServerLevel serverLevel) || serverLevel.getServer() == null) {
            return MoonWolfData.CombatState.PATROL;
        }
        return MoonWolfService.data(serverLevel.getServer()).state();
    }

    static MoonWolfEntity ensureWolf(ServerLevel level, MoonWolfData data) {
        BlockPos center = MoonWolfService.arenaCenter();
        MoonWolfEntity wolf = null;
        Optional<UUID> savedUuid = data.entityUuidParsed();
        if (savedUuid.isPresent()) {
            Entity entity = level.getEntity(savedUuid.get());
            if (entity instanceof MoonWolfEntity found && !found.isRemoved()) {
                wolf = found;
            }
        }
        List<MoonWolfEntity> nearby = level.getEntitiesOfClass(MoonWolfEntity.class, MoonWolfService.arenaBox(52.0D, 14.0D));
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
            BlockPos spawn = MoonWolfService.patrolPoints(level).getFirst();
            wolf.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
            if (!level.isLoaded(spawn) || !level.addFreshEntity(wolf)) {
                return null;
            }
        }
        wolf.configurePatrol(MoonWolfService.patrolPoints(level));
        applyScaledMaxHealth(wolf, data.scaledMaxHealth(), data.savedHealth());
        data.entityUuid(wolf.getUUID());
        if (data.state() == MoonWolfData.CombatState.ENGAGED) {
            wolf.engageCombat();
        }
        return wolf;
    }

    /** MUS-04：cueの観客——boss曲の配信条件へ揃え、participant（online）＋arena内playerの和集合とする。
     * 次元全体へは鳴らさず、arena外へ退避したparticipantにも届く。 */
    static List<ServerPlayer> cueAudience(MinecraftServer server, ServerLevel level, MoonWolfData data) {
        Map<UUID, ServerPlayer> result = new LinkedHashMap<>();
        for (UUID uuid : data.participants()) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null && player.level() == level) {
                result.put(uuid, player);
            }
        }
        for (ServerPlayer player : MoonWolfService.playersInArena(level)) {
            if (player.level() == level) {
                result.putIfAbsent(player.getUUID(), player);
            }
        }
        return List.copyOf(result.values());
    }

    static void applyScaledMaxHealth(MoonWolfEntity wolf, float maxHealth, float health) {
        if (wolf.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH) != null) {
            wolf.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(maxHealth);
        }
        if (health > 0.0F) {
            wolf.setHealth(Math.min(maxHealth, health));
        } else {
            wolf.setHealth(maxHealth);
        }
    }

    static void updateCombatLifecycle(MinecraftServer server, ServerLevel level, MoonWolfData data, MoonWolfEntity wolf) {
        long gameTime = level.getGameTime();
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        if (data.state() == MoonWolfData.CombatState.PATROL) {
            Optional<ServerPlayer> starter = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .filter(MoonlightEnvironmentService::shouldActivateCombatCycle)
                    .filter(player -> MoonWolfService.horizontalDistanceSqr(player.blockPosition(), MoonWolfService.arenaCenter()) <= MoonWolfService.START_RADIUS * MoonWolfService.START_RADIUS)
                    .findFirst();
            if (starter.isPresent() && wolf != null) {
                data.state(MoonWolfData.CombatState.ENGAGED);
                data.combatStartedGameTime(gameTime);
                data.emptySinceGameTime(-1L);
                for (ServerPlayer player : MoonWolfService.playersInArena(level)) {
                    data.addParticipant(player.getUUID());
                }
                rescaleHealth(wolf, data, true);
                cycle.resetForCombat();
                cycle.activate();
                wolf.engageCombat();
                MoonlightEnvironmentService.syncCycle(server, level, cycle);
                // MUS-04：開幕一拍——開戦遷移の1回だけ。INTERLUDEからの機械的復帰では鳴らない（docs/80 §11）
                for (ServerPlayer arenaPlayer : cueAudience(server, level, data)) {
                    arenaPlayer.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_MOON_CUE_OPEN.get(),
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.9F, 1.0F);
                }
                MeasurementGameplayService.recordBossFightStarted(server, data, false, gameTime);
            }
            return;
        }

        if (data.state() == MoonWolfData.CombatState.INTERLUDE) {
            boolean resumed = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .anyMatch(player -> (data.isParticipant(player.getUUID()) && MoonWolfService.horizontalDistanceSqr(player.blockPosition(), MoonWolfService.arenaCenter()) <= MoonWolfService.ARENA_RADIUS * MoonWolfService.ARENA_RADIUS)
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
        for (ServerPlayer player : MoonWolfService.playersInArena(level)) {
            if (MoonWolfService.horizontalDistanceSqr(player.blockPosition(), MoonWolfService.arenaCenter()) <= MoonWolfService.ARENA_RADIUS * MoonWolfService.ARENA_RADIUS) {
                changedParticipants |= data.addParticipant(player.getUUID());
            }
        }
        if (changedParticipants && wolf != null) {
            rescaleHealth(wolf, data, false);
        }

        boolean anyParticipantInside = !MoonWolfService.participantsInArena(level).isEmpty();
        if (anyParticipantInside) {
            data.emptySinceGameTime(-1L);
        } else {
            if (data.emptySinceGameTime() < 0L) {
                data.emptySinceGameTime(gameTime);
            }
            if (gameTime - data.emptySinceGameTime() >= MoonWolfService.EMPTY_INTERRUPT_TICKS && wolf != null) {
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

    static void rescaleHealth(MoonWolfEntity wolf, MoonWolfData data, boolean resetToFull) {
        float oldMax = Math.max(1.0F, data.scaledMaxHealth());
        float damageDone = Math.max(0.0F, oldMax - wolf.getHealth());
        float newMax = scaledMaxHealth(data.participantCount());
        data.scaledMaxHealth(newMax);
        applyScaledMaxHealth(wolf, newMax, resetToFull ? newMax : Math.max(1.0F, newMax - damageDone));
        data.savedHealth(wolf.getHealth());
    }

    static void syncWolfHealth(MoonWolfData data, MoonWolfEntity wolf) {
        if (data.state() == MoonWolfData.CombatState.ENGAGED && wolf.isAlive() && wolf.getHealth() > 0.0F) {
            data.savedHealth(wolf.getHealth());
        }
    }

    static void containWolves(ServerLevel level, MoonWolfEntity authoritative) {
        List<MoonWolfEntity> wolves = new ArrayList<>(level.getEntitiesOfClass(MoonWolfEntity.class, MoonWolfService.arenaBox(58.0D, 16.0D)));
        if (authoritative != null && !wolves.contains(authoritative)) {
            wolves.add(authoritative);
        }
        for (MoonWolfEntity wolf : wolves) {
            containWolf(level, wolf);
        }
    }

    static void containWolf(ServerLevel level, MoonWolfEntity wolf) {
        BlockPos center = MoonWolfService.arenaCenter();
        double dx = wolf.getX() - (center.getX() + 0.5D);
        double dz = wolf.getZ() - (center.getZ() + 0.5D);
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance <= MoonWolfService.ARENA_RADIUS) {
            return;
        }
        double scale = MoonWolfService.ARENA_RADIUS / Math.max(0.1D, distance);
        double x = center.getX() + 0.5D + dx * scale;
        double z = center.getZ() + 0.5D + dz * scale;
        wolf.setPos(x, wolf.getY(), z);
        wolf.getNavigation().moveTo(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 1.0D);
    }

    public static boolean canDamageWolf(MoonWolfEntity wolf) {
        if (!(wolf.level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        MoonWolfData data = MoonWolfService.data(serverLevel.getServer());
        return data.state() == MoonWolfData.CombatState.ENGAGED;
    }

    public static void onWolfDamaged(MoonWolfEntity wolf, net.minecraft.world.damagesource.DamageSource source) {
        if (!(wolf.level() instanceof ServerLevel level)) {
            return;
        }
        MoonWolfData data = MoonWolfService.data(level.getServer());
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
        if (responsible != null && MoonWolfService.cycleData(level.getServer()).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            MeasurementGameplayService.recordAttackInWindow(level.getServer(), data, source);
            registerFullWindowHit(level, wolf, responsible);
        }
    }

    static ServerPlayer responsiblePlayer(net.minecraft.world.damagesource.DamageSource source) {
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

    public static void registerFullWindowHit(ServerLevel level, MoonWolfEntity wolf, ServerPlayer player) {
        MoonWolfData data = MoonWolfService.data(level.getServer());
        MoonlightCycleData cycle = MoonWolfService.cycleData(level.getServer());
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
        MoonWolfData data = MoonWolfService.data(level.getServer());
        wolf.setHealth(1.0F);
        data.savedHealth(1.0F);
    }

    static void beginLightReturn(ServerLevel level, MoonWolfData data, MoonWolfEntity wolf) {
        MeasurementGameplayService.recordBossFightEnded(
                level.getServer(), data, "victory", null, data.combatStartedGameTime(), level.getGameTime());
        MeasurementGameplayService.fireBossMomentForAudience(level.getServer(), data, "moon_wolf_light_return");
        if (MoonWolfService.cycleData(level.getServer()).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            MeasurementGameplayService.recordBossWindowTransition(level.getServer(), data, false, "waxing");
        }
        data.state(MoonWolfData.CombatState.RETURNING_LIGHT);
        data.returnLightTicks(0);
        data.returnStart(wolf.getX(), wolf.getY() + 0.8D, wolf.getZ());
        wolf.beginLightReturn();
        MoonlightCycleData cycle = MoonWolfService.cycleData(level.getServer());
        cycle.completeNearFullMoon();
        MoonlightEnvironmentService.syncCycle(level.getServer(), level, cycle);
        level.playSound(null, wolf.blockPosition(), com.understory.sound.UnderstorySoundEvents.WORLD_MOON_PHASE.get(), SoundSource.AMBIENT, 0.95F, 0.9F);
    }

    static void processLightReturn(ServerLevel level, MoonWolfData data, MoonWolfEntity wolf) {
        if (data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return;
        }
        int ticks = data.returnLightTicks() + 1;
        data.returnLightTicks(ticks);
        Vec3 start = new Vec3(data.returnStartX(), data.returnStartY(), data.returnStartZ());
        if (start.lengthSqr() < 1.0E-4 && wolf != null) {
            start = wolf.position().add(0.0D, 0.8D, 0.0D);
        }
        Villager elder = MoonWolfElderService.findElder(level);
        Vec3 end = elder != null
                ? elder.position().add(0.0D, 1.0D, 0.0D)
                : MoonWolfService.bottomCenter(MoonWolfElderService.elderEdgePosition(level)).add(0.0D, 1.0D, 0.0D);
        double progress = Math.min(1.0D, ticks / (double) MoonWolfService.LIGHT_RETURN_TICKS);
        for (int i = 0; i < 5; i++) {
            double local = Math.min(1.0D, progress + i * 0.025D);
            Vec3 point = start.add(end.subtract(start).scale(local));
            level.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 2, 0.04D, 0.04D, 0.04D, 0.0D);
        }
        if (ticks < MoonWolfService.LIGHT_RETURN_TICKS) {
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

    public static void rewindForPlayerDeath(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || !player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        MoonWolfData data = MoonWolfService.data(server);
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
        if (MoonWolfService.cycleData(server).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            MeasurementGameplayService.recordBossWindowTransition(server, data, false, "waning");
        }
        data.rewindCombat();
        MoonWolfService.cycleData(server).resetForCombat();
        if (wolf != null) {
            wolf.rewindCombat();
            applyScaledMaxHealth(wolf, data.scaledMaxHealth(), data.scaledMaxHealth());
        }
        MoonWolfElderService.returnElderHome(level);
        MoonlightEnvironmentService.syncCycle(server, level, MoonWolfService.cycleData(server));
    }

    static void tickMoonCycle(MinecraftServer server, ServerLevel level, MoonWolfData data) {
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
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
                if (opening) {
                    // MUS-04：見得一打ち——満月窓の開きを増幅する。環境転相音（world.moon.phase）の代替ではなく増幅層。
                    // 観客はboss曲の配信条件へ揃える——次元全体へは鳴らさない
                    for (ServerPlayer cuePlayer : cueAudience(server, level, data)) {
                        cuePlayer.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_MOON_CUE_POSE.get(),
                                net.minecraft.sounds.SoundSource.BLOCKS, 0.85F, 1.0F);
                    }
                }
            }
            MoonlightEnvironmentService.firePhaseCue(level, cycle, level.players());
            MoonlightEnvironmentService.syncCycle(server, level, cycle);
        }
    }

}
