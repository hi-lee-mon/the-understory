package com.understory.trashbin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

import java.util.Optional;
import java.util.UUID;

/** VS-02：プレイヤーがデカいゴミ箱への進入判定を通り、転移サービスへ委譲されたことを示す。 */
public class BinEntryEvent extends Event {
    private final ServerPlayer player;
    private final UUID binOwner;
    private final BlockPos binPos;
    private final Optional<Integer> mouthId;

    public BinEntryEvent(ServerPlayer player, UUID binOwner, BlockPos binPos, Optional<Integer> mouthId) {
        this.player = player;
        this.binOwner = binOwner;
        this.binPos = binPos.immutable();
        this.mouthId = mouthId;
    }

    public ServerPlayer player() {
        return player;
    }

    public UUID binOwner() {
        return binOwner;
    }

    public BlockPos binPos() {
        return binPos;
    }

    public Optional<Integer> mouthId() {
        return mouthId;
    }
}
