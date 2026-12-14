package com.understory.content;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * HG-0105cの本番配置ID migration。旧prefixだけを落とすdeterministic renameの固定表。
 * test/vs16・test/vs35や動的IDは対象にしない。配置定義のlookup aliasには使わず、
 * 永続データと既存entity/item/NBTのdecodeだけに使う。
 */
public final class PlacementIdMigration {
    // work/schema/placement_legacy_ids.txt と同じ137件。lintが両者の一致を確認する。
    private static final String MAPPING_TEXT = """
        understory:s206_village_archive_note understory:chapter01/village/archive_note
        understory:s206_village_forge_note understory:chapter01/village/forge_note
        understory:s206_village_listening_note understory:chapter01/village/listening_note
        understory:s206_village_naming_note understory:chapter01/village/naming_note
        understory:s206_village_newspaper_note understory:chapter01/village/newspaper_note
        understory:vs20_improvised_driftwood_club understory:chapter01/drift_beach/improvised_driftwood_club
        understory:vs20_improvised_mold_blade_shard understory:chapter01/drift_beach/improvised_mold_blade_shard
        understory:vs20_improvised_worn_farm_tool understory:chapter01/drift_beach/improvised_worn_farm_tool
        understory:vs20_molder_material_1 understory:chapter01/drift_beach/molder_material_1
        understory:vs20_molder_material_2 understory:chapter01/drift_beach/molder_material_2
        understory:vs20_molder_material_3 understory:chapter01/drift_beach/molder_material_3
        understory:vs20_molder_material_4 understory:chapter01/drift_beach/molder_material_4
        understory:vs20_molder_material_5 understory:chapter01/drift_beach/molder_material_5
        understory:vs20_molder_material_6 understory:chapter01/drift_beach/molder_material_6
        understory:vs20_tx00_cip01_rune_fragment understory:chapter01/drift_beach/tx00_cip01_rune_fragment
        understory:vs20_tx00_f01_moon_picture understory:chapter01/drift_beach/tx00_f01_moon_picture
        understory:vs20_tx00_f02_unaddressed_letter understory:chapter01/drift_beach/tx00_f02_unaddressed_letter
        understory:vs20_tx00_f03_festival_ticket understory:chapter01/drift_beach/tx00_f03_festival_ticket
        understory:vs20_tx00_f04_work_log understory:chapter01/drift_beach/tx00_f04_work_log
        understory:vs20_tx00_f05_song_verse understory:chapter01/drift_beach/tx00_f05_song_verse
        understory:vs20_tx00_f06_design_note understory:chapter01/drift_beach/tx00_f06_design_note
        understory:vs20_tx00_grf01_return_note understory:chapter01/drift_beach/tx00_grf01_return_note
        understory:vs20_tx00_grf02_do_not_lose_bin understory:chapter01/drift_beach/tx00_grf02_do_not_lose_bin
        understory:vs20_tx00_grf03_same_discard_gather understory:chapter01/drift_beach/tx00_grf03_same_discard_gather
        understory:vs20_tx00_grf04_toward_lights understory:chapter01/drift_beach/tx00_grf04_toward_lights
        understory:vs20_tx00_grf05_hollow_warning understory:chapter01/drift_beach/tx00_grf05_hollow_warning
        understory:vs22_village_archive understory:chapter01/village/village_archive
        understory:vs22_village_bulletin_board understory:chapter01/village/village_bulletin_board
        understory:vs22_village_common_bin_shelter understory:chapter01/village/village_common_bin_shelter
        understory:vs22_village_common_discard_site understory:chapter01/village/village_common_discard_site
        understory:vs22_village_elder understory:chapter01/village/village_elder
        understory:vs22_village_listening_place understory:chapter01/village/village_listening_place
        understory:vs22_village_naming_stand understory:chapter01/village/village_naming_stand
        understory:vs22_village_newspaper_office understory:chapter01/village/village_newspaper_office
        understory:vs22_village_resident_home understory:chapter01/village/village_resident_home
        understory:vs22_village_scrap_child understory:chapter01/village/village_scrap_child
        understory:vs22_village_training_hall understory:chapter01/village/village_training_hall
        understory:vs22_village_visitor_lodging understory:chapter01/village/village_visitor_lodging
        understory:vs23_calendar understory:chapter01/moon_forest/calendar
        understory:vs23_crystal_hill understory:chapter01/moon_forest/crystal_hill
        understory:vs23_crystal_orchard understory:chapter01/moon_forest/crystal_orchard
        understory:vs23_drafts understory:chapter01/moon_forest/drafts
        understory:vs23_end1 understory:chapter01/moon_forest/end1
        understory:vs23_end2 understory:chapter01/moon_forest/end2
        understory:vs23_end3 understory:chapter01/moon_forest/end3
        understory:vs23_end4 understory:chapter01/moon_forest/end4
        understory:vs23_eve_fruit understory:chapter01/moon_forest/eve_fruit
        understory:vs23_eve_seed understory:chapter01/moon_forest/eve_seed
        understory:vs23_farm_tool understory:chapter01/moon_forest/farm_tool
        understory:vs23_letter_scrap_approach understory:chapter01/moon_forest/letter_scrap_approach
        understory:vs23_letter_scrap_entrance_1 understory:chapter01/moon_forest/letter_scrap_entrance_1
        understory:vs23_letter_scrap_entrance_2 understory:chapter01/moon_forest/letter_scrap_entrance_2
        understory:vs23_loot_chest_camp understory:chapter01/moon_forest/loot_chest_camp
        understory:vs23_loot_chest_entrance understory:chapter01/moon_forest/loot_chest_entrance
        understory:vs23_loot_chest_hill understory:chapter01/moon_forest/loot_chest_hill
        understory:vs23_loot_chest_orchard understory:chapter01/moon_forest/loot_chest_orchard
        understory:vs23_moon_approach_path understory:chapter01/moon_forest/moon_approach_path
        understory:vs23_moon_arena_pedestal understory:chapter01/moon_forest/moon_arena_pedestal
        understory:vs23_moon_dew understory:chapter01/moon_forest/moon_dew
        understory:vs23_moon_letter_entrance understory:chapter01/moon_forest/moon_letter_entrance
        understory:vs23_moon_orchard understory:chapter01/moon_forest/moon_orchard
        understory:vs23_moon_predecessor_camp understory:chapter01/moon_forest/moon_predecessor_camp
        understory:vs23_moon_reading_hill_stone understory:chapter01/moon_forest/moon_reading_hill_stone
        understory:vs23_moon_twice_storage understory:chapter01/moon_forest/moon_twice_storage
        understory:vs23_moon_view_hut understory:chapter01/moon_forest/moon_view_hut
        understory:vs23_moon_viewing_elder understory:chapter01/moon_forest/moon_viewing_elder
        understory:vs23_newest_letter understory:chapter01/moon_forest/newest_letter
        understory:vs23_oldest_letter understory:chapter01/moon_forest/oldest_letter
        understory:vs23_page1 understory:chapter01/moon_forest/page1
        understory:vs23_page2 understory:chapter01/moon_forest/page2
        understory:vs23_page3 understory:chapter01/moon_forest/page3
        understory:vs23_page4 understory:chapter01/moon_forest/page4
        understory:vs23_page5 understory:chapter01/moon_forest/page5
        understory:vs23_picking_basket understory:chapter01/moon_forest/picking_basket
        understory:vs23_predecessor_treasure understory:chapter01/moon_forest/predecessor_treasure
        understory:vs23_resident_flee understory:chapter01/moon_forest/resident_flee
        understory:vs23_resident_pick understory:chapter01/moon_forest/resident_pick
        understory:vs23_resident_watch understory:chapter01/moon_forest/resident_watch
        understory:vs23_tx01_grf01a understory:chapter01/moon_forest/tx01_grf01a
        understory:vs23_tx01_grf01b understory:chapter01/moon_forest/tx01_grf01b
        understory:vs23_tx01_grf01c understory:chapter01/moon_forest/tx01_grf01c
        understory:vs23_tx01_grf01d understory:chapter01/moon_forest/tx01_grf01d
        understory:vs23_tx01_grf02 understory:chapter01/moon_forest/tx01_grf02
        understory:vs23_tx01_grf03 understory:chapter01/moon_forest/tx01_grf03
        understory:vs23_tx01_grf04 understory:chapter01/moon_forest/tx01_grf04
        understory:vs23_tx01_grf05 understory:chapter01/moon_forest/tx01_grf05
        understory:vs23_unclaimed_treasure understory:chapter01/moon_forest/unclaimed_treasure
        understory:vs24_molder_root_detour understory:chapter01/moon_forest/molder_root_detour
        understory:vs24_molder_root_forced understory:chapter01/moon_forest/molder_root_forced
        understory:vs24_molder_root_shortcut understory:chapter01/moon_forest/molder_root_shortcut
        understory:vs24_moonlight_streak_main understory:chapter01/moon_forest/moonlight_streak_main
        understory:vs24_waiting_beast_1 understory:chapter01/moon_forest/waiting_beast_1
        understory:vs24_waiting_beast_2 understory:chapter01/moon_forest/waiting_beast_2
        understory:vs24_waiting_beast_3 understory:chapter01/moon_forest/waiting_beast_3
        understory:vs24_waiting_beast_4 understory:chapter01/moon_forest/waiting_beast_4
        understory:vs24_waiting_beast_5 understory:chapter01/moon_forest/waiting_beast_5
        understory:vs32_forest_shallows_driftage understory:chapter01/moonlit_islet/forest_shallows_driftage
        understory:vs32_loot_chest_landing understory:chapter01/moonlit_islet/loot_chest_landing
        understory:vs32_loot_chest_shrine understory:chapter01/moonlit_islet/loot_chest_shrine
        understory:vs32_material_eve_fruit understory:chapter01/moonlit_islet/material_eve_fruit
        understory:vs32_material_eve_seed understory:chapter01/moonlit_islet/material_eve_seed
        understory:vs32_material_farm_tool understory:chapter01/moonlit_islet/material_farm_tool
        understory:vs32_material_molder_plank_1 understory:chapter01/moonlit_islet/material_molder_plank_1
        understory:vs32_material_molder_plank_2 understory:chapter01/moonlit_islet/material_molder_plank_2
        understory:vs32_material_moon_dew_1 understory:chapter01/moonlit_islet/material_moon_dew_1
        understory:vs32_material_moon_dew_2 understory:chapter01/moonlit_islet/material_moon_dew_2
        understory:vs32_moonlit_hidden_lore understory:chapter01/moonlit_islet/moonlit_hidden_lore
        understory:vs32_moonlit_shrine understory:chapter01/moonlit_islet/moonlit_shrine
        understory:vs32_moonlit_trial_core understory:chapter01/moonlit_islet/moonlit_trial_core
        understory:vs32_shallows_marker understory:chapter01/moonlit_islet/shallows_marker
        understory:vs32_tx01_f10 understory:chapter01/moonlit_islet/tx01_f10
        understory:vs32_tx01_grf06 understory:chapter01/moonlit_islet/tx01_grf06
        understory:vs32_tx01_grf07 understory:chapter01/moonlit_islet/tx01_grf07
        understory:vs32_tx01_rec01 understory:chapter01/moonlit_islet/tx01_rec01
        understory:vs33_density_before_hut understory:chapter01/moon_forest/density_before_hut
        understory:vs33_density_before_orchard understory:chapter01/moon_forest/density_before_orchard
        understory:vs33_density_before_reading understory:chapter01/moon_forest/density_before_reading
        understory:vs33_density_detour_bend understory:chapter01/moon_forest/density_detour_bend
        understory:vs33_density_detour_mouth understory:chapter01/moon_forest/density_detour_mouth
        understory:vs33_density_detour_return understory:chapter01/moon_forest/density_detour_return
        understory:vs33_density_hill understory:chapter01/moon_forest/density_hill
        understory:vs33_density_orchard_edge understory:chapter01/moon_forest/density_orchard_edge
        understory:vs33_density_shortcut_mid understory:chapter01/moon_forest/density_shortcut_mid
        understory:vs33_material_detour_dew_1 understory:chapter01/moon_forest/material_detour_dew_1
        understory:vs33_material_detour_plank_1 understory:chapter01/moon_forest/material_detour_plank_1
        understory:vs33_material_detour_seed_1 understory:chapter01/moon_forest/material_detour_seed_1
        understory:vs33_material_detour_tool_1 understory:chapter01/moon_forest/material_detour_tool_1
        understory:vs33_material_main_dew_1 understory:chapter01/moon_forest/material_main_dew_1
        understory:vs33_material_main_dew_2 understory:chapter01/moon_forest/material_main_dew_2
        understory:vs33_material_main_plank_1 understory:chapter01/moon_forest/material_main_plank_1
        understory:vs33_material_main_plank_2 understory:chapter01/moon_forest/material_main_plank_2
        understory:vs33_material_main_plank_3 understory:chapter01/moon_forest/material_main_plank_3
        understory:vs33_material_main_seed_1 understory:chapter01/moon_forest/material_main_seed_1
        understory:vs33_material_shortcut_dew_1 understory:chapter01/moon_forest/material_shortcut_dew_1
        understory:vs33_material_shortcut_fruit_1 understory:chapter01/moon_forest/material_shortcut_fruit_1
        understory:vs33_material_shortcut_plank_1 understory:chapter01/moon_forest/material_shortcut_plank_1
        understory:vs33_material_shortcut_plank_2 understory:chapter01/moon_forest/material_shortcut_plank_2
        """;

