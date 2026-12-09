package com.understory.trashbin;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.DiscardSiteService;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.component.BundleContents;
import net.neoforged.neoforge.common.NeoForge;

/**
 * VS-15：L1 ゴミ箱への投入分類・個別層記録・招待状トリガー通知。
 * 国側での物理配置は後続スプリントの地形実装へ渡し、ここでは正しい記録と通知を本物の機構として扱う。
 */
public final class L1TrashBinService {
    public static final int FALLBACK_ACCUMULATED_THRESHOLD = 64;

    public record DiscardResult(
            String itemId,
            int acceptedCount,
            DiscardSiteService.DiscardObjectKind kind,
            String chapterAffinity,
            boolean primaryInvitationTriggered,
            boolean fallbackInvitationPending,
            boolean siteGenerationLinked) {
    }

    private L1TrashBinService() {
    }

    /** 手持ちスタック全体を投入として消費し、個別層へ記録する。 */
    public static DiscardResult discard(ServerPlayer player, L1TrashBinBlockEntity bin, ItemStack stack) {
        if (stack.isEmpty()) {
            return emptyResult();
        }

        DiscardSiteService.DiscardObjectKind kind = classify(stack);
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int count = stack.getCount();
        String affinity = chapterAffinity(stack, kind);
        long gameTime = player.serverLevel().getGameTime();

        PlayerDiscards before = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards recorded = before.withDiscard(new PlayerDiscards.DiscardRecord(
                itemId,
                count,
                gameTime,
                originType(kind),
                affinity));

        boolean primaryTriggered = false;
        if (kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT
                && !recorded.invitationTriggers().primaryTriggered()
                && !recorded.invitationTriggers().fallbackTriggered()) {
            recorded = recorded.withPrimaryInvitationTriggered();
            primaryTriggered = true;
        }

        int totalCount = recorded.discardStatistics().getOrDefault("total_count", 0);
        boolean fallbackPending = false;
        if (totalCount > FALLBACK_ACCUMULATED_THRESHOLD
                && !recorded.invitationTriggers().primaryTriggered()
                && !recorded.invitationTriggers().fallbackPending()
                && !recorded.invitationTriggers().fallbackTriggered()) {
            recorded = recorded.withFallbackInvitationPending();
            fallbackPending = true;
        }

        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), recorded);

        if (primaryTriggered) {
            NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(player, InvitationTriggerEvent.Type.PRIMARY_ORIGIN_OBJECT, bin));
        }
        if (fallbackPending) {
            TheUnderstory.LOGGER.debug("[VS-15] 累積投入{}個超過——次回開封で招待状フォールバック通知: {}", FALLBACK_ACCUMULATED_THRESHOLD, player.getGameProfile().getName());
        }

        boolean siteGenerationLinked = DiscardSiteService.onObjectDiscarded(player.getServer(), player, kind).isPresent();
        return new DiscardResult(
                itemId,
                count,
                kind,
                affinity,
                primaryTriggered,
                fallbackPending,
                siteGenerationLinked);
    }

    /** ポストは箱の所有者だけが開ける。投入そのものは他人の箱へもできる正典を維持する。 */
    public static boolean canOpenPost(ServerPlayer player, L1TrashBinBlockEntity bin) {
        return bin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(true);
    }

    /** 累積64個超過後の次回開封でフォールバック通知を発火する。 */
    public static void onOpened(ServerPlayer player, L1TrashBinBlockEntity bin) {
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        if (!current.invitationTriggers().fallbackPending() || current.invitationTriggers().fallbackTriggered()) {
            return;
        }
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withFallbackInvitationTriggered());
        NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(player, InvitationTriggerEvent.Type.FALLBACK_ACCUMULATED_COUNT, bin));
    }

    /** VS-02 などが届きものをポストへ入れる受け口。実際に入った個数を返す。 */
    public static int depositPostItem(L1TrashBinBlockEntity bin, ItemStack stack) {
        return bin.addPostItem(stack);
    }

    public static DiscardSiteService.DiscardObjectKind classify(ItemStack stack) {
        if (stack.is(UnderstoryItems.L1_TRASH_BIN_ITEM.get())) {
            return DiscardSiteService.DiscardObjectKind.L1_BIN;
        }
        if (isOriginObject(stack)) {
            return DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT;
        }
        return DiscardSiteService.DiscardObjectKind.GARBAGE;
    }

    private static boolean isOriginObject(ItemStack stack) {
        return stack.has(DataComponents.CUSTOM_NAME)
                || stack.has(UnderstoryDataComponents.ORIGIN.get())
                || stack.isEnchanted()
                || stack.is(Items.WRITTEN_BOOK)
                || stack.is(Items.ENCHANTED_BOOK)
                || stack.has(DataComponents.CONTAINER)
                || hasPackedContents(stack);
    }

    private static boolean hasPackedContents(ItemStack stack) {
        BundleContents contents = stack.get(DataComponents.BUNDLE_CONTENTS);
        return contents != null && contents.size() > 0;
    }

    private static String originType(DiscardSiteService.DiscardObjectKind kind) {
        return switch (kind) {
            case ORIGIN_OBJECT -> "origin_object";
            case GARBAGE -> "garbage";
            case L1_BIN -> "l1_bin";
            case L2_BIN -> "l2_bin";
        };
    }

    /** docs/23 §6 の章アフィニティの最小分類。実配置は後続スコープなので、記録用の届き先だけを安定して付ける。 */
    public static String chapterAffinity(ItemStack stack, DiscardSiteService.DiscardObjectKind kind) {
        if (kind == DiscardSiteService.DiscardObjectKind.L1_BIN || kind == DiscardSiteService.DiscardObjectKind.L2_BIN) {
            return "drift_beach";
        }
        if (kind == DiscardSiteService.DiscardObjectKind.GARBAGE) {
            return "";
        }
        if (stack.is(Items.PAPER)
                || stack.is(Items.BOOK)
                || stack.is(Items.WRITABLE_BOOK)
                || stack.is(Items.WRITTEN_BOOK)
                || stack.is(Items.NAME_TAG)
                || stack.is(Items.MAP)
                || stack.is(Items.FILLED_MAP)) {
            return "chapter02_unread_harbor";
        }
        if (stack.is(ItemTags.SAPLINGS)
                || stack.is(ItemTags.FLOWERS)
                || stack.getItem() instanceof HoeItem) {
            return "chapter01_moon_forest";
        }
        if (stack.getItem() instanceof SwordItem
                || stack.getItem() instanceof TieredItem
                || stack.getItem() instanceof ArmorItem
                || stack.isEnchanted()) {
            return "chapter04_unchosen_mine";
        }
        if (stack.has(DataComponents.FOOD)
                || stack.is(Items.CAKE)
                || stack.is(Items.ITEM_FRAME)
                || stack.is(Items.PAINTING)) {
            return "chapter03_unheld_square";
        }
        if (kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT) {
            return "drift_beach";
        }
        return "";
    }

    private static DiscardResult emptyResult() {
        return new DiscardResult("", 0, DiscardSiteService.DiscardObjectKind.GARBAGE, "", false, false, false);
    }
}
