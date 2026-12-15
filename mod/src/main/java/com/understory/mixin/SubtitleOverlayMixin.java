package com.understory.mixin;

import com.understory.config.UnderstoryConfig;
import net.minecraft.client.gui.components.SubtitleOverlay;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * docs/63 #1 字幕粒度——understoryのSoundEvent字幕だけを対象に、scopeに応じて表示を絞る。
 * バニラ字幕OFFは上書きしない（バニラ側で既に出ない）。meaningful_onlyは正典H-4どおり
 * 独自SE全件へ意味のある字幕名を付ける運用なので、現状は台帳登録名＝全件と一致する。
 * offではunderstoryの字幕をすべて隠す。
 */
@Mixin(SubtitleOverlay.class)
public abstract class SubtitleOverlayMixin {
    @Inject(method = "onPlaySound", at = @At("HEAD"), cancellable = true)
    private void understory$filterByScope(SoundInstance sound, WeighedSoundEvents eventSet, float range, CallbackInfo ci) {
        if (sound == null || sound.getLocation() == null) {
            return;
        }
        if (!"understory".equals(sound.getLocation().getNamespace())) {
            return;
        }
        if (UnderstoryConfig.subtitleNameScope() == UnderstoryConfig.SubtitleNameScope.OFF) {
            ci.cancel();
        }
    }
}
