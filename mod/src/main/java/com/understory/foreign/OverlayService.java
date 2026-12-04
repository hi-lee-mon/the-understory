package com.understory.foreign;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * H-06 案A2 スパイク：偽ブロックオーバーレイの送信制御。
 * チャンク送信の後に発見者へだけ偽ブロック更新を送り、クライアント描画を上書きする。
 * 非発見者には一切送らない——受信側は完全にバニラのまま（非漏洩は構造で担保）。
 *
 * 再送タイミング：ChunkWatchEvent.Watch は「チャンクが送信キューに入った」通知——
 * チャンク本体の後に届くよう、次 tick に遅延して送る（last-write-wins）。
 * スパイクの簡略化：実ブロック更新追従・採掘/設置インタラクションの抑制は未実装——
 * クライアント実機で副作用を観測してから本実装の設計に反映する（T-U2-03b）。
 */
public final class OverlayService {

    /** 遅延送信タスク——(playerUuid, chunkX, chunkZ, remainingDelayTicks) */
    private static final List<PendingOverlay> pending = new ArrayList<>();

    private record PendingOverlay(java.util.UUID playerId, int chunkX, int chunkZ, int delay) {
    }

    private OverlayService() {
    }

    /** チャンク監視開始の通知——発見者かつオーバーレイ重複チャンクなら次 tick に送信予約 */
    public static void onChunkWatch(ChunkWatchEvent.Watch event) {
        ServerPlayer player = event.getPlayer();
        ForeignOverlayData data = data(player.getServer());
        ChunkPos pos = event.getPos();
        if (data.isDiscoverer(player.getUUID()) && data.intersectsChunk(pos.x, pos.z)) {
            synchronized (pending) {
                pending.add(new PendingOverlay(player.getUUID(), pos.x, pos.z, 2));
            }
        }
    }

    /** サーバー tick ごとに遅延送信を消化——ServerTickEvent.Post から呼ぶ */
    public static void onServerTick(MinecraftServer server) {
        List<PendingOverlay> due = new ArrayList<>();
        synchronized (pending) {
            for (int i = pending.size() - 1; i >= 0; i--) {
                PendingOverlay p = pending.get(i);
                if (p.delay <= 1) {
                    due.add(p);
                    pending.remove(i);
                } else {
                    pending.set(i, new PendingOverlay(p.playerId, p.chunkX, p.chunkZ, p.delay - 1));
                }
            }
        }
        for (PendingOverlay p : due) {
            ServerPlayer player = server.getPlayerList().getPlayer(p.playerId);
            if (player != null) {
                sendOverlay(player, data(server));
            }
        }
    }

    /** 発見者のクライアントへ偽ブロック更新を送信——即時版（コマンド等から直接呼ぶ用） */
    public static void sendOverlay(ServerPlayer player, ForeignOverlayData data) {
        for (Map.Entry<BlockPos, BlockState> entry : data.fakeBlocks().entrySet()) {
            player.connection.send(new ClientboundBlockUpdatePacket(entry.getKey(), entry.getValue()));
        }
    }

    public static ForeignOverlayData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(ForeignOverlayData.factory(), "understory_foreign_overlay");
    }
}
