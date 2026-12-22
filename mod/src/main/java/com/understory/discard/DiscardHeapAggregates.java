package com.understory.discard;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.AllocationRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;



/** aggregate（塊）のカテゴリ・パイル・個数label。DiscardHeapServiceからの責務分割（Issue #629）。 */
final class DiscardHeapAggregates {
    private DiscardHeapAggregates() {
    }

    static Map<DiscardHeapService.HeapCategory, Integer> aggregateGarbage(PlayerDiscards data) {
        return aggregateGarbage(DiscardHeapService.heapStatisticsProjection(data));
    }

    static Map<DiscardHeapService.HeapCategory, Integer> aggregateGarbage(Map<String, Integer> statistics) {
        Map<DiscardHeapService.HeapCategory, Integer> counts = new LinkedHashMap<>();
        for (DiscardHeapService.HeapCategory category : DiscardHeapService.HeapCategory.values()) {
            counts.put(category, 0);
        }
        for (Map.Entry<String, Integer> entry : statistics.entrySet()) {
            if (!entry.getKey().startsWith(PlayerDiscards.PREFIX_HEAP_CATEGORY)) {
                continue;
            }
            String categoryKey = entry.getKey().substring(PlayerDiscards.PREFIX_HEAP_CATEGORY.length());
            try {
                DiscardHeapService.HeapCategory category = DiscardHeapService.HeapCategory.valueOf(categoryKey.toUpperCase(java.util.Locale.ROOT));
                counts.put(category, counts.get(category) + Math.max(0, entry.getValue()));
            } catch (IllegalArgumentException ignored) {
                // 未知の将来categoryは現在runtimeでは置けない。統計自体は保存し、表示へは出さない。
            }
        }
        return counts;
    }

    static int materializeAggregate(ServerLevel level, BlockPos center, Map<DiscardHeapService.HeapCategory, Integer> aggregate) {
        // 既存の山を台帳へ合わせる。登場順のcursorだけで置くと、後から前の素材系が増えたときに
        // 既存ブロックを置けず、後ろの素材を重複させてしまう。ただし同種ブロックはプレイヤー設置物と
        // 区別できないため、不足分は空きへだけ足し、既存ブロックは置き換えない。
        Map<DiscardHeapService.HeapCategory, Integer> presentCounts = new LinkedHashMap<>();
        for (DiscardHeapService.HeapCategory category : DiscardHeapService.HeapCategory.values()) {
            presentCounts.put(category, 0);
        }
        for (int[] offset : DiscardHeapService.PILE_OFFSETS) {
            BlockPos pos = center.offset(offset[0], 0, offset[1]);
            if (isReservedPilePosition(center, pos)) {
                continue;
            }
            DiscardHeapService.HeapCategory present = heapCategoryOfBlock(level.getBlockState(pos));
            if (present != null) {
                presentCounts.put(present, presentCounts.get(present) + 1);
            }
        }

        int placedOrPresent = 0;
        for (Map.Entry<DiscardHeapService.HeapCategory, Integer> entry : aggregate.entrySet()) {
            DiscardHeapService.HeapCategory category = entry.getKey();
            int blockCount = aggregateBlockCount(entry.getValue());
            int alreadyPresent = Math.min(blockCount, presentCounts.getOrDefault(category, 0));
            placedOrPresent += alreadyPresent;
            int remaining = blockCount - alreadyPresent;
            if (remaining <= 0) {
                continue;
            }
            BlockState state = category.block.defaultBlockState();
            for (int[] offset : DiscardHeapService.PILE_OFFSETS) {
                if (remaining <= 0) {
                    break;
                }
                BlockPos pos = center.offset(offset[0], 0, offset[1]);
                if (isReservedPilePosition(center, pos) || !level.isEmptyBlock(pos)) {
                    continue;
                }
                level.setBlock(pos, state, 3);
                remaining--;
                placedOrPresent++;
            }
        }
        return placedOrPresent;
    }

    static boolean isReservedPilePosition(BlockPos center, BlockPos pos) {
        return pos.equals(center.offset(0, 0, -1))
                || pos.equals(center.offset(1, 0, -1))
                || pos.equals(center.offset(0, 0, -2));
    }

    static DiscardHeapService.HeapCategory heapCategoryOfBlock(BlockState state) {
        for (DiscardHeapService.HeapCategory category : DiscardHeapService.HeapCategory.values()) {
            if (state.is(category.block)) {
                return category;
            }
        }
        return null;
    }

    public static java.util.Optional<String> aggregateCategoryOfBlock(BlockState state) {
        DiscardHeapService.HeapCategory category = heapCategoryOfBlock(state);
        return category == null
                ? java.util.Optional.empty()
                : java.util.Optional.of(category.name().toLowerCase(java.util.Locale.ROOT));
    }

    public static java.util.Optional<net.minecraft.world.level.block.Block> aggregateBlockForCategory(String category) {
        for (DiscardHeapService.HeapCategory heapCategory : DiscardHeapService.HeapCategory.values()) {
            if (heapCategory.name().equalsIgnoreCase(category)) {
                return java.util.Optional.of(heapCategory.block);
            }
        }
        return java.util.Optional.empty();
    }

    public static int aggregateBlockCount(int count) {
        if (count <= 0) {
            return 0;
        }
        if (count < 8) {
            return 1;
        }
        if (count < 32) {
            return 2;
        }
        if (count < 64) {
            return 3;
        }
        return 4;
    }

    static String quantityLabel(int count) {
        if (count >= 64) {
            return "大きな山";
        }
        if (count >= 32) {
            return "山";
        }
        if (count >= 8) {
            return "いくつか";
        }
        if (count > 0) {
            return "少し";
        }
        return "まだ浅い";
    }

    static void mergeSaturating(Map<String, Integer> statistics, String key, int amount) {
        long sum = (long) Math.max(0, statistics.getOrDefault(key, 0)) + (long) Math.max(0, amount);
        statistics.put(key, sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum);
    }

}
