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

    /**
     * placementIdの表示実体を重複させずに置く。既にあれば何もしない。
     * 戻り値は「表示実体がある/置いた」場合だけtrue。hidden residualはdeterministic UUIDで畳くが、
     * 配置IDを持たない独自実体のjoin取消しなどで置けなかった場合はfalseへする。
     */
    public static boolean spawnDisplayItem(ServerLevel level, String placementId, BlockPos pos, ItemStack stack) {
        PersistentEntityLifecycleService.SearchArea area = PersistentEntityLifecycleService.SearchArea.aroundBlock(pos, 4);
        // effect完走前のcrashで残ったdisplayは、再起動直後にはhidden entity sectionへ入りうる。
        // 一度きりの結末effectに限り、この小さい範囲だけは明示的にentity sectionを起こして読み切る。
        for (long chunkKey : area.chunkKeys()) {
            level.getChunk(net.minecraft.world.level.ChunkPos.getX(chunkKey),
                    net.minecraft.world.level.ChunkPos.getZ(chunkKey));
            level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkKey),
                    net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
        }
        PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> scan = PersistentEntityLifecycleService.scan(
                level,
                SalvageObjectEntity.class,
                area,
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        if (scan.hasMatches()) {
            return true;
        }
        SalvageObjectEntity object = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        object.setUUID(java.util.UUID.nameUUIDFromBytes(
                ("understory-display:" + placementId).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        object.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
        object.setPos(pos.getX() + 0.5D, pos.getY() + 0.2D, pos.getZ() + 0.5D);
        // placementId一意のdisplayへ deterministic UUIDを使う。crash前の1個がまだhiddenで、
        // scanが非同期loadへ間に合わなくても、後から読まれた同UUID側はpersistent managerが拒否する。
        // falseは実用上の重複登録拒否なら「既にある」としてよいが、join event取消しだけは失敗として返す。
        boolean added = level.addFreshEntity(object);
        return added || level.entityManager.isLoaded(object.getUUID());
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
