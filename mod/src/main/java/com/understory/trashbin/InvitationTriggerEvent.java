package com.understory.trashbin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.Event;

/**
 * VS-15：招待状ゲートの発火通知。
 * 返礼アイテムの生成・付与は VS-02 がこのイベントを購読して行う。
 */
public class InvitationTriggerEvent extends Event {
    public enum Type {
        PRIMARY_ORIGIN_OBJECT,
        FALLBACK_ACCUMULATED_COUNT
    }

    private final ServerPlayer player;
    private final Type type;
    private final BlockEntity sourceBin;

    public InvitationTriggerEvent(ServerPlayer player, Type type, BlockEntity sourceBin) {
        this.player = player;
        this.type = type;
        this.sourceBin = sourceBin;
    }

    public ServerPlayer player() {
        return player;
    }

    public Type type() {
        return type;
    }

    /** 発火の起点になった箱。返礼をどの所有者の箱へ届けるかの判断は VS-02 側で行う。 */
    public BlockEntity sourceBin() {
        return sourceBin;
    }
}
