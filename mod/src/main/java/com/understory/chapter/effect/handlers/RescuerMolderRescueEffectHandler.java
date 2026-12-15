package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;

/**
 * resident molder救出連携effect。章クリアで素材の精の警戒を解く。
 * 位相遷移は冪等なので再実行しても同じ状態へ収束する。
 */
public class RescuerMolderRescueEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "rescuer_molder_rescue";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        com.understory.molder.ResidentMolderService.onChapterRescued(context.server());
        return true;
    }
}
