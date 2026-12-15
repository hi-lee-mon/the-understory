package com.understory.measurement;

import java.util.Map;
import java.util.Set;

/** docs/41の正典計測event名。HG-0107aではwriterが未実装event名へ typo を紛れ込ませないことを保証する。 */
public final class MeasurementEvents {
    public static final String SESSION_META = "session.meta";
    public static final String SESSION_START = "session.start";
    public static final String CHAPTER_CLEAR = "chapter.clear";
    public static final String SESSION_END = "session.end";
    public static final String PLAYER_QUIT = "player.quit";
    public static final String OBSERVER_INTERVENTION = "observer.intervention";
    public static final String SURVEY_POINT = "survey.point";
    public static final String TRANSIT_ENTER = "transit.enter";
    public static final String TRANSIT_EXIT = "transit.exit";
    public static final String RESPAWN_POINT = "respawn.point";
    public static final String PLAYER_DEATH = "player.death";
    public static final String INVITE_FIRED = "invite.fired";
    public static final String NAVIGATION_LOST_START = "navigation.lost.start";
    public static final String NAVIGATION_LOST_RECOVER = "navigation.lost.recover";
    public static final String NAVIGATION_LOST_FINAL_STAGE = "navigation.lost.final_stage";
    public static final String MOMENT_FIRED = "moment.fired";
    public static final String DISCARD_GENERATED = "discard.generated";
    public static final String DISCARD_FIRST_VIEW = "discard.first_view";
    public static final String INSPECT_LORE = "inspect.lore";
    public static final String FOREIGN_DISCOVERED = "foreign.discovered";
    public static final String ITEM_PICKUP = "item.pickup";
    public static final String DISCARD_REPICK = "discard.repick";
    public static final String CHOICE_SMALL = "choice.small";
    public static final String UI_BIND_OPEN = "ui.bind.open";
    public static final String UI_BIND_CLOSE = "ui.bind.close";
    public static final String CHOICE_ENDING = "choice.ending";
    public static final String BOSS_FIGHT_START = "boss.fight.start";
    public static final String BOSS_FIGHT_END = "boss.fight.end";
    public static final String BOSS_TELEGRAPH_SHOWN = "boss.telegraph.shown";
    public static final String BOSS_WINDOW_OPEN = "boss.window.open";
    public static final String BOSS_WINDOW_CLOSE = "boss.window.close";
    public static final String ATTACK_IN_WINDOW = "attack.in_window";
    public static final String SE_FIRED = "se.fired";
    public static final String SE_SERVER_FIRED = "se.server_fired";
    public static final String SEQUENCE_STEP = "sequence.step";
    public static final String CONFIG_STATE = "config.state";
    public static final String PERF_MSPT = "perf.mspt";
    public static final String PERF_GEN = "perf.gen";
    public static final String MULTI_PLAYER_JOIN = "multi.player.join";
    public static final String MULTI_PLAYER_LEAVE = "multi.player.leave";
    public static final String MULTI_EVENT_SYNC = "multi.event.sync";
    public static final String ENDING_FIRST_BIND = "ending.first_bind";
    public static final String MOLDER_VALUE = "molder.value";
    public static final String IDLE_TICK = "idle.tick";
    public static final String SESSION_LOGIN = "session.login";
    public static final String SESSION_LOGOUT = "session.logout";
    public static final String ISLE_VISIT = "isle.visit";
    public static final String MOLDER_EFFECT = "molder.effect";
    public static final String ITEM_DECAY = "item.decay";

