package com.understory.sound;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.JukeboxSong;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** S2-04：ジュークボックス互換レコードの最小音イベント。最終音源は演出Issueで差し替える。 */
public final class UnderstorySoundEvents {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(Registries.SOUND_EVENT, TheUnderstory.MODID);

    public static final ResourceLocation HARVEST_SONG_ID =
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "music_disc_harvest_song");
    public static final ResourceKey<JukeboxSong> HARVEST_SONG =
            ResourceKey.create(Registries.JUKEBOX_SONG, ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "harvest_song"));

    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_DISC_HARVEST_SONG =
            SOUND_EVENTS.register("music_disc_harvest_song", () -> SoundEvent.createVariableRangeEvent(HARVEST_SONG_ID));

    private UnderstorySoundEvents() {
    }
}
