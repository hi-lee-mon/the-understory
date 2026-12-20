package com.understory.foreign;

import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.DiscardSiteService;
import com.understory.item.UnderstoryItems;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.transfer.CarrySchema;
import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** 異物転移時の不安定持ち物filter・rollback・個別層残置を束ねるサーバー権威service。 */
final class ForeignTransferService {
    private enum AuxiliaryKind {
        CURSOR,
        CRAFTING
    }

    private record AuxiliaryStack(ItemStack stack, long slotKey, AuxiliaryKind kind, int craftSlot) {
    }

    private record UnstablePreparation(
            List<ItemStack> inventoryBefore,
            List<ItemStack> enderChestBefore,
            ItemStack carriedBefore,
            List<ItemStack> craftingBefore,
            List<ItemStack> leftovers) {
    }

    private ForeignTransferService() {
    }

    /** 異物の欠損接触から国への片道転移。不安定対象は現実側異物の個別層残置へ移す。 */
    static boolean enterForeign(ServerPlayer player, ForeignWorldData.ForeignSite site, BooleanSupplier discoverer) {
        MinecraftServer server = player.getServer();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null
                || player.isFakePlayer()
                || !player.serverLevel().dimension().equals(server.overworld().dimension())
                || !discoverer.getAsBoolean()) {
            return false;
        }

