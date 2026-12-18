package com.understory.content;

import java.util.Set;

/**
 * HG-0108a：静的contentが参照する機構の実行側registry。
 * structure kind/NPC role/rescuer behaviorは現行実装でactive。
 * gameplay adapter/ending effectはHG-0108c/dで登録実装へ移すため、ここでは契約上の器だけを置く。
 */
public final class ContentRegistries {
    public static final Set<String> STRUCTURE_KINDS = Set.of(
            "common_bin_shelter", "common_discard_site", "archive", "newspaper_office",
            "bulletin_board", "listening_place", "edge_resident_home", "visitor_lodging", "letter_office",
            "training_hall", "training_ground", "naming_stand",
            "moon_letter_entrance", "moon_approach_path", "moon_orchard", "moon_view_hut",
            "moon_twice_storage", "moon_predecessor_camp", "moon_reading_hill_stone", "moon_arena_pedestal",
            "moon_islet_shrine", "moon_shallows_marker", "moon_forest_shallows_driftage",
            "moon_density_main", "moon_density_orchard_edge", "moon_density_shortcut",
            "moon_density_detour", "moon_density_hill",
            "harbor_fog_gate", "harbor_cargo_mountain", "harbor_sorting_office", "harbor_town",
            "harbor_keeper_house", "harbor_keeper_stairs", "harbor_lighthouse", "harbor_ship_bow", "harbor_ship_mid",
            "harbor_ship_stern", "harbor_ship_mast", "harbor_warehouse");

    public static final Set<String> NPC_ROLES = Set.of(
            "village_elder", "scrap_child", "moon_viewing_elder", "edge_resident_visitor", "nameless_resident",
            "edge_dump_keeper", "lighthouse_keeper", "reef_resident_flee", "reef_resident_watch", "reef_resident_pick");

    public static final Set<String> RESCUER_BEHAVIORS = Set.of("move_to_village");

    /** HG-0108d/C2-05：第1章adapter・第2章boss adapterと結末effect typeをactive化。test effectはgで注入するまで登録しない。 */
    public static final Set<String> GAMEPLAY_ADAPTERS = Set.of("moon_wolf_chapter01", "unread_ship_chapter02");
    public static final Set<String> ENDING_EFFECT_TYPES = Set.of(
            "moon_cycle", "farm_structure", "choice_world_difference", "rescuer_move",
            "move_letters", "village_report", "epilogue_visual", "rescuer_molder_rescue",
            "unread_harbor_fog_clear", "unread_harbor_world_difference", "lighthouse_keeper_move", "letter_office_open");

    private ContentRegistries() {
    }
}
