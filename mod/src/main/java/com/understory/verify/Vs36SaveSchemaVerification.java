package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.PlayerForeignLeftoversState;
import com.understory.attachment.PlayerMolderState;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.PlayerSmallEncounterState;
import com.understory.attachment.PlayerVillageState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;
import java.util.Map;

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
        verifyMolder(check);
        verifySmallEncounter(check);
        verifyForeignLeftovers(check, event.getServer().registryAccess());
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
        check.expect(migrated.schemaVersion() == 1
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
        futureSmall.putInt("schema_version", 2);
        futureSmall.putString("result", "reclaimed");
        futureSmall.putString("future_v2_small", "keep-small-v2");
        CompoundTag futureSmallSaved = PlayerSmallEncounterState.fromTag(futureSmall).toTag();
        check.expect(futureSmallSaved.getInt("schema_version") == 2
                        && "keep-small-v2".equals(futureSmallSaved.getString("future_v2_small")),
                "player_small_encounter: 未来版schemaを保持する");
        CompoundTag malformedSmallSchema = new CompoundTag();
        malformedSmallSchema.putString("schema_version", "broken");
        malformedSmallSchema.putString("result", "unfinished");
        CompoundTag repairedSmall = PlayerSmallEncounterState.fromTag(malformedSmallSchema).toTag();
        check.expect(repairedSmall.getTagType("schema_version") == Tag.TAG_INT
                        && repairedSmall.getInt("schema_version") == 1
                        && "unfinished".equals(repairedSmall.getString("result")),
                "player_small_encounter: int以外schemaはv1として修復する");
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
