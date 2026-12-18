package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.letter.UnreadHarborFogService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** C2-06：結末確定後、港の共有霧をすべて晴らし、滞留する読まれなかった文字mobを畳む。 */
public class UnreadHarborFogClearEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "unread_harbor_fog_clear";
    private static final AABB HARBOR_BOX = new AABB(330.0D, 45.0D, -310.0D, 610.0D, 135.0D, -60.0D);

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        ServerLevel level = context.level();
        UnreadHarborFogService.clearAll(context.server());
        for (UnreadCharacterEntity entity : level.getEntitiesOfClass(UnreadCharacterEntity.class, HARBOR_BOX,
                entity -> !entity.isRemoved())) {
            entity.discard();
        }
        context.record().setEffectFlag(context.effect().id(), "fog_cleared", true);
        return true;
    }
}
