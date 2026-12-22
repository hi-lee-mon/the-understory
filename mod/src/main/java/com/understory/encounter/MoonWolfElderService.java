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



/** 月見翁の管理——arena内の位置・帰宅・確保。MoonWolfServiceからの責務分割（Issue #626）。 */
final class MoonWolfElderService {
    private MoonWolfElderService() {
    }

    static void updateElder(ServerLevel level, MoonWolfData data) {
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
        MoonlightCycleData cycle = MoonWolfService.cycleData(level.getServer());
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
        double progress = Math.min(1.0D, moveTicks / (double) MoonWolfService.ELDER_MOVE_TICKS);
        Vec3 start = MoonWolfService.bottomCenter(elderEntrancePosition(level));
        Vec3 end = MoonWolfService.bottomCenter(elderEdgePosition(level));
        Vec3 current = start.add(end.subtract(start).scale(progress));
        BlockPos ground = MoonWolfService.surfacePosition(level, net.minecraft.util.Mth.floor(current.x), net.minecraft.util.Mth.floor(current.z));
        elder.setPos(current.x, ground.getY(), current.z);
        if (progress >= 1.0D || cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            elder.setPos(end.x, end.y, end.z);
            data.elderStage(MoonWolfData.ElderStage.EDGE);
        }
    }

    static Villager ensureElder(ServerLevel level) {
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

    static Villager findElder(ServerLevel level) {
        List<Villager> elders = new ArrayList<>(level.getEntitiesOfClass(Villager.class, MoonWolfService.moonForestBox(),
                villager -> "moon_viewing_elder".equals(com.understory.village.VillageNpcService.roleOf(villager)) && !villager.isRemoved()));
        elders.sort(Comparator.comparingDouble(villager -> villager.distanceToSqr(Vec3.atCenterOf(MoonWolfService.arenaCenter()))));
        for (int i = 1; i < elders.size(); i++) {
            elders.get(i).discard();
        }
        return elders.isEmpty() ? null : elders.getFirst();
    }

    static void returnElderHome(ServerLevel level) {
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

    public static BlockPos elderEntrancePosition(ServerLevel level) {
        BlockPos center = MoonWolfService.arenaCenter();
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
        return MoonWolfService.surfacePosition(level, x, z);
    }

    public static BlockPos elderEdgePosition(ServerLevel level) {
        BlockPos center = MoonWolfService.arenaCenter();
        BlockPos entrance = elderEntrancePosition(level);
        double dx = center.getX() - entrance.getX();
        double dz = center.getZ() - entrance.getZ();
        double length = Math.max(1.0D, Math.sqrt(dx * dx + dz * dz));
        int x = (int) Math.round(entrance.getX() + dx / length * 7.0D);
        int z = (int) Math.round(entrance.getZ() + dz / length * 7.0D);
        return MoonWolfService.surfacePosition(level, x, z);
    }

}
