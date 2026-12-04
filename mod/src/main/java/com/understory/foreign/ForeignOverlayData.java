package com.understory.foreign;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * H-06 案A2 スパイク：偽地形オーバーレイのデータ——位置ごとの偽ブロック状態と発見者集合。
 * サーバーの実世界は一切変更しない。発見者のクライアントにだけ偽ブロック更新を送り、
 * クライアント側のチャンク描画を上書きする（last-write-wins）。
 * スパイクでは単一のオーバーレイ領域のみ扱う。
 */
public class ForeignOverlayData extends SavedData {

    private final Map<BlockPos, BlockState> fakeBlocks = new HashMap<>();
    private final Set<UUID> discoverers = new HashSet<>();

    public static ForeignOverlayData create() {
        return new ForeignOverlayData();
    }

    public static ForeignOverlayData load(CompoundTag tag, HolderLookup.Provider registries) {
        ForeignOverlayData data = new ForeignOverlayData();
        ListTag blocks = tag.getList("fake_blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag e = blocks.getCompound(i);
            data.fakeBlocks.put(
                    BlockPos.of(e.getLong("pos")),
                    NbtUtils.readBlockState(registries.lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), e.getCompound("state")));
        }
        ListTag uuids = tag.getList("discoverers", Tag.TAG_INT_ARRAY);
        for (Tag t : uuids) {
            data.discoverers.add(NbtUtils.loadUUID(t));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag blocks = new ListTag();
        for (Map.Entry<BlockPos, BlockState> entry : fakeBlocks.entrySet()) {
            CompoundTag e = new CompoundTag();
            e.putLong("pos", entry.getKey().asLong());
            e.put("state", NbtUtils.writeBlockState(entry.getValue()));
            blocks.add(e);
        }
        tag.put("fake_blocks", blocks);
        ListTag uuids = new ListTag();
        for (UUID id : discoverers) {
            uuids.add(NbtUtils.createUUID(id));
        }
        tag.put("discoverers", uuids);
        return tag;
    }

    public void putFake(BlockPos pos, BlockState state) {
        fakeBlocks.put(pos.immutable(), state);
        setDirty();
    }

    public void clear() {
        fakeBlocks.clear();
        discoverers.clear();
        setDirty();
    }

    public void addDiscoverer(UUID id) {
        discoverers.add(id);
        setDirty();
    }

    public boolean isDiscoverer(UUID id) {
        return discoverers.contains(id);
    }

    public Map<BlockPos, BlockState> fakeBlocks() {
        return Map.copyOf(fakeBlocks);
    }

    public Set<UUID> discoverers() {
        return Set.copyOf(discoverers);
    }

    /** 指定チャンクに重なる偽ブロックがあるか */
    public boolean intersectsChunk(int chunkX, int chunkZ) {
        for (BlockPos pos : fakeBlocks.keySet()) {
            if ((pos.getX() >> 4) == chunkX && (pos.getZ() >> 4) == chunkZ) {
                return true;
            }
        }
        return false;
    }

    public static Factory<ForeignOverlayData> factory() {
        return new Factory<>(ForeignOverlayData::create, ForeignOverlayData::load);
    }
}
