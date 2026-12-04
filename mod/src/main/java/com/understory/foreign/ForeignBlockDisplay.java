package com.understory.foreign;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * H-06 スパイク 案B：異物の1ブロック相当——発見者にのみ送信される BlockDisplay。
 *
 * 機構：バニラ ChunkMap.TrackedEntity.updatePlayer は追跡判定に Entity#broadcastToPlayer を使う。
 * これを「発見者集合に含まれるか」で返すと、非発見者のクライアントにはスポーンパケット自体が送られない
 * ——見えない・当たらない・音もしない（正典「他者に視認されず干渉しない」docs/32 §4.1）。
 * BlockDisplay は当たり判定を持たないため、非発見者への物理干渉も構造的に 0。
 * 描画はバニラ BlockDisplayRenderer をそのまま使う（クライアント側の独自描画コード不要）。
 *
 * 発見者集合は個別層の状態レコード（12-U1-Q3）——スパイクではエンティティ NBT に保持し永続化を確認する。
 */
public class ForeignBlockDisplay extends Display.BlockDisplay {
    private final Set<UUID> discoverers = new HashSet<>();

    public ForeignBlockDisplay(EntityType<? extends ForeignBlockDisplay> type, Level level) {
        super(type, level);
    }

    /** 表示するブロック状態を設定（バニラの private setter を NBT 経路で呼ぶ） */
    public void setDisplayedState(BlockState state) {
        CompoundTag tag = new CompoundTag();
        tag.put("block_state", NbtUtils.writeBlockState(state));
        super.readAdditionalSaveData(tag);
    }

    public void addDiscoverer(UUID player) {
        discoverers.add(player);
    }

    public boolean isDiscoverer(UUID player) {
        return discoverers.contains(player);
    }

    public Set<UUID> discoverers() {
        return Set.copyOf(discoverers);
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return discoverers.contains(player.getUUID());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        discoverers.clear();
        ListTag list = tag.getList("understory_discoverers", Tag.TAG_INT_ARRAY);
        for (Tag t : list) {
            discoverers.add(NbtUtils.loadUUID(t));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        ListTag list = new ListTag();
        for (UUID id : discoverers) {
            list.add(NbtUtils.createUUID(id));
        }
        tag.put("understory_discoverers", list);
    }
}
