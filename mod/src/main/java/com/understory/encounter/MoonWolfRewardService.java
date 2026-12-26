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



/** 進行アイテム保護と報酬付与。MoonWolfServiceからの責務分割（Issue #626）。 */
final class MoonWolfRewardService {
    private MoonWolfRewardService() {
    }

    static void containProgressItems(ServerLevel level, MoonWolfData data) {
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.INTERLUDE
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return;
        }
        BlockPos center = MoonWolfService.arenaCenter();
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, MoonWolfService.arenaBox(58.0D, 16.0D));
        for (ItemEntity item : items) {
            if (!isProgressItem(item.getItem())) {
                continue;
            }
            double dx = item.getX() - (center.getX() + 0.5D);
            double dz = item.getZ() - (center.getZ() + 0.5D);
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance <= MoonWolfService.ARENA_RADIUS) {
                continue;
            }
            double scale = (MoonWolfService.ARENA_RADIUS - 1.5D) / Math.max(0.1D, distance);
            double x = center.getX() + 0.5D + dx * scale;
            double z = center.getZ() + 0.5D + dz * scale;
            item.setPos(x, center.getY() + 1.2D, z);
            item.setDeltaMovement(-dx / Math.max(1.0D, distance) * 0.08D, 0.0D, -dz / Math.max(1.0D, distance) * 0.08D);
        }
    }

    static boolean isProgressItem(ItemStack stack) {
        return stack.is(UnderstoryItems.PICKING_BASKET.get())
                || stack.is(UnderstoryItems.SALVAGE_POUCH.get())
                || stack.is(UnderstoryItems.MOON_FRAGMENT.get());
    }

    public static void registerDeliveryProtection() {
        com.understory.discard.OriginDeliveryService.registerProtectionProbe(MoonWolfService.DELIVERY_PROTECTION_PROBE);
    }

    static boolean isDeliveryMemoryProtected(
            MinecraftServer server,
            com.understory.discard.OriginDeliveryData.DeliveryRecord record) {
        MoonWolfData data = MoonWolfService.data(server);
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.INTERLUDE
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return false;
        }
        if (!record.hasPosition) {
            return false;
        }
        return MoonWolfService.horizontalDistanceSqr(BlockPos.of(record.position), MoonWolfService.arenaCenter())
                <= (MoonWolfService.ARENA_RADIUS + 3.0D) * (MoonWolfService.ARENA_RADIUS + 3.0D);
    }

    public static boolean isPickupSuppressed(ServerPlayer player, BlockPos pos) {
        MinecraftServer server = player.getServer();
        if (server == null || !player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        MoonWolfData data = MoonWolfService.data(server);
        if (data.state() != MoonWolfData.CombatState.ENGAGED
                && data.state() != MoonWolfData.CombatState.INTERLUDE
                && data.state() != MoonWolfData.CombatState.RETURNING_LIGHT) {
            return false;
        }
        return MoonWolfService.horizontalDistanceSqr(pos, MoonWolfService.arenaCenter()) <= (MoonWolfService.ARENA_RADIUS + 3.0D) * (MoonWolfService.ARENA_RADIUS + 3.0D);
    }

    static void processPendingRewards(MinecraftServer server, MoonWolfData data) {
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

    static void processPendingRewardFor(ServerPlayer player, MoonWolfData data) {
        if (!data.pendingRewards().contains(player.getUUID())) {
            return;
        }
        if (grantReward(player, data)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("月の欠片と、翁に手入れされた拾得の携行品を受け取った。"));
        }
    }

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

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            processPendingRewardFor(player, MoonWolfService.data(player.getServer()));
        }
    }

}
