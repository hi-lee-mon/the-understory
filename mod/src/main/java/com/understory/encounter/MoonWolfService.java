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
    static final double START_RADIUS = 16.0D;
    static final double ARENA_RADIUS = 32.0D;
    static final double LEAVE_RADIUS = 38.0D;
    static final int EMPTY_INTERRUPT_TICKS = 40;
    static final int ELDER_MOVE_TICKS = 240;
    static final int LIGHT_RETURN_TICKS = 40;

    private MoonWolfService() {
    }

    public static MoonWolfData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(MoonWolfData.factory(), MoonWolfData.DATA_NAME);
    }

    public static MoonlightCycleData cycleData(MinecraftServer server) {
        return MoonlightEnvironmentService.cycleData(server);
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
        MoonWolfEntity wolf = data.state() == MoonWolfData.CombatState.COMPLETED ? null : MoonWolfCombatService.ensureWolf(level, data);
        MoonWolfCombatService.updateCombatLifecycle(server, level, data, wolf);
        MoonlightCycleData currentCycle = cycleData(server);
        if (data.state() == MoonWolfData.CombatState.ENGAGED
                || (data.state() == MoonWolfData.CombatState.COMPLETED && currentCycle.active() && !currentCycle.paused())) {
            // 結末Aでは撃破後も月が満ち欠けへ戻る。結末B/未選択では paused のままなのでここへ入らない。
            MoonWolfCombatService.tickMoonCycle(server, level, data);
        }
        if (wolf != null && !wolf.isRemoved()) {
            MoonWolfCombatService.syncWolfHealth(data, wolf);
        }
        MoonWolfCombatService.containWolves(level, wolf);
        MoonWolfElderService.updateElder(level, data);
        MoonWolfCombatService.processLightReturn(level, data, wolf);
        MoonWolfRewardService.containProgressItems(level, data);
        MoonWolfRewardService.processPendingRewards(server, data);
    }











    /** 直接打撃だけでなく、矢・投げ具の所有者も「着弾した参加者」として扱う。 */

    /** 満月窓の着弾だけが空の月を一段満たす。同じ窓では1段まで。 */





    /** 死亡は戦闘前への巻き戻し。幕間へ逃げ切った後の死亡では進行を消さない。 */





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

    static List<ServerPlayer> playersInArena(ServerLevel level) {
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator()
                    && horizontalDistanceSqr(player.blockPosition(), arenaCenter()) <= LEAVE_RADIUS * LEAVE_RADIUS) {
                players.add(player);
            }
        }
        return players;
    }



    /** HG-0106d：月欠狼の進行中に拾得抑止される領域のactive memoryを縮退候補から外す。 */
    static final com.understory.discard.DeliveryProtectionProbe DELIVERY_PROTECTION_PROBE = MoonWolfRewardService::isDeliveryMemoryProtected;



    /** 急の内側では探索・断片収穫を発火させない。殻へ戻った完了後は再開する。 */




    /** 報酬は参加者ごとの個別層骨格。籠は中身を保ったまま容量6の携行品へ変える。 */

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



    static Vec3 bottomCenter(BlockPos pos) {
        return new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
    }

    static BlockPos surfacePosition(ServerLevel level, int x, int z) {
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

    static double horizontalDistanceSqr(BlockPos pos, BlockPos center) {
        double dx = pos.getX() - center.getX();
        double dz = pos.getZ() - center.getZ();
        return dx * dx + dz * dz;
    }

    public static double horizontalDistanceSqrPublic(BlockPos pos, BlockPos center) {
        return horizontalDistanceSqr(pos, center);
    }

    static AABB arenaBox(double horizontal, double vertical) {
        return new AABB(arenaCenter()).inflate(horizontal, vertical, horizontal);
    }

    static AABB moonForestBox() {
        return new AABB(220, 45, -60, 420, 110, 110);
    }

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static float scaledMaxHealth(int participantCount) {
        return MoonWolfCombatService.scaledMaxHealth(participantCount);
    }

    public static float damageCoefficient(MoonlightCycleData.Phase phase) {
        return MoonWolfCombatService.damageCoefficient(phase);
    }

    public static MoonWolfData.CombatState combatState(Level level) {
        return MoonWolfCombatService.combatState(level);
    }

    public static boolean canDamageWolf(MoonWolfEntity wolf) {
        return MoonWolfCombatService.canDamageWolf(wolf);
    }

    public static void onWolfDamaged(MoonWolfEntity wolf, net.minecraft.world.damagesource.DamageSource source) {
        MoonWolfCombatService.onWolfDamaged(wolf, source);
    }

    public static void registerFullWindowHit(ServerLevel level, MoonWolfEntity wolf, ServerPlayer player) {
        MoonWolfCombatService.registerFullWindowHit(level, wolf, player);
    }

    public static void onWolfFatigued(MoonWolfEntity wolf) {
        MoonWolfCombatService.onWolfFatigued(wolf);
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        MoonWolfCombatService.onLivingDeath(event);
    }

    public static void rewindForPlayerDeath(ServerPlayer player) {
        MoonWolfCombatService.rewindForPlayerDeath(player);
    }

    public static BlockPos elderEntrancePosition(ServerLevel level) {
        return MoonWolfElderService.elderEntrancePosition(level);
    }

    public static BlockPos elderEdgePosition(ServerLevel level) {
        return MoonWolfElderService.elderEdgePosition(level);
    }

    public static void registerDeliveryProtection() {
        MoonWolfRewardService.registerDeliveryProtection();
    }

    public static boolean isPickupSuppressed(ServerPlayer player, BlockPos pos) {
        return MoonWolfRewardService.isPickupSuppressed(player, pos);
    }

    public static boolean grantReward(ServerPlayer player, MoonWolfData data) {
        return MoonWolfRewardService.grantReward(player, data);
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        MoonWolfRewardService.onPlayerLoggedIn(event);
    }
}