    private static final Map<String, String> LEGACY_TO_CANONICAL = parseMapping(MAPPING_TEXT);
    private static final Map<String, String> CANONICAL_TO_LEGACY = invertMapping(LEGACY_TO_CANONICAL);

    private PlacementIdMigration() {
    }

    private static Map<String, String> parseMapping(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String rawLine : text.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length != 2) {
                throw new IllegalStateException("配置ID migration表の行が不正です: " + line);
            }
            if (map.put(parts[0], parts[1]) != null) {
                throw new IllegalStateException("配置ID migration表で旧IDが重複しています: " + parts[0]);
            }
        }
        if (map.size() != 137) {
            throw new IllegalStateException("配置ID migration表は137件必要です: " + map.size());
        }
        if (Set.copyOf(map.values()).size() != map.size()) {
            throw new IllegalStateException("配置ID migration表のcanonical先が衝突しています");
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, String> invertMapping(Map<String, String> mapping) {
        Map<String, String> inverse = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : mapping.entrySet()) {
            inverse.put(entry.getValue(), entry.getKey());
        }
        return Collections.unmodifiableMap(inverse);
    }

    /** 旧本番配置IDだけcanonical IDへ読み替える。対象外や既にcanonicalなIDはそのまま返す。 */
    public static String canonicalize(String placementId) {
        if (placementId == null || placementId.isEmpty()) {
            return placementId == null ? "" : placementId;
        }
        return LEGACY_TO_CANONICAL.getOrDefault(placementId, placementId);
    }

    /**
     * migration前後で抽選や巡回パターンを変えないためのseed用キー。
     * 配置lookupやidentity解決には使わず、hashCodeへ入れる文字列だけを旧IDへ安定化する。
     */
    public static String deterministicGameplayKey(String placementId) {
        if (placementId == null || placementId.isEmpty()) {
            return placementId == null ? "" : placementId;
        }
        return CANONICAL_TO_LEGACY.getOrDefault(placementId, placementId);
    }

    public static boolean isLegacyProductionId(String placementId) {
        return placementId != null && LEGACY_TO_CANONICAL.containsKey(placementId);
    }

    public static Map<String, String> legacyToCanonicalMap() {
        return LEGACY_TO_CANONICAL;
    }

    public static Set<String> legacyIds() {
        return LEGACY_TO_CANONICAL.keySet();
    }
}
