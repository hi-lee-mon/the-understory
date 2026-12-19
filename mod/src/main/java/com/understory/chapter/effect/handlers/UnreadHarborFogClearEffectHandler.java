package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.content.ContentDefinitions;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.letter.UnreadHarborFogService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** C2-06：結末確定後、港の共有霧をすべて晴らし、滞留する読まれなかった文字mobを畳む。 */
public class UnreadHarborFogClearEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "unread_harbor_fog_clear";
    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        ServerLevel level = context.level();
        ContentDefinitions.ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null) {
            return false;
        }
        UnreadHarborFogService.clearAll(context.server());
        ContentDefinitions.ChapterFogRulesDefinition.FogRect active = rule.activeRegion();
        AABB harborBox = new AABB(
                active.x() - 8.0D, 45.0D, active.z() - 8.0D,
                active.x() + active.width() + 8.0D, 135.0D, active.z() + active.length() + 8.0D);
        for (UnreadCharacterEntity entity : level.getEntitiesOfClass(UnreadCharacterEntity.class, harborBox,
                entity -> !entity.isRemoved())) {
            entity.discard();
        }
        context.record().setEffectFlag(context.effect().id(), "fog_cleared", true);
        return true;
    }
}