    private static final Set<String> EVENTS = Set.of(
            SESSION_META, SESSION_START, CHAPTER_CLEAR, SESSION_END, PLAYER_QUIT, OBSERVER_INTERVENTION, SURVEY_POINT,
            TRANSIT_ENTER, TRANSIT_EXIT, RESPAWN_POINT, PLAYER_DEATH, INVITE_FIRED,
            NAVIGATION_LOST_START, NAVIGATION_LOST_RECOVER, NAVIGATION_LOST_FINAL_STAGE,
            MOMENT_FIRED, DISCARD_GENERATED, DISCARD_FIRST_VIEW, INSPECT_LORE, FOREIGN_DISCOVERED, ITEM_PICKUP,
            DISCARD_REPICK, CHOICE_SMALL, UI_BIND_OPEN, UI_BIND_CLOSE, CHOICE_ENDING,
            BOSS_FIGHT_START, BOSS_FIGHT_END, BOSS_TELEGRAPH_SHOWN, BOSS_WINDOW_OPEN, BOSS_WINDOW_CLOSE, ATTACK_IN_WINDOW,
            SE_FIRED, SE_SERVER_FIRED, SEQUENCE_STEP, CONFIG_STATE, PERF_MSPT, PERF_GEN,
            MULTI_PLAYER_JOIN, MULTI_PLAYER_LEAVE, MULTI_EVENT_SYNC, ENDING_FIRST_BIND,
            MOLDER_VALUE, IDLE_TICK, SESSION_LOGIN, SESSION_LOGOUT, ISLE_VISIT, MOLDER_EFFECT, ITEM_DECAY);

    private static final Map<String, String> SOURCES = Map.ofEntries(
            Map.entry(SESSION_META, "server"), Map.entry(SESSION_START, "server"), Map.entry(CHAPTER_CLEAR, "server"),
            Map.entry(SESSION_END, "server"), Map.entry(PLAYER_QUIT, "observer"), Map.entry(OBSERVER_INTERVENTION, "observer"),
            Map.entry(SURVEY_POINT, "observer"), Map.entry(TRANSIT_ENTER, "server"), Map.entry(TRANSIT_EXIT, "server"),
            Map.entry(RESPAWN_POINT, "server"), Map.entry(PLAYER_DEATH, "server"), Map.entry(INVITE_FIRED, "server"),
            Map.entry(NAVIGATION_LOST_START, "server"), Map.entry(NAVIGATION_LOST_RECOVER, "server"),
            Map.entry(NAVIGATION_LOST_FINAL_STAGE, "server"), Map.entry(MOMENT_FIRED, "server"),
            Map.entry(DISCARD_GENERATED, "server"), Map.entry(DISCARD_FIRST_VIEW, "server"),
            Map.entry(INSPECT_LORE, "hybrid"), Map.entry(FOREIGN_DISCOVERED, "server"), Map.entry(ITEM_PICKUP, "server"),
            Map.entry(DISCARD_REPICK, "server"), Map.entry(CHOICE_SMALL, "server"), Map.entry(UI_BIND_OPEN, "server"),
            Map.entry(UI_BIND_CLOSE, "client"), Map.entry(CHOICE_ENDING, "server"), Map.entry(BOSS_FIGHT_START, "server"),
            Map.entry(BOSS_FIGHT_END, "server"), Map.entry(BOSS_TELEGRAPH_SHOWN, "hybrid"),
            Map.entry(BOSS_WINDOW_OPEN, "server"), Map.entry(BOSS_WINDOW_CLOSE, "server"),
            Map.entry(ATTACK_IN_WINDOW, "server"), Map.entry(SE_FIRED, "client"), Map.entry(SE_SERVER_FIRED, "server"),
            Map.entry(SEQUENCE_STEP, "server"),
            Map.entry(CONFIG_STATE, "hybrid"), Map.entry(PERF_MSPT, "server"), Map.entry(PERF_GEN, "server"),
            Map.entry(MULTI_PLAYER_JOIN, "server"), Map.entry(MULTI_PLAYER_LEAVE, "server"),
            Map.entry(MULTI_EVENT_SYNC, "hybrid"), Map.entry(ENDING_FIRST_BIND, "server"),
            Map.entry(MOLDER_VALUE, "server"), Map.entry(IDLE_TICK, "server"), Map.entry(SESSION_LOGIN, "server"),
            Map.entry(SESSION_LOGOUT, "server"), Map.entry(ISLE_VISIT, "server"), Map.entry(MOLDER_EFFECT, "server"),
            Map.entry(ITEM_DECAY, "server"));

    private MeasurementEvents() {
    }

    public static boolean isKnown(String event) {
        return EVENTS.contains(event);
    }

    public static String source(String event) {
        return SOURCES.getOrDefault(event, "server");
    }

    public static int catalogSize() {
        return EVENTS.size();
    }
}
