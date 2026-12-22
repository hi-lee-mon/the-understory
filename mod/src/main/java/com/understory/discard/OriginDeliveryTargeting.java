package com.understory.discard;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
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
import com.understory.worldgen.UnderstoryLevelStems;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;



/** 配達先の計算——destination/affinity/anchorの純粋な決定層。OriginDeliveryServiceからの責務分割（Issue #621）。 */
final class OriginDeliveryTargeting {
    private OriginDeliveryTargeting() {
    }

    public static String destinationFor(ItemStack stack, boolean invitationBait) {
        if (invitationBait) {
            return OriginDeliveryService.DESTINATION_STAGNATION;
        }
        return isMoonForestAffinity(stack) ? OriginDeliveryService.DESTINATION_ORCHARD : OriginDeliveryService.DESTINATION_PATH_CORNER;
    }

    public static boolean isMoonForestAffinity(ItemStack stack) {
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().toLowerCase(java.util.Locale.ROOT);
        return stack.is(ItemTags.SAPLINGS)
                || stack.is(ItemTags.FLOWERS)
                || stack.is(ItemTags.LEAVES)
                || stack.getItem() instanceof HoeItem
                || stack.is(Items.WHEAT_SEEDS)
                || stack.is(Items.BEETROOT_SEEDS)
                || stack.is(Items.MELON_SEEDS)
                || stack.is(Items.PUMPKIN_SEEDS)
                || stack.is(Items.TORCHFLOWER_SEEDS)
                || stack.is(Items.PITCHER_POD)
                || id.contains("moon")
                || id.contains("seed")
                || id.contains("sapling")
                || id.contains("flower")
                || id.contains("leaves")
                || id.contains("crop")
                || id.contains("plant")
                || id.contains("vine")
                || id.contains("kelp")
                || id.contains("cactus")
                || id.contains("sugar_cane");
    }

    static boolean isKnownDestination(String destination) {
        return OriginDeliveryService.DESTINATION_ORCHARD.equals(destination)
                || OriginDeliveryService.DESTINATION_PATH_CORNER.equals(destination)
                || OriginDeliveryService.DESTINATION_STAGNATION.equals(destination)
                || ChapterAffinityService.isAffinityDestination(destination);
    }

    static OriginDeliveryService.TargetColumn targetColumn(OriginDeliveryData.DeliveryRecord record) {
        if (record.hasPosition) {
            BlockPos pos = BlockPos.of(record.position);
            return new OriginDeliveryService.TargetColumn(pos.getX(), pos.getZ());
        }
        Optional<ChapterAffinityService.DecodedDestination> affinity = ChapterAffinityService.decode(record.destination);
        Position base = affinity.map(value -> affinityAnchorPosition(value)).orElseGet(() -> anchorPosition(record.destination));
        if (affinity.isPresent()) {
            return new OriginDeliveryService.TargetColumn(base.x(), base.z());
        }
        int index = Math.max(0, record.sequence - 1);
        if (OriginDeliveryService.DESTINATION_ORCHARD.equals(record.destination)) {
            double angle = index * 2.399963D;
            double radius = 2.0D + (index % 5);
            return new OriginDeliveryService.TargetColumn(
                    base.x() + (int) Math.round(Math.cos(angle) * radius),
                    base.z() + (int) Math.round(Math.sin(angle) * radius));
        }
        if (OriginDeliveryService.DESTINATION_STAGNATION.equals(record.destination)) {
            double angle = index * 2.399963D;
            double radius = 1.0D + (index % 3);
            return new OriginDeliveryService.TargetColumn(
                    base.x() + (int) Math.round(Math.cos(angle) * radius),
                    base.z() + (int) Math.round(Math.sin(angle) * radius));
        }
        int side = index % 4;
        int distance = 2 + (index % 5);
        return switch (side) {
            case 0 -> new OriginDeliveryService.TargetColumn(base.x() + distance, base.z() + 1);
            case 1 -> new OriginDeliveryService.TargetColumn(base.x() - 1, base.z() + distance);
            case 2 -> new OriginDeliveryService.TargetColumn(base.x() + 1, base.z() - distance);
            default -> new OriginDeliveryService.TargetColumn(base.x() - distance, base.z() - 1);
        };
    }

