package com.understory.salvage;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/** VS-16：接触拾得のサーバー権威処理。 */
public final class SalvagePickupService {
    private SalvagePickupService() {
    }

    /** 部分だけ入って残りが消えることを防ぐ。Inventory#add は一部だけ入っても true を返しうる。 */
    private static boolean canInsertAll(ServerPlayer player, ItemStack stack) {
        int remaining = stack.getCount();
        int maxStack = stack.getMaxStackSize();
        for (ItemStack slot : player.getInventory().items) {
            if (slot.isEmpty()) {
                remaining -= maxStack;
            } else if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < Math.min(maxStack, slot.getMaxStackSize())) {
                remaining -= Math.min(maxStack, slot.getMaxStackSize()) - slot.getCount();
            }
            if (remaining <= 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean tryPickup(ServerPlayer player, SalvageObjectEntity entity) {
        if (entity.placementId().isEmpty() || entity.isRemoved()) {
            return false;
        }
        if (isChapterGateLocked(player, entity)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("この港の手紙は、まだ読めない"));
            return false;
        }
        if (com.understory.encounter.MolderMassService.isPickupLocked(player.server, entity.placementId())
                || com.understory.encounter.MoonlitTrialService.isPickupLocked(player.server, entity.placementId())) {
            return false;
        }
        if (com.understory.encounter.MoonWolfService.isPickupSuppressed(player, entity.blockPosition())) {
            return false;
        }
        if (com.understory.encounter.UnreadShipEncounterService.isPickupSuppressed(player, entity.blockPosition())) {
            return false;
        }
        ContentPlacementData state = ContentPlacementService.placementData(player.server);
        String layer = entity.authoritativeLayer();
        boolean sharedLayer = SalvageObjectData.WORLD_UNIQUE.equals(layer) || SalvageObjectData.SHARED_ORIGIN.equals(layer);
        boolean staleDiscardGeneration = ContentPlacementIds.isDiscardObject(entity.placementId()) && state.isSuperseded(entity.placementId());
        boolean terminalOriginDelivery = ContentPlacementIds.isOriginDelivery(entity.placementId())
                && com.understory.discard.OriginDeliveryService.isTerminalPlacement(player.server, entity.placementId());
        if (sharedLayer && (state.isTaken(entity.placementId()) || staleDiscardGeneration || terminalOriginDelivery)) {
            entity.discard();
            return false;
        }
        if (SalvageObjectData.INDIVIDUAL.equals(layer)) {
            if (entity.targetUuid().isEmpty() || !entity.targetUuid().orElseThrow().equals(player.getUUID())) {
                return false;
            }
            // 縁の羅針盤は紛失後の再提示を正典要件とする。取得履歴は重複提示の監査には残すが、再取得の遮断には使わない。
            if (!ContentPlacementIds.isEdgeCompass(entity.placementId())
                    && state.hasAcquired(entity.placementId(), player.getUUID())) {
                entity.discard();
                return false;
            }
        }
        if (SalvageObjectData.PERSONAL_INSTANCE.equals(layer)
                && ContentPlacementService.hasPersonalInstanceAcquired(player.server, entity.placementId(), player.getUUID())) {
            return false;
        }

        ItemStack stack = entity.carriedItem();
        OriginData origin = stack.get(UnderstoryDataComponents.ORIGIN.get());
        boolean smallEncounterExposed = stack.has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get());
        stack.remove(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get());
        if (ContentPlacementIds.isDiscardObject(entity.placementId())) {
            // 区画表示のための由来札は分類へ影響させず、拾って持ち帰る物へは残さない。
            // ノミの嗅ぎ分けには除去前の由来を渡す。
            stack.remove(UnderstoryDataComponents.ORIGIN.get());
        }
        boolean ownerPickedOriginDelivery = false;
        if (ContentPlacementIds.isOriginDelivery(entity.placementId()) && origin != null) {
            ownerPickedOriginDelivery = origin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(false);
            stack.set(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get(),
                    ownerPickedOriginDelivery ? "returned_to_owner" : "held_for_return");
        }
        if (ContentPlacementIds.isOriginDelivery(entity.placementId())) {
            // hidden chunkに残った実体は、degrade前の大きいstack countを持ちうる。
            // 拾得量は実体表示ではなく配達台帳のactive memoryを正本にして補正する。
            com.understory.salvage.ContentPlacementIds.originDeliveryId(entity.placementId())
                    .flatMap(id -> com.understory.discard.OriginDeliveryService.deliveryData(player.server).recordMetadata(id))
                    .ifPresent(record -> {
                        if (com.understory.discard.OriginDeliveryData.isActiveInFlow(record.status)
                                && record.activeMemoryCount > 0
                                && stack.getCount() > record.activeMemoryCount) {
                            stack.setCount(record.activeMemoryCount);
                            entity.configure(entity.placementId(), entity.layer(), entity.lorePageId(), entity.targetUuid(), stack);
                        }
                    });
        }
        if (stack.isEmpty() || !canInsertAll(player, stack)) {
            return false;
        }
        if (!player.getInventory().add(stack.copy())) {
            return false;
        }

        entity.lorePageId().ifPresent(loreId -> {
            PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withAcquiredLore(loreId));
        });
        long gameTime = player.serverLevel().getGameTime();
        boolean originDelivery = ContentPlacementIds.isOriginDelivery(entity.placementId());
        if (SalvageObjectData.INDIVIDUAL.equals(layer) || SalvageObjectData.PERSONAL_INSTANCE.equals(layer)) {
            state.markAcquired(entity.placementId(), player.getUUID(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
            if (SalvageObjectData.PERSONAL_INSTANCE.equals(layer)
                    && player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                // ItemDisplayが動かなくてもtrackingを再評価させ、取得者のclientから即座に外す。
                // 検証用の未接続ServerPlayerはchunk trackingへ登録されていないため再評価しない。
                player.serverLevel().getChunkSource().move(player);
            }
        } else if (originDelivery) {
            boolean archived = com.understory.discard.OriginDeliveryService.onPicked(
                    player.getServer(), entity.placementId(), player, origin == null ? java.util.Optional.empty() : origin.ownerUuid());
            if (archived) {
                // terminal状態はcompact delivery archiveが正本。配置台帳には長寿命のtaken行を残さない。
                state.removeTerminalPlacement(entity.placementId());
            } else {
                // archive破損時だけ旧行をfallbackとして残し、重複取得を優先して塞ぐ。
                state.markTaken(entity.placementId(), player.getUUID(), gameTime, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
            }
        } else {
            state.markTaken(entity.placementId(), player.getUUID(), gameTime, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
        }
        // S2-01：異物残置は表示実体だけでなく個別層レコードが正本なので、拾得成功後に同じ枠を消す。
        com.understory.foreign.ForeignChunkService.onLeftoverPicked(player, entity.placementId());
        com.understory.prologue.PrologueService.onSalvagePicked(player, entity.placementId());
        if (stack.is(com.understory.item.UnderstoryItems.EVE_FRUIT.get())) {
            com.understory.moonlight.MoonlightEnvironmentService.onEveFruitPicked(player);
        }
        if (smallEncounterExposed) {
            if (com.understory.encounter.MoonlitTrialService.CORE_PLACEMENT_ID.equals(entity.placementId())) {
                com.understory.encounter.MoonlitTrialService.onOriginPicked(player, entity.placementId());
            } else {
                com.understory.encounter.MolderMassService.onOriginPicked(player, entity.placementId());
            }
        }
        com.understory.nomi.NomiService.onSalvagePicked(player, stack, origin, smallEncounterExposed);
        player.playNotifySound(
                entity.lorePageId().isPresent() ? com.understory.sound.UnderstorySoundEvents.UI_PAGE_TURN.get() : com.understory.sound.UnderstorySoundEvents.UI_NOTIFY_PICKUP.get(),
                SoundSource.PLAYERS,
                0.55F,
                0.9F);
        com.understory.measurement.MeasurementGameplayService.recordItemPickup(player, entity, stack, origin);
        if (!SalvageObjectData.PERSONAL_INSTANCE.equals(layer)) {
            entity.discard();
            // hiddenへ残った同IDの重複表示まで掃除する。拾った実体が座席直しで境界を跨いでいても、
            // 走査中心は配置正本へ戻す。動配置など定義へないIDだけ、拾った位置をfallbackにする。
            BlockPos retireCenter = retirementCenter(entity);
            PersistentEntityLifecycleService.SearchArea retireArea =
                    PersistentEntityLifecycleService.SearchArea.aroundBlock(retireCenter, 2);
            if (!retireCenter.equals(entity.blockPosition())) {
                retireArea = PersistentEntityLifecycleService.SearchArea.union(
                        retireArea,
                        PersistentEntityLifecycleService.SearchArea.aroundBlock(entity.blockPosition(), 2));
            }
            ContentPlacementService.retireSalvageObjectCopiesInArea(
                    player.serverLevel(), retireArea, retireCenter, entity.placementId(), entity.targetUuid());
        }
        return true;
    }

    private static boolean isChapterGateLocked(ServerPlayer player, SalvageObjectEntity entity) {
        PlacementDefinition placement = placementDefinition(entity);
        if (placement == null) {
            return com.understory.discard.OriginDeliveryService.isChapterGateSuppressed(player.server, entity.placementId());
        }
        if ("structure".equals(placement.type())) {
            return false;
        }
        return ContentPlacementService.resolvePosition(placement)
                .map(pos -> com.understory.chapter.ChapterGateService.isContentSuppressed(player.server, placement.contentOwner(), pos))
                .orElse(false);
    }

    private static PlacementDefinition placementDefinition(SalvageObjectEntity entity) {
        ResourceLocation placementKey = ResourceLocation.tryParse(entity.placementId());
        return placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
    }

    private static BlockPos retirementCenter(SalvageObjectEntity entity) {
        PlacementDefinition placement = placementDefinition(entity);
        if (placement == null) {
            return entity.blockPosition();
        }
        return ContentPlacementService.resolvePosition(placement)
                .map(ContentPlacementService::blockPos)
                .orElse(entity.blockPosition());
    }
}
