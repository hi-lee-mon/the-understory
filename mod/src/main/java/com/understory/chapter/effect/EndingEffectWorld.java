package com.understory.chapter.effect;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * HG-0108d：effect handlerが共有する世界参照helper。
 * reef anchor解決・置換可能な場所へのみ置くブロック設置・重複しない表示実体spawnを集約する。
 */
public final class EndingEffectWorld {
    public static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    public static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");

    private EndingEffectWorld() {
    }

    public static Optional<BlockPos> driftAnchor(String name) {
        return anchor(DRIFT_BEACH, name);
    }

    public static Optional<BlockPos> moonAnchor(String name) {
        return anchor(MOON_FOREST, name);
    }

    public static Optional<BlockPos> anchor(ResourceLocation reefId, String name) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = reef.anchor(name);
        if (anchor == null) {
            return Optional.empty();
        }
        Position position = anchor.position();
        return Optional.of(new BlockPos(position.x(), position.y(), position.z()));
    }

    /** 既存ブロックを壊さず、空気か置換可能な場所へだけ置く。 */
    public static void placeIfReplaceable(ServerLevel level, BlockPos pos, BlockState state) {
        var current = level.getBlockState(pos);
        if (current.isAir() || current.canBeReplaced()) {
            level.setBlock(pos, state, 3);
        }
    }

    /** placementIdの表示実体を重複させずに置く。既にあれば何もしない。 */
    public static void spawnDisplayItem(ServerLevel level, String placementId, BlockPos pos, ItemStack stack) {
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        // 表示実体はeffect完走前のcrashでhidden sectionへ残りうる。visible scanだけでは読み落として
        // 再起動reconcileが同じdecorを複製するので、読めているhidden sectionまで畳み込み対象にする。
        boolean existing = PersistentEntityLifecycleService.scan(
                level,
                SalvageObjectEntity.class,
                PersistentEntityLifecycleService.SearchArea.aroundBlock(pos, 4),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved()).hasMatches();
        if (existing) {
            return;
        }
        SalvageObjectEntity object = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        object.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
        object.setPos(pos.getX() + 0.5D, pos.getY() + 0.2D, pos.getZ() + 0.5D);
        level.addFreshEntity(object);
    }

    public static List<ServerPlayer> playersInUnderstory(MinecraftServer server) {
        java.util.LinkedHashMap<UUID, ServerPlayer> players = new java.util.LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                players.put(player.getUUID(), player);
            }
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            for (ServerPlayer player : level.players()) {
                players.putIfAbsent(player.getUUID(), player);
            }
        }
        return List.copyOf(players.values());
    }
}
