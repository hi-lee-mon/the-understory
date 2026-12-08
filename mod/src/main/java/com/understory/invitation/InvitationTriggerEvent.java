package com.understory.invitation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * VS-15：招待状ゲートの発火通知。
 * VS-02 はこのイベントを受けて返礼（デカいゴミ箱のレシピ＋ノミの手紙）を L1 ゴミ箱へ届ける。
 * VS-15 では発火判定と通知だけを行い、返礼内容の判断は持たない。
 */
public class InvitationTriggerEvent extends Event {
    public enum Reason {
        FIRST_ORIGIN_DISCARD,
        GARBAGE_THRESHOLD_FALLBACK
    }

    private final ServerPlayer player;
    private final BlockPos binPos;
    @Nullable
    private final UUID binOwnerUuid;
    private final Reason reason;

    public InvitationTriggerEvent(ServerPlayer player, BlockPos binPos, @Nullable UUID binOwnerUuid, Reason reason) {
        this.player = player;
        this.binPos = binPos.immutable();
        this.binOwnerUuid = binOwnerUuid;
        this.reason = reason;
    }

    public ServerPlayer player() {
        return player;
    }

    public BlockPos binPos() {
        return binPos;
    }

    /** 箱の設置者。投入者と異なり得るため、VS-02 が返礼の届け先を判断する材料にする。 */
    @Nullable
    public UUID binOwnerUuid() {
        return binOwnerUuid;
    }

    public Reason reason() {
        return reason;
    }
}
