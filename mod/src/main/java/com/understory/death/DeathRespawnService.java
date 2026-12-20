package com.understory.death;

import com.understory.block.UnderstoryBlocks;
import com.understory.transfer.DeathLossCalculator;
import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** VS-04：国での死亡喪失・没腐遺留物・3点リスポーン制御。 */
public final class DeathRespawnService {
    private DeathRespawnService() {
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || player.isSpectator()) {
            return;
        }
        com.understory.measurement.MeasurementGameplayService.recordPlayerDeath(player, event.getSource());
        com.understory.molder.MolderEconomyService.onCountryDeath(player);
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        List<ItemStack> transientItems = takeTransientCarriedItems(player);
        DeathLossCalculator.Result loss = DeathLossCalculator.compute(player.getInventory(),
                stack -> com.understory.registry.SalvageRegistryService.isRegistered(player, stack), transientItems);
        List<ItemStack> overflow = DeathLossCalculator.mergeTransientSlots(
                loss.retainedSlots(), loss.retainedTransientSlots(), player.getInventory().selected);
        custody(server).put(player.getUUID(), loss.retainedSlots(), player.getInventory().selected);
        if (!loss.lostItems().isEmpty()) {
            placeRemains((ServerLevel) player.level(), player.blockPosition(), loss.lostItems());
        }
        for (ItemStack stack : overflow) {
            player.drop(stack.copy(), false);
        }
    }

    /** 画面を開いたまま死んだ場合だけ残りうるカーソル/2x2クラフト入力を、死亡計算前に実スロットから外す。 */
    private static List<ItemStack> takeTransientCarriedItems(ServerPlayer player) {
        List<ItemStack> transientItems = new ArrayList<>();
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty()) {
            transientItems.add(carried.copy());
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            ItemStack stack = player.inventoryMenu.getCraftSlots().getItem(slot);
            if (!stack.isEmpty()) {
                transientItems.add(stack.copy());
                player.inventoryMenu.getCraftSlots().setItem(slot, ItemStack.EMPTY);
            }
        }
        transientItems.addAll(takeTransientMenuInputItems(player));
        return transientItems;
    }

    /**
     * 開いていた作業台系menuのtransient入力slotに置いた品を死亡計算前に取り出す。
     * menu所有の入力containerはInventoryに入らないため、取り出さないとmenu close時に
     * 死者扱いで地面へ落ちて喪失計算をすり抜ける。result側は生成物の二重計上になるため触らない。
     * チェストやゴミ箱などblock entity backedなcontainerはworld側の保管物なので対象外。
     */
    private static List<ItemStack> takeTransientMenuInputItems(ServerPlayer player) {
        List<ItemStack> items = new ArrayList<>();
        if (!hasTransientInputSlots(player.containerMenu)) {
            return items;
        }
        for (Slot slot : player.containerMenu.slots) {
            if (slot.container == player.getInventory()) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) {
                continue;
            }
            // 結果slotはLoomのように通常SimpleContainerへ匿名Slotで実装されることがある。
            // container種別やSlot継承ではなく「自分の中身を置けないslot=出力専用」で一律に除外し、
            // 生成物の二重計上を防ぐ。入力slotは配置時の制約を通った品が入っているので自分の中身を受け付ける。
            if (!slot.mayPlace(stack)) {
                continue;
            }
            items.add(stack.copy());
            slot.set(ItemStack.EMPTY);
        }
        return items;
    }

    /** 入力をmenu所有のtransient containerへ置くmenu種別。新規menuを足すときはここも確認する。 */
    private static boolean hasTransientInputSlots(net.minecraft.world.inventory.AbstractContainerMenu menu) {
        return menu instanceof CraftingMenu
                || menu instanceof ItemCombinerMenu
                || menu instanceof StonecutterMenu
                || menu instanceof GrindstoneMenu
                || menu instanceof LoomMenu
                || menu instanceof CartographyTableMenu
                || menu instanceof EnchantmentMenu
                || menu instanceof MerchantMenu
                || menu instanceof BeaconMenu;
    }

    /** 国ではバニラの全インベントリドロップを止める。保持品は Clone 時に戻し、喪失品だけを遺留物へ置く。 */
    public static void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server != null && custody(server).contains(player.getUUID())) {
            event.setCanceled(true);
        }
    }

    public static void onPlayerClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || !(event.getEntity() instanceof ServerPlayer fresh)) {
            return;
        }
        MinecraftServer server = fresh.getServer();
        if (server == null) {
            return;
        }
        boolean countryDeath = event.getOriginal().getLastDeathLocation()
                .map(pos -> pos.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL))
                .orElse(false);
        if (!countryDeath) {
            return;
        }
        DeathCustodyData.Entry entry = custody(server).take(fresh.getUUID());
        if (entry == null) {
            return;
        }
        fresh.getInventory().clearContent();
        int limit = Math.min(fresh.getInventory().getContainerSize(), entry.slots().size());
        for (int slot = 0; slot < limit; slot++) {
            fresh.getInventory().setItem(slot, entry.slots().get(slot).copy());
        }
        fresh.getInventory().selected = Math.max(0, Math.min(8, entry.selected()));
    }

    public static void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        MinecraftServer server = player.getServer();
        ServerLevel country = server == null ? null : server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            return;
        }
        BlockPos arrival = TransferService.resolveRespawnArrival(server, player.getUUID());
        event.setDimensionTransition(new DimensionTransition(
                country,
                Vec3.atBottomCenterOf(arrival),
                Vec3.ZERO,
                player.getYRot(),
                player.getXRot(),
                DimensionTransition.DO_NOTHING));
        String point = TransferService.resolveRespawnPointKind(server, player.getUUID());
        com.understory.measurement.MeasurementGameplayService.recordRespawnPoint(player, point, arrival);
    }

    public static DeathCustodyData custody(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(DeathCustodyData.factory(), DeathCustodyData.DATA_NAME);
    }

    /** 死亡地点を優先し、置けない場合だけ近傍の置ける位置へずらす。既存の遺留物には追記する。 */
    public static Optional<BlockPos> placeRemains(ServerLevel level, BlockPos deathPos, List<ItemStack> lostItems) {
        Optional<BlockPos> placement = findRemainsPlacement(level, deathPos);
        if (placement.isEmpty()) {
            // 回収可能性を失わないことを優先し、ブロックを置けない異常地形だけ期限なしの残置エンティティへ退かす。
            for (ItemStack stack : lostItems) {
                ItemEntity entity = new ItemEntity(level, deathPos.getX() + 0.5, deathPos.getY() + 0.5, deathPos.getZ() + 0.5, stack.copy());
                entity.setUnlimitedLifetime();
                level.addFreshEntity(entity);
            }
            return Optional.empty();
        }
        BlockPos pos = placement.get();
        if (!level.getBlockState(pos).is(UnderstoryBlocks.MOLDER_REMAINS.get())) {
            level.setBlock(pos, UnderstoryBlocks.MOLDER_REMAINS.get().defaultBlockState(), 3);
        }
        if (level.getBlockEntity(pos) instanceof MolderRemainsBlockEntity remains) {
            List<ItemStack> overflow = remains.addItems(lostItems);
            for (ItemStack stack : overflow) {
                ItemEntity entity = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, stack.copy());
                entity.setUnlimitedLifetime();
                level.addFreshEntity(entity);
            }
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,
                    pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5,
                    36, 0.35, 0.45, 0.35, 0.02);
            return Optional.of(pos);
        }
        // 遺留物ブロックだけが残り BlockEntity を失った異常状態でも、品を消さず回収可能な形へ退かす。
        for (ItemStack stack : lostItems) {
            ItemEntity entity = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, stack.copy());
            entity.setUnlimitedLifetime();
            level.addFreshEntity(entity);
        }
        return Optional.empty();
    }

    private static Optional<BlockPos> findRemainsPlacement(ServerLevel level, BlockPos center) {
        if (canUse(level, center)) {
            return Optional.of(center);
        }
        for (int dy = 0; dy <= 2; dy++) {
            for (int radius = 1; radius <= 2; radius++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = center.offset(dx, dy, dz);
                        if (canUse(level, candidate)) {
                            return Optional.of(candidate);
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static boolean canUse(ServerLevel level, BlockPos pos) {
        return level.getWorldBorder().isWithinBounds(pos)
                && (level.getBlockState(pos).canBeReplaced()
                || level.getBlockState(pos).is(UnderstoryBlocks.MOLDER_REMAINS.get()));
    }
}
