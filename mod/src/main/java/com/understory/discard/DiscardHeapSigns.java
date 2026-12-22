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



/** heapの看板と不在マーカー。DiscardHeapServiceからの責務分割（Issue #629）。 */
final class DiscardHeapSigns {
    private DiscardHeapSigns() {
    }

    static void updateMainSign(ServerLevel level, BlockPos center, String ownerName, Map<DiscardHeapService.HeapCategory, Integer> aggregate, int stage, boolean communal) {
        BlockPos signPos = center.offset(0, 0, -1);
        clearNaturalSignApproach(level, signPos.north());
        if (!level.getBlockState(signPos).is(Blocks.OAK_SIGN)) {
            if (!level.isEmptyBlock(signPos)) {
                return;
            }
            level.setBlock(signPos, approachFacingSignState(), 3);
        } else if (level.getBlockState(signPos).getValue(StandingSignBlock.ROTATION) != 8) {
            level.setBlock(signPos, level.getBlockState(signPos).setValue(StandingSignBlock.ROTATION, 8), 3);
        }
        DiscardHeapService.HeapCategory dominant = DiscardHeapService.HeapCategory.MISC;
        int dominantCount = 0;
        int total = 0;
        for (Map.Entry<DiscardHeapService.HeapCategory, Integer> entry : aggregate.entrySet()) {
            total += entry.getValue();
            if (entry.getValue() > dominantCount) {
                dominant = entry.getKey();
                dominantCount = entry.getValue();
            }
        }
        String stageLabel = communal ? "仮の区画" : stage >= 2 ? "増築の果て" : "定着した捨て場";
        writeSign(level, signPos, List.of(
                stageLabel,
                ownerName == null || ownerName.isEmpty() ? "名もない人" : ownerName,
                dominantCount > 0 ? dominant.label : "ガラクタの山",
                DiscardHeapAggregates.quantityLabel(total)));
    }

    static boolean materializeAbsenceMarker(ServerLevel level, BlockPos center, boolean hasActiveIndividualOrigin) {
        if (!hasActiveIndividualOrigin) {
            clearAbsenceMarker(level, center);
            return false;
        }
        BlockPos pedestal = center.offset(1, 0, -1);
        BlockState pedestalState = level.getBlockState(pedestal);
        BlockState topSlab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        if (level.isEmptyBlock(pedestal)) {
            level.setBlock(pedestal, topSlab, 3);
        } else if (pedestalState.is(Blocks.SMOOTH_STONE_SLAB)
                && pedestalState.getValue(SlabBlock.TYPE) != SlabType.TOP) {
            level.setBlock(pedestal, topSlab, 3);
        }
        BlockPos signPos = center.offset(1, 1, -1);
        if (!level.getBlockState(signPos).is(Blocks.OAK_SIGN)) {
            if (!level.isEmptyBlock(signPos)) {
                return false;
            }
            level.setBlock(signPos, approachFacingSignState(), 3);
        } else if (level.getBlockState(signPos).getValue(StandingSignBlock.ROTATION) != 8) {
            level.setBlock(signPos, level.getBlockState(signPos).setValue(StandingSignBlock.ROTATION, 8), 3);
        }
        writeSign(level, signPos, List.of(
                "名付き品は",
                "ここにいない",
                "",
                ""));
        return true;
    }

    static void clearAbsenceMarker(ServerLevel level, BlockPos center) {
        BlockPos signPos = center.offset(1, 1, -1);
        if (!(level.getBlockEntity(signPos) instanceof SignBlockEntity sign)) {
            return;
        }
        String first = sign.getFrontText().getMessage(0, false).getString();
        String second = sign.getFrontText().getMessage(1, false).getString();
        if (!"名付き品は".equals(first) || !"ここにいない".equals(second)) {
            return;
        }
        level.setBlock(signPos, Blocks.AIR.defaultBlockState(), 3);
        BlockPos pedestal = center.offset(1, 0, -1);
        BlockState pedestalState = level.getBlockState(pedestal);
        if (pedestalState.is(Blocks.SMOOTH_STONE_SLAB)
                && pedestalState.getValue(SlabBlock.TYPE) == SlabType.TOP) {
            level.setBlock(pedestal, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    static void clearNaturalSignApproach(ServerLevel level, BlockPos base) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos pos = base.above(dy);
            BlockState state = level.getBlockState(pos);
            if (DiscardHeapPlots.isNaturalTerrainAtFloor(state) || state.canBeReplaced()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    static BlockState approachFacingSignState() {
        return Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 8);
    }

    static void writeSign(ServerLevel level, BlockPos pos, List<String> lines) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        SignText text = sign.getFrontText();
        for (int i = 0; i < Math.min(4, lines.size()); i++) {
            text = text.setMessage(i, Component.literal(lines.get(i)));
        }
        sign.setText(text, true);
        sign.setChanged();
    }

}
