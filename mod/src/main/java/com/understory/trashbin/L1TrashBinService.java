package com.understory.trashbin;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.DiscardSiteService;
import com.understory.discard.OriginDeliveryService;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.WritableBookContent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * VS-15：L1 ゴミ箱への投入分類・個別層記録・招待状トリガー通知。
 * 国側での物理配置は後続スプリントの地形実装へ渡し、ここでは正しい記録と通知を本物の機構として扱う。
 */
public final class L1TrashBinService {
    public static final int FALLBACK_ACCUMULATED_THRESHOLD = 64;
    private static final TagKey<Item> MOLDER_MATERIALS = TagKey.create(
            Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "molder_materials"));
    private static final TagKey<Item> UNCLASSIFIABLE_OBJECTS = TagKey.create(
            Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "unclassifiable_objects"));
    private static final TagKey<Item> OVERSIZED_OBJECTS = TagKey.create(
            Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "oversized_objects"));

    public record DiscardResult(
            String itemId,
            int acceptedCount,
            DiscardSiteService.DiscardObjectKind kind,
            String chapterAffinity,
            boolean primaryInvitationTriggered,
            boolean fallbackInvitationPending,
            boolean siteGenerationLinked,
            String deliveryId,
            String deliveryOutcome,
            int deliverySnapshotBytes) {
    }

    public record PostTransferResult(int movedCount, java.util.List<ItemEntity> spawnedEntities) {
    }

    private L1TrashBinService() {
    }

    /**
     * 投入の音と粒子。個数が多いほど低く重い音＋まとまったpoofで「何個入ったか」の重さを身体へ返す（#562）。
     * 64個が無音に近い一瞬で消えると初見は事故に見える——入れた重さが分かれば納得できる。
     */
    public static void playInsertFeedback(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, int count) {
        float ratio = Math.min(1.0F, count / 64.0F);
        float volume = 0.65F + ratio * 0.25F;
        float pitch = 0.9F + level.random.nextFloat() * 0.1F - ratio * 0.25F;
        level.playSound(null, pos, com.understory.sound.UnderstorySoundEvents.WORLD_BIN_INSERT.get(),
                net.minecraft.sounds.SoundSource.BLOCKS, volume, pitch);
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            int particles = Math.min(24, 2 + count / 3);
            serverLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF,
                    pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                    particles, 0.22D, 0.12D, 0.22D, 0.015D);
        }
    }

    /** 手持ちスタック全体を投入として消費し、個別層へ記録する。 */
    public static DiscardResult discard(ServerPlayer player, L1TrashBinBlockEntity bin, ItemStack stack) {
        DiscardResult result = discardCore(player, bin, bin.getBlockPos(), "l1", bin.namedDevice(), stack);
        fireVillageReaction(bin, result);
        return result;
    }

    /** デカいゴミ箱でも、由来物の個別記憶だけは L1 と同じ配達骨格へ入れる。 */
    public static DiscardResult discard(ServerPlayer player, L2TrashBinBlockEntity bin, ItemStack stack) {
        DiscardResult result = discardCore(player, bin, bin.getBlockPos(), "l2", bin.namedDevice(), stack);
        fireVillageReaction(bin, result);
        return result;
    }

    private static void fireVillageReaction(
            net.minecraft.world.level.block.entity.BlockEntity bin,
            DiscardResult result) {
        if (result.acceptedCount() > 0 && bin.getLevel() instanceof ServerLevel deviceLevel) {
            com.understory.village.VillagerReactionService.onPlayerDiscard(
                    deviceLevel,
                    bin.getBlockPos(),
                    result.kind(),
                    result.chapterAffinity(),
                    result.acceptedCount());
        }
    }

    private static DiscardResult discardCore(
            ServerPlayer player,
            net.minecraft.world.level.block.entity.BlockEntity invitationSource,
            net.minecraft.core.BlockPos devicePos,
            String deviceType,
            boolean namedDevice,
            ItemStack stack) {
        if (stack.isEmpty()) {
            return emptyResult();
        }
        // VS-02：招待状は固定所持品。L1へ再投棄して意味ある物扱いへ逆流させない。
        if (stack.is(UnderstoryItems.INVITATION_CARD.get())) {
            return emptyResult();
        }

        com.understory.letter.LetterReplyService.recordPostedLetter(player, stack);

        DiscardSiteService.DiscardObjectKind kind = classify(stack);
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int count = stack.getCount();
        String affinity = chapterAffinity(stack, kind);
        long gameTime = player.serverLevel().getGameTime();

        PlayerDiscards before = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean primaryTriggered = kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT
                && !before.invitationTriggers().primaryTriggered()
                && !before.invitationTriggers().fallbackTriggered();

        String deliveryId = "";
        String deliveryOutcome = "";
        int deliverySnapshotBytes = 0;
        int deliveryOverflowCount = 0;
        if (kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT) {
            try {
                String deviceKey = OriginDeliveryService.deviceKey(player.serverLevel(), devicePos, deviceType);
                OriginDeliveryService.EnqueueResult delivery = OriginDeliveryService.enqueue(
                        player,
                        deviceKey,
                        deviceType,
                        namedDevice,
                        stack,
                        primaryTriggered,
                        gameTime);
                deliveryId = delivery.deliveryId();
                deliveryOutcome = delivery.outcome();
                deliverySnapshotBytes = delivery.serializedBytes();
                deliveryOverflowCount = delivery.overflowCount();
            } catch (Exception e) {
                deliveryOutcome = OriginDeliveryService.OUTCOME_AGGREGATE_FALLBACK;
                deliveryOverflowCount = count;
                TheUnderstory.LOGGER.warn("[VS-18] 由来物スナップショットを作れず集約漂着へ縮退: {}", player.getGameProfile().getName(), e);
            }
        }

        if (kind == DiscardSiteService.DiscardObjectKind.OVERSIZED) {
            com.understory.village.TwiceDiscardedData.get(player.server)
                    .record(stack, player, gameTime, com.understory.village.TwiceDiscardedData.KIND_OVERSIZED);
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("大きすぎるそれは、座へ預かった。"));
            player.playNotifySound(com.understory.sound.UnderstorySoundEvents.WORLD_BIN_ARRIVE.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.55F, 0.9F);
            if (invitationSource.getLevel() instanceof ServerLevel effectLevel) {
                effectLevel.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                        devicePos.getX() + 0.5D, devicePos.getY() + 1.1D, devicePos.getZ() + 0.5D,
                        10, 0.25D, 0.25D, 0.25D, 0.015D);
            }
        }

        PlayerDiscards recorded = before.withDiscard(new PlayerDiscards.DiscardRecord(
                itemId,
                count,
                gameTime,
                originType(kind),
                affinity,
                deliveryOutcome,
                deliveryOverflowCount,
                deliveryId));

        if (primaryTriggered) {
            recorded = recorded.withPrimaryInvitationTriggered();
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
            NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(player, InvitationTriggerEvent.Type.PRIMARY_ORIGIN_OBJECT, invitationSource));
        }
        if (fallbackPending) {
            TheUnderstory.LOGGER.debug("[VS-15] 累積投入{}個超過——次回開封で招待状フォールバック通知: {}", FALLBACK_ACCUMULATED_THRESHOLD, player.getGameProfile().getName());
        }

        boolean siteGenerationLinked = DiscardSiteService.onObjectDiscarded(player.getServer(), player, kind).isPresent();
        com.understory.discard.DiscardHeapService.onDiscardRecorded(player, kind);
        return new DiscardResult(
                itemId,
                count,
                kind,
                affinity,
                primaryTriggered,
                fallbackPending,
                siteGenerationLinked,
                deliveryId,
                deliveryOutcome,
                deliverySnapshotBytes);
    }

    /** ポストは箱の所有者だけが開ける。投入そのものは他人の箱へもできる正典を維持する。 */
    public static boolean canOpenPost(ServerPlayer player, L1TrashBinBlockEntity bin) {
        return bin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(true);
    }

    /** 累積64個超過後の次回開封でフォールバック通知を発火する。 */
    public static void onOpened(ServerPlayer player, L1TrashBinBlockEntity bin) {
        InvitationRewardService.tryDeliverPending(player, bin);
        com.understory.letter.LetterReplyService.tryDeliverOnOpen(player, bin);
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

    /**
     * docs/23 §8.6 の破壊転送——ポスト欄に残った届きものを現実側へ落とさず、
     * 所有者の捨て場（未生成なら共同堆積側）へ実体として落とす。
     * 実配置システムが入るまでの最小形として、消えないアイテムエンティティで残す。
     */
    public static PostTransferResult transferPostContentsToCountry(ServerLevel sourceLevel, L1TrashBinBlockEntity bin) {
        if (bin.ownerUuid().isEmpty()) {
            return new PostTransferResult(0, java.util.List.of());
        }
        ServerLevel country = sourceLevel.getServer().getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            return new PostTransferResult(0, java.util.List.of());
        }

        DiscardSiteService.ArrivalTarget arrival = DiscardSiteService.resolveGarbageArrival(sourceLevel.getServer(), bin.ownerUuid().orElseThrow());
        BlockPos target = arrival.zone() == DiscardSiteService.ArrivalZone.OWN_DISCARD_SITE
                ? DiscardSiteService.resolveSiteArrival(country, arrival.position())
                : arrival.position().above();
        country.getChunkSource().getChunk(target.getX() >> 4, target.getZ() >> 4, true);

        int moved = 0;
        java.util.List<ItemEntity> spawnedEntities = new java.util.ArrayList<>();
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            ItemStack stack = bin.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            ItemEntity entity = new ItemEntity(
                    country,
                    target.getX() + 0.5,
                    target.getY() + 0.2,
                    target.getZ() + 0.5,
                    stack.copy());
            entity.setDefaultPickUpDelay();
            entity.setUnlimitedLifetime();
            entity.setDeltaMovement(
                    (country.random.nextDouble() - 0.5) * 0.08,
                    0.18,
                    (country.random.nextDouble() - 0.5) * 0.08);
            if (country.addFreshEntity(entity)) {
                moved += stack.getCount();
                spawnedEntities.add(entity);
                bin.setItem(slot, ItemStack.EMPTY);
            }
        }
        return new PostTransferResult(moved, java.util.List.copyOf(spawnedEntities));
    }

    public static DiscardSiteService.DiscardObjectKind classify(ItemStack stack) {
        if (stack.is(UnderstoryItems.L1_TRASH_BIN_ITEM.get())) {
            return DiscardSiteService.DiscardObjectKind.L1_BIN;
        }
        if (stack.is(UnderstoryItems.L2_TRASH_BIN_ITEM.get())) {
            return DiscardSiteService.DiscardObjectKind.L2_BIN;
        }
        if (stack.is(OVERSIZED_OBJECTS)) {
            return DiscardSiteService.DiscardObjectKind.OVERSIZED;
        }
        if (isOriginObject(stack)) {
            return DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT;
        }
        if (stack.is(MOLDER_MATERIALS)) {
            return DiscardSiteService.DiscardObjectKind.MOLDER_MATERIAL;
        }
        if (stack.is(UNCLASSIFIABLE_OBJECTS)) {
            return DiscardSiteService.DiscardObjectKind.UNCLASSIFIABLE;
        }
        return DiscardSiteService.DiscardObjectKind.GARBAGE;
    }

    private static boolean isOriginObject(ItemStack stack) {
        return stack.has(DataComponents.CUSTOM_NAME)
                || stack.has(UnderstoryDataComponents.ORIGIN.get())
                || stack.isEnchanted()
                || stack.is(Items.WRITTEN_BOOK)
                || stack.is(Items.ENCHANTED_BOOK)
                || hasWrittenPages(stack)
                || hasContainerContents(stack)
                || hasPackedContents(stack);
    }

    private static boolean hasWrittenPages(ItemStack stack) {
        WritableBookContent contents = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
        return contents != null && contents.getPages(true).anyMatch(page -> !page.isBlank());
    }

    private static boolean hasContainerContents(ItemStack stack) {
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        return contents != null && contents.nonEmptyStream().findAny().isPresent();
    }

    private static boolean hasPackedContents(ItemStack stack) {
        BundleContents contents = stack.get(DataComponents.BUNDLE_CONTENTS);
        return contents != null && contents.size() > 0;
    }

    public static String originType(DiscardSiteService.DiscardObjectKind kind) {
        return switch (kind) {
            case ORIGIN_OBJECT -> "origin_object";
            case GARBAGE -> "garbage";
            case MOLDER_MATERIAL -> "molder_material";
            case UNCLASSIFIABLE -> "unclassifiable";
            case OVERSIZED -> "oversized";
            case L1_BIN -> "l1_bin";
            case L2_BIN -> "l2_bin";
        };
    }

    /** docs/23 §6 の章アフィニティ分類。記録と実配達が同じrules JSONを見るよう、分類だけをここで一本化する。 */
    public static String chapterAffinity(ItemStack stack, DiscardSiteService.DiscardObjectKind kind) {
        if (kind == DiscardSiteService.DiscardObjectKind.OVERSIZED) {
            return "draft_seat";
        }
        if (kind == DiscardSiteService.DiscardObjectKind.L1_BIN
                || kind == DiscardSiteService.DiscardObjectKind.L2_BIN
                || kind == DiscardSiteService.DiscardObjectKind.MOLDER_MATERIAL
                || kind == DiscardSiteService.DiscardObjectKind.UNCLASSIFIABLE) {
            return "drift_beach";
        }
        if (kind == DiscardSiteService.DiscardObjectKind.GARBAGE) {
            return "";
        }
        var affinityRule = com.understory.discard.ChapterAffinityService.ruleFor(stack);
        if (affinityRule.isPresent()) {
            return affinityRule.orElseThrow().chapter();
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
        return new DiscardResult("", 0, DiscardSiteService.DiscardObjectKind.GARBAGE, "", false, false, false, "", "", 0);
    }
}
