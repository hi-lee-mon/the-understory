package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.village.LighthouseKeeperService;

/** C2-06：救出された灯台守を村の手紙屋へ移す。hidden entityはdeferredのまま完了にしない。 */
public class LighthouseKeeperMoveEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "lighthouse_keeper_move";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        if (!context.record().effectFlag(context.effect().id(), "moved")) {
            // 移転は一度きりの例外経路。船尾へ残ったhidden bodyを読み切るまで複製しない。
            for (long chunkKey : LighthouseKeeperService.lifecycleSearchArea().chunkKeys()) {
                context.level().getChunk(net.minecraft.world.level.ChunkPos.getX(chunkKey),
                        net.minecraft.world.level.ChunkPos.getZ(chunkKey));
                context.level().entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkKey),
                        net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
            }
        }
        boolean moved = LighthouseKeeperService.moveToVillage(context.level());
        if (moved) {
            context.record().setEffectFlag(context.effect().id(), "moved", true);
        }
        return moved;
    }
}
