package com.understory.sound;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.JukeboxSong;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** S2-05：docs/19 の正典音を登録する。仮のバニラ音へ寄せず、字幕と発火位置を一体で扱う。 */
public final class UnderstorySoundEvents {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(Registries.SOUND_EVENT, TheUnderstory.MODID);

    public static final ResourceLocation HARVEST_SONG_ID =
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "music_disc_harvest_song");
    public static final ResourceKey<JukeboxSong> HARVEST_SONG =
            ResourceKey.create(Registries.JUKEBOX_SONG, ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "harvest_song"));

    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_DISC_HARVEST_SONG = register("music_disc_harvest_song");

    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PAGE_TURN = register("ui.page.turn");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PAGE_OPEN = register("ui.page.open");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PAGE_CLOSE = register("ui.page.close");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_PAGE_BIND = register("ui.page.bind");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_NAMING_WRITE = register("ui.naming.write");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_NOTIFY_PICKUP = register("ui.notify.pickup");

    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_BIN_INSERT = register("world.bin.insert");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_BIN_LID = register("world.bin.lid");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_BIN_ARRIVE = register("world.bin.arrive");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_INVITE_POP = register("world.invite.pop");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_REFORGE_PICKUP = register("world.reforge.pickup");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_FOREIGN_NOISE = register("world.foreign.noise");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_FOREIGN_ECHO = register("world.foreign.echo");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_REMNANT_WARP = register("world.remnant.warp");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_MOON_PHASE = register("world.moon.phase");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_MOONROOT_OPEN = register("world.moonroot.open");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_MOONROOT_CLOSE = register("world.moonroot.close");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_BELL_KYOUKAI = register("world.bell.kyoukai");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_WHISTLE_FAR = register("world.whistle.far");
    public static final DeferredHolder<SoundEvent, SoundEvent> WORLD_PAPER_DRIFT = register("world.paper.drift");

    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_TRANSIT_CLOSE = register("event.transit.close");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_TRANSIT_BREAK = register("event.transit.break");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_TRANSIT_LAND = register("event.transit.land");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_TRANSIT_OPEN = register("event.transit.open");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_CURTAIN_FALL = register("event.curtain.fall");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_BELL_GREAT = register("event.bell.great");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_BELL_FINAL = register("event.bell.final");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_FORGE_FINAL = register("event.forge.final");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_RESCUE_RETURN = register("event.rescue.return");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_SILENCE_DOME = register("event.silence.dome");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_LETTER_PEEL = register("event.letter.peel");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_LETTER_FINAL = register("event.letter.final");
    // MUS-04：cue（拍子）——docs/19 §3.2.1。moon.cue_bridgeはChapter 1で使わない台帳語彙のため登録しない（Issue #641受入5）
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_MOON_CUE_OPEN = register("event.moon.cue_open");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_MOON_CUE_POSE = register("event.moon.cue_pose");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_WAVE_CUE_OPEN = register("event.wave.cue_open");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_WAVE_CUE_BRIDGE = register("event.wave.cue_bridge");
    public static final DeferredHolder<SoundEvent, SoundEvent> EVENT_WAVE_CUE_POSE = register("event.wave.cue_pose");

    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_WAVE_RASPY_BED = register("ambient.wave_raspy.bed");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_WAVE_HARBOR_BED = register("ambient.wave_harbor.bed");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_FOREST_MOON_BED = register("ambient.forest_moon.bed");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_BEAT_BED = register("ambient.beat.bed");
    public static final DeferredHolder<SoundEvent, SoundEvent> AMBIENT_FORGE_BED = register("ambient.forge.bed");

    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_NOMI_TALK = register("mob.nomi.talk");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_BEAST_GROWL = register("mob.beast.growl");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_WOLF_HOWL = register("mob.wolf.howl");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_SONGSTRESS_ATTACK = register("mob.songstress.attack");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_LETTERS_SWARM = register("mob.letters.swarm");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_SHIP_SAIL = register("mob.ship.sail");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_LETTER_STORM = register("mob.letter.storm");
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_MAILBAG_THROW = register("mob.mailbag.throw");

    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_AMB_00 = register("music.amb.00");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_THEME_01 = register("music.theme.01");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_THEME_02 = register("music.theme.02");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_VILLAGE = register("music.village");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_BOSS_01_INTRO = register("music.boss.01.intro");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_BOSS_01_LOOP = register("music.boss.01.loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_BOSS_01_OUTRO = register("music.boss.01.outro");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_BOSS_02_INTRO = register("music.boss.02.intro");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_BOSS_02_LOOP = register("music.boss.02.loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_BOSS_02_OUTRO = register("music.boss.02.outro");
    // MUS-05：reading BGM 6形式（docs/80 §12.3）——client-local overlayのloop。serverはtrack idだけを送る
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_READING_EHON = register("music.reading.ehon");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_READING_SHOKAN = register("music.reading.shokan");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_READING_GIKYOKU = register("music.reading.gikyoku");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_READING_NISSHI = register("music.reading.nisshi");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_READING_ARIA = register("music.reading.aria");
    public static final DeferredHolder<SoundEvent, SoundEvent> MUSIC_READING_SEKKEI = register("music.reading.sekkei");

    private static DeferredHolder<SoundEvent, SoundEvent> register(String path) {
        return SOUND_EVENTS.register(path, () -> SoundEvent.createVariableRangeEvent(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path)));
    }

    private UnderstorySoundEvents() {
    }
}
