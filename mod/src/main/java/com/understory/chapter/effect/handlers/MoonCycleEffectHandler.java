package com.understory.chapter.effect.handlers;

import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.encounter.MoonWolfService;
import com.understory.moonlight.MoonlightCycleData;

/**
 * 月齢effect。modeに応じて月の周期を満月/新月の結末状態へ置く。
 * 周期dataはsetterが冪等なので、再実行しても同じ状態へ収束する。
 */
public class MoonCycleEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "moon_cycle";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        MoonlightCycleData cycle = MoonWolfService.cycleData(context.server());
        String mode = context.configString("mode", "");
        if ("restore_waxing".equals(mode)) {
            cycle.resumeForFullMoonEnding();
        } else if ("accept_waning".equals(mode)) {
            cycle.acceptNewMoonEnding();
        } else {
            // 未知modeはschema lintで止まるが、runtimeでも完了扱いせず残す。
            return false;
        }
        return true;
    }
}
