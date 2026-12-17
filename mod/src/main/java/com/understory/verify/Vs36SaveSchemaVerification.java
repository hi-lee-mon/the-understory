package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerForeignLeftoversState;
import com.understory.attachment.PlayerMolderState;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.PlayerSmallEncounterState;
import com.understory.attachment.PlayerVillageState;
import com.understory.chapter.ChapterProgressData;
import com.understory.village.VillageProgressData;
import com.understory.village.VillageReportData;
import com.understory.discard.IndividualMemoryClassifier;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.SalvageObjectData;
import com.understory.village.TwiceDiscardedData;
import io.netty.buffer.Unpooled;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.WritableBookContent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** SAVE-02 自動検証——raw legacy NBTからtyped recordへの移行とschema/未知キー保全。実行：-Dunderstory.vs36verify=true */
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
        verifyPlayerChapterStatesMigration(check);
        verifyChapterProgressMigration(check, event.getServer().registryAccess());
        verifyVillageLedgersMigration(check, event.getServer().registryAccess());
        verifyMolder(check);
        verifySmallEncounter(check);
        verifyForeignLeftovers(check, event.getServer().registryAccess());
        verifyNomi(check);
        verifySchemaRules(check);
        verifyDiscardStatisticsMigration(check);
        verifyOriginDeliveryLifecycle(check, event.getServer());
        verifyTwiceDiscardedCompression(check, event.getServer());
        verifyPlacementIdMigrations(check, event.getServer());
        check.finish("vs36");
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
        check.expect(state.schemaVersion() == 2 && saved.getInt("schema_version") == 2,
                "player_village: 未版legacyをv2へ移行してschema_version=2を書く");
        check.expect(saved.getBoolean("journal_received") && saved.getBoolean("elder_met") && !saved.getBoolean("scrap_child_met"),
                "player_village: 既存booleanが往復する");
        check.expect(!state.namelessResidentMet() && !saved.getBoolean("nameless_resident_met"),
                "player_village: v1にない名を持たない住人との面識はfalseへ補完する");
        CompoundTag named = state.withNamelessResidentMet().toTag();
        check.expect(named.getBoolean("nameless_resident_met") && PlayerVillageState.fromTag(named).namelessResidentMet(),
                "player_village: 名を持たない住人との面識が往復する");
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
        legacy.putBoolean("chest:understory:chapter01/moonlit_islet/loot_chest_shrine", false);
        legacy.putString("chest:understory:chapter01/moonlit_islet/loot_chest_shrine:first", "understory:moon_crystal");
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
        check.expect(state.chestOpened("understory:chapter01/moonlit_islet/loot_chest_shrine")
                        && saved.getBoolean("chest:understory:chapter01/moonlit_islet/loot_chest_shrine")
                        && !saved.contains("chest:understory:vs32_loot_chest_shrine")
                        && "understory:moon_crystal".equals(saved.getString("chest:understory:chapter01/moonlit_islet/loot_chest_shrine:first"))
                        && saved.getInt("schema_version") == 2,
                "player_chapter01: legacy chest rowをcanonicalへ畳み開封ORとcanonical初回報酬を残す");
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


    private static void verifyPlayerChapterStatesMigration(VerificationChecker check) {
        CompoundTag legacyTag = new CompoundTag();
        legacyTag.putBoolean("blank_final_page_received", true);
        legacyTag.putBoolean("blank_final_page_overflow_dropped", true);
        legacyTag.putBoolean("ending_screen_auto_opened", true);
        legacyTag.putString("chapter01_ending_role", "binder");
        legacyTag.putString("chapter01_ending", "full_moon");
        legacyTag.putBoolean("chapter01_record_written", true);
        legacyTag.putString("chapter_registry_chapter01", "bound");
        legacyTag.putInt("stagnation_chapter02_unread_harbor", 12);
        legacyTag.putString("forecast_target", "chapter02_unread_harbor");
        legacyTag.putBoolean("forecast_harbor_written", true);
        legacyTag.putString("forecast_harbor_line", "legacy-preview-line");
        legacyTag.putBoolean("farm_reveal_seen", true);
        legacyTag.putBoolean("chest:understory:chapter01/moonlit_islet/loot_chest_shrine", false);
        legacyTag.putString("chest:understory:chapter01/moonlit_islet/loot_chest_shrine:first", "understory:legacy_reward");
        legacyTag.putString("future_legacy_root", "legacy-unknown");
        PlayerChapter01State legacy = PlayerChapter01State.fromTag(legacyTag);

        CompoundTag chapterUnknownTag = new CompoundTag();
        chapterUnknownTag.putString("future_chapter_field", "current-chapter-unknown");
        CompoundTag currentHook = new CompoundTag();
        currentHook.putBoolean("future_hook", true);
        PlayerChapterStates.ChapterState currentChapter = new PlayerChapterStates.ChapterState(
                false, false, false, "witness", "new_moon", true, "rescued", "chapter02_unread_harbor",
                Map.of("chapter02_unread_harbor", new PlayerChapterStates.PreviewDelivery(
                        false, "current-preview-line", com.understory.save.UnknownTagFields.empty())),
                currentHook,
                com.understory.save.UnknownTagFields.of(chapterUnknownTag));
        CompoundTag interactionUnknownTag = new CompoundTag();
        interactionUnknownTag.putString("future_interaction_field", "keep-interaction");
        PlayerChapterStates partial = new PlayerChapterStates(
                PlayerChapterStates.CURRENT_SCHEMA_VERSION,
                false,
                Map.of(ChapterProgressData.CHAPTER01_CANONICAL, currentChapter),
                Map.of("understory:chapter01/moonlit_islet/loot_chest_shrine",
                        new PlayerChapterStates.InteractionRecord(true, "understory:current_reward",
                                com.understory.save.UnknownTagFields.of(interactionUnknownTag))),
                "", "",
                com.understory.save.UnknownTagFields.of(unknownTag("future_current_root", "current-unknown")));

        PlayerChapterStates migrated = partial.migrateLegacyChapter01(legacy);
        CompoundTag saved = migrated.toTag();
        PlayerChapterStates roundtrip = PlayerChapterStates.fromTag(saved);
        PlayerChapterStates twice = roundtrip.migrateLegacyChapter01(legacy);
        CompoundTag freshSaved = PlayerChapterStates.EMPTY.migrateLegacyChapter01(PlayerChapter01State.EMPTY).toTag();
        check.expect(freshSaved.getCompound("chapters").isEmpty()
                        && freshSaved.getCompound("interactions").isEmpty()
                        && !freshSaved.contains("stagnation_chapter02_unread_harbor")
                        && freshSaved.getAllKeys().stream().noneMatch(key -> key.startsWith("chest:")),
                "player_chapter_states: 新規stateは初回から章ID keyed schemaだけを書く");
        PlayerChapterStates.ChapterState chapter = roundtrip.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        PlayerChapterStates.InteractionRecord interaction = roundtrip.interaction("understory:chapter01/moonlit_islet/loot_chest_shrine");
        check.expect(migrated.legacyChapter01Migrated() && roundtrip.legacyChapter01Migrated()
                        && twice.legacyChapter01Migrated(),
                "player_chapter_states: legacy migration済みflagが往復する");
        check.expect(chapter.finalPageReceived() && chapter.finalPageOverflowDropped()
                        && chapter.endingScreenAutoOpened() && chapter.recordWritten()
                        && "witness".equals(chapter.endingRole()) && "new_moon".equals(chapter.ending())
                        && "rescued".equals(chapter.registryState()),
                "player_chapter_states: booleanはOR、scalarは新schema優先でmergeされる");
        check.expect(chapter.previewWritten("chapter02_unread_harbor")
                        && "current-preview-line".equals(chapter.previewLine("chapter02_unread_harbor"))
                        && chapter.hookFlag("farm_reveal_seen") && chapter.hookFlag("future_hook"),
                "player_chapter_states: preview deliveryと章固有hookが往復する");
        check.expect(interaction.opened() && "understory:current_reward".equals(interaction.firstItem())
                        && roundtrip.interactions().size() == 1 && twice.interactions().size() == 1,
                "player_chapter_states: 宝箱開封はinteraction stateへ移り二重化しない");
        check.expect(roundtrip.interactionOpened("understory:vs32_loot_chest_shrine")
                        && "understory:current_reward".equals(roundtrip.interaction("understory:vs32_loot_chest_shrine").firstItem())
                        && roundtrip.withInteractionOpened("understory:vs32_loot_chest_shrine", "understory:new_reward")
                                .interactions().size() == 1,
                "player_chapter_states: interaction read/writeはlegacy placement IDをcanonical aliasとして扱う");

        CompoundTag collisionTag = saved.copy();
        CompoundTag chapterRows = collisionTag.getCompound("chapters");
        CompoundTag legacyChapterRow = chapterRows.getCompound(ChapterProgressData.CHAPTER01_CANONICAL).copy();
        legacyChapterRow.putBoolean("final_page_received", false);
        legacyChapterRow.putString("ending_role", "binder");
        legacyChapterRow.putString("ending", "full_moon");
        legacyChapterRow.putString("future_legacy_chapter_field", "legacy-extra");
        chapterRows.put("chapter01", legacyChapterRow);
        CompoundTag interactionRows = collisionTag.getCompound("interactions");
        CompoundTag legacyInteractionRow = interactionRows
                .getCompound("understory:chapter01/moonlit_islet/loot_chest_shrine").copy();
        legacyInteractionRow.putBoolean("opened", false);
        legacyInteractionRow.putString("first_item", "understory:legacy_reward");
        interactionRows.put("understory:vs32_loot_chest_shrine", legacyInteractionRow);
        PlayerChapterStates collisionMerged = PlayerChapterStates.fromTag(collisionTag);
        PlayerChapterStates.ChapterState collisionChapter = collisionMerged.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(collisionMerged.chapters().size() == 1 && collisionMerged.interactions().size() == 1
                        && collisionChapter.finalPageReceived() && "witness".equals(collisionChapter.endingRole())
                        && "new_moon".equals(collisionChapter.ending())
                        && collisionChapter.unknownFields().has("future_legacy_chapter_field")
                        && collisionMerged.interactionOpened("understory:vs32_loot_chest_shrine")
                        && "understory:current_reward".equals(collisionMerged
                                .interaction("understory:vs32_loot_chest_shrine").firstItem()),
                "player_chapter_states: 新旧両keyが残るpartial migrationでもcanonical優先でboolean ORに畳む");
        CompoundTag savedInteraction = saved.getCompound("interactions")
                .getCompound("understory:chapter01/moonlit_islet/loot_chest_shrine");
        check.expect("keep-interaction".equals(savedInteraction.getString("future_interaction_field"))
                        && "current-chapter-unknown".equals(saved.getCompound("chapters")
                                .getCompound(ChapterProgressData.CHAPTER01_CANONICAL).getString("future_chapter_field"))
                        && "current-unknown".equals(saved.getString("future_current_root"))
                        && "legacy-unknown".equals(saved.getString("future_legacy_root"))
                        && !saved.contains("stagnation_chapter02_unread_harbor")
                        && !saved.contains("chest:understory:chapter01/moonlit_islet/loot_chest_shrine"),
                "player_chapter_states: 未知keyを保全しstagnation入力とflat chest keyは正本から外れる");
    }

    private static void verifyChapterProgressMigration(VerificationChecker check, HolderLookup.Provider registries) {
        CompoundTag freshSaved = ChapterProgressData.create().save(new CompoundTag(), registries);
        check.expect(freshSaved.getInt("schema_version") == ChapterProgressData.CURRENT_SCHEMA_VERSION
                        && freshSaved.getCompound("chapters").isEmpty()
                        && !freshSaved.contains("stagnation_indexes"),
                "chapter_progress: 新規world向けの空保存は初回からschema v3だけを書く");

        CompoundTag legacyTag = new CompoundTag();
        legacyTag.putInt("schema_version", 2);
        legacyTag.putString("future_chapter_root", "keep-chapter-root");
        CompoundTag rows = new CompoundTag();
        CompoundTag legacyRow = new CompoundTag();
        legacyRow.putString("ending", "full_moon");
        legacyRow.putString("binder_uuid", "legacy-binder");
        legacyRow.putString("binder_name", "LegacyBinder");
        legacyRow.putLong("bound_at", 100L);
        legacyRow.putBoolean("elder_rescued", true);
        legacyRow.putBoolean("farm_built", true);
        legacyRow.putInt("farm_schema_version", 1);
        legacyRow.putBoolean("village_light_added", true);
        legacyRow.putBoolean("letters_moved", true);
        legacyRow.putBoolean("report_issued", true);
        legacyRow.putBoolean("harvest_spawned", true);
        legacyRow.putBoolean("starlights_placed", true);
        legacyRow.putBoolean("forest_lights_placed", true);
        ListTag legacyWitnesses = new ListTag();
        legacyWitnesses.add(StringTag.valueOf("LegacyWitness"));
        legacyRow.put("witness_names", legacyWitnesses);
        legacyRow.putString("future_record_key", "legacy-record-unknown");
        rows.put("chapter01", legacyRow);

        CompoundTag canonicalRow = new CompoundTag();
        canonicalRow.putString("ending", "new_moon");
        canonicalRow.putString("binder_uuid", "canonical-binder");
        canonicalRow.putString("binder_name", "CanonicalBinder");
        canonicalRow.putLong("bound_at", 200L);
        ListTag canonicalWitnesses = new ListTag();
        canonicalWitnesses.add(StringTag.valueOf("CanonicalWitness"));
        canonicalRow.put("witness_names", canonicalWitnesses);
        CompoundTag effects = new CompoundTag();
        CompoundTag letters = new CompoundTag();
        letters.putBoolean("completed", true);
        letters.putString("future_effect_key", "keep-effect-unknown");
        effects.put("letters_move", letters);
        effects.putString("malformed_effect", "not-a-compound");
        canonicalRow.put("effect_states", effects);
        canonicalRow.putString("future_record_key", "canonical-record-unknown");
        rows.put("chapter01_moon_forest", canonicalRow);
        legacyTag.put("chapters", rows);
        CompoundTag stagnation = new CompoundTag();
        stagnation.putInt("chapter02_unread_harbor", 12);
        legacyTag.put("stagnation_indexes", stagnation);

        ChapterProgressData migrated = ChapterProgressData.load(legacyTag, registries);
        ChapterProgressData.ChapterRecord record = migrated.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        CompoundTag saved = migrated.save(new CompoundTag(), registries);
        ChapterProgressData roundtrip = ChapterProgressData.load(saved, registries);
        ChapterProgressData.ChapterRecord restored = roundtrip.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(saved.getInt("schema_version") == ChapterProgressData.CURRENT_SCHEMA_VERSION
                        && !saved.getCompound("chapters").contains("chapter01")
                        && saved.getCompound("chapters").contains(ChapterProgressData.CHAPTER01_CANONICAL)
                        && !saved.contains("stagnation_indexes"),
                "chapter_progress: legacy章keyをcanonicalへ移しstagnation inputを正本から外す");
        check.expect("new_moon".equals(record.ending) && "canonical-binder".equals(record.binderUuid)
                        && record.boundAt == 200L
                        && record.witnessNames.contains("LegacyWitness")
                        && record.witnessNames.contains("CanonicalWitness")
                        && record.witnessNames.size() == 2,
                "chapter_progress: 衝突scalarはcanonical優先、witness集合はunionになる");
        check.expect(record.effectFlag("rescuer_move", "completed")
                        && record.effectFlag("letters_move", "completed")
                        && record.effectFlag("village_report_first", "issued")
                        && record.effectFlag("farm_full", "built")
                        && record.effectInt("farm_full", "farm_schema_version") == 1
                        && record.effectFlag("farm_full", "village_light_added")
                        && record.effectFlag("world_difference_full", "harvest_spawned")
                        && record.effectFlag("world_difference_new", "starlights_placed")
                        && record.effectFlag("world_difference_new", "forest_lights_placed"),
                "chapter_progress: legacy章固有booleanをeffect state mapへ移す");
        CompoundTag savedRow = saved.getCompound("chapters").getCompound(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect("keep-chapter-root".equals(saved.getString("future_chapter_root"))
                        && "canonical-record-unknown".equals(savedRow.getString("future_record_key"))
                        && "keep-effect-unknown".equals(savedRow.getCompound("effect_states")
                                .getCompound("letters_move").getString("future_effect_key"))
                        && "not-a-compound".equals(savedRow.getCompound("malformed_effect_states")
                                .getString("malformed_effect")),
                "chapter_progress: root/record/effect stateの未知tagを落とさず保存する");
        check.expect(restored.effectFlag("rescuer_move", "completed")
                        && restored.witnessNames.size() == 2
                        && roundtrip.save(new CompoundTag(), registries).equals(saved),
                "chapter_progress: migrationを2回実行しても状態が二重化せず冪等である");
    }

    private static void verifyVillageLedgersMigration(VerificationChecker check, HolderLookup.Provider registries) {
        CompoundTag legacyVillage = new CompoundTag();
        legacyVillage.putString("future_village_root", "keep-village-root");
        ListTag completions = new ListTag();
        CompoundTag legacyCompletion = new CompoundTag();
        legacyCompletion.putString("chapter_id", "chapter01");
        legacyCompletion.putUUID("completed_by", UUID.fromString("7e571737-0000-4000-8000-000000000501"));
        legacyCompletion.putString("completed_by_name", "LegacyCompleter");
        legacyCompletion.putLong("game_time", 10L);
        legacyCompletion.putString("future_completion_key", "legacy-completion");
        completions.add(legacyCompletion);
        CompoundTag canonicalCompletion = new CompoundTag();
        canonicalCompletion.putString("chapter_id", "chapter01_moon_forest");
        canonicalCompletion.putUUID("completed_by", UUID.fromString("7e571737-0000-4000-8000-000000000502"));
        canonicalCompletion.putString("completed_by_name", "CanonicalCompleter");
        canonicalCompletion.putLong("game_time", 20L);
        canonicalCompletion.putString("future_completion_key", "canonical-completion");
        completions.add(canonicalCompletion);
        legacyVillage.put("completed_chapters", completions);
        VillageProgressData village = VillageProgressData.load(legacyVillage, registries);
        CompoundTag villageSaved = village.save(new CompoundTag(), registries);
        VillageProgressData.ChapterCompletion completion = village.completion("chapter01").orElseThrow();
        check.expect(villageSaved.getInt("schema_version") == VillageProgressData.CURRENT_SCHEMA_VERSION
                        && completion.chapterId().equals(ChapterProgressData.CHAPTER01_CANONICAL)
                        && "CanonicalCompleter".equals(completion.completedByName())
                        && "keep-village-root".equals(villageSaved.getString("future_village_root"))
                        && villageSaved.getList("completed_chapters", Tag.TAG_COMPOUND).size() == 1
                        && "canonical-completion".equals(villageSaved.getList("completed_chapters", Tag.TAG_COMPOUND)
                                .getCompound(0).getString("future_completion_key")),
                "village_progress: legacy完了keyをcanonical化しcanonical rowを優先する");

        VillageReportData reports = VillageReportData.create();
        VillageReportData.ReportEntry first = reports.issue("rescuer_arrival", ChapterProgressData.CHAPTER01_CANONICAL,
                "rescuer_arrived", "むらだより 第1号", "legacy headline", List.of("snapshot body"), 123L);
        VillageReportData.ReportEntry duplicate = reports.issue("rescuer_arrival", ChapterProgressData.CHAPTER01_CANONICAL,
                "rescuer_arrived", "mutated title", "mutated headline", List.of("mutated body"), 999L);
        VillageReportData.ReportEntry second = reports.issue("chapter_clear", "chapter02_unread_harbor",
                "chapter_clear", "むらだより 第2号", "next headline", List.of("next body"), 130L);
        VillageReportData.ReportEntry sameTriggerOtherType = reports.issue("resident_arrival", ChapterProgressData.CHAPTER01_CANONICAL,
                "rescuer_arrived", "むらだより 第3号", "other type headline", List.of("other type body"), 140L);
        CompoundTag reportSaved = reports.save(new CompoundTag(), registries);
        reportSaved.putString("future_report_root", "keep-report-root");
        ListTag reportRows = reportSaved.getList("entries", Tag.TAG_COMPOUND);
        if (!reportRows.isEmpty()) {
            reportRows.getCompound(0).putString("future_report_entry", "keep-report-entry");
        }
        VillageReportData restoredReports = VillageReportData.load(reportSaved, registries);
        CompoundTag reportRoundtrip = restoredReports.save(new CompoundTag(), registries);
        check.expect(first.issueNumber() == 1 && duplicate.issueNumber() == 1 && second.issueNumber() == 2
                        && sameTriggerOtherType.issueNumber() == 3
                        && reports.entryCount() == 3 && restoredReports.entryCount() == 3
                        && restoredReports.nextIssueNumber() == 4,
                "village_reports: 同一trigger重複を二重採番せず、種別の違う号は別entryへ連番を採番できる");
        VillageReportData.ReportEntry restoredFirst = restoredReports.find(ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived");
        check.expect(restoredFirst != null
                        && "むらだより 第1号".equals(restoredFirst.title())
                        && "legacy headline".equals(restoredFirst.headline())
                        && restoredFirst.bodyPages().equals(List.of("snapshot body"))
                        && restoredFirst.createdTick() == 123L,
                "village_reports: 発行時の表示内容snapshotがtemplate後変更から独立して残る");
        check.expect("keep-report-root".equals(reportRoundtrip.getString("future_report_root"))
                        && "keep-report-entry".equals(reportRoundtrip.getList("entries", Tag.TAG_COMPOUND)
                                .getCompound(0).getString("future_report_entry")),
                "village_reports: rootとentryの未知tagを落とさず保存する");
    }

    private static CompoundTag unknownTag(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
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
        ListTag recoveredChapterIds = new ListTag();
        recoveredChapterIds.add(StringTag.valueOf(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL));
        legacy.put("recovered_chapter_ids", recoveredChapterIds);
        legacy.putString("future_clock_key", "keep-clock");
        PlayerMolderState state = PlayerMolderState.fromTag(legacy);
        CompoundTag saved = state.toTag();
        check.expect(!PlayerMolderState.EMPTY.toTag().contains("chapter01_recovered")
                        && PlayerMolderState.EMPTY.toTag().getInt("schema_version") == PlayerMolderState.CURRENT_SCHEMA_VERSION,
                "player_molder: 新規stateは初回から章ID集合schemaだけを書く");
        check.expect(state.hasVisitedCountry() && state.lastVisitMs() == 987654L && state.absenceAdded() == 2,
                "player_molder: 国訪問と放置時計が往復する");
        check.expect(state.villageStayTicks() == 400 && state.villageStayRecovered() == 1
                        && state.itemMolderProgress() == 1200 && state.itemMolderCycles() == 3,
                "player_molder: 村滞在・携行品没腐化時計が往復する");
        check.expect("淀み".equals(state.lastStage())
                        && state.chapterRecovered(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL)
                        && saved.getList("recovered_chapter_ids", Tag.TAG_STRING).size() == 1
                        && saved.getList("recovered_chapter_ids", Tag.TAG_STRING).stream()
                                .anyMatch(tag -> com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL.equals(tag.getAsString()))
                        && !saved.contains("chapter01_recovered")
                        && saved.getInt("schema_version") == PlayerMolderState.CURRENT_SCHEMA_VERSION
                        && "keep-clock".equals(saved.getString("future_clock_key")),
                "player_molder: legacy章回復が章ID集合へ移り未知キーが残る");
    }

    private static void verifySmallEncounter(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putString("result", "unfinished");
        legacy.putString("choice", "leave");
        legacy.putBoolean("unfinished_page", true);
        legacy.putBoolean("fallback_core", true);
        legacy.putString("core_delivery_id", "delivery-1");
        legacy.putLong("unfinished_since_game_time", 100L);
        legacy.putLong("last_small_compass_game_time", 50L);
        legacy.putString("future_small_root", "keep-small-root");
        PlayerSmallEncounterState migrated = PlayerSmallEncounterState.fromTag(legacy);
        CompoundTag migratedTag = migrated.toTag();
        check.expect(migrated.schemaVersion() == 2
                        && migrated.sites().containsKey("stagnant_hollow")
                        && "unfinished".equals(migrated.latest().result())
                        && "unfinished".equals(migrated.recordFor("stagnant_hollow").result())
                        && "leave".equals(migratedTag.getCompound("sites").getCompound("stagnant_hollow").getString("choice")),
                "player_small_encounter: rootだけの旧データはstagnant_hollowへ索引化して読む");
        check.expect("unfinished".equals(migratedTag.getString("result"))
                        && migratedTag.getLong("last_small_compass_game_time") == 50L
                        && "keep-small-root".equals(migratedTag.getString("future_small_root")),
                "player_small_encounter: root互換投影とroot未知キーが残る");

        PlayerSmallEncounterState.EncounterRecord moonlit = new PlayerSmallEncounterState.EncounterRecord(
                "moonlit_trial", "witnessed_end", "end", false, false, true, "",
                200L, 0L, 0L, com.understory.save.UnknownTagFields.empty());
        PlayerSmallEncounterState twoSites = migrated.withSiteRecord(moonlit);
        CompoundTag twoSitesTag = twoSites.toTag();
        CompoundTag indexed = twoSitesTag.getCompound("sites");
        check.expect("moonlit_trial".equals(twoSitesTag.getString("site"))
                        && "witnessed_end".equals(twoSitesTag.getString("result"))
                        && "unfinished".equals(indexed.getCompound("stagnant_hollow").getString("result"))
                        && indexed.getCompound("stagnant_hollow").getBoolean("unfinished_page")
                        && "witnessed_end".equals(indexed.getCompound("moonlit_trial").getString("result"))
                        && indexed.getCompound("moonlit_trial").getLong("completed_game_time") == 200L,
                "player_small_encounter: 複数siteを別々に保ちrootは最新site投影になる");
        PlayerSmallEncounterState emitted = twoSites.withCompassEmitted("stagnant_hollow", 300L);
        CompoundTag emittedTag = emitted.toTag();
        check.expect("moonlit_trial".equals(emittedTag.getString("site"))
                        && emittedTag.getLong("last_small_compass_game_time") == 300L
                        && emittedTag.getCompound("sites").getCompound("stagnant_hollow")
                                .getLong("last_small_compass_game_time") == 300L
                        && !emittedTag.getCompound("sites").getCompound("moonlit_trial")
                                .contains("last_small_compass_game_time"),
                "player_small_encounter: コンパス時刻はroot投影を最新遭遇からずらさず該当siteへ残る");

        CompoundTag variants = new CompoundTag();
        CompoundTag sites = new CompoundTag();
        CompoundTag other = new CompoundTag();
        other.putString("site", "future_hollow");
        other.putString("result", "reclaimed");
        other.putString("choice", "end");
        other.putLong("completed_game_time", 400L);
        CompoundTag nestedUnknown = new CompoundTag();
        nestedUnknown.putString("inner", "keep-nested-site");
        other.put("future_site_nested", nestedUnknown);
        sites.put("future_hollow", other);
        sites.putString("broken_site", "not-a-record");
        variants.put("sites", sites);
        variants.putString("future_small_variant", "keep-variant");
        PlayerSmallEncounterState variantState = PlayerSmallEncounterState.fromTag(variants);
        CompoundTag variantSaved = variantState.toTag();
        check.expect("keep-nested-site".equals(variantSaved.getCompound("sites")
                        .getCompound("future_hollow").getCompound("future_site_nested").getString("inner"))
                        && "not-a-record".equals(variantSaved.getCompound("sites").getString("broken_site"))
                        && "keep-variant".equals(variantSaved.getString("future_small_variant")),
                "player_small_encounter: site内未知キーと型不正site要素を落とさない");
        PlayerSmallEncounterState rewrittenVariant = variantState.withSiteRecord(
                new PlayerSmallEncounterState.EncounterRecord(
                        "future_hollow", "unfinished", "leave", true, false, true, "",
                        0L, 450L, 0L, com.understory.save.UnknownTagFields.empty()));
        CompoundTag rewrittenVariantTag = rewrittenVariant.toTag();
        check.expect("unfinished".equals(rewrittenVariantTag.getCompound("sites")
                        .getCompound("future_hollow").getString("result"))
                        && "keep-nested-site".equals(rewrittenVariantTag.getCompound("sites")
                        .getCompound("future_hollow").getCompound("future_site_nested").getString("inner")),
                "player_small_encounter: 既存siteをtyped更新しても未知キーを引き継ぐ");

        PlayerSmallEncounterState completedAfterUnfinished = migrated.withSiteRecord(
                new PlayerSmallEncounterState.EncounterRecord(
                        "stagnant_hollow", "reclaimed", "end", false, true, false, "delivery-1",
                        200L, 0L, 0L, com.understory.save.UnknownTagFields.empty()));
        check.expect(completedAfterUnfinished.recordFor("stagnant_hollow").completedGameTime() == 200L
                        && completedAfterUnfinished.recordFor("stagnant_hollow").unfinishedSinceGameTime() == 100L,
                "player_small_encounter: 完了しても未完開始時刻を消さない");
        PlayerSmallEncounterState unfinishedAgain = completedAfterUnfinished.withSiteRecord(
                new PlayerSmallEncounterState.EncounterRecord(
                        "stagnant_hollow", "unfinished", "leave", true, true, false, "delivery-1",
                        0L, 300L, 0L, com.understory.save.UnknownTagFields.empty()));
        check.expect(unfinishedAgain.recordFor("stagnant_hollow").completedGameTime() == 200L
                        && unfinishedAgain.recordFor("stagnant_hollow").unfinishedSinceGameTime() == 300L,
                "player_small_encounter: 再び未完へ戻っても完了時刻を消さない");

        CompoundTag staleProjection = new CompoundTag();
        staleProjection.putString("site", "older_hollow");
        staleProjection.putString("result", "reclaimed");
        staleProjection.putLong("completed_game_time", 100L);
        CompoundTag staleSites = new CompoundTag();
        CompoundTag older = new CompoundTag();
        older.putString("site", "older_hollow");
        older.putString("result", "reclaimed");
        older.putLong("completed_game_time", 100L);
        CompoundTag newer = new CompoundTag();
        newer.putString("site", "newer_hollow");
        newer.putString("result", "unfinished");
        newer.putBoolean("unfinished_page", true);
        newer.putLong("unfinished_since_game_time", 400L);
        staleSites.put("older_hollow", older);
        staleSites.put("newer_hollow", newer);
        staleProjection.put("sites", staleSites);
        CompoundTag staleProjectionSaved = PlayerSmallEncounterState.fromTag(staleProjection).toTag();
        check.expect("newer_hollow".equals(staleProjectionSaved.getString("site"))
                        && "unfinished".equals(staleProjectionSaved.getString("result")),
                "player_small_encounter: sites正本の最新recordからroot投影を再構成する");

        CompoundTag malformedContainer = new CompoundTag();
        malformedContainer.putString("sites", "sites-is-not-a-compound");
        CompoundTag malformedSaved = PlayerSmallEncounterState.fromTag(malformedContainer).toTag();
        check.expect("sites-is-not-a-compound".equals(malformedSaved.getString("sites")),
                "player_small_encounter: sitesコンテナ自体の型不正値も再保存まで残す");

        CompoundTag futureSmall = new CompoundTag();
        futureSmall.putInt("schema_version", 3);
        futureSmall.putString("result", "reclaimed");
        futureSmall.putString("future_v2_small", "keep-small-v2");
        CompoundTag futureSmallSaved = PlayerSmallEncounterState.fromTag(futureSmall).toTag();
        check.expect(futureSmallSaved.getInt("schema_version") == 3
                        && "keep-small-v2".equals(futureSmallSaved.getString("future_v2_small")),
                "player_small_encounter: 未来版schemaを保持する");
        CompoundTag malformedSmallSchema = new CompoundTag();
        malformedSmallSchema.putString("schema_version", "broken");
        malformedSmallSchema.putString("result", "unfinished");
        CompoundTag repairedSmall = PlayerSmallEncounterState.fromTag(malformedSmallSchema).toTag();
        check.expect(repairedSmall.getTagType("schema_version") == Tag.TAG_INT
                        && repairedSmall.getInt("schema_version") == 2
                        && "unfinished".equals(repairedSmall.getString("result")),
                "player_small_encounter: int以外schemaはv1として修復する");
        CompoundTag fixedCoreLegacy = new CompoundTag();
        fixedCoreLegacy.putString("site", "moonlit_trial");
        fixedCoreLegacy.putString("result", "unfinished");
        fixedCoreLegacy.putBoolean("fixed_core", true);
        fixedCoreLegacy.putString("core_delivery_id", "understory:vs32_moonlit_trial_core");
        PlayerSmallEncounterState fixedCoreState = PlayerSmallEncounterState.fromTag(fixedCoreLegacy);
        check.expect("understory:chapter01/moonlit_islet/moonlit_trial_core"
                        .equals(fixedCoreState.recordFor("moonlit_trial").coreDeliveryId())
                        && fixedCoreState.schemaVersion() == 2,
                "player_small_encounter: fixed coreだけlegacy配置IDからcanonicalへ読み替える");
        CompoundTag dynamicCoreLegacy = new CompoundTag();
        dynamicCoreLegacy.putString("site", "stagnant_hollow");
        dynamicCoreLegacy.putString("result", "unfinished");
        dynamicCoreLegacy.putString("core_delivery_id", "understory:vs32_moonlit_trial_core");
        PlayerSmallEncounterState dynamicCoreState = PlayerSmallEncounterState.fromTag(dynamicCoreLegacy);
        check.expect("understory:vs32_moonlit_trial_core"
                        .equals(dynamicCoreState.recordFor("stagnant_hollow").coreDeliveryId()),
                "player_small_encounter: fixed flagがないcoreDeliveryIdはmigration対象外のまま残す");

    }

    private static void verifyForeignLeftovers(VerificationChecker check, HolderLookup.Provider registries) {
        CompoundTag legacy = new CompoundTag();
        legacy.putString("future_leftover_root", "keep-leftover-root");
        CompoundTag sites = new CompoundTag();
        CompoundTag alpha = new CompoundTag();
        alpha.putInt("next_slot", 10);
        alpha.putString("future_site_key", "keep-alpha-site");
        ListTag itemSlots = new ListTag();

        CompoundTag validItem = new CompoundTag();
        validItem.putInt("slot", 3);
        validItem = (CompoundTag) new ItemStack(Items.PAPER, 2).save(registries, validItem);
        validItem.putString("future_item_key", "keep-item-unknown");
        itemSlots.add(validItem);

        CompoundTag missingItem = new CompoundTag();
        missingItem.putInt("slot", 7);
        missingItem.putString("id", "understory:missing_legacy_item");
        missingItem.putInt("count", 1);
        itemSlots.add(missingItem);

        CompoundTag unknownComponentItem = new CompoundTag();
        unknownComponentItem.putInt("slot", 9);
        unknownComponentItem.putString("id", "minecraft:paper");
        unknownComponentItem.putInt("count", 1);
        CompoundTag components = new CompoundTag();
        components.putInt("understory:future_component", 5);
        unknownComponentItem.put("components", components);
        itemSlots.add(unknownComponentItem);

        CompoundTag malformedItem = new CompoundTag();
        malformedItem.putString("id", "minecraft:paper");
        malformedItem.putInt("count", 1);
        itemSlots.add(malformedItem);

        alpha.put("item_slots", itemSlots);
        sites.put("alpha", alpha);
        sites.putString("broken_site", "not-a-leftover-site");
        legacy.put("sites", sites);

        PlayerForeignLeftoversState state = PlayerForeignLeftoversState.fromTag(legacy);
        PlayerForeignLeftoversState.SiteRecord alphaState = state.site("alpha");
        CompoundTag saved = state.toTag();
        CompoundTag savedAlpha = saved.getCompound("sites").getCompound("alpha");
        ListTag savedItems = savedAlpha.getList("item_slots", Tag.TAG_COMPOUND);
        check.expect(state.schemaVersion() == 1 && saved.getInt("schema_version") == 1
                        && alphaState.nextSlot() == 10 && savedAlpha.getInt("next_slot") == 10,
                "player_foreign_leftovers: schema=1を書きnext_slotを詰め直さず往復する");
        check.expect(alphaState.items().containsKey(3) && alphaState.items().containsKey(7)
                        && alphaState.items().containsKey(9)
                        && itemEntry(savedItems, 3) != null && itemEntry(savedItems, 7) != null
                        && itemEntry(savedItems, 9) != null,
                "player_foreign_leftovers: 既存slotが詰め直しなく保たれる");
        check.expect(alphaState.stackAt(3, registries).map(stack -> stack.is(Items.PAPER) && stack.getCount() == 2).orElse(false),
                "player_foreign_leftovers: 有効なItemStackは利用時にregistry付きparseできる");
        check.expect("understory:missing_legacy_item".equals(itemEntry(savedItems, 7).getString("id"))
                        && itemEntry(savedItems, 9).getCompound("components").getInt("understory:future_component") == 5
                        && "keep-item-unknown".equals(itemEntry(savedItems, 3).getString("future_item_key")),
                "player_foreign_leftovers: missing item・未知component・item内未知キーを落とさない");
        check.expect(savedItems.size() == 4 && savedItems.stream()
                        .filter(CompoundTag.class::isInstance)
                        .map(CompoundTag.class::cast)
                        .anyMatch(item -> !item.contains("slot") && "minecraft:paper".equals(item.getString("id"))),
                "player_foreign_leftovers: slotを読めないitem要素もrawのまま残る");
        check.expect("keep-alpha-site".equals(savedAlpha.getString("future_site_key"))
                        && "not-a-leftover-site".equals(saved.getCompound("sites").getString("broken_site"))
                        && "keep-leftover-root".equals(saved.getString("future_leftover_root")),
                "player_foreign_leftovers: site/root未知キーと型不正site要素を落とさない");

        CompoundTag malformedContainers = new CompoundTag();
        CompoundTag malformedSites = new CompoundTag();
        CompoundTag malformedSite = new CompoundTag();
        malformedSite.putString("item_slots", "not-a-list");
        malformedSites.put("alpha", malformedSite);
        CompoundTag wrongElementSite = new CompoundTag();
        ListTag wrongElementItems = new ListTag();
        wrongElementItems.add(StringTag.valueOf("not-an-item-entry"));
        wrongElementSite.put("item_slots", wrongElementItems);
        malformedSites.put("beta", wrongElementSite);
        malformedContainers.put("sites", malformedSites);
        CompoundTag malformedSaved = PlayerForeignLeftoversState.fromTag(malformedContainers).toTag();
        check.expect("not-a-list".equals(malformedSaved.getCompound("sites").getCompound("alpha").getString("item_slots")),
                "player_foreign_leftovers: item_slotsコンテナ自体の型不正値も再保存まで残す");
        check.expect(malformedSaved.getCompound("sites").getCompound("beta")
                        .getList("item_slots", Tag.TAG_STRING).size() == 1
                        && "not-an-item-entry".equals(malformedSaved.getCompound("sites").getCompound("beta")
                        .getList("item_slots", Tag.TAG_STRING).getString(0)),
                "player_foreign_leftovers: item_slots内の期待型でない要素列も再保存まで残す");
        CompoundTag malformedSitesContainer = new CompoundTag();
        malformedSitesContainer.putString("sites", "root-sites-is-not-a-compound");
        CompoundTag malformedSitesSaved = PlayerForeignLeftoversState.fromTag(malformedSitesContainer).toTag();
        check.expect("root-sites-is-not-a-compound".equals(malformedSitesSaved.getString("sites")),
                "player_foreign_leftovers: sitesコンテナ自体の型不正値も再保存まで残す");

        CompoundTag futureLeftovers = new CompoundTag();
        futureLeftovers.putInt("schema_version", 2);
        futureLeftovers.putString("future_v2_leftover", "keep-leftover-v2");
        CompoundTag futureLeftoversSaved = PlayerForeignLeftoversState.fromTag(futureLeftovers).toTag();
        check.expect(futureLeftoversSaved.getInt("schema_version") == 2
                        && "keep-leftover-v2".equals(futureLeftoversSaved.getString("future_v2_leftover")),
                "player_foreign_leftovers: 未来版schemaを保持する");
        CompoundTag malformedLeftoverSchema = new CompoundTag();
        malformedLeftoverSchema.putString("schema_version", "broken");
        CompoundTag repairedLeftovers = PlayerForeignLeftoversState.fromTag(malformedLeftoverSchema).toTag();
        check.expect(repairedLeftovers.getTagType("schema_version") == Tag.TAG_INT
                        && repairedLeftovers.getInt("schema_version") == 1,
                "player_foreign_leftovers: int以外schemaはv1として修復する");
    }

    private static CompoundTag itemEntry(ListTag list, int slot) {
        for (int index = 0; index < list.size(); index++) {
            CompoundTag item = list.getCompound(index);
            if (item.getInt("slot") == slot) {
                return item;
            }
        }
        return null;
    }


    private static void verifyNomi(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("met", true);
        legacy.putBoolean("foreign_route", true);
        legacy.putBoolean("foreign_recipe_pending", true);
        legacy.putBoolean("motion_initialized", true);
        legacy.putDouble("anchor_x", 12.5D);
        legacy.putDouble("anchor_z", -8.25D);
        legacy.putLong("still_since", 100L);
        legacy.putString("last_cell", "1:2");
        legacy.putString("visited_cells", "0:2,1:2,0:2");
        legacy.putLong("trail_started", 90L);
        legacy.putInt("loop_reentries", 2);
        legacy.putLong("lost_since", 140L);
        legacy.putInt("recovery_stage", 3);
        legacy.putDouble("lost_x", 33.5D);
        legacy.putDouble("lost_z", 44.5D);
        legacy.putString("entity_uuid", "9f037e09-c0cb-3564-9bb9-efaa6e53acce");
        legacy.putString("custom_name", "ホタル");
        legacy.putBoolean("salvage_log_started", true);
        legacy.putLong("last_sniff_game_time", 160L);
        legacy.putString("last_message_key", "sniff_own");
        legacy.putString("last_message", "ノミ「これ、あんたが捨てたやつだ。……覚えてるか？」");
        legacy.putBoolean("said_meeting", true);
        legacy.putBoolean("sniffed_own", true);
        legacy.putBoolean("said_stagnation", false);
        legacy.putBoolean("sniffed_other", true);

        CompoundTag records = new CompoundTag();
        CompoundTag paper = new CompoundTag();
        paper.putLong("first_game_time", 10L);
        paper.putInt("count", 3);
        paper.putLong("last_game_time", 20L);
        paper.putString("last_origin_kind", "own");
        paper.putString("future_record_key", "keep-paper-record");
        CompoundTag nestedUnknown = new CompoundTag();
        nestedUnknown.putString("inner", "keep-nested-record");
        paper.put("future_record_nested", nestedUnknown);
        records.put("minecraft:paper", paper);
        CompoundTag missing = new CompoundTag();
        missing.putLong("first_game_time", 30L);
        missing.putInt("count", 1);
        missing.putLong("last_game_time", 30L);
        missing.putString("last_origin_kind", "other");
        records.put("understory:missing_future_item", missing);
        legacy.put("salvage_records", records);
        legacy.putString("future_nomi_root", "keep-nomi-root");

        PlayerNomiState state = PlayerNomiState.fromTag(legacy);
        CompoundTag saved = state.toTag();
        check.expect(state.schemaVersion() == 2 && saved.getInt("schema_version") == 2
                        && state.lostZoneCounts().isEmpty() && !saved.contains("lost_zone_counts"),
                "player_nomi: 未版legacyをschema v2へ移し旧cell履歴からzone発火回数を捏造しない");
        check.expect(saved.getBoolean("met") && saved.getBoolean("foreign_route")
                        && saved.getBoolean("foreign_recipe_pending")
                        && saved.getBoolean("motion_initialized")
                        && saved.getDouble("anchor_x") == 12.5D && saved.getDouble("anchor_z") == -8.25D
                        && saved.getLong("still_since") == 100L
                        && "1:2".equals(saved.getString("last_cell"))
                        && saved.getLong("trail_started") == 90L
                        && saved.getInt("loop_reentries") == 2
                        && saved.getLong("lost_since") == 140L
                        && saved.getInt("recovery_stage") == 3
                        && saved.getDouble("lost_x") == 33.5D && saved.getDouble("lost_z") == 44.5D,
                "player_nomi: 出会い・異物経路・迷子状態の固定キーが往復する");
        check.expect("0:2,1:2,0:2".equals(saved.getString("visited_cells"))
                        && state.motion().visitedCells().equals(List.of("0:2", "1:2", "0:2")),
                "player_nomi: visited_cellsの順序と重複を既存CSV形で往復する");
        check.expect("9f037e09-c0cb-3564-9bb9-efaa6e53acce".equals(saved.getString("entity_uuid"))
                        && "ホタル".equals(saved.getString("custom_name"))
                        && saved.getBoolean("salvage_log_started")
                        && saved.getLong("last_sniff_game_time") == 160L
                        && "sniff_own".equals(saved.getString("last_message_key"))
                        && saved.getString("last_message").startsWith("ノミ「これ、あんたが捨てた"),
                "player_nomi: 命名・entity UUID・記録開始・最終メッセージが往復する");
        List<String> dynamicKeys = List.copyOf(saved.getAllKeys()).stream()
                .filter(key -> key.startsWith("said_") || key.startsWith("sniffed_"))
                .toList();
        check.expect(dynamicKeys.size() == 4
                        && dynamicKeys.containsAll(List.of("said_meeting", "sniffed_own", "said_stagnation", "sniffed_other"))
                        && saved.getBoolean("said_meeting") && saved.getBoolean("sniffed_own")
                        && !saved.getBoolean("said_stagnation") && saved.getBoolean("sniffed_other"),
                "player_nomi: said_*/sniffed_*の件数・キー・真偽値が往復する");
        CompoundTag savedRecords = saved.getCompound("salvage_records");
        check.expect(savedRecords.getAllKeys().size() == 2
                        && savedRecords.contains("minecraft:paper")
                        && savedRecords.contains("understory:missing_future_item"),
                "player_nomi: salvage_recordsのitem id件数と内容が往復する");
        CompoundTag savedPaper = savedRecords.getCompound("minecraft:paper");
        CompoundTag savedMissing = savedRecords.getCompound("understory:missing_future_item");
        check.expect(savedPaper.getLong("first_game_time") == 10L && savedPaper.getInt("count") == 3
                        && savedPaper.getLong("last_game_time") == 20L
                        && "own".equals(savedPaper.getString("last_origin_kind"))
                        && savedMissing.getInt("count") == 1
                        && "other".equals(savedMissing.getString("last_origin_kind")),
                "player_nomi: salvage_recordsのfirst/count/last/originが型付きで往復する");
        check.expect("keep-paper-record".equals(savedPaper.getString("future_record_key"))
                        && "keep-nested-record".equals(savedPaper.getCompound("future_record_nested").getString("inner"))
                        && "keep-nomi-root".equals(saved.getString("future_nomi_root")),
                "player_nomi: salvage record内未知キーとroot未知キーを落とさない");

        CompoundTag schemaV2 = saved.copy();
        schemaV2.putLong("timer_game_time", 880L);
        schemaV2.putString("lost_zone", "moon_forest:moon_view_hut");
        schemaV2.putString("lost_trigger", "dwell_90s");
        schemaV2.putString("last_recovery_via", "env_represent");
        CompoundTag zoneCounts = new CompoundTag();
        zoneCounts.putInt("moon_forest:moon_view_hut", 2);
        zoneCounts.putString("broken_zone_entry", "keep-malformed-zone-count");
        schemaV2.put("lost_zone_counts", zoneCounts);
        PlayerNomiState schemaV2State = PlayerNomiState.fromTag(schemaV2);
        CompoundTag schemaV2Saved = schemaV2State.toTag();
        check.expect(schemaV2State.schemaVersion() == 2
                        && schemaV2State.motion().timerGameTime() == 880L
                        && "moon_forest:moon_view_hut".equals(schemaV2State.motion().lostZone())
                        && "dwell_90s".equals(schemaV2State.motion().lostTrigger())
                        && schemaV2State.lostZoneCount("moon_forest:moon_view_hut") == 2
                        && "env_represent".equals(schemaV2State.lastRecoveryVia())
                        && schemaV2Saved.getCompound("lost_zone_counts").getInt("moon_forest:moon_view_hut") == 2
                        && "keep-malformed-zone-count".equals(schemaV2Saved.getCompound("lost_zone_counts").getString("broken_zone_entry")),
                "player_nomi: schema v2のtimer/lost_zone/trigger/recovery via/zone発火回数と不正entryを往復する");
        CompoundTag malformedZoneCountContainer = new CompoundTag();
        malformedZoneCountContainer.putString("lost_zone_counts", "counts-is-not-a-compound");
        CompoundTag malformedZoneCountContainerSaved = PlayerNomiState.fromTag(malformedZoneCountContainer).toTag();
        check.expect("counts-is-not-a-compound".equals(malformedZoneCountContainerSaved.getString("lost_zone_counts")),
                "player_nomi: lost_zone_countsコンテナ自体の型不正値も再保存まで残す");

        PlayerNomiState.Editor zoneEditor = PlayerNomiState.EMPTY.edit();
        zoneEditor.incrementLostZoneCount("moon_forest:moon_view_hut");
        zoneEditor.incrementLostZoneCount("moon_forest:moon_view_hut");
        PlayerNomiState zoneRoundTrip = PlayerNomiState.fromTag(zoneEditor.build().toTag());
        check.expect(zoneRoundTrip.schemaVersion() == 2
                        && zoneRoundTrip.lostZoneCount("moon_forest:moon_view_hut") == 2,
                "player_nomi: zone発火回数は再起動相当の保存往復でも残る");

        PlayerNomiState.Editor update = state.edit();
        update.recordSalvage("minecraft:paper", 2, 99L, "other");
        update.setSaid("future_place", true);
        PlayerNomiState updated = update.build();
        CompoundTag updatedTag = updated.toTag();
        CompoundTag updatedPaper = updatedTag.getCompound("salvage_records").getCompound("minecraft:paper");
        check.expect(updatedPaper.getLong("first_game_time") == 10L && updatedPaper.getInt("count") == 5
                        && updatedPaper.getLong("last_game_time") == 99L
                        && "other".equals(updatedPaper.getString("last_origin_kind"))
                        && "keep-paper-record".equals(updatedPaper.getString("future_record_key"))
                        && updatedTag.getBoolean("said_future_place"),
                "player_nomi: typed更新で件数と由来を進めても初回時刻と未知キーを消さない");

        PlayerNomiState.Editor zeroTime = PlayerNomiState.EMPTY.edit();
        zeroTime.recordSalvage("minecraft:paper", 2, 0L, "own");
        zeroTime.recordSalvage("minecraft:paper", 3, 5L, "other");
        PlayerNomiState zeroTimeState = zeroTime.build();
        check.expect(zeroTimeState.salvageRecord("minecraft:paper").firstGameTime() == 0L
                        && zeroTimeState.salvageRecord("minecraft:paper").count() == 5
                        && zeroTimeState.salvageRecord("minecraft:paper").lastGameTime() == 5L,
                "player_nomi: gameTime 0で始まった初回拾得時刻を2回目で上書きしない");

        CompoundTag emptyVisited = new CompoundTag();
        emptyVisited.putString("visited_cells", "");
        CompoundTag emptyVisitedSaved = PlayerNomiState.fromTag(emptyVisited).toTag();
        check.expect(emptyVisitedSaved.contains("visited_cells", Tag.TAG_STRING)
                        && "".equals(emptyVisitedSaved.getString("visited_cells")),
                "player_nomi: 明示された空のvisited_cellsも既存v1どおり落とさない");

        CompoundTag malformedDynamics = new CompoundTag();
        malformedDynamics.putBoolean("said_valid", true);
        malformedDynamics.putString("said_broken", "not-a-boolean");
        malformedDynamics.putBoolean("sniffed_valid", false);
        CompoundTag brokenSniffed = new CompoundTag();
        brokenSniffed.putString("raw", "keep-sniffed-raw");
        malformedDynamics.put("sniffed_broken", brokenSniffed);
        malformedDynamics.putString("met", "met-is-not-a-boolean");
        malformedDynamics.putInt("visited_cells", 7);
        CompoundTag malformedDynamicSaved = PlayerNomiState.fromTag(malformedDynamics).toTag();
        check.expect(malformedDynamicSaved.getBoolean("said_valid")
                        && !malformedDynamicSaved.getBoolean("sniffed_valid")
                        && "not-a-boolean".equals(malformedDynamicSaved.getString("said_broken"))
                        && "keep-sniffed-raw".equals(malformedDynamicSaved.getCompound("sniffed_broken").getString("raw")),
                "player_nomi: said_*/sniffed_*の型不正値を落とさない");
        check.expect("met-is-not-a-boolean".equals(malformedDynamicSaved.getString("met"))
                        && malformedDynamicSaved.getInt("visited_cells") == 7,
                "player_nomi: 固定キーの型不正値もcanonical defaultで影付けしない");

        CompoundTag numericCompatible = new CompoundTag();
        numericCompatible.putInt("still_since", 5);
        numericCompatible.putInt("said_numeric_flag", 1);
        CompoundTag numericRecords = new CompoundTag();
        CompoundTag numericPaper = new CompoundTag();
        numericPaper.putLong("count", 2L);
        numericRecords.put("minecraft:paper", numericPaper);
        numericCompatible.put("salvage_records", numericRecords);
        CompoundTag numericCompatibleSaved = PlayerNomiState.fromTag(numericCompatible).toTag();
        check.expect(numericCompatibleSaved.getTagType("still_since") == Tag.TAG_LONG
                        && numericCompatibleSaved.getLong("still_since") == 5L
                        && numericCompatibleSaved.getBoolean("said_numeric_flag")
                        && numericCompatibleSaved.getCompound("salvage_records")
                                .getCompound("minecraft:paper").getInt("count") == 2,
                "player_nomi: v1のget*相当である数値型互換は意味を保ってcanonical型へ書き直す");

        CompoundTag malformedRecords = new CompoundTag();
        CompoundTag container = new CompoundTag();
        CompoundTag valid = new CompoundTag();
        valid.putLong("first_game_time", 0L);
        valid.putInt("count", 2);
        valid.putLong("last_game_time", 50L);
        valid.putString("last_origin_kind", "own");
        container.put("minecraft:paper", valid);
        container.putString("minecraft:scalar_entry", "raw-scalar-entry");
        CompoundTag wrongField = new CompoundTag();
        wrongField.putLong("first_game_time", 40L);
        wrongField.putString("count", "count-is-not-int");
        wrongField.putLong("last_game_time", 50L);
        wrongField.putString("future_raw", "keep-wrong-field-entry");
        container.put("minecraft:wrong_field", wrongField);
        malformedRecords.put("salvage_records", container);
        PlayerNomiState malformedRecordsState = PlayerNomiState.fromTag(malformedRecords);
        CompoundTag malformedRecordsSaved = malformedRecordsState.toTag();
        CompoundTag malformedRecordsContainer = malformedRecordsSaved.getCompound("salvage_records");
        check.expect("raw-scalar-entry".equals(malformedRecordsContainer.getString("minecraft:scalar_entry"))
                        && "count-is-not-int".equals(malformedRecordsContainer.getCompound("minecraft:wrong_field").getString("count"))
                        && "keep-wrong-field-entry".equals(malformedRecordsContainer.getCompound("minecraft:wrong_field").getString("future_raw"))
                        && malformedRecordsContainer.getCompound("minecraft:wrong_field").getLong("first_game_time") == 40L
                        && malformedRecordsContainer.getCompound("minecraft:wrong_field").getLong("last_game_time") == 50L
                        && malformedRecordsContainer.getCompound("minecraft:paper").getInt("count") == 2,
                "player_nomi: salvage_records内の型不正entryをvalid recordと一緒に残す");

        PlayerNomiState.Editor repairMalformed = malformedRecordsState.edit();
        repairMalformed.recordSalvage("minecraft:wrong_field", 2, 60L, "other");
        CompoundTag repairedWrongField = repairMalformed.build().toTag()
                .getCompound("salvage_records").getCompound("minecraft:wrong_field");
        check.expect(repairedWrongField.getLong("first_game_time") == 40L
                        && repairedWrongField.getInt("count") == 2
                        && repairedWrongField.getLong("last_game_time") == 60L
                        && "other".equals(repairedWrongField.getString("last_origin_kind"))
                        && "keep-wrong-field-entry".equals(repairedWrongField.getString("future_raw")),
                "player_nomi: 一部だけ型不正なrecordを拾得更新しても正常な履歴と未知キーを失わない");

        CompoundTag malformedContainer = new CompoundTag();
        malformedContainer.putString("salvage_records", "records-is-not-a-compound");
        CompoundTag malformedContainerSaved = PlayerNomiState.fromTag(malformedContainer).toTag();
        check.expect("records-is-not-a-compound".equals(malformedContainerSaved.getString("salvage_records")),
                "player_nomi: salvage_recordsコンテナ自体の型不正値も再保存まで残す");

        CompoundTag futureNomi = new CompoundTag();
        futureNomi.putInt("schema_version", 3);
        futureNomi.putString("future_v3_nomi", "keep-nomi-v3");
        CompoundTag futureNomiSaved = PlayerNomiState.fromTag(futureNomi).toTag();
        check.expect(futureNomiSaved.getInt("schema_version") == 3
                        && "keep-nomi-v3".equals(futureNomiSaved.getString("future_v3_nomi")),
                "player_nomi: 未来版schemaを保持する");
        CompoundTag malformedNomiSchema = new CompoundTag();
        malformedNomiSchema.putString("schema_version", "broken");
        malformedNomiSchema.putBoolean("met", true);
        CompoundTag repairedNomi = PlayerNomiState.fromTag(malformedNomiSchema).toTag();
        check.expect(repairedNomi.getTagType("schema_version") == Tag.TAG_INT
                        && repairedNomi.getInt("schema_version") == 2
                        && repairedNomi.getBoolean("met"),
                "player_nomi: int以外schemaはv1互換で読み現在版v2へ修復する");
    }


    private static void verifyTwiceDiscardedCompression(VerificationChecker check, net.minecraft.server.MinecraftServer server) {
        HolderLookup.Provider registries = server.registryAccess();
        ItemStack plainDirt = new ItemStack(Items.DIRT, 1);
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("分類 fixture"));
        ItemStack writableBook = new ItemStack(Items.WRITABLE_BOOK, 1);
        ItemStack writtenBook = new ItemStack(Items.WRITTEN_BOOK, 1);
        ItemStack enchantedBook = new ItemStack(Items.ENCHANTED_BOOK, 1);
        ItemStack originPaper = new ItemStack(Items.PAPER, 1);
        originPaper.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.unknown("fixture", "origin_object", ""));
        ItemStack salvagePaper = new ItemStack(Items.PAPER, 1);
        salvagePaper.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new SalvageObjectData(
                "understory:chapter01/drift_beach/molder_material_1", SalvageObjectData.INDIVIDUAL,
                Optional.empty(), Optional.empty()));
        ItemStack inherentSalvage = new ItemStack(UnderstoryItems.MOON_DEW.get(), 1);
        ItemStack bundle = new ItemStack(Items.BUNDLE, 1);
        bundle.set(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
        ItemStack bin = new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get(), 1);
        ItemStack packedShulker = new ItemStack(Items.SHULKER_BOX, 1);
        packedShulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT, 1))));
        ItemStack ordinaryContainer = new ItemStack(Items.CHEST, 1);
        ordinaryContainer.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT, 1))));
        ItemStack individualContainer = new ItemStack(Items.CHEST, 1);
        individualContainer.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(namedPaper.copy())));
        ItemStack innerContainer = new ItemStack(Items.CHEST, 1);
        innerContainer.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(namedPaper.copy())));
        ItemStack nestedContainer = new ItemStack(Items.CHEST, 1);
        nestedContainer.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(innerContainer)));
        ItemStack deepOrdinaryContainer = new ItemStack(Items.CHEST, 1);
        for (int depth = 0; depth < 5; depth++) {
            ItemStack wrapper = new ItemStack(Items.CHEST, 1);
            wrapper.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(deepOrdinaryContainer)));
            deepOrdinaryContainer = wrapper;
        }
        check.expect(!IndividualMemoryClassifier.isIndividualMemory(plainDirt)
                        && IndividualMemoryClassifier.isIndividualMemory(namedPaper)
                        && IndividualMemoryClassifier.isIndividualMemory(writableBook)
                        && IndividualMemoryClassifier.isIndividualMemory(writtenBook)
                        && IndividualMemoryClassifier.isIndividualMemory(enchantedBook)
                        && IndividualMemoryClassifier.isIndividualMemory(originPaper)
                        && IndividualMemoryClassifier.isIndividualMemory(salvagePaper)
                        && IndividualMemoryClassifier.isIndividualMemory(inherentSalvage)
                        && IndividualMemoryClassifier.isIndividualMemory(bundle)
                        && IndividualMemoryClassifier.isIndividualMemory(bin)
                        && IndividualMemoryClassifier.isIndividualMemory(packedShulker)
                        && !IndividualMemoryClassifier.isIndividualMemory(ordinaryContainer)
                        && IndividualMemoryClassifier.isIndividualMemory(individualContainer)
                        && IndividualMemoryClassifier.isIndividualMemory(nestedContainer)
                        && IndividualMemoryClassifier.isIndividualMemory(deepOrdinaryContainer),
                "twice_discarded分類fixture: 名前/書物/ enchant /由来・拾得component/梱包物/箱/個別内容の入れ子容器だけを個別正本へ分ける");

        UUID owner = UUID.fromString("7e571737-0000-4000-8000-000000000501");
        CompoundTag legacy = new CompoundTag();
        ListTag rows = new ListTag();
        rows.add(legacyTwiceRow("minecraft:dirt", owner, TwiceDiscardedData.KIND_TWICE_DISCARDED, 1L,
                stackTag(registries, new ItemStack(Items.DIRT, 7))));
        ItemStack compressedContainer = new ItemStack(Items.CHEST, 2);
        compressedContainer.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT, 3))));
        rows.add(legacyTwiceRow("minecraft:chest", owner, TwiceDiscardedData.KIND_TWICE_DISCARDED, 1L,
                stackTag(registries, compressedContainer)));
        CompoundTag sharedNamedTag = namedPaper(registries, 1, "再会紙");
        rows.add(legacyTwiceRow("minecraft:paper", owner, TwiceDiscardedData.KIND_TWICE_DISCARDED, 2L, sharedNamedTag.copy()));
        rows.add(legacyTwiceRow("minecraft:paper", owner, TwiceDiscardedData.KIND_TWICE_DISCARDED, 3L, sharedNamedTag.copy()));
        rows.add(legacyTwiceRow("minecraft:chest", owner, TwiceDiscardedData.KIND_OVERSIZED, 4L,
                stackTag(registries, new ItemStack(Items.CHEST, 1))));
        legacy.put("records", rows);
        TwiceDiscardedData migrated = TwiceDiscardedData.load(legacy, registries);
        check.expect(migrated.aggregateCount(owner, "minecraft:dirt") == 13
                        && migrated.aggregateCount(owner, "minecraft:chest") == 2
                        && migrated.records().size() == 3
                        && migrated.deduplicatedSnapshotCount() == 2,
                "twice_discarded migration: v1の普通のガラクタは種類×量へ、canonical/oversizedは個別正本へ分けて落とさない");
        String firstHash = migrated.records().get(0).snapshotHash();
        String secondHash = migrated.records().get(1).snapshotHash();
        check.expect(firstHash.equals(secondHash)
                        && migrated.records().get(0).itemStack(registries).isPresent()
                        && migrated.records().get(2).itemStack(registries).map(stack -> stack.is(Items.CHEST)).orElse(false),
                "twice_discarded migration: 同一itemTagをdedupしoversizedも再会物品として読める");
        CompoundTag saved = migrated.save(new CompoundTag(), registries);
        ListTag snapshotRows = saved.getList("snapshots", Tag.TAG_COMPOUND);
        boolean referenceCountTwo = false;
        boolean serializedBytesPositive = false;
        for (int index = 0; index < snapshotRows.size(); index++) {
            CompoundTag row = snapshotRows.getCompound(index);
            referenceCountTwo |= row.getInt("reference_count") == 2;
            serializedBytesPositive |= row.getInt("serialized_bytes") > 0;
        }
        boolean recordRowsCompact = saved.getList("records", Tag.TAG_COMPOUND).stream()
                .map(tag -> (CompoundTag) tag)
                .allMatch(row -> !row.contains("item_snapshot") && !row.getString("snapshot_hash").isEmpty());
        check.expect(snapshotRows.size() == 2 && referenceCountTwo && serializedBytesPositive && recordRowsCompact
                        && migrated.snapshotStorageBytes() > 0,
                "twice_discarded保存fixture: snapshot byte・件数・reference count・dedup効果を保存形から計測できる");
        TwiceDiscardedData roundTrip = TwiceDiscardedData.load(saved, registries);
        check.expect(roundTrip.aggregateCount(owner, "minecraft:dirt") == 13
                        && roundTrip.aggregateCount(owner, "minecraft:chest") == 2
                        && roundTrip.records().size() == 3
                        && roundTrip.deduplicatedSnapshotCount() == 2
                        && roundTrip.records().get(0).itemStack(registries).isPresent(),
                "twice_discarded schema v2: aggregate・dedup snapshot・canonical recordが保存再起動往復する");
        CompoundTag future = saved.copy();
        future.putInt("schema_version", TwiceDiscardedData.CURRENT_SCHEMA_VERSION + 1);
        check.expect(TwiceDiscardedData.load(future, registries).schemaVersion() == TwiceDiscardedData.CURRENT_SCHEMA_VERSION + 1,
                "twice_discarded schema v2: 未来版は現在版へ黙って押し戻さず判断可能に残す");
    }

    private static void verifyPlacementIdMigrations(VerificationChecker check, net.minecraft.server.MinecraftServer server) {
        HolderLookup.Provider registries = server.registryAccess();
        UUID playerA = UUID.fromString("7e571737-0000-4000-8000-000000000101");
        UUID playerB = UUID.fromString("7e571737-0000-4000-8000-000000000102");

        String legacyMaterial1 = "understory:vs20_molder_material_1";
        String canonicalMaterial1 = "understory:chapter01/drift_beach/molder_material_1";
        String legacyMaterial2 = "understory:vs20_molder_material_2";
        String canonicalMaterial2 = "understory:chapter01/drift_beach/molder_material_2";
        check.expect(legacyMaterial1.equals(com.understory.content.PlacementIdMigration.deterministicGameplayKey(canonicalMaterial1))
                        && "origin_delivery:dynamic".equals(com.understory.content.PlacementIdMigration.deterministicGameplayKey("origin_delivery:dynamic")),
                "migration seed: canonical配置の抽選/巡回keyは旧IDへ安定化し動的IDは変えない");

        CompoundTag placementLegacy = new CompoundTag();
        placementLegacy.putInt("schema_version", 4);
        ListTag placementRows = new ListTag();
        placementRows.add(placementRow(legacyMaterial1, true, false, false, playerA, 100L, 111L, playerA));
        placementRows.add(placementRow(canonicalMaterial1, false, true, true, playerB, 50L, 222L, playerB));
        placementRows.add(placementRow(legacyMaterial2, true, false, false, playerA, 100L, 333L, playerA));
        placementRows.add(placementRow(canonicalMaterial2, true, false, false, playerB, 100L, 444L, playerB));
        placementLegacy.put("placements", placementRows);
        com.understory.salvage.ContentPlacementData placements =
                com.understory.salvage.ContentPlacementData.load(placementLegacy, registries);
        CompoundTag placementSaved = placements.save(new CompoundTag(), registries);
        check.expect(!placements.takenView().containsKey(legacyMaterial1)
                        && placements.isMaterialized(canonicalMaterial1)
                        && placements.isSuperseded(canonicalMaterial1)
                        && placements.isDefeated(canonicalMaterial1)
                        && placements.hasAcquired(canonicalMaterial1, playerA)
                        && placements.hasAcquired(canonicalMaterial1, playerB)
                        && placements.takenBy(canonicalMaterial1).map(playerB::equals).orElse(false)
                        && placements.materializedPosition(canonicalMaterial1).map(pos -> pos == 222L).orElse(false)
                        && placementSaved.getInt("schema_version") == 6,
                "content_placements v6: legacy/canonical rowをmergeしUUID union・状態OR・早いtaken_at・canonical位置を残す");
        check.expect(placements.takenBy(canonicalMaterial2).map(playerB::equals).orElse(false),
                "content_placements v6: taken_atが同じ衝突ではcanonical rowを優先する");

        UUID generationOwner = UUID.fromString("7e571737-0000-4000-8000-000000000103");
        String paperBase = com.understory.salvage.ContentPlacementIds.discardObjectBase(generationOwner, "l1_bin", "minecraft:paper");
        String largeBase = com.understory.salvage.ContentPlacementIds.discardObjectBase(generationOwner, "molder_material", "understory:molder_plank");
        CompoundTag generationLegacy = new CompoundTag();
        generationLegacy.putInt("schema_version", 5);
        ListTag generationRows = new ListTag();
        generationRows.add(placementRow(paperBase + ":1", true, true, false, null, 0L, 101L, playerA));
        generationRows.add(placementRow(paperBase + ":2", true, false, false, playerA, 200L, 102L, playerA));
        generationRows.add(placementRow(paperBase + ":4", true, true, false, null, 0L, 104L, playerA));
        generationRows.add(placementRow(paperBase + ":5", true, false, false, null, 0L, 105L, playerA));
        generationRows.add(placementRow(paperBase + ":broken", true, false, false, null, 0L, 106L, playerA));
        generationRows.add(placementRow(paperBase + ":2147483648", true, false, false, null, 0L, 107L, playerA));
        generationRows.add(placementRow(largeBase + ":2147483646", true, true, false, null, 0L, 108L, playerA));
        generationRows.add(placementRow(largeBase + ":2147483647", true, false, false, null, 0L, 109L, playerA));
        generationLegacy.put("placements", generationRows);
        ListTag impossibleLegacySummaries = new ListTag();
        CompoundTag impossibleLegacySummary = new CompoundTag();
        impossibleLegacySummary.putString("base_id", paperBase);
        impossibleLegacySummary.putInt("max_taken_generation", 99);
        impossibleLegacySummary.putInt("max_superseded_generation", 99);
        impossibleLegacySummaries.add(impossibleLegacySummary);
        generationLegacy.put("discard_object_generations", impossibleLegacySummaries);
        com.understory.salvage.ContentPlacementData generationMigrated =
                com.understory.salvage.ContentPlacementData.load(generationLegacy, registries);
        java.util.List<String> paperRows = generationMigrated.placementIdsWithPrefix(paperBase + ":");
        java.util.List<String> largeRows = generationMigrated.placementIdsWithPrefix(largeBase + ":");
        CompoundTag generationSaved = generationMigrated.save(new CompoundTag(), registries);
        check.expect(generationSaved.getInt("schema_version") == 6
                        && generationMigrated.discardObjectGenerationSummaryCount() == 2
                        && generationMigrated.discardObjectMaxTakenGeneration(paperBase).orElseThrow() == 2
                        && generationMigrated.discardObjectMaxSupersededGeneration(paperBase).orElseThrow() == 4
                        && generationMigrated.isTaken(paperBase + ":1")
                        && generationMigrated.isTaken(paperBase + ":2")
                        && !generationMigrated.isTaken(paperBase + ":5")
                        && generationMigrated.isSuperseded(paperBase + ":3")
                        && generationMigrated.isSuperseded(paperBase + ":4")
                        && !generationMigrated.isSuperseded(paperBase + ":5")
                        && generationMigrated.latestTakenGeneration(paperBase + ":").orElseThrow() == 2
                        && generationMigrated.latestMaterializedGeneration(paperBase + ":").orElseThrow() == 5
                        && paperRows.size() == 2
                        && paperRows.contains(paperBase + ":5")
                        && paperRows.contains(paperBase + ":broken")
                        && generationMigrated.isSuperseded(paperBase + ":broken")
                        && generationMigrated.isSuperseded(paperBase + ":2147483648")
                        && !paperRows.contains(paperBase + ":2147483648")
                        && !paperRows.contains(paperBase + ":1")
                        && !paperRows.contains(paperBase + ":2")
                        && !paperRows.contains(paperBase + ":4")
                        && generationSaved.getList("discard_object_generations", Tag.TAG_COMPOUND).size() == 2,
                "content_placements v6: namespaceつきitemIdの世代行をceilingへ圧縮し現行と壊れたsuffix行だけ残しoverflow行を除去する");
        check.expect(generationMigrated.discardObjectMaxSupersededGeneration(largeBase).orElseThrow() == 2147483646
                        && generationMigrated.latestMaterializedGeneration(largeBase + ":").orElseThrow() == 2147483647
                        && largeRows.equals(java.util.List.of(largeBase + ":2147483647")),
                "content_placements v6: int上限近くの大きなgenerationをoverflowさせずに読み現行行だけ残す");

        CompoundTag corruptV6 = new CompoundTag();
        corruptV6.putInt("schema_version", 6);
        ListTag corruptRows = new ListTag();
        corruptRows.add(placementRow(paperBase + ":5", true, false, false, null, 0L, 105L, playerA));
        corruptV6.put("placements", corruptRows);
        ListTag corruptSummaries = new ListTag();
        CompoundTag corruptSummary = new CompoundTag();
        corruptSummary.putString("base_id", paperBase);
        corruptSummary.putInt("max_taken_generation", 10);
        corruptSummary.putInt("max_superseded_generation", 10);
        corruptSummary.putInt("schema_version", 6);
        corruptSummaries.add(corruptSummary);
        corruptV6.put("discard_object_generations", corruptSummaries);
        com.understory.salvage.ContentPlacementData corruptRepaired =
                com.understory.salvage.ContentPlacementData.load(corruptV6, registries);
        check.expect(corruptRepaired.discardObjectMaxTakenGeneration(paperBase).orElseThrow() == 4
                        && corruptRepaired.discardObjectMaxSupersededGeneration(paperBase).orElseThrow() == 4
                        && corruptRepaired.placementIdsWithPrefix(paperBase + ":").contains(paperBase + ":5")
                        && !corruptRepaired.isTaken(paperBase + ":5"),
                "content_placements v6: active行と矛盾する壊れたceilingはactive未満へclampし全世代をtaken扱いしない");

        com.understory.salvage.ContentPlacementData generationRuntime = com.understory.salvage.ContentPlacementData.create();
        generationRuntime.markMaterializedAt(paperBase + ":5", 3, 500L);
        generationRuntime.markMaterializedAt(paperBase + ":7", 3, 700L);
        generationRuntime.supersedeMaterializedPrefixExcept(paperBase + ":", paperBase + ":6", 3);
        boolean supersedeCompressed = generationRuntime.discardObjectMaxSupersededGeneration(paperBase).orElseThrow() == 5
                && generationRuntime.isSuperseded(paperBase + ":5")
                && generationRuntime.isSuperseded(paperBase + ":7")
                && !generationRuntime.placementIdsWithPrefix(paperBase + ":").contains(paperBase + ":5");
        generationRuntime.markMaterializedAt(paperBase + ":6", 3, 600L);
        generationRuntime.markTaken(paperBase + ":6", playerA, 700L, 3);
        generationRuntime.markMaterializedAt(paperBase + ":5", 3, 501L);
        check.expect(supersedeCompressed
                        && generationRuntime.discardObjectMaxTakenGeneration(paperBase).orElseThrow() == 6
                        && generationRuntime.isTaken(paperBase + ":6")
                        && generationRuntime.latestTakenGeneration(paperBase + ":").orElseThrow() == 6
                        && !generationRuntime.placementIdsWithPrefix(paperBase + ":").contains(paperBase + ":6")
                        && !generationRuntime.placementIdsWithPrefix(paperBase + ":").contains(paperBase + ":5"),
                "content_placements v6: 世代交代と拾得後は正確な行を残さずceilingだけで重複取得を防ぐ");
        generationRuntime.clearPlacementPrefix(paperBase + ":");
        boolean lowLevelClearKeepsCeiling = generationRuntime.discardObjectMaxTakenGeneration(paperBase).isPresent();
        generationRuntime.clearPlacementPrefixForVerification(paperBase + ":");
        check.expect(lowLevelClearKeepsCeiling
                        && generationRuntime.discardObjectMaxTakenGeneration(paperBase).isEmpty()
                        && generationRuntime.discardObjectMaxSupersededGeneration(paperBase).isEmpty(),
                "content_placements v6: 低レベルclearはceilingを残し検証専用clearだけがceilingを消す");

        com.understory.attachment.PlayerDiscards legacyDiscards = new com.understory.attachment.PlayerDiscards(
                3, false, 0, 0, java.util.Set.of(), java.util.List.of(), java.util.Map.of(), java.util.Set.of(),
                java.util.Set.of(
                        "object:" + legacyMaterial1,
                        "object:" + canonicalMaterial1,
                        "object:decor:test",
                        "origin|minecraft:paper|owner"),
                com.understory.attachment.PlayerDiscards.InvitationTriggerState.EMPTY);
        com.understory.attachment.PlayerDiscards migratedDiscards =
                com.understory.attachment.PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, legacyDiscards).result()
                        .flatMap(encoded -> com.understory.attachment.PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result())
                        .orElse(com.understory.attachment.PlayerDiscards.EMPTY);
        check.expect(migratedDiscards.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && migratedDiscards.registeredSalvageKeys().contains("object:" + canonicalMaterial1)
                        && !migratedDiscards.registeredSalvageKeys().contains("object:" + legacyMaterial1)
                        && migratedDiscards.registeredSalvageKeys().contains("object:decor:test")
                        && migratedDiscards.registeredSalvageKeys().contains("origin|minecraft:paper|owner")
                        && migratedDiscards.registeredSalvageKeys().size() == 3,
                "player_discards v5: object:<placementId>だけcanonical化し衝突を集合unionへ畳む");

        CompoundTag sharedEncounterLegacy = new CompoundTag();
        sharedEncounterLegacy.putInt("schema_version", 1);
        sharedEncounterLegacy.putString("core_delivery_id", "understory:vs32_moonlit_trial_core");
        com.understory.encounter.SmallEncounterData sharedEncounter =
                com.understory.encounter.SmallEncounterData.load(sharedEncounterLegacy, registries);
        CompoundTag sharedEncounterSaved = sharedEncounter.save(new CompoundTag(), registries);
        check.expect("understory:chapter01/moonlit_islet/moonlit_trial_core".equals(sharedEncounter.coreDeliveryId())
                        && sharedEncounterSaved.getInt("schema_version") == 2,
                "small_encounter v2: 固定核のlegacy配置IDをcanonicalへ読み替える");
        CompoundTag deliveryEncounterLegacy = new CompoundTag();
        deliveryEncounterLegacy.putInt("schema_version", 1);
        deliveryEncounterLegacy.putString("core_delivery_id", "delivery-not-a-placement");
        check.expect("delivery-not-a-placement".equals(
                        com.understory.encounter.SmallEncounterData.load(deliveryEncounterLegacy, registries).coreDeliveryId()),
                "small_encounter v2: 動的delivery IDはmigration対象外のまま残す");

        CompoundTag economyLegacy = new CompoundTag();
        economyLegacy.putInt("schema_version", 1);
        ListTag creatureRows = new ListTag();
        CompoundTag legacyCreature = new CompoundTag();
        legacyCreature.putString("id", "understory:vs23_resident_watch");
        legacyCreature.putString("kind", "resident");
        legacyCreature.putLong("pos", 100L);
        legacyCreature.putString("phase", "hostile");
        CompoundTag legacyAttacks = new CompoundTag();
        legacyAttacks.putInt(playerA.toString(), 3);
        legacyAttacks.putInt(playerB.toString(), 1);
        legacyCreature.put("attacks", legacyAttacks);
        creatureRows.add(legacyCreature);
        CompoundTag canonicalCreature = new CompoundTag();
        canonicalCreature.putString("id", "understory:chapter01/moon_forest/resident_watch");
        canonicalCreature.putString("kind", "resident");
        canonicalCreature.putLong("pos", 200L);
        canonicalCreature.putUUID("entity", playerB);
        canonicalCreature.putString("phase", "stilled");
        canonicalCreature.putUUID("stilled_by", playerA);
        canonicalCreature.putLong("stilled_at", 77L);
        CompoundTag canonicalAttacks = new CompoundTag();
        canonicalAttacks.putInt(playerA.toString(), 1);
        canonicalCreature.put("attacks", canonicalAttacks);
        creatureRows.add(canonicalCreature);
        economyLegacy.put("creatures", creatureRows);
        com.understory.molder.MolderEconomyData economy =
                com.understory.molder.MolderEconomyData.load(economyLegacy, registries);
        com.understory.molder.MolderEconomyData.CreatureRecord creature =
                economy.creatures().get("understory:chapter01/moon_forest/resident_watch");
        CompoundTag economySaved = economy.save(new CompoundTag(), registries);
        check.expect(creature != null
                        && !economy.creatures().containsKey("understory:vs23_resident_watch")
                        && creature.pos == 200L
                        && creature.phase == com.understory.encounter.EncounterStateMachine.Phase.STILLED
                        && playerA.equals(creature.stilledBy)
                        && creature.stilledAtGameTime == 77L
                        && creature.attackCount(playerA) == 3
                        && creature.attackCount(playerB) == 1
                        && economySaved.getInt("schema_version") == 2,
                "molder_economy v2: 住人rowをcanonicalへ畳みscalarはcanonical・攻撃回数はUUIDごとの最大を残す");

        CompoundTag componentTag = new CompoundTag();
        componentTag.putString("placement_id", legacyMaterial1);
        componentTag.putString("layer", com.understory.salvage.SalvageObjectData.WORLD_UNIQUE);
        com.understory.salvage.SalvageObjectData component =
                com.understory.salvage.SalvageObjectData.CODEC.parse(NbtOps.INSTANCE, componentTag).result().orElseThrow();
        check.expect(canonicalMaterial1.equals(component.placementId()),
                "salvage object component: nested ItemStack snapshotもdecode時にcanonical IDへ読み替える");

        net.minecraft.server.level.ServerLevel level = server.overworld();
        com.understory.salvage.SalvageObjectEntity objectEntity =
                new com.understory.salvage.SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        CompoundTag objectEntityTag = new CompoundTag();
        objectEntityTag.putString("understory_placement_id", legacyMaterial1);
        objectEntity.load(objectEntityTag);
        check.expect(canonicalMaterial1.equals(objectEntity.placementId()),
                "salvage object entity: 旧entity NBTをcanonical identityとして読む");

        com.understory.moonlight.WaitingBeastEntity beast =
                new com.understory.moonlight.WaitingBeastEntity(com.understory.foreign.UnderstoryEntities.WAITING_BEAST.get(), level);
        CompoundTag beastTag = new CompoundTag();
        beastTag.putString("understory_placement_id", "understory:vs24_waiting_beast_1");
        beast.load(beastTag);
        check.expect("understory:chapter01/moon_forest/waiting_beast_1".equals(beast.placementId()),
                "waiting beast entity: 旧entity NBTをcanonical identityとして読む");

        Villager legacyTaggedNpc = new Villager(EntityType.VILLAGER, level);
        legacyTaggedNpc.addTag("understory_npc_place_understory_vs23_resident_watch");
        Villager canonicalTaggedNpc = new Villager(EntityType.VILLAGER, level);
        canonicalTaggedNpc.addTag("understory_npc_place_understory~3achapter01~2fmoon_forest~2fresident_watch");
        check.expect("placement:understory:chapter01/moon_forest/resident_watch".equals(
                        com.understory.village.VillageNpcService.uniqueKeyOf(legacyTaggedNpc))
                        && com.understory.village.VillageNpcService.uniqueKeyOf(legacyTaggedNpc).equals(
                        com.understory.village.VillageNpcService.uniqueKeyOf(canonicalTaggedNpc)),
                "village NPC tag: legacy flat tagと可逆hex tagが同じcanonical identityへ解ける");

        check.expect(com.understory.content.UnderstoryContentManager.placements()
                        .get(net.minecraft.resources.ResourceLocation.parse(legacyMaterial1)) == null
                        && com.understory.content.UnderstoryContentManager.placements()
                        .get(net.minecraft.resources.ResourceLocation.parse(canonicalMaterial1)) != null,
                "配置lookup: legacy IDは暗黙成功させずcanonical IDだけを本番配置として読む");
    }



    private static void verifyDiscardStatisticsMigration(VerificationChecker check) {
        List<PlayerDiscards.DiscardRecord> history = heapMigrationHistory();
        for (int legacyVersion : List.of(1, 2, 4)) {
            Map<String, Integer> existingStats = switch (legacyVersion) {
                case 1 -> Map.of();
                case 2 -> Map.of("item:minecraft:dirt", 100);
                default -> Map.of("total_count", 130, "item:minecraft:dirt", 100, "heap_non_origin_count", 999, "discard_event_count", 999);
            };
            PlayerDiscards legacy = new PlayerDiscards(
                    legacyVersion,
                    true,
                    0,
                    1,
                    java.util.Set.of(),
                    history,
                    existingStats,
                    java.util.Set.of(),
                    java.util.Set.of(),
                    PlayerDiscards.InvitationTriggerState.EMPTY);
            net.minecraft.nbt.Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, legacy).result()
                    .orElseThrow(() -> new IllegalStateException("legacy player_discardsエンコード失敗"));
            PlayerDiscards migrated = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result()
                    .orElseThrow(() -> new IllegalStateException("legacy player_discardsデコード失敗"));
            verifyMigratedDiscardStatistics(check, "v" + legacyVersion, migrated);

            net.minecraft.nbt.Tag encodedAgain = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, migrated).result()
                    .orElseThrow(() -> new IllegalStateException("migrated player_discardsエンコード失敗"));
            PlayerDiscards migratedAgain = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encodedAgain).result()
                    .orElseThrow(() -> new IllegalStateException("migrated player_discards再デコード失敗"));
            check.expect(migratedAgain.discardStatistics().equals(migrated.discardStatistics())
                            && migratedAgain.discardHistory().equals(migrated.discardHistory()),
                    "player_discards v5: v" + legacyVersion + " migrationを再度decodeしても統計が二重計上されない");
        }

        PlayerDiscards migrated = decodeLegacyDiscards(4, heapMigrationHistory(), Map.of("total_count", 130, "item:minecraft:dirt", 100, "heap_non_origin_count", 999));
        PlayerDiscards unversionedLegacy = new PlayerDiscards(
                1,
                true,
                0,
                1,
                java.util.Set.of(),
                heapMigrationHistory(),
                Map.of(),
                java.util.Set.of(),
                java.util.Set.of(),
                PlayerDiscards.InvitationTriggerState.EMPTY);
        CompoundTag unversionedTag = (CompoundTag) PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, unversionedLegacy).result()
                .orElseThrow(() -> new IllegalStateException("unversioned player_discardsエンコード失敗"));
        unversionedTag.remove("schema_version");
        PlayerDiscards migratedUnversioned = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, unversionedTag).result()
                .orElseThrow(() -> new IllegalStateException("unversioned player_discardsデコード失敗"));
        check.expect(migratedUnversioned.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && migratedUnversioned.discardEventCount() == 105
                        && migratedUnversioned.discardHistory().size() == PlayerDiscards.DISCARD_HISTORY_RING_LIMIT,
                "player_discards v5: schema_version欠損の未版履歴も初版としてheap統計migrationへ入る");

        PlayerDiscards continued = migrated;
        for (int index = 0; index < 40; index++) {
            continued = continued.withDiscard(new PlayerDiscards.DiscardRecord(
                    "minecraft:dirt", 1, 1000L + index, "garbage", "drift_beach"));
        }
        check.expect(continued.discardHistory().size() == PlayerDiscards.DISCARD_HISTORY_RING_LIMIT
                        && continued.discardEventCount() == 145
                        && continued.statistic(PlayerDiscards.STAT_TOTAL_COUNT) == 170
                        && continued.heapNonOriginCount() == 149
                        && continued.recentDiscardHistory(1).getFirst().gameTime() == 1039L,
                "player_discards v5: 通常の連続投入で履歴は32件ringへ制限され生涯統計だけが伸びる");

        Map<String, Integer> nearOverflowStats = new java.util.HashMap<>();
        nearOverflowStats.put(PlayerDiscards.STAT_TOTAL_COUNT, Integer.MAX_VALUE - 2);
        nearOverflowStats.put(PlayerDiscards.STAT_DISCARD_EVENT_COUNT, Integer.MAX_VALUE - 1);
        nearOverflowStats.put(PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT, Integer.MAX_VALUE - 2);
        PlayerDiscards nearOverflow = new PlayerDiscards(
                PlayerDiscards.CURRENT_SCHEMA_VERSION,
                false,
                0,
                0,
                java.util.Set.of(),
                List.of(),
                nearOverflowStats,
                java.util.Set.of(),
                java.util.Set.of(),
                PlayerDiscards.InvitationTriggerState.EMPTY)
                .withDiscard(new PlayerDiscards.DiscardRecord("minecraft:dirt", 10, 2000L, "garbage", ""));
        check.expect(nearOverflow.statistic(PlayerDiscards.STAT_TOTAL_COUNT) == Integer.MAX_VALUE
                        && nearOverflow.discardEventCount() == Integer.MAX_VALUE
                        && nearOverflow.heapNonOriginCount() == Integer.MAX_VALUE,
                "player_discards v5: heap統計とbase統計は整数溢れせず飽和加算する");

        String invalidCategoryKey = "heap_category:wood:3"; // discard-statistics-lint:ignore
        String invalidPhysicalKey = "heap_physical:l1_bin|minecraft:paper:4"; // discard-statistics-lint:ignore
        String invalidEventKey = "discard_event_count:12"; // discard-statistics-lint:ignore
        check.expect(PlayerDiscards.isSupportedStatisticsKey("heap_category:wood")
                        && PlayerDiscards.isSupportedStatisticsKey("heap_physical:l1_bin|minecraft:paper")
                        && PlayerDiscards.isSupportedStatisticsKey("small_choice:unclassifiable")
                        && !PlayerDiscards.isSupportedStatisticsKey(invalidCategoryKey)
                        && !PlayerDiscards.isSupportedStatisticsKey(invalidPhysicalKey)
                        && !PlayerDiscards.isSupportedStatisticsKey(invalidEventKey),
                "player_discards v5: 統計key validatorが許可形とイベント連番keyを区別する");
    }

    private static List<PlayerDiscards.DiscardRecord> heapMigrationHistory() {
        List<PlayerDiscards.DiscardRecord> history = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            history.add(new PlayerDiscards.DiscardRecord(
                    "minecraft:dirt", 1, index, "garbage", "drift_beach"));
        }
        history.add(new PlayerDiscards.DiscardRecord(
                "minecraft:paper", 10, 100L, "origin_object", "", "aggregate_fallback", 4, "owner:partial"));
        history.add(new PlayerDiscards.DiscardRecord(
                "minecraft:paper", 6, 101L, "origin_object", ""));
        history.add(new PlayerDiscards.DiscardRecord(
                "minecraft:chest", 9, 102L, "oversized", "draft_seat"));
        history.add(new PlayerDiscards.DiscardRecord(
                "understory:molder_plank", 3, 103L, "molder_material", "drift_beach"));
        history.add(new PlayerDiscards.DiscardRecord(
                "understory:unclassifiable_object", 2, 104L, "unclassifiable", "drift_beach"));
        return List.copyOf(history);
    }

    private static PlayerDiscards decodeLegacyDiscards(int schemaVersion, List<PlayerDiscards.DiscardRecord> history, Map<String, Integer> statistics) {
        PlayerDiscards legacy = new PlayerDiscards(
                schemaVersion,
                true,
                0,
                1,
                java.util.Set.of(),
                history,
                statistics,
                java.util.Set.of(),
                java.util.Set.of(),
                PlayerDiscards.InvitationTriggerState.EMPTY);
        net.minecraft.nbt.Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, legacy).result()
                .orElseThrow(() -> new IllegalStateException("legacy player_discardsエンコード失敗"));
        return PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result()
                .orElseThrow(() -> new IllegalStateException("legacy player_discardsデコード失敗"));
    }

    private static void verifyMigratedDiscardStatistics(VerificationChecker check, String label, PlayerDiscards migrated) {
        check.expect(migrated.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && migrated.discardHistory().size() == PlayerDiscards.DISCARD_HISTORY_RING_LIMIT
                        && migrated.discardHistory().getLast().originType().equals("unclassifiable")
                        && migrated.recentDiscardHistory(1).getFirst().originType().equals("unclassifiable"),
                "player_discards v5: " + label + "の旧履歴100件超が直近32件ringへ縮む");
        check.expect(migrated.discardEventCount() == 105
                        && migrated.statistic(PlayerDiscards.STAT_TOTAL_COUNT) == 130,
                "player_discards v5: " + label + "で投入イベント数105と物品個数130が分かれる");
        check.expect(migrated.statistic("item:minecraft:dirt") == 100
                        && migrated.statistic("item:minecraft:paper") == 16,
                "player_discards v5: " + label + "の既存item統計を補完しても二重計上しない");
        check.expect(migrated.heapNonOriginCount() == 109
                        && migrated.originIndividualCount() == 12
                        && migrated.statistic(PlayerDiscards.heapCategoryKey("soil")) == 100
                        && migrated.statistic(PlayerDiscards.heapCategoryKey("fiber")) == 4
                        && migrated.statistic(PlayerDiscards.heapCategoryKey("misc")) == 0,
                "player_discards v5: " + label + "でpartial fallback・legacy empty outcome・seat recordのheap意味が正しい");
        check.expect(migrated.statistic(PlayerDiscards.heapPhysicalKey("molder_material", "understory:molder_plank")) == 3
                        && migrated.statistic(PlayerDiscards.heapPhysicalKey("unclassifiable", "understory:unclassifiable_object")) == 2
                        && migrated.smallChoiceTypes().equals(java.util.Set.of("molder_material", "unclassifiable")),
                "player_discards v5: " + label + "でphysical累計とsmall choice flagを導出する");
        check.expect(com.understory.discard.DiscardHeapService.hasPersonalDiscardHistory(migrated)
                        && com.understory.discard.DiscardHeapService.hasOriginDiscard(migrated)
                        && com.understory.discard.DiscardHeapService.heapNonOriginCount(migrated) == 109
                        && com.understory.discard.DiscardHeapService.expansionStage(migrated) == 2
                        && com.understory.discard.DiscardHeapService.aggregateCategoriesForTest(migrated).getOrDefault("SOIL", 0) == 100
                        && com.understory.discard.DiscardHeapService.aggregateCategoriesForTest(migrated).getOrDefault("FIBER", 0) == 4,
                "player_discards v5: " + label + " migration後もheap拡張・集約量・由来不在判定を統計から維持する");

        List<String> pages = new ArrayList<>();
        com.understory.village.VillageBookService.appendDiscardPages(pages, migrated);
        long detailLines = pages.stream().filter(page -> page.startsWith("・")).count();
        check.expect(pages.contains("記録済みの投棄：105件")
                        && detailLines == 8
                        && pages.stream().anyMatch(page -> page.equals("・understory:unclassifiable_object ×2")),
                "player_discards v5: " + label + "で村の書物が全体件数と直近8件を表示する");
    }

    private static void verifyOriginDeliveryLifecycle(VerificationChecker check, net.minecraft.server.MinecraftServer server) {
        HolderLookup.Provider registries = server.registryAccess();
        UUID owner = UUID.fromString("7e571737-0000-4000-8000-000000000201");
        UUID picker = UUID.fromString("7e571737-0000-4000-8000-000000000202");
        CompoundTag legacy = new CompoundTag();
        legacy.putInt("schema_version", 1);
        legacy.putInt("next_sequence", 4);
        ListTag rows = new ListTag();
        rows.add(deliveryRow("owner:active", 1, owner, "materialized", "device-a", 5, namedPaper(registries, 5, "届いた紙")));
        rows.add(deliveryRow("owner:returned", 2, owner, "returned_to_owner", "device-a", 4, namedPaper(registries, 4, "返った紙")));
        rows.add(deliveryRow("owner:invalid", 3, owner, "invalid", "device-b", 3, namedPaper(registries, 3, "壊れた紙")));
        legacy.put("records", rows);

        OriginDeliveryData data = OriginDeliveryData.load(legacy, registries);
        CompoundTag migratedSave = data.save(new CompoundTag(), registries);
        CompoundTag activeSaved = deliveryRowById(migratedSave, "owner:active");
        CompoundTag returnedSaved = deliveryRowById(migratedSave, "owner:returned");
        CompoundTag invalidSaved = deliveryRowById(migratedSave, "owner:invalid");
        check.expect(data.schemaVersion() == 3 && migratedSave.getInt("schema_version") == 3,
                "origin_deliveries v3: v1台帳をschema_version=3へ移行する");
        check.expect(activeSaved != null && activeSaved.contains("item")
                        && "minecraft:paper".equals(activeSaved.getString("item_id"))
                        && "届いた紙".equals(activeSaved.getString("custom_name"))
                        && activeSaved.getInt("active_memory_count") == 5,
                "origin_deliveries v2: active行はitem snapshotとitemId/customName/active memoryを保持する");
        check.expect(returnedSaved != null && !returnedSaved.contains("item")
                        && "minecraft:paper".equals(returnedSaved.getString("item_id"))
                        && "返った紙".equals(returnedSaved.getString("custom_name"))
                        && returnedSaved.getInt("memory_count") == 4
                        && returnedSaved.getInt("active_memory_count") == 0
                        && returnedSaved.getInt("custody_count") == 4,
                "origin_deliveries v2: custody行はsnapshotを落としてcompact metadataとcustody数を残す");
        check.expect(invalidSaved != null && !invalidSaved.contains("item")
                        && invalidSaved.getInt("degraded_count") == 3
                        && invalidSaved.getInt("active_memory_count") == 0,
                "origin_deliveries v2: invalid行はsnapshotを落としてclosed集計へ移す");
        OriginDeliveryData roundtrip = OriginDeliveryData.load(migratedSave, registries);
        OriginDeliveryData.DeliveryRecord roundtripActive = roundtrip.record("owner:active").orElseThrow();
        OriginDeliveryData.DeliveryRecord roundtripReturned = roundtrip.record("owner:returned").orElseThrow();
        OriginDeliveryData.DeliveryRecord roundtripInvalid = roundtrip.record("owner:invalid").orElseThrow();
        check.expect(roundtrip.schemaVersion() == 3
                        && roundtrip.degradedAggregateForOwner(owner).getOrDefault("minecraft:paper", 0) == 3
                        && !roundtripActive.itemTag.isEmpty()
                        && roundtripReturned.itemTag.isEmpty()
                        && roundtripInvalid.itemTag.isEmpty()
                        && "返った紙".equals(roundtripReturned.customName)
                        && roundtripReturned.memoryCount == roundtripReturned.activeMemoryCount
                        + roundtripReturned.degradedCount + roundtripReturned.custodyCount,
                "origin_deliveries v2: migration後のsave/load roundtripでactive snapshotとterminal compact archiveを保つ");
        check.expect(data.countForDevice("device-a") == 5,
                "origin_deliveries v3: custody/closedは装置容量を占有せずactive memoryだけを数える");
        check.expect(data.degradedAggregateForOwner(owner).getOrDefault("minecraft:paper", 0) == 3
                        && migratedSave.getList("degraded_aggregate", Tag.TAG_COMPOUND).size() == 1,
                "origin_deliveries v3: v1/v2のclosed行に残る物品量をowner×item degrade集計へ引き継ぐ");
        check.expect(data.recordsView().values().stream()
                        .allMatch(row -> row.memoryCount == row.activeMemoryCount + row.degradedCount + row.custodyCount),
                "origin_deliveries v2: memoryCount=active+degraded+custodyの不変条件をmigrationで満たす");
        OriginDeliveryData overflowData = OriginDeliveryData.create();
        for (int index = 0; index < 2; index++) {
            OriginDeliveryData.DeliveryRecord overflowRow = overflowData.createRecord("overflow");
            overflowRow.ownerUuid = owner;
            overflowRow.deviceKey = "overflow-device";
            overflowRow.status = index == 0
                    ? OriginDeliveryData.STATUS_MATERIALIZED
                    : OriginDeliveryData.STATUS_RETURNED_TO_OWNER;
            overflowRow.memoryCount = Integer.MAX_VALUE;
            overflowData.put(overflowRow);
        }
        check.expect(overflowData.countForDevice("overflow-device") == Integer.MAX_VALUE,
                "origin_deliveries v2: countForDeviceは整数溢れせず飽和する");
        OriginDeliveryData inconsistentData = OriginDeliveryData.create();
        OriginDeliveryData.DeliveryRecord inconsistent = inconsistentData.createRecord("inconsistent");
        inconsistent.ownerUuid = owner;
        inconsistent.deviceKey = "device-a";
        inconsistent.status = OriginDeliveryData.STATUS_MATERIALIZED;
        inconsistent.memoryCount = 10;
        inconsistent.activeMemoryCount = 2;
        inconsistent.degradedCount = 3;
        inconsistent.custodyCount = 1;
        inconsistentData.put(inconsistent);
        OriginDeliveryData.DeliveryRecord repaired = inconsistentData.recordMetadata(inconsistent.id).orElseThrow();
        check.expect(repaired.activeMemoryCount == 7
                        && repaired.degradedCount == 3
                        && repaired.custodyCount == 0
                        && repaired.memoryCount == repaired.activeMemoryCount + repaired.degradedCount + repaired.custodyCount
                        && repaired.itemTag.isEmpty(),
                "origin_deliveries v2: 不整合な個数は状態別の正本分解へ修復しmetadata projectionはsnapshotを複製しない");
        int legacyBytes = compressedSize(legacy);
        int migratedBytes = compressedSize(migratedSave);
        int activeRowBytes = compressedSize(activeSaved);
        int returnedRowBytes = compressedSize(returnedSaved);
        int invalidRowBytes = compressedSize(invalidSaved);
        check.expect(legacyBytes > 0 && migratedBytes > 0 && migratedBytes < legacyBytes,
                "origin_deliveries v2: terminal行圧縮fixtureで保存サイズが減る（legacy=" + legacyBytes + "B, migrated=" + migratedBytes + "B）");
        check.expect(activeRowBytes > returnedRowBytes && activeRowBytes > invalidRowBytes,
                "origin_deliveries v2: active/custody/closed別に保存サイズを計測しterminal行がactiveより小さい");

        check.expect(data.activeRecords().size() == 1
                        && "owner:active".equals(data.activeRecords().getFirst().id)
                        && data.recordsForOwner(owner).size() == 3
                        && data.recordsForDevice("device-a").size() == 2,
                "origin_deliveries v2: status/device/owner indexがterminal行をactive列挙から外す");
        OriginDeliveryData.DeliveryRecord detached = data.record("owner:active").orElseThrow();
        detached.status = OriginDeliveryData.STATUS_INVALID;
        detached.deviceKey = "mutated-copy";
        check.expect(data.activeRecords().size() == 1
                        && data.recordsForDevice("device-a").size() == 2,
                "origin_deliveries v2: record読み出しcopyを書き換えても正本indexが壊れない");

        data.markPicked("owner:active", picker, false);
        OriginDeliveryData.DeliveryRecord picked = data.record("owner:active").orElseThrow();
        check.expect(OriginDeliveryData.STATUS_HELD_FOR_RETURN.equals(picked.status)
                        && picker.equals(picked.heldBy)
                        && picked.itemTag.isEmpty()
                        && picked.activeMemoryCount == 0
                        && picked.custodyCount == 5
                        && picked.memoryCount == picked.activeMemoryCount + picked.degradedCount + picked.custodyCount
                        && data.activeRecords().isEmpty(),
                "origin_deliveries v2: 拾得遷移はsnapshotを落とし個数不変条件を保つ");

        OriginDeliveryData degradeData = OriginDeliveryData.create();
        OriginDeliveryData.DeliveryRecord degradeRow = degradeData.createRecord("degrade");
        degradeRow.ownerUuid = owner;
        degradeRow.ownerName = "schema-owner";
        degradeRow.destination = OriginDeliveryService.DESTINATION_PATH_CORNER;
        degradeRow.status = OriginDeliveryData.STATUS_MATERIALIZED;
        degradeRow.deviceKey = "degrade-device";
        degradeRow.memoryCount = 64;
        degradeRow.itemId = "minecraft:paper";
        degradeRow.itemTag = namedPaper(registries, 64, "古い紙");
        degradeData.put(degradeRow);
        check.expect(degradeData.degradeMemory(degradeRow.id, 1) == 1,
                "origin_deliveries v3: 64個入りrecordは1個だけdegradeできる");
        OriginDeliveryData.DeliveryRecord partiallyDegraded = degradeData.record(degradeRow.id).orElseThrow();
        check.expect(OriginDeliveryData.STATUS_MATERIALIZED.equals(partiallyDegraded.status)
                        && partiallyDegraded.memoryCount == 64
                        && partiallyDegraded.activeMemoryCount == 63
                        && partiallyDegraded.degradedCount == 1
                        && partiallyDegraded.custodyCount == 0
                        && partiallyDegraded.itemTag.getInt("count") == 63
                        && degradeData.countForDevice("degrade-device") == 63,
                "origin_deliveries v3: 個数単位degradeはmemoryCount不変・active/degraded/snapshot countを同量だけ動かす");
        check.expect(degradeData.everIndividualOrigin(owner)
                        && degradeData.activeIndividualOriginCount(owner) == 63
                        && degradeData.degradedAggregateCount(owner) == 1
                        && degradeData.degradedAggregateForOwner(owner).getOrDefault("minecraft:paper", 0) == 1,
                "origin_deliveries v3: ever/active/degradedAggregateを分けて読める");
        java.util.Map<String, Integer> heapWithDegrade = com.understory.discard.DiscardHeapService.heapStatisticsProjection(
                PlayerDiscards.EMPTY,
                degradeData.degradedAggregateForOwner(owner));
        check.expect(heapWithDegrade.getOrDefault(PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT, 0) == 1
                        && heapWithDegrade.getOrDefault(PlayerDiscards.heapCategoryKey("fiber"), 0) == 1
                        && !heapWithDegrade.containsKey(PlayerDiscards.PREFIX_HEAP_PHYSICAL + "origin_object|minecraft:paper"),
                "origin_deliveries v3: degrade分は正確な実物でなく非由来の種類×量へ合成される");
        CompoundTag degradeSaved = degradeData.save(new CompoundTag(), registries);
        OriginDeliveryData degradeRoundtrip = OriginDeliveryData.load(degradeSaved, registries);
        check.expect(degradeRoundtrip.schemaVersion() == 3
                        && degradeRoundtrip.degradedAggregateForOwner(owner).getOrDefault("minecraft:paper", 0) == 1
                        && degradeSaved.getList("degraded_aggregate", Tag.TAG_COMPOUND).size() == 1,
                "origin_deliveries v3: owner×item degrade集計がsave/loadを往復する");
        check.expect(degradeData.degradeMemory(degradeRow.id, 99) == 63,
                "origin_deliveries v3: degrade要求はactive memory個数でclampされる");
        OriginDeliveryData.DeliveryRecord fullyDegraded = degradeData.record(degradeRow.id).orElseThrow();
        check.expect(OriginDeliveryData.STATUS_DEGRADED.equals(fullyDegraded.status)
                        && fullyDegraded.activeMemoryCount == 0
                        && fullyDegraded.degradedCount == 64
                        && fullyDegraded.itemTag.isEmpty()
                        && degradeData.countForDevice("degrade-device") == 0
                        && fullyDegraded.memoryCount == fullyDegraded.activeMemoryCount
                        + fullyDegraded.degradedCount + fullyDegraded.custodyCount,
                "origin_deliveries v3: active memoryが0になったrecordだけclosed degradedへ進み容量を解放する");
        OriginDeliveryData invalidData = OriginDeliveryData.create();
        OriginDeliveryData.DeliveryRecord invalidRow = invalidData.createRecord("invalid-owner");
        invalidRow.ownerUuid = owner;
        invalidRow.ownerName = "schema-owner";
        invalidRow.destination = OriginDeliveryService.DESTINATION_PATH_CORNER;
        invalidRow.status = OriginDeliveryData.STATUS_MATERIALIZED;
        invalidRow.memoryCount = 4;
        invalidRow.activeMemoryCount = 4;
        invalidRow.itemId = "minecraft:paper";
        invalidRow.itemTag = namedPaper(registries, 4, "壊れる紙");
        invalidData.put(invalidRow);
        invalidData.markInvalid(invalidRow.id);
        check.expect(invalidData.degradedAggregateForOwner(owner).getOrDefault("minecraft:paper", 0) == 4
                        && invalidData.record(invalidRow.id).map(row -> row.activeMemoryCount == 0 && row.degradedCount == 4).orElse(false),
                "origin_deliveries v3: itemIdとownerが分かる不正snapshotも物品量をdegrade集計へ返す");

        degradeData.addDegradedAggregate(owner, "minecraft:paper", Integer.MAX_VALUE);
        degradeData.addDegradedAggregate(owner, "minecraft:paper", 1);
        check.expect(degradeData.degradedAggregateForOwner(owner).get("minecraft:paper") == Integer.MAX_VALUE,
                "origin_deliveries v3: degrade集計は整数溢れせず飽和する");

        PlayerDiscards detailed = PlayerDiscards.EMPTY
                .withDiscard(new PlayerDiscards.DiscardRecord("minecraft:paper", 3, 10L, "origin_object", "", "queued", 0, "owner:active"))
                .withDiscoveredForeignObject("foreign:test")
                .withAcquiredLore("lore:test")
                .withRegisteredSalvage("object:understory:test")
                .withMolderDegree(3)
                .withExpansionStage(2)
                .withDiscardSiteGenerated(true)
                .withPrimaryInvitationTriggered();
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
        try {
            PlayerDiscards.STREAM_CODEC.encode(buf, detailed);
            PlayerDiscards projected = PlayerDiscards.STREAM_CODEC.decode(buf);
            check.expect(projected.discardHistory().isEmpty()
                            && projected.discardStatistics().isEmpty()
                            && projected.registeredSalvageKeys().isEmpty()
                            && projected.acquiredLoreIds().isEmpty()
                            && projected.discoveredForeignObjects().isEmpty()
                            && !projected.discardSiteGenerated()
                            && projected.molderDegree() == 0
                            && projected.expansionStage() == 0
                            && PlayerDiscards.InvitationTriggerState.EMPTY.equals(projected.invitationTriggers())
                            && projected.schemaVersion() == detailed.schemaVersion(),
                    "player_discards sync: network projectionはschemaVersion以外の詳細を送らない");
        } finally {
            buf.release();
        }
    }


    private static CompoundTag legacyTwiceRow(String itemId, UUID owner, String sourceKind, long gameTime, CompoundTag itemTag) {
        CompoundTag row = new CompoundTag();
        row.putString("item", itemId);
        row.putUUID("player", owner);
        row.putString("player_name", "schema-owner");
        row.putString("destination", "draft_seat");
        row.putLong("game_time", gameTime);
        row.putString("source_kind", sourceKind);
        row.put("item_snapshot", itemTag.copy());
        return row;
    }

    private static CompoundTag stackTag(HolderLookup.Provider registries, ItemStack stack) {
        return (CompoundTag) stack.copy().save(registries);
    }

    private static int compressedSize(CompoundTag tag) {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try {
            net.minecraft.nbt.NbtIo.writeCompressed(tag, output);
            return output.size();
        } catch (java.io.IOException e) {
            return -1;
        }
    }

    private static CompoundTag namedPaper(HolderLookup.Provider registries, int count, String name) {
        ItemStack stack = new ItemStack(Items.PAPER, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        List<Filterable<String>> pages = new ArrayList<>();
        for (int page = 0; page < 16; page++) {
            pages.add(Filterable.passThrough(heavyPage(page + count * 31 + name.hashCode())));
        }
        stack.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(pages));
        return (CompoundTag) stack.save(registries);
    }

    private static String heavyPage(int seed) {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789あいうえお";
        StringBuilder pageText = new StringBuilder(1024);
        int value = 0x5eed + seed * 997;
        for (int index = 0; index < 1024; index++) {
            value = value * 1103515245 + 12345;
            pageText.append(chars.charAt((value >>> 16) & 63));
        }
        return pageText.toString();
    }

    private static CompoundTag deliveryRow(String id, int sequence, UUID owner, String status, String deviceKey,
                                           int memoryCount, CompoundTag itemTag) {
        CompoundTag row = new CompoundTag();
        row.putString("id", id);
        row.putInt("sequence", sequence);
        row.putUUID("owner_uuid", owner);
        row.putString("owner_name", "schema-owner");
        row.putString("origin_type", "origin_object");
        row.putString("destination", "path_corner");
        row.putString("status", status);
        row.putString("device_key", deviceKey);
        row.putString("device_type", "l1");
        row.putInt("memory_count", memoryCount);
        row.put("item", itemTag);
        return row;
    }

    private static CompoundTag deliveryRowById(CompoundTag saved, String id) {
        ListTag rows = saved.getList("records", Tag.TAG_COMPOUND);
        for (int index = 0; index < rows.size(); index++) {
            CompoundTag row = rows.getCompound(index);
            if (id.equals(row.getString("id"))) {
                return row;
            }
        }
        return null;
    }

    private static CompoundTag placementRow(String placementId, boolean materialized, boolean superseded, boolean defeated,
                                            UUID takenBy, long takenAt, long position, UUID acquiredBy) {
        CompoundTag row = new CompoundTag();
        row.putString("placement_id", placementId);
        row.putBoolean("materialized", materialized);
        row.putBoolean("superseded", superseded);
        row.putBoolean("defeated", defeated);
        row.putInt("schema_version", 4);
        row.putLong("taken_at", takenAt);
        row.putLong("position", position);
        if (takenBy != null) {
            row.putUUID("taken_by", takenBy);
        }
        ListTag acquired = new ListTag();
        acquired.add(StringTag.valueOf(acquiredBy.toString()));
        row.put("acquired_by", acquired);
        return row;
    }

    private static void verifySchemaRules(VerificationChecker check) {
        CompoundTag future = new CompoundTag();
        future.putInt("schema_version", 3);
        future.putBoolean("journal_received", true);
        future.putString("future_v3_field", "future-value");
        PlayerVillageState futureState = PlayerVillageState.fromTag(future);
        CompoundTag futureSaved = futureState.toTag();
        check.expect(futureState.schemaVersion() == 3 && futureSaved.getInt("schema_version") == 3
                        && "future-value".equals(futureSaved.getString("future_v3_field")),
                "schema: 未来版は現在版へ押し戻さず版と未知フィールドを保持する");

        CompoundTag malformed = new CompoundTag();
        malformed.putString("schema_version", "broken");
        malformed.putBoolean("elder_met", true);
        PlayerVillageState malformedState = PlayerVillageState.fromTag(malformed);
        CompoundTag repaired = malformedState.toTag();
        check.expect(malformedState.schemaVersion() == 2
                        && repaired.getTagType("schema_version") == Tag.TAG_INT
                        && repaired.getInt("schema_version") == 2
                        && repaired.getBoolean("elder_met"),
                "schema: int以外はv1として読み現行v2のintへ修復する");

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
