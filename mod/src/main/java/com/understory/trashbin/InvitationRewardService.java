package com.understory.trashbin;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.network.InvitationVisibilityPayload;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * VS-02：招待状トリガーを受け、返礼を投入者本人の L1 ポストへ届ける。
 * 他人の箱で発火した場合は、本人の箱を置く/開くまで保留する。
 */
public final class InvitationRewardService {
    public static final ResourceLocation ADVANCEMENT_ID = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "invitation_received");
    private static final String ADVANCEMENT_CRITERION = "grant";

    private InvitationRewardService() {
    }

    public static void onInvitationTrigger(InvitationTriggerEvent event) {
        ServerPlayer player = event.player();
        if (hasInvitationAdvancement(player)) {
            return;
        }
        if (event.sourceBin() instanceof L1TrashBinBlockEntity sourceL1 && canDeliverTo(player, sourceL1)) {
            tryDeliver(player, sourceL1);
        } else {
            setDeliveryPending(player, true);
            TheUnderstory.LOGGER.debug("[VS-02] 即時配送できる自分のL1がない——本人のL1への保留配送へ: {}", player.getGameProfile().getName());
        }
    }

    /** 自分の L1 を設置/開封した時の保留配送。 */
    public static void tryDeliverPending(ServerPlayer player, L1TrashBinBlockEntity bin) {
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean rewardTriggered = current.invitationTriggers().primaryTriggered()
                || current.invitationTriggers().fallbackTriggered();
        // deliveryPending は通常経路の明示状態だが、VS-15 だけで発火済みだった古いワールドや
        // 配送途中の中断からも復帰できるよう、トリガー済み＋実績未付与を広い再試行条件にする。
        if (!rewardTriggered || hasInvitationAdvancement(player)) {
            return;
        }
        if (canDeliverTo(player, bin)) {
            tryDeliver(player, bin);
        }
    }

    public static boolean hasInvitationAdvancement(ServerPlayer player) {
        AdvancementHolder holder = player.getServer().getAdvancements().get(ADVANCEMENT_ID);
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    /**
     * S2-01：異物片道経由で招待状の配送経路を踏めなかった人へ、ノミが直接レシピ解禁だけを渡す。
     * レシピ解禁の権威は従来どおり invitation_received 実績に集約し、招待状アイテム自体は複製しない。
     */
    public static boolean grantDirectRecipe(ServerPlayer player) {
        if (hasInvitationAdvancement(player)) {
            sendVisibility(player, true);
            return true;
        }
        AdvancementHolder advancement = player.getServer().getAdvancements().get(ADVANCEMENT_ID);
        if (advancement == null) {
            TheUnderstory.LOGGER.error("[S2-01] 直接レシピ付与先の実績 {} が見つからない", ADVANCEMENT_ID);
            return false;
        }
        boolean awarded = player.getAdvancements().award(advancement, ADVANCEMENT_CRITERION)
                || player.getAdvancements().getOrStartProgress(advancement).isDone();
        if (!awarded) {
            TheUnderstory.LOGGER.error("[S2-01] 進行実績 {} の直接付与に失敗", ADVANCEMENT_ID);
            return false;
        }
        setDeliveryPending(player, false);
        sendVisibility(player, true);
        com.understory.measurement.MeasurementGameplayService.recordForeignDirectInvite(player);
        return true;
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendVisibility(player, hasInvitationAdvancement(player));
        }
    }

    /** advancement を解放経路の唯一の権威に揃え、コマンド付与などの経路でも JEI 表示へ反映する。 */
    public static void onAdvancementProgressed(AdvancementEvent.AdvancementProgressEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && event.getAdvancement().id().equals(ADVANCEMENT_ID)
                && event.getAdvancementProgress().isDone()) {
            sendVisibility(player, true);
        }
    }

    private static boolean canDeliverTo(ServerPlayer player, L1TrashBinBlockEntity bin) {
        return bin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(false);
    }

    private static boolean tryDeliver(ServerPlayer player, L1TrashBinBlockEntity bin) {
        AdvancementHolder advancement = player.getServer().getAdvancements().get(ADVANCEMENT_ID);
        if (advancement == null) {
            TheUnderstory.LOGGER.error("[VS-02] 進行実績 {} が見つからない", ADVANCEMENT_ID);
            setDeliveryPending(player, true);
            return false;
        }

        ItemStack invitation = createInvitation(player);
        int inserted = L1TrashBinService.depositPostItem(bin, invitation);
        if (inserted != 1) {
            setDeliveryPending(player, true);
            TheUnderstory.LOGGER.debug("[VS-02] ポスト欄が満杯——招待状配送を保留: {}", player.getGameProfile().getName());
            return false;
        }

        boolean doneBefore = player.getAdvancements().getOrStartProgress(advancement).isDone();
        boolean awarded = doneBefore || player.getAdvancements().award(advancement, ADVANCEMENT_CRITERION);
        if (!awarded && !player.getAdvancements().getOrStartProgress(advancement).isDone()) {
            removeOneMatchingPostItem(bin, invitation);
            setDeliveryPending(player, true);
            TheUnderstory.LOGGER.error("[VS-02] 進行実績 {} の付与に失敗", ADVANCEMENT_ID);
            return false;
        }

        setDeliveryPending(player, false);
        sendVisibility(player, true);
        if (bin.getLevel() != null) {
            bin.getLevel().playSound(null, bin.getBlockPos(), com.understory.sound.UnderstorySoundEvents.WORLD_INVITE_POP.get(), SoundSource.BLOCKS, 0.8F, 1.0F);
        }
        player.sendSystemMessage(Component.translatable("message.understory.invitation.arrived"));
        return true;
    }

    private static void removeOneMatchingPostItem(L1TrashBinBlockEntity bin, ItemStack inserted) {
        ItemStack probe = inserted.copy();
        probe.setCount(1);
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            ItemStack current = bin.getItem(slot);
            if (!current.isEmpty() && ItemStack.isSameItemSameComponents(current, probe)) {
                current.shrink(1);
                if (current.isEmpty()) {
                    bin.setItem(slot, ItemStack.EMPTY);
                }
                return;
            }
        }
    }

    private static ItemStack createInvitation(ServerPlayer player) {
        ItemStack stack = new ItemStack(UnderstoryItems.INVITATION_CARD.get(), 1);
        stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                player.getUUID(),
                player.getGameProfile().getName(),
                "",
                "invitation",
                "anonymous_letter"));
        return stack;
    }

    private static void setDeliveryPending(ServerPlayer player, boolean pending) {
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withInvitationDeliveryPending(pending));
    }

    private static void sendVisibility(ServerPlayer player, boolean unlocked) {
        PacketDistributor.sendToPlayer(player, new InvitationVisibilityPayload(unlocked));
    }
}