        long transferBurstStartNanos = System.nanoTime();
        com.understory.measurement.MeasurementService.of(server).beginTransferBurst(
                player, "foreign", country.dimension(), transferBurstStartNanos);
        UnstablePreparation preparation = prepareUnstableTransfer(player, site);
        BlockPos base = DiscardSiteService.resolveTransferLanding(server, player.getUUID());
        BlockPos landing = DiscardSiteService.isSiteGenerated(server, player.getUUID())
                ? DiscardSiteService.resolveSiteArrival(country, base)
                : TransferService.surfacePos(country, base);
        com.understory.measurement.MeasurementService.of(server).noteTransferBurstDestination(player, landing);
        DimensionTransition transition = new DimensionTransition(
                country,
                Vec3.atBottomCenterOf(landing),
                Vec3.ZERO,
                player.getYRot(),
                player.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        PacketDistributor.sendToPlayer(player, new com.understory.network.TransferFxPayload(
                com.understory.transfer.TransferFxTimeline.ENTER_UNDERSTORY,
                com.understory.transfer.TransferFxTimeline.ENTER_DURATION_TICKS));
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(List.of(player), "scene_start");
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> fromDimension = player.level().dimension();
        boolean transferred = player.changeDimension(transition) != null;
        if (!transferred) {
            com.understory.measurement.MeasurementService.of(server).cancelTransferBurst(player);
            rollbackUnstableTransfer(player, preparation);
            return false;
        }
        String ownerRelation = site.owner == null
                ? "shared"
                : site.owner.equals(player.getUUID()) ? "self" : "other";
        com.understory.measurement.MeasurementGameplayService.recordTransferEnter(
                player, "foreign", ownerRelation, fromDimension);

        storeLeftovers(player, site, preparation.leftovers());
        PlayerNomiState.Editor nomiState = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        nomiState.setForeignRoute(true);
        nomiState.setForeignRecipePending(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiState.build());
        player.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_TRANSIT_BREAK.get(), SoundSource.PLAYERS, 0.55F, 1.0F);
        return true;
    }

    /** 消費・素材系の非装備持ち物だけが不安定対象。装備・携行器・登録済み拾得物は必ず届ける。 */
    static boolean isUnstableCandidate(ItemStack stack) {
        return isUnstableCandidate(null, stack);
    }

    static boolean isUnstableCandidate(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()
                || (player != null && com.understory.registry.SalvageRegistryService.isRegistered(player, stack))
                || CarrySchema.isPortableContainer(stack)
                || stack.isDamageableItem()
                || Equipable.get(stack) != null
                || stack.is(UnderstoryItems.EDGE_COMPASS.get())
                || stack.is(UnderstoryItems.INVITATION_CARD.get())
                || stack.is(UnderstoryItems.VILLAGE_JOURNAL.get())
                || stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())) {
            return false;
        }
        return true;
    }

    /** 携行器内の入れ子位置を外側スロットと衝突させないための決定論キー。 */
    static long nestedUnstableSlotKey(long slotKey, int nestedIndex) {
        return 0x400000000000L + slotKey * 131L + nestedIndex + 1L;
    }

    /** 正典未確定の減損率を埋める実装初期値。スタック単位25%を、世界/人/異物/位置から決定論的に引く。 */
    static boolean shouldLeaveBehind(ServerPlayer player, ForeignWorldData.ForeignSite site, long slot, ItemStack stack) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        long seed = player.getServer().overworld().getSeed();
        long hash = seed
                ^ player.getUUID().getMostSignificantBits()
                ^ Long.rotateLeft(player.getUUID().getLeastSignificantBits(), 17)
                ^ ForeignDeterminism.hash(site.id, slot)
                ^ ForeignDeterminism.hash(itemId, slot * 31);
        hash ^= hash >>> 33;
        hash *= 0xff51afd7ed558ccdL;
        hash ^= hash >>> 33;
        return Math.floorMod((int) (hash >>> 32), 100) < 25;
    }

    private static UnstablePreparation prepareUnstableTransfer(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        List<ItemStack> inventoryBefore = snapshotContainer(player.getInventory());
        List<ItemStack> enderBefore = snapshotContainer(player.getEnderChestInventory());
        ItemStack carriedBefore = player.containerMenu.getCarried().copy();
        List<ItemStack> craftingBefore = new ArrayList<>();
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            craftingBefore.add(player.inventoryMenu.getCraftSlots().getItem(slot).copy());
        }

        // カーソル上の品と2x2クラフト欄は Inventory.items に入らない抜け道になる。
        // closeContainer へ任せると満杯時に現実側へ落ちるため、先にサーバー側で引き離し、
        // 不安定対象は残置、安定品だけインベントリへ戻す。入らない安定品も地面へ落とさず残置へ回す。
        List<AuxiliaryStack> auxiliary = new ArrayList<>();
        if (!player.containerMenu.getCarried().isEmpty()) {
            auxiliary.add(new AuxiliaryStack(player.containerMenu.getCarried().copy(), 2000, AuxiliaryKind.CURSOR, -1));
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            ItemStack stack = player.inventoryMenu.getCraftSlots().getItem(slot);
            if (!stack.isEmpty()) {
                auxiliary.add(new AuxiliaryStack(stack.copy(), 2010 + slot, AuxiliaryKind.CRAFTING, slot));
                player.inventoryMenu.getCraftSlots().setItem(slot, ItemStack.EMPTY);
            }
        }
        player.closeContainer();

        List<ItemStack> leftovers = new ArrayList<>();
        takeUnstable(player, site, player.getInventory().items, leftovers, 0);
        takeUnstable(player, site, player.getEnderChestInventory(), leftovers, 1000);
        for (AuxiliaryStack auxiliaryStack : auxiliary) {
            ItemStack stack = auxiliaryStack.stack();
            long slotKey = auxiliaryStack.slotKey();
            if (hasPortableContents(stack)) {
                filterPortableContentsInPlace(player, site, slotKey, stack, leftovers);
                if (canInsertAll(player, stack)) {
                    player.getInventory().add(stack.copy());
                } else {
                    returnAuxiliaryStack(player, auxiliaryStack, leftovers);
                }
            } else if (isUnstableCandidate(player, stack) && shouldLeaveBehind(player, site, slotKey, stack)) {
                leftovers.add(stack.copy());
            } else if (canInsertAll(player, stack)) {
                player.getInventory().add(stack.copy());
            } else {
                returnAuxiliaryStack(player, auxiliaryStack, leftovers);
            }
        }
        return new UnstablePreparation(inventoryBefore, enderBefore, carriedBefore, craftingBefore, List.copyOf(leftovers));
    }

    private static void takeUnstable(ServerPlayer player, ForeignWorldData.ForeignSite site, NonNullList<ItemStack> stacks, List<ItemStack> leftovers, int slotOffset) {
        for (int slot = 0; slot < stacks.size(); slot++) {
            ItemStack stack = stacks.get(slot);
            if (hasPortableContents(stack)) {
                filterPortableContentsInPlace(player, site, slotOffset + slot, stack, leftovers);
                continue;
            }
            if (!isUnstableCandidate(player, stack) || !shouldLeaveBehind(player, site, slotOffset + slot, stack)) {
                continue;
            }
            leftovers.add(stack.copy());
            stacks.set(slot, ItemStack.EMPTY);
        }
    }

    private static void takeUnstable(ServerPlayer player, ForeignWorldData.ForeignSite site, Container container, List<ItemStack> leftovers, int slotOffset) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (hasPortableContents(stack)) {
                filterPortableContentsInPlace(player, site, slotOffset + slot, stack, leftovers);
                continue;
            }
            if (!isUnstableCandidate(player, stack) || !shouldLeaveBehind(player, site, slotOffset + slot, stack)) {
                continue;
            }
            leftovers.add(stack.copy());
            container.setItem(slot, ItemStack.EMPTY);
        }
    }

    /** 携行器そのものは装備として必ず届けるが、中の消費/素材は入れ子でも不安定判定から逃がさない。 */
    private static void filterPortableContentsInPlace(
            ServerPlayer player,
            ForeignWorldData.ForeignSite site,
            long slotKey,
            ItemStack containerStack,
            List<ItemStack> leftovers) {
        ItemContainerContents itemContainer = containerStack.get(DataComponents.CONTAINER);
        if (itemContainer != null) {
            List<ItemStack> direct = new ArrayList<>();
            itemContainer.nonEmptyItems().forEach(stack -> direct.add(stack.copy()));
            containerStack.set(DataComponents.CONTAINER,
                    ItemContainerContents.fromItems(filterPortableContentList(player, site, slotKey, direct, leftovers)));
        }
        BundleContents bundle = containerStack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> direct = new ArrayList<>();
            bundle.items().forEach(stack -> direct.add(stack.copy()));
            containerStack.set(DataComponents.BUNDLE_CONTENTS,
                    new BundleContents(filterPortableContentList(player, site, slotKey, direct, leftovers)));
        }
    }

    private static List<ItemStack> filterPortableContentList(
            ServerPlayer player,
            ForeignWorldData.ForeignSite site,
            long slotKey,
            List<ItemStack> contents,
            List<ItemStack> leftovers) {
        List<ItemStack> kept = new ArrayList<>();
        for (int index = 0; index < contents.size(); index++) {
            ItemStack inner = contents.get(index).copy();
            long nestedKey = nestedUnstableSlotKey(slotKey, index);
            if (hasPortableContents(inner)) {
                filterPortableContentsInPlace(player, site, nestedKey, inner, leftovers);
                kept.add(inner);
                continue;
            }
            if (isUnstableCandidate(player, inner) && shouldLeaveBehind(player, site, nestedKey, inner)) {
                leftovers.add(inner.copy());
                continue;
            }
            kept.add(inner);
        }
        return kept;
    }

    private static boolean hasPortableContents(ItemStack stack) {
        return CarrySchema.isPortableContainer(stack) && !CarrySchema.containedItems(stack).isEmpty();
    }


    /** 安定品は満杯でも現実側へ落とさず、元のカーソル/クラフト欄へ戻して転移へ持たせる。 */
    private static void returnAuxiliaryStack(ServerPlayer player, AuxiliaryStack auxiliaryStack, List<ItemStack> leftovers) {
        ItemStack stack = auxiliaryStack.stack().copy();
        if (auxiliaryStack.kind() == AuxiliaryKind.CURSOR && player.containerMenu.getCarried().isEmpty()) {
            player.containerMenu.setCarried(stack);
            return;
        }
        if (auxiliaryStack.kind() == AuxiliaryKind.CRAFTING
                && auxiliaryStack.craftSlot() >= 0
                && auxiliaryStack.craftSlot() < player.inventoryMenu.getCraftSlots().getContainerSize()
                && player.inventoryMenu.getCraftSlots().getItem(auxiliaryStack.craftSlot()).isEmpty()) {
            player.inventoryMenu.getCraftSlots().setItem(auxiliaryStack.craftSlot(), stack);
            return;
        }
        leftovers.add(stack);
    }

    private static boolean canInsertAll(ServerPlayer player, ItemStack stack) {
        int remaining = stack.getCount();
        int maxStack = stack.getMaxStackSize();
        for (ItemStack slot : player.getInventory().items) {
            if (slot.isEmpty()) {
                remaining -= maxStack;
            } else if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < slot.getMaxStackSize()) {
                remaining -= slot.getMaxStackSize() - slot.getCount();
            }
            if (remaining <= 0) {
                return true;
            }
        }
        return false;
    }

    private static void rollbackUnstableTransfer(ServerPlayer player, UnstablePreparation preparation) {
        restoreContainer(player.getInventory(), preparation.inventoryBefore());
        restoreContainer(player.getEnderChestInventory(), preparation.enderChestBefore());
        player.containerMenu.setCarried(preparation.carriedBefore().copy());
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize()
                && slot < preparation.craftingBefore().size(); slot++) {
            player.inventoryMenu.getCraftSlots().setItem(slot, preparation.craftingBefore().get(slot).copy());
        }
    }

    private static void storeLeftovers(ServerPlayer player, ForeignWorldData.ForeignSite site, List<ItemStack> leftovers) {
        ForeignLeftoverStore.addStacks(player, site.id, leftovers, player.getServer().registryAccess());
    }


    /** 検証・将来のUIが残置量だけを読むための参照。書き込みは転移/拾得経路に限定する。 */
    static int countLeftoverItems(ServerPlayer player, ForeignWorldData.ForeignSite site, Item item) {
        return ForeignLeftoverStore.countItem(player, site.id, item, player.getServer().registryAccess());
    }

    /** 残置表示実体の拾得が成功した後に、個別層レコードから同じスロットを外す。 */
    static void onLeftoverPicked(ServerPlayer player, String placementId) {
        String[] parts = placementId.split(":");
        if (parts.length != 4 || !"foreign_leftover".equals(parts[0])) {
            return;
        }
        ForeignWorldData data = ForeignWorldData.get(player.getServer());
        Optional<ForeignWorldData.ForeignSite> found = data.site(parts[1]);
        if (found.isEmpty()) {
            return;
        }
        try {
            UUID owner = UUID.fromString(parts[2]);
            if (!owner.equals(player.getUUID())) {
                return;
            }
            int slot = Integer.parseInt(parts[3]);
            ForeignLeftoverStore.removeStack(player, parts[1], slot, player.getServer().registryAccess());
        } catch (IllegalArgumentException ignored) {
            // 同じ接頭辞を持つ将来の配置IDや壊れた手編集データで拾得全体を落とさない。
        }
    }

    static String leftoverPlacementId(ForeignWorldData.ForeignSite site, UUID player, int slot) {
        return "foreign_leftover:" + site.id + ":" + player + ":" + slot;
    }

    /** 再訪時だけ、本人にだけ見える拾得表示として残置品を再発現させる。 */
    static void ensureLeftoverEntities(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        for (ForeignWorldData.ForeignSite site : ForeignWorldData.get(player.getServer()).foreignSitesNear(player.blockPosition(), 42.0D)) {
            if (ForeignLeftoverStore.isEmpty(player, site.id, player.getServer().registryAccess())) {
                continue;
            }
            BlockPos center = site.centerPos();
            for (int slot : ForeignLeftoverStore.occupiedSlots(player, site.id, player.getServer().registryAccess())) {
                ItemStack stack = ForeignLeftoverStore.stackAt(player, site.id, slot, player.getServer().registryAccess());
                if (stack.isEmpty()) {
                    continue;
                }
                String placementId = leftoverPlacementId(site, player.getUUID(), slot);
                if (ContentPlacementService.placementData(player.getServer()).hasAcquired(placementId, player.getUUID())) {
                    continue;
                }
                BlockPos pos = leftoverPosition(level, center, slot);
                // 近接生成でもvisible AABBだけではhidden sectionの保存実体を見落とす。
                // 反対に全chunkを読みに行くと毎tick負荷が増えるため、表示位置周辺だけを共通scanする。
                PersistentEntityLifecycleService.Resolution<SalvageObjectEntity> leftover = PersistentEntityLifecycleService.reconcile(
                        level,
                        SalvageObjectEntity.class,
                        PersistentEntityLifecycleService.SearchArea.aroundBlock(pos, 4),
                        entity -> placementId.equals(entity.placementId()),
                        true,
                        true,
                        () -> new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level),
                        entity -> {
                            entity.configure(placementId, SalvageObjectData.INDIVIDUAL, Optional.empty(), Optional.of(player.getUUID()), stack);
                            entity.setPos(pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5);
                        });
                // 残置位置は現在の地表から毎回求める。表示後に地形が上下しても、
                // 既存表示を埋まったまま/浮いたまま再利用しない。
                leftover.entity().ifPresent(entity -> entity.setPos(
                        pos.getX() + 0.5,
                        pos.getY() + 0.15,
                        pos.getZ() + 0.5));
            }
        }
    }

    private static BlockPos leftoverPosition(ServerLevel level, BlockPos center, int slot) {
        double angle = slot * 2.399963229728653;
        double radius = 1.2 + (slot % 7) * 0.65;
        int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
        int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos ground = ForeignSiteTerrainService.findTopSolid(level, x, y - 1, z);
        return ground == null ? new BlockPos(x, y, z) : ground.above();
    }

    private static List<ItemStack> snapshotContainer(Container container) {
        List<ItemStack> snapshot = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            snapshot.add(container.getItem(slot).copy());
        }
        return snapshot;
    }

    private static void restoreContainer(Container container, List<ItemStack> snapshot) {
        for (int slot = 0; slot < container.getContainerSize() && slot < snapshot.size(); slot++) {
            container.setItem(slot, snapshot.get(slot).copy());
        }
    }

}
