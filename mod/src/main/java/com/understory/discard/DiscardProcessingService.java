package com.understory.discard;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.DiscardSiteService.DiscardObjectKind;
import com.understory.invitation.InvitationTriggerEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * VS-15：L1 ゴミ箱へ投入された物を現実側から消し、個別層へ正典どおり記録する。
 * 由来のある物は個別記憶、ガラクタは種類×量の統計、ゴミ箱類は個別記憶＋VS-12 の生成トリガー。
 * 返礼の内容判断は VS-02 側へ委ね、ここでは招待状トリガー通知だけを発火する。
 */
public final class DiscardProcessingService {
    public static final String BIN_ORIGIN_TYPE = "bin";
    public static final int FALLBACK_GARBAGE_THRESHOLD = 64;

    private DiscardProcessingService() {
    }

    public record InsertionResult(
            DiscardObjectKind kind,
            int count,
            String itemId,
            boolean siteGenerationTriggered,
            boolean invitationTriggerFired) {
    }

    public static InsertionResult processInsertion(MinecraftServer server, ServerPlayer inserter, ItemStack inserted, BlockPos binPos, @Nullable UUID binOwnerUuid) {
        if (inserted.isEmpty()) {
            return new InsertionResult(DiscardObjectKind.GARBAGE, 0, "", false, false);
        }

        ItemStack stack = inserted.copy();
        DiscardObjectKind kind = DiscardClassifier.classify(stack);
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        PlayerDiscards before = inserter.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean hadOriginRecord = before.discardHistory().stream().anyMatch(DiscardProcessingService::isOriginRecord);
        PlayerDiscards after = before;

        if (kind == DiscardObjectKind.GARBAGE) {
            after = after.withGarbage(itemId, stack.getCount());
        } else {
            String originType = kind == DiscardObjectKind.ORIGIN_OBJECT
                    ? DiscardClassifier.originType(stack)
                    : BIN_ORIGIN_TYPE;
            after = after.withDiscard(new PlayerDiscards.DiscardRecord(
                    itemId,
                    stack.getCount(),
                    inserter.level().getGameTime(),
                    originType,
                    DiscardClassifier.chapterAffinity(stack),
                    (CompoundTag) stack.save(server.registryAccess())));
        }
        inserter.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), after);

        boolean siteTriggered = false;
        if (kind == DiscardObjectKind.L1_BIN || kind == DiscardObjectKind.L2_BIN) {
            siteTriggered = DiscardSiteService.onObjectDiscarded(server, inserter, kind).isPresent();
        }

        boolean invitationFired = false;
        if (kind == DiscardObjectKind.ORIGIN_OBJECT && !hadOriginRecord && !after.invitationTriggered()) {
            inserter.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), after.withInvitationTriggered());
            NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(
                    inserter, binPos, binOwnerUuid, InvitationTriggerEvent.Reason.FIRST_ORIGIN_DISCARD));
            invitationFired = true;
        }

        return new InsertionResult(kind, stack.getCount(), itemId, siteTriggered, invitationFired);
    }

    /** 累積ガラクタ閾値超過後の「次回開封」に発火するフォールバック。 */
    public static boolean onBinOpened(ServerPlayer player, BlockPos binPos, @Nullable UUID binOwnerUuid) {
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        int garbageCount = data.discardStatistics().getOrDefault("garbage_count", 0);
        if (data.invitationTriggered() || garbageCount <= FALLBACK_GARBAGE_THRESHOLD) {
            return false;
        }
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), data.withInvitationTriggered());
        NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(
                player, binPos, binOwnerUuid, InvitationTriggerEvent.Reason.GARBAGE_THRESHOLD_FALLBACK));
        return true;
    }

    private static boolean isOriginRecord(PlayerDiscards.DiscardRecord record) {
        return !record.originType().isEmpty() && !BIN_ORIGIN_TYPE.equals(record.originType());
    }
}
