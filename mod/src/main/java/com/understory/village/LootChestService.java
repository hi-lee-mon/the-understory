package com.understory.village;

import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * HG-0108f：汎用loot chest interaction service。章専用の分岐を持たず、
 * 配置が参照するloot table（正典N-ECO-301〜305の構造）だけから中身を決める。
 *
 * 公平性：開封は開けた者ごとに一度だけ（配置ID keyed interaction state）。
 * 生成乱数はプレイヤーUUIDと配置IDから決定論的——検証とマルチ再現性を保ちつつ、
 * プレイヤーごとに結果が変わるようsplitmix64でseed mixingする（同一内容の複製にならない）。
 */
public final class LootChestService {
    private LootChestService() {
    }

    /** 箱を開ける。開封済みなら正典どおりの再開封拒否。中身はloot tableの構造どおり。 */
    public static void openLootChest(ServerPlayer player, String chestId) {
        ContentDefinitions.PlacementDefinition definition = UnderstoryContentManager.placements().get(ResourceLocation.parse(chestId));
        if (definition == null || !"loot_chest".equals(definition.type()) || definition.lootTable().isEmpty()) {
            return;
        }
        if (com.understory.salvage.ContentPlacementService.resolvePosition(definition)
                .map(pos -> com.understory.chapter.ChapterGateService.isContentSuppressed(player.server, definition.contentOwner(), pos))
                .orElse(false)) {
            player.sendSystemMessage(Component.literal("この港の手紙は、まだ読めない"));
            return;
        }
        PlayerChapterStates states = PlayerChapterStates.get(player);
        if (states.interactionOpened(chestId)) {
            player.sendSystemMessage(Component.literal("もう開けた宝箱だ"));
            return;
        }
        ContentDefinitions.LootTableDefinition table = UnderstoryContentManager.lootTable(ResourceLocation.parse(definition.lootTable().orElseThrow()));
        if (table == null) {
            return;
        }
        List<ItemStack> loot = generateLoot(table, chestId, player.getUUID());
        for (ItemStack stack : loot) {
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
        String firstItem = loot.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(loot.getFirst().getItem()).toString();
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), states.withInteractionOpened(chestId, firstItem));
    }

    /**
     * loot生成本体。pureに近い入口として検証からも直接呼べる。
     * 構成：固定枠はすべて出る（個数だけレンジで揺れる）・レア枠はchance判定のうえweight抽選・
     * ガラクタ枠はスロット数をレンジで決めてpoolからweight抽選する。
     */
    public static List<ItemStack> generateLoot(ContentDefinitions.LootTableDefinition table, String chestId, UUID playerId) {
        java.util.Random random = new java.util.Random(mixSeed(chestId, playerId));
        List<ItemStack> loot = new ArrayList<>();
        for (ContentDefinitions.LootTableDefinition.LootSlot slot : table.fixedSlots()) {
            int count = slot.minCount() + (slot.maxCount() > slot.minCount() ? random.nextInt(slot.maxCount() - slot.minCount() + 1) : 0);
            addStack(loot, slot.item(), count, slot.flavor());
        }
        if (random.nextDouble() < table.rareSlot().chance()) {
            ContentDefinitions.LootTableDefinition.RareEntry rare = pickRare(table.rareSlot().pool(), random);
            if (rare != null) {
                addStack(loot, rare.item(), rare.count(), rare.flavor());
            }
        }
        int junkSlots = table.junkSlotMin()
                + (table.junkSlotMax() > table.junkSlotMin() ? random.nextInt(table.junkSlotMax() - table.junkSlotMin() + 1) : 0);
        for (int i = 0; i < junkSlots; i++) {
            ContentDefinitions.LootTableDefinition.LootSlot junk = pickWeighted(table.junkPool(), random);
            if (junk != null) {
                int count = junk.minCount() + (junk.maxCount() > junk.minCount() ? random.nextInt(junk.maxCount() - junk.minCount() + 1) : 0);
                addStack(loot, junk.item(), count, junk.flavor());
            }
        }
        return loot;
    }

    /**
     * seed mixing：UUIDの両64bitと配置IDのstable hashをsplitmix64で畳み込む。
     * 単純xorだとUUIDのhashCode衝突やbit相関で別プレイヤーへ同じ結果が出やすいため。
     */
    public static long mixSeed(String chestId, UUID playerId) {
        long seed = playerId.getMostSignificantBits();
        seed = splitmix64(seed ^ playerId.getLeastSignificantBits());
        for (int i = 0; i < chestId.length(); i++) {
            seed = splitmix64(seed + chestId.charAt(i));
        }
        return splitmix64(seed);
    }

    private static long splitmix64(long value) {
        long z = value + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static ContentDefinitions.LootTableDefinition.RareEntry pickRare(
            List<ContentDefinitions.LootTableDefinition.RareEntry> pool, java.util.Random random) {
        int total = pool.stream().mapToInt(ContentDefinitions.LootTableDefinition.RareEntry::weight).sum();
        if (total <= 0) {
            return null;
        }
        int roll = random.nextInt(total);
        for (ContentDefinitions.LootTableDefinition.RareEntry entry : pool) {
            roll -= entry.weight();
            if (roll < 0) {
                return entry;
            }
        }
        return pool.getLast();
    }

    private static ContentDefinitions.LootTableDefinition.LootSlot pickWeighted(
            List<ContentDefinitions.LootTableDefinition.LootSlot> pool, java.util.Random random) {
        int total = pool.stream().mapToInt(ContentDefinitions.LootTableDefinition.LootSlot::weight).sum();
        if (total <= 0) {
            return null;
        }
        int roll = random.nextInt(total);
        for (ContentDefinitions.LootTableDefinition.LootSlot slot : pool) {
            roll -= slot.weight();
            if (roll < 0) {
                return slot;
            }
        }
        return pool.getLast();
    }

    private static void addStack(List<ItemStack> loot, String itemId, int count, String flavor) {
        if (count <= 0) {
            return;
        }
        Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(itemId)).orElse(null);
        if (item == null) {
            return;
        }
        ItemStack stack = new ItemStack(item, count);
        if (!flavor.isEmpty()) {
            stack.set(com.understory.item.UnderstoryDataComponents.ORIGIN.get(),
                    com.understory.item.OriginData.unknown("現実", "origin_object", flavor));
        }
        loot.add(stack);
    }
}
