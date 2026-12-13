package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.PlayerMolderState;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.PlayerVillageState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;
import java.util.Map;

/** SAVE-02a 自動検証——raw legacy NBTからtyped recordへの移行とschema/未知キー保全。実行：-Dunderstory.vs36verify=true */
public final class Vs36SaveSchemaVerification {
    private Vs36SaveSchemaVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs36verify", "false"))) {
            return;
        }
        VerificationChecker check = new VerificationChecker("VS-36", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        verifyVillage(check);
        verifyPrologue(check);
        verifyChapter01(check);
        verifyMolder(check);
        verifySchemaRules(check);
        check.finish("vs36");
        if (Boolean.parseBoolean(System.getProperty("understory.vs36halt", "true"))) {
            TheUnderstory.LOGGER.info("[VS-36] verification complete — halting server");
            event.getServer().halt(false);
        }
    }

    private static void verifyVillage(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("journal_received", true);
        legacy.putBoolean("elder_met", true);
        legacy.putString("future_note", "keep-me");
        CompoundTag nested = new CompoundTag();
        nested.putString("inner", "nested-value");
        legacy.put("future_packet", nested);
        PlayerVillageState state = PlayerVillageState.fromTag(legacy);
        legacy.putString("future_note", "mutated-after-read");
        nested.putString("inner", "mutated-nested");
        CompoundTag saved = state.toTag();
        check.expect(state.schemaVersion() == 1 && saved.getInt("schema_version") == 1,
                "player_village: 未版legacyを初版1として読みschema_version=1を書く");
        check.expect(saved.getBoolean("journal_received") && saved.getBoolean("elder_met") && !saved.getBoolean("scrap_child_met"),
                "player_village: 既存booleanが往復する");
        check.expect("keep-me".equals(saved.getString("future_note"))
                        && "nested-value".equals(saved.getCompound("future_packet").getString("inner")),
                "player_village: 未知キーは入れ子ごと defensive copy で残る");
    }

    private static void verifyPrologue(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("completed", true);
        legacy.putLong("completed_game_time", 12345L);
        legacy.putString("first_return_route", "village_common_bin");
        legacy.putBoolean("name_tag_opportunity", true);
        legacy.putBoolean("nomi_named", true);
        legacy.putBoolean("name_tag_available_at_completion", true);
        legacy.putString("reclaimed_types", "molder_material,unclassifiable");
        legacy.putString("left_types", "l1_bin,l2_bin");
        legacy.putInt("future_counter", 7);
        PlayerPrologueState state = PlayerPrologueState.fromTag(legacy);
        CompoundTag saved = state.toTag();
        check.expect(state.completed() && state.completedGameTime() == 12345L
                        && "village_common_bin".equals(state.firstReturnRoute()),
                "player_prologue: 初回帰還の固定値が往復する");
        check.expect(state.reclaimedTypes().equals(List.of("molder_material", "unclassifiable"))
                        && state.leftTypes().equals(List.of("l1_bin", "l2_bin"))
                        && "molder_material,unclassifiable".equals(saved.getString("reclaimed_types"))
                        && "l1_bin,l2_bin".equals(saved.getString("left_types")),
                "player_prologue: CSV集合の順序が往復する");
        check.expect(state.nameTagOpportunity() && state.nomiNamed() && state.nameTagAvailableAtCompletion()
                        && saved.getInt("future_counter") == 7,
                "player_prologue: 命名機会と未知キーが残る");
    }

    private static void verifyChapter01(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("blank_final_page_received", true);
        legacy.putBoolean("blank_final_page_overflow_dropped", true);
        legacy.putBoolean("ending_screen_auto_opened", true);
        legacy.putString("chapter01_ending_role", "binder");
        legacy.putString("chapter01_ending", "full_moon");
        legacy.putBoolean("chapter01_record_written", true);
        legacy.putString("chapter_registry_chapter01", "bound");
        legacy.putInt("stagnation_chapter02_unread_harbor", 12);
        legacy.putInt("stagnation_chapter03_unchosen_mine", 11);
        legacy.putString("forecast_target", "chapter02_unread_harbor");
        legacy.putBoolean("forecast_harbor_written", true);
        legacy.putString("forecast_harbor_line", "封を切られなかった手紙が積もる港へ");
        legacy.putBoolean("farm_reveal_seen", true);
        legacy.putBoolean("chest:understory:vs32_loot_chest_shrine", true);
        legacy.putString("chest:understory:vs32_loot_chest_shrine:first", "understory:moon_dew");
        legacy.putBoolean("chest:understory:first", true);
        legacy.putInt("chest:understory:broken:first", 3);
        legacy.putString("stagnation_broken", "not-an-int");
        legacy.putString("future_chapter_key", "keep-chapter");
        PlayerChapter01State state = PlayerChapter01State.fromTag(legacy);
        CompoundTag saved = state.toTag();
        check.expect(state.blankFinalPageReceived() && state.blankFinalPageOverflowDropped()
                        && state.endingScreenAutoOpened() && state.chapter01RecordWritten()
                        && "binder".equals(state.chapter01EndingRole()) && "full_moon".equals(state.chapter01Ending()),
                "player_chapter01: 最終頁と個人結末記録が往復する");
        check.expect(Integer.valueOf(12).equals(state.stagnationIndexes().get("chapter02_unread_harbor"))
                        && Integer.valueOf(11).equals(state.stagnationIndexes().get("chapter03_unchosen_mine"))
                        && saved.getInt("stagnation_chapter02_unread_harbor") == 12,
                "player_chapter01: stagnation_*動的mapが往復する");
        check.expect(state.chestOpened("understory:vs32_loot_chest_shrine")
                        && saved.getBoolean("chest:understory:vs32_loot_chest_shrine")
                        && "understory:moon_dew".equals(saved.getString("chest:understory:vs32_loot_chest_shrine:first")),
                "player_chapter01: chest:<id>と:firstが往復する");
        check.expect(state.chestOpened("understory:first") && saved.getBoolean("chest:understory:first"),
                "player_chapter01: pathがfirstの宝箱も開封記録として往復する");
        check.expect("bound".equals(state.chapterRegistryChapter01())
                        && "chapter02_unread_harbor".equals(state.forecastTarget())
                        && state.forecastHarborWritten() && state.farmRevealSeen(),
                "player_chapter01: registry写し・予告頁・農園揭示が往復する");
        check.expect("not-an-int".equals(saved.getString("stagnation_broken"))
                        && saved.getInt("chest:understory:broken:first") == 3
                        && "keep-chapter".equals(saved.getString("future_chapter_key")),
                "player_chapter01: dynamic値の型不正と未知キーを落とさない");
    }

    private static void verifyMolder(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("has_visited_country", true);
        legacy.putLong("last_visit_ms", 987654L);
        legacy.putInt("absence_added", 2);
        legacy.putInt("village_stay_ticks", 400);
        legacy.putInt("village_stay_recovered", 1);
        legacy.putInt("item_molder_progress", 1200);
        legacy.putInt("item_molder_cycles", 3);
        legacy.putString("last_stage", "淀み");
        legacy.putBoolean("chapter01_recovered", true);
        legacy.putString("future_clock_key", "keep-clock");
        PlayerMolderState state = PlayerMolderState.fromTag(legacy);
        CompoundTag saved = state.toTag();
        check.expect(state.hasVisitedCountry() && state.lastVisitMs() == 987654L && state.absenceAdded() == 2,
                "player_molder: 国訪問と放置時計が往復する");
        check.expect(state.villageStayTicks() == 400 && state.villageStayRecovered() == 1
                        && state.itemMolderProgress() == 1200 && state.itemMolderCycles() == 3,
                "player_molder: 村滞在・携行品没腐化時計が往復する");
        check.expect("淀み".equals(state.lastStage()) && state.chapter01Recovered()
                        && "keep-clock".equals(saved.getString("future_clock_key")),
                "player_molder: 閾値表示・章回復済み・未知キーが残る");
    }

    private static void verifySchemaRules(VerificationChecker check) {
        CompoundTag future = new CompoundTag();
        future.putInt("schema_version", 2);
        future.putBoolean("journal_received", true);
        future.putString("future_v2_field", "future-value");
        PlayerVillageState futureState = PlayerVillageState.fromTag(future);
        CompoundTag futureSaved = futureState.toTag();
        check.expect(futureState.schemaVersion() == 2 && futureSaved.getInt("schema_version") == 2
                        && "future-value".equals(futureSaved.getString("future_v2_field")),
                "schema: 未来版は現在版へ押し戻さず版と未知フィールドを保持する");

        CompoundTag malformed = new CompoundTag();
        malformed.putString("schema_version", "broken");
        malformed.putBoolean("elder_met", true);
        PlayerVillageState malformedState = PlayerVillageState.fromTag(malformed);
        CompoundTag repaired = malformedState.toTag();
        check.expect(malformedState.schemaVersion() == 1
                        && repaired.getTagType("schema_version") == Tag.TAG_INT
                        && repaired.getInt("schema_version") == 1
                        && repaired.getBoolean("elder_met"),
                "schema: int以外はv1として読み次回保存でintへ修復する");

        PlayerChapter01State updated = PlayerChapter01State.EMPTY
                .withRegistry("bound", Map.of("chapter02_unread_harbor", 12), "chapter02_unread_harbor")
                .withChestOpened("understory:test_chest", "minecraft:paper");
        CompoundTag updatedTag = updated.toTag();
        check.expect("bound".equals(updatedTag.getString("chapter_registry_chapter01"))
                        && updatedTag.getInt("stagnation_chapter02_unread_harbor") == 12
                        && updatedTag.getBoolean("chest:understory:test_chest")
                        && "minecraft:paper".equals(updatedTag.getString("chest:understory:test_chest:first")),
                "typed API: registryと宝箱更新が既存v1の動的キーへ写る");
    }
}