    static BlockPos targetPosition(ServerLevel level, OriginDeliveryData.DeliveryRecord record) {
        Optional<ChapterAffinityService.DecodedDestination> affinity = ChapterAffinityService.decode(record.destination);
        if (affinity.isPresent()) {
            if (record.hasPosition) {
                return BlockPos.of(record.position);
            }
            return affinityTargetPosition(level, affinity.orElseThrow(), record);
        }
        OriginDeliveryService.TargetColumn column = targetColumn(record);
        level.getChunkSource().getChunk(column.x() >> 4, column.z() >> 4, true);
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.x(), column.z());
        // 果樹園の幹・囲い・骨格床の上を地表と誤認しない。由来物は章の地面へ落ちるのが正しく、
        // 構造物の上へ乗ると探索時に届かない宝物に見える。
        while (surfaceY > level.getMinBuildHeight() + 1) {
            BlockPos supportPos = new BlockPos(column.x(), surfaceY - 1, column.z());
            var support = level.getBlockState(supportPos);
            if (!isArtificialSupport(support)) {
                break;
            }
            surfaceY--;
        }
        return new BlockPos(column.x(), Math.max(level.getMinBuildHeight() + 1, surfaceY), column.z());
    }

    static boolean isDeliverySuppressed(
            MinecraftServer server,
            OriginDeliveryData.DeliveryRecord record,
            ChapterAffinityService.DecodedDestination decoded) {
        Position probe;
        if (record.hasPosition) {
            BlockPos pos = BlockPos.of(record.position);
            probe = new Position(pos.getX(), pos.getY(), pos.getZ());
        } else {
            probe = affinityAnchorPosition(decoded);
        }
        return com.understory.chapter.ChapterGateService.isContentSuppressed(server, decoded.destinationId(), probe);
    }

    static Position affinityAnchorPosition(ChapterAffinityService.DecodedDestination decoded) {
        ResourceLocation reefId = ResourceLocation.tryParse(decoded.destination().reef());
        ReefLayoutDefinition reef = reefId == null ? null : UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            throw new IllegalStateException("章アフィニティ配達先の環礁配置表がありません: " + decoded.destination().reef());
        }
        LayoutAnchor anchor = reef.anchor(decoded.slot().anchor());
        if (anchor == null) {
            throw new IllegalStateException("章アフィニティ配達先のアンカーがありません: " + decoded.slot().anchor());
        }
        return anchor.position();
    }

    static BlockPos affinityTargetPosition(
            ServerLevel level,
            ChapterAffinityService.DecodedDestination decoded,
            OriginDeliveryData.DeliveryRecord record) {
        Position anchor = affinityAnchorPosition(decoded);
        int radius = 7;
        for (int range = 0; range <= radius; range++) {
            for (int dx = -range; dx <= range; dx++) {
                for (int dz = -range; dz <= range; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != range) {
                        continue;
                    }
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos candidate = new BlockPos(anchor.x() + dx, anchor.y() + dy, anchor.z() + dz);
                        if (isAffinityPositionFree(level, candidate)) {
                            return candidate;
                        }
                    }
                    for (int dy = 1; dy <= 2; dy++) {
                        BlockPos candidate = new BlockPos(anchor.x() + dx, anchor.y() - dy, anchor.z() + dz);
                        if (isAffinityPositionFree(level, candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("章アフィニティ配達slotに空きがありません: " + decoded.destinationId() + "/" + decoded.slot().id());
    }

    static boolean isAffinityPositionFree(ServerLevel level, BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            return false;
        }
        if (!level.isEmptyBlock(pos) && !level.getBlockState(pos).canBeReplaced()) {
            return false;
        }
        return level.getEntitiesOfClass(SalvageObjectEntity.class, new AABB(pos).inflate(0.35D, 0.35D, 0.35D)).isEmpty();
    }

    static boolean isArtificialSupport(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(net.minecraft.world.level.block.Blocks.OAK_LOG)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_LOG)
                || state.is(net.minecraft.world.level.block.Blocks.OAK_PLANKS)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS)
                || state.is(net.minecraft.world.level.block.Blocks.OAK_FENCE)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_FENCE)
                || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICK_WALL)
                || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICK_SLAB)
                || state.is(net.minecraft.world.level.block.Blocks.SPRUCE_SLAB)
                || state.is(net.minecraft.world.level.block.Blocks.STONE_BRICKS)
                || state.is(net.minecraft.world.level.block.Blocks.CHISELED_STONE_BRICKS)
                || state.is(net.minecraft.world.level.block.Blocks.CHEST)
                || state.is(net.minecraft.world.level.block.Blocks.BARREL);
    }

    static Position anchorPosition(String destination) {
        ResourceLocation reefId = OriginDeliveryService.DESTINATION_STAGNATION.equals(destination) ? OriginDeliveryService.DRIFT_BEACH : OriginDeliveryService.MOON_FOREST;
        String anchorName = OriginDeliveryService.DESTINATION_ORCHARD.equals(destination)
                ? "unwritten_orchard"
                : OriginDeliveryService.DESTINATION_STAGNATION.equals(destination)
                        ? "stagnant_hollow"
                        : "approach_path";
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            throw new IllegalStateException("由来物配達先の環礁配置表がありません: " + reefId);
        }
        LayoutAnchor anchor = reef.anchor(anchorName);
        if (anchor == null) {
            throw new IllegalStateException("由来物配達先のアンカーがありません: " + anchorName);
        }
        return anchor.position();
    }

}
