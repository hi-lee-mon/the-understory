package com.understory.client;

import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.SelectMusicEvent;

/**
 * S2-05/MUS-01：国次元ではバニラの自動楽曲を選択段階で抑え、docs/19の間欠楽曲だけを前景にする。
 * MUS-01で再生時キャンセルから選択段階の抑制へ置き換えた（docs/80 §9.4）——
 * 再生済み扱いによるバニラMusicManager内部状態への影響を避ける。次元外では妨げない。
 */
@OnlyIn(Dist.CLIENT)
public final class UnderstoryAudioClientHooks {
    private UnderstoryAudioClientHooks() {
    }

    public static void onSelectMusic(SelectMusicEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        // cancelだけでは「最後にsetされたmusic」（=vanilla選択）が採用される。
        // nullをsetすると再生中の曲も止まる——国次元ではvanilla楽曲を選ばせない
        event.setMusic(null);
    }
}
