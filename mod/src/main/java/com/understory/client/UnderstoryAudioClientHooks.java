package com.understory.client;

import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

/** S2-05：国次元ではバニラの自動楽曲を抑え、docs/19 の間欠楽曲だけを前景にする。 */
@OnlyIn(Dist.CLIENT)
public final class UnderstoryAudioClientHooks {
    private UnderstoryAudioClientHooks() {
    }

    public static void onPlaySound(PlaySoundEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || !minecraft.level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        net.minecraft.resources.ResourceLocation location = event.getOriginalSound().getLocation();
        if ("minecraft".equals(location.getNamespace()) && location.getPath().startsWith("music.")) {
            event.setSound(null);
        }
    }
}
