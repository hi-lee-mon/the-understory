package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions;
import com.understory.content.ContentRegistries;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.transfer.CarryFilter;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.CarrySchema;
import com.understory.village.TwiceDiscardedData;
import com.understory.village.VillageProgressData;
import com.understory.world.SharedChronicleData;
import com.understory.world.SharedWorldStateData;
import io.netty.buffer.Unpooled;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * VS-11 自動検証——データスキーマ着地の受入れ条件をサーバー起動時に確認する。
 * 実行：-Dunderstory.vs11verify=true
 */
public final class Vs11SchemaVerification {
    private static final ResourceLocation CHAPTER01 = id("chapter01_moon_forest");
    private static final ResourceLocation CHAPTER02 = id("chapter02_unread_harbor");
    private static final ResourceLocation CHAPTER03 = id("chapter03_unheld_square");
    private static final ResourceLocation FINAL_SEAT = id("final_seat");
    private static final ResourceLocation LORE_PROLOGUE = id("prologue_invitation");
    private static final ResourceLocation LORE_CH01 = id("chapter01_fragment1");
    private static final ResourceLocation MOON_WOLF = id("moon_wolf");
    private static final ResourceLocation GUIDANCE_BEACH = id("drift_beach_arrival");
    private static final UUID PLAYER_A = UUID.fromString("5f65f6bd-0000-4a00-a000-0000000000a1");
    private static final UUID PLAYER_B = UUID.fromString("5f65f6bd-0000-4a00-a000-0000000000b2");

    private Vs11SchemaVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs11verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        VerificationChecker check = new VerificationChecker("VS-11", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);

        verifyCarryClassification(check);
        verifyPortableContainer(check);
        verifyContentData(check);
        verifyLoreLayerSeparation(check, level);
        verifyPlayerSchema(check, level);
        verifySharedSchema(check, level);
        verifyNewlyVersionedSharedSchemas(check, level);

        TheUnderstory.LOGGER.info("[VS-11] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs11halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifyCarryClassification(VerificationChecker check) {
        ItemStack salvage = new ItemStack(Items.PAPER);
        salvage.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(PLAYER_A, "検証者", "検証用の浜", "がらくた", "折れた枝"));
        check.expect(CarrySchema.classify(salvage) == CarryFilter.CarryClass.SALVAGE,
                "五分類: 由来コンポーネント付き=拾得物");
        OriginData origin = salvage.get(UnderstoryDataComponents.ORIGIN.get());
        check.expect(origin != null
                        && origin.ownerUuid().orElseThrow().equals(PLAYER_A)
                        && origin.ownerName().equals("検証者")
                        && origin.discardedLocation().equals("検証用の浜")
                        && origin.originType().equals("がらくた")
                        && origin.flavor().equals("折れた枝"),
                "由来DataComponent: 所有者UUID・名スナップショット・場所・種別・フレーバーを保持");
        check.expect(CarrySchema.classify(new ItemStack(Items.BUNDLE)) == CarryFilter.CarryClass.PORTABLE_CONTAINER
                        && CarrySchema.portableContainerCapacity(new ItemStack(Items.BUNDLE)) == 6,
                "五分類: 拾得の携行品（代表=bundle）を携行品として引ける");
        check.expect(CarrySchema.classify(new ItemStack(Items.DIRT)) == CarryFilter.CarryClass.BUILDING_BULK,
                "五分類: 汎用建材");
        check.expect(CarrySchema.classify(new ItemStack(Items.ZOMBIE_SPAWN_EGG)) == CarryFilter.CarryClass.CREATURE,
                "五分類: 生き物スポーンエッグ");
        check.expect(CarrySchema.classify(new ItemStack(Items.NETHER_WART_BLOCK)) == CarryFilter.CarryClass.MOLD_CONTAMINATED,
                "五分類: 没腐汚染物");

        ItemStack plainPaper = new ItemStack(Items.PAPER);
        check.expect(CarrySchema.staticClass(plainPaper) == CarryFilter.CarryClass.ORDINARY
                        && CarrySchema.classify(salvage) == CarryFilter.CarryClass.SALVAGE,
                "2層分類: 静的フラグと由来を見る動的分類が分離");
    }

    private static ItemStack unprocessedSalvage(ItemStack stack) {
        stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(PLAYER_A, "検証者", "検証用の浜", "がらくた", "未加工の収め物"));
        return stack;
    }

    private static void verifyPortableContainer(VerificationChecker check) {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
                unprocessedSalvage(new ItemStack(Items.FLINT, 3)),
                unprocessedSalvage(new ItemStack(Items.PAPER, 3)),
                new ItemStack(Items.DIAMOND, 12))));
        check.expect(CarrySchema.portableContainerCapacity(bundle) == 6,
                "携行品容量定義: bundle=6 を JSON から引ける");
        check.expect(CarrySchema.countUnregisteredUnprocessedContents(bundle) == 6,
                "動的検査: 器内の未登録・未加工の収め物だけを計上");
        check.expect(CarrySchema.countUnregisteredUnprocessedContents(bundle, stack -> stack.is(Items.PAPER)) == 3,
                "動的検査: 登録済み判定を注入すると登録済みの収め物を容量計上から外せる");
        check.expect(CarrySchema.fitsPortableContainerCapacity(bundle),
                "動的検査: 容量内判定");

        ItemStack overfilled = new ItemStack(Items.BUNDLE);
        overfilled.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(unprocessedSalvage(new ItemStack(Items.FLINT, 7)))));
        check.expect(!CarrySchema.fitsPortableContainerCapacity(overfilled),
                "動的検査: 容量超過判定");
    }

    private static void verifyContentData(VerificationChecker check) {
        Map<ResourceLocation, ContentDefinitions.ChapterDefinition> chapters = UnderstoryContentManager.chapters();
        check.expect(chapters.containsKey(CHAPTER01) && chapters.containsKey(CHAPTER02) && chapters.containsKey(FINAL_SEAT)
                        && !chapters.containsKey(id("prologue")) && !chapters.containsKey(id("dummy_next_chapter")),
                "章定義スキーマ: 第1章・planned章を読め、序章/ダミーは本番章へ混ぜない");
        check.expect(UnderstoryContentManager.lorePages().containsKey(LORE_PROLOGUE)
                        && UnderstoryContentManager.lorePages().containsKey(LORE_CH01),
                "断片/頁ロアスキーマ: 序章+第1章の代表データを読める");
        check.expect(UnderstoryContentManager.mobStats().containsKey(MOON_WOLF),
                "ボス・モブ数値スキーマ: 第1章代表データを読める");
        check.expect(UnderstoryContentManager.guidanceChannels().containsKey(GUIDANCE_BEACH),
                "導線チャネルスキーマ: 序章代表データを読める");

        ContentDefinitions.ChapterDefinition chapter01 = chapters.get(CHAPTER01);
        check.expect(chapter01 != null
                        && "playable".equals(chapter01.implementationStatus())
                        && chapter01.placeSequence().contains("picking_hill")
                        && chapter01.endingChoices().contains("full_moon")
                        && chapter01.ending().orElseThrow().fragmentCount() == 4
                        && chapter01.effects().stream().anyMatch(effect -> "village_report".equals(effect.type())),
                "章定義スキーマv2: 場所系列・結末選択肢・effect宣言を一般形で読める");
        ContentDefinitions.ChapterDefinition chapter02 = chapters.get(CHAPTER02);
        ContentDefinitions.ChapterDefinition chapter03 = chapters.get(CHAPTER03);
        check.expect(chapter03 != null
                        && "planned".equals(chapter03.implementationStatus())
                        && "free_order".equals(chapter03.progression().kind())
                        && chapter03.ending().isEmpty(),
                "章定義スキーマv2: planned章は未完成のplayable章扱いしない");
        check.expect(UnderstoryContentManager.previewPages().containsKey(CHAPTER02)
                        && UnderstoryContentManager.previewPages().containsKey(FINAL_SEAT)
                        && "non_text_sound".equals(UnderstoryContentManager.previewPages().get(id("chapter05_unsung_tower")).textForm())
                        && UnderstoryContentManager.previewPages().get(id("chapter05_unsung_tower")).soundCue().isPresent()
                        && !UnderstoryContentManager.previewPages().get(id("chapter05_unsung_tower")).conditionalVariants().isEmpty()
                        && "all_hiragana".equals(UnderstoryContentManager.previewPages().get(FINAL_SEAT).textForm())
                        && UnderstoryContentManager.previewPages().get(FINAL_SEAT).bindingNote().isPresent(),
                "予告頁definition: target別に02/05/finalの特殊形と条件差分を読める");
        check.expect(chapter01 != null
                        && "understory:blank_final_page".equals(chapter01.ending().orElseThrow().finalPage().itemId())
                        && chapter01.ending().orElseThrow().fragmentLoreIds().size() == 4
                        && chapter01.ending().orElseThrow().blackout().durationTicks() == 200
                        && "TX-END-REC01".equals(chapter01.ending().orElseThrow().choices().getFirst().canonicalTextId())
                        && "moon_viewing_elder".equals(chapter01.rescuer().orElseThrow().role())
                        && chapter01.rescuer().orElseThrow().destinationAnchor().isPresent()
                        && chapter01.effects().stream().allMatch(effect -> !effect.targetChoices().isEmpty())
                        && chapter01.postClear().orElseThrow().measurementHooks().isJsonObject()
                        && chapter01.postClear().orElseThrow().villageReportTemplates().getFirst().publishTargets().contains("bulletin_board")
                        && chapter01.postClear().orElseThrow().villageReportTemplates().getFirst().frame().sections().contains("村便り")
                        && chapter01.postClear().orElseThrow().villageReportTemplates().getFirst().headline()
                                .equals("月の林のおじいさんが村に来てくれました——畑を開きます")
                        && chapter01.verification().suites().contains("vs26")
                        && chapter01.verification().measurementTriggerFiles().stream().anyMatch(path -> path.endsWith("chapter01.json")),
                "章定義スキーマv2: 最終頁・欠片・blackout・救出・effect対象・村報frame・検証接続を実行側へ渡せる");
        var chapter04Preview = UnderstoryContentManager.previewPages().get(id("chapter04_unchosen_mine"));
        check.expect(chapter04Preview != null
                        && chapter04Preview.canonicalTextIds().equals(List.of("TX-03-NOMI02"))
                        && "鈍い鉱石の輝き・土と鉄".equals(chapter04Preview.palette())
                        && chapter04Preview.scene().contains("使えない")
                        && chapter04Preview.cue().isJsonObject()
                        && chapter04Preview.cue().getAsJsonObject().get("duration_ticks").getAsInt() > 0,
                "予告頁definition: source章へ複写せずcanonical ID・色・一場面・cueをtarget別に読める");
        check.expect(chapter02 != null && "C1".equals(chapter02.primaryChannel())
                        && "C6".equals(chapters.get(id("chapter03_unheld_square")).primaryChannel())
                        && "C2".equals(chapters.get(FINAL_SEAT).primaryChannel()),
                "章定義スキーマv2: 一次チャネルをdocs/45の章別主軸へ合わせる");
        var placements = UnderstoryContentManager.placements();
        check.expect("prologue".equals(placements.get(id("chapter01/drift_beach/molder_material_1")).contentOwner())
                        && "shared".equals(placements.get(id("chapter01/village/village_archive")).contentOwner())
                        && "chapter01_moon_forest".equals(placements.get(id("chapter01/moon_forest/end1")).contentOwner())
                        && "prologue".equals(UnderstoryContentManager.lorePages().get(LORE_PROLOGUE).contentOwner()),
                "content_owner: pathと違う所有章を序章・村・第1章で読み分けられる");
        check.expect(ContentRegistries.STRUCTURE_KINDS.contains("moon_view_hut")
                        && ContentRegistries.NPC_ROLES.contains("moon_viewing_elder")
                        && ContentRegistries.RESCUER_BEHAVIORS.contains("move_to_village")
                        && ContentRegistries.GAMEPLAY_ADAPTERS.contains("moon_wolf_chapter01")
                        && !ContentRegistries.GAMEPLAY_ADAPTERS.contains("chapter02_test")
                        && ContentRegistries.ENDING_EFFECT_TYPES.containsAll(java.util.List.of(
                                "moon_cycle", "farm_structure", "choice_world_difference", "rescuer_move",
                                "move_letters", "village_report", "epilogue_visual", "rescuer_molder_rescue"))
                        && !ContentRegistries.ENDING_EFFECT_TYPES.contains("test_chapter_clear"),
                "content registry: activeなkind/role/behavior/adapter/effect typeを登録しplanned機構を本番登録しない");
        ContentDefinitions.GuidanceChannelDefinition guidance = UnderstoryContentManager.guidanceChannels().get(GUIDANCE_BEACH);
        check.expect(guidance != null
                        && guidance.primaryChannels().contains("C1")
                        && List.of("気配", "示唆", "明示").contains(guidance.strength()),
                "導線チャネルスキーマ: C1〜C8と強度三段階を宣言的に読める");

        check.expect(chapters.values().stream().anyMatch(chapter -> "planned".equals(chapter.implementationStatus())),
                "章量産: planned章を骨格コード改変なしに JSON 追加で読める");
    }

    private static void verifyLoreLayerSeparation(VerificationChecker check, ServerLevel level) {
        boolean staticDefinitionHasNoAcquisitionState = true;
        for (RecordComponent component : ContentDefinitions.LorePageDefinition.class.getRecordComponents()) {
            String name = component.getName().toLowerCase();
            if (!name.equals("contentowner") && (name.contains("acquired") || name.contains("state") || name.contains("owner"))) {
                staticDefinitionHasNoAcquisitionState = false;
                break;
            }
        }
        check.expect(staticDefinitionHasNoAcquisitionState,
                "層分離: ロア静的定義に取得状態を持たない");

        var playerA = FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "VS11A"));
        var playerB = FakePlayerFactory.get(level, new GameProfile(PLAYER_B, "VS11B"));
        playerA.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(),
                PlayerDiscards.EMPTY.withAcquiredLore(LORE_CH01.toString()));
        playerB.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);

        boolean aHas = playerA.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds().contains(LORE_CH01.toString());
        boolean bHas = playerB.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds().contains(LORE_CH01.toString());
        check.expect(aHas && !bHas,
                "層分離: 2人のロア取得状態が個別層で独立");
    }

    private static void verifyPlayerSchema(VerificationChecker check, ServerLevel level) {
        PlayerDiscards value = PlayerDiscards.EMPTY
                .withDiscardSiteGenerated(true)
                .withMolderDegree(3)
                .withDiscoveredForeignObject("understory:foreign/test")
                .withDiscard(new PlayerDiscards.DiscardRecord("minecraft:paper", 3, 1200L, "named", "chapter01"))
                .withAcquiredLore(LORE_CH01.toString());

        var encoded = PlayerDiscards.CODEC.encodeStart(JsonOps.INSTANCE, value).result().orElseThrow();
        PlayerDiscards roundTrip = PlayerDiscards.CODEC.parse(JsonOps.INSTANCE, encoded)
                .result()
                .orElse(PlayerDiscards.EMPTY);
        check.expect(value.equals(roundTrip),
                "個別層スキーマ: Codec セーブ/ロード往復で同じ値を読める");
        check.expect(roundTrip.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && encoded.getAsJsonObject().has("schema_version"),
                "個別層スキーマ: schema_version が記録される");
        PlayerDiscards futureVersion = new PlayerDiscards(
                PlayerDiscards.CURRENT_SCHEMA_VERSION + 1,
                false,
                0,
                0,
                Set.of(),
                List.of(),
                Map.of(),
                Set.of(),
                Set.of(),
                PlayerDiscards.InvitationTriggerState.EMPTY);
        check.expect(futureVersion.withMolderDegree(1).schemaVersion() == futureVersion.schemaVersion(),
                "個別層スキーマ: 未来版をコピーしても現在版へ黙って押し戻さない");
        check.expect(roundTrip.discardHistory().size() == 1
                        && roundTrip.discardStatistics().getOrDefault("total_count", 0) == 3
                        && roundTrip.acquiredLoreIds().contains(LORE_CH01.toString()),
                "個別層スキーマ: 投棄履歴/投棄統計・拾得履歴を書込み/読出しできる");

        RegistryFriendlyByteBuf networkBuffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        PlayerDiscards.STREAM_CODEC.encode(networkBuffer, value);
        PlayerDiscards projected = PlayerDiscards.STREAM_CODEC.decode(networkBuffer);
        check.expect(projected.schemaVersion() == value.schemaVersion()
                        && projected.discardHistory().isEmpty()
                        && projected.discardStatistics().isEmpty()
                        && !projected.discardSiteGenerated(),
                "個別層スキーマ: 同期StreamCodecはwhitelist projectionだけを往復する");

        var fake = FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "VS11Persist"));
        fake.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), value);
        check.expect(value.equals(fake.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())),
                "個別層スキーマ: AttachmentType 登録済みで書込み/読出しできる");

        CompoundTag playerTag = fake.saveWithoutId(new CompoundTag());
        var restored = FakePlayerFactory.get(level, new GameProfile(PLAYER_B, "VS11Restored"));
        restored.load(playerTag);
        check.expect(value.equals(restored.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())),
                "個別層スキーマ: プレイヤーNBTセーブ/ロード往復で同じ値を読める");
    }


    private static void verifyNewlyVersionedSharedSchemas(VerificationChecker check, ServerLevel level) {
        CompoundTag legacyBin = new CompoundTag();
        legacyBin.putInt("next_id", 2);
        CompoundTag binding = new CompoundTag();
        binding.putInt("id", 1);
        binding.putUUID("owner", PLAYER_A);
        binding.putLong("overworld_bin", 100L);
        binding.putLong("mouth", 200L);
        ListTag bindings = new ListTag();
        bindings.add(binding);
        legacyBin.put("bindings", bindings);
        CompoundTag binRoundTrip = BinBindingsData.load(legacyBin, level.registryAccess()).save(new CompoundTag(), level.registryAccess());
        check.expect(binRoundTrip.getInt("schema_version") == BinBindingsData.CURRENT_SCHEMA_VERSION
                        && binRoundTrip.getList("bindings", Tag.TAG_COMPOUND).getCompound(0).getLong("mouth") == 200L,
                "共有層schema追加: BinBindingsDataはschema欠損の旧tagを読み、版つきで保存し直せる");

        CompoundTag legacyProgress = new CompoundTag();
        CompoundTag completion = new CompoundTag();
        completion.putString("chapter_id", "chapter01");
        completion.putUUID("completed_by", PLAYER_A);
        completion.putString("completed_by_name", "VS11A");
        completion.putLong("game_time", 42L);
        ListTag completions = new ListTag();
        completions.add(completion);
        legacyProgress.put("completed_chapters", completions);
        CompoundTag progressRoundTrip = VillageProgressData.load(legacyProgress, level.registryAccess()).save(new CompoundTag(), level.registryAccess());
        check.expect(progressRoundTrip.getInt("schema_version") == VillageProgressData.CURRENT_SCHEMA_VERSION
                        && progressRoundTrip.getList("completed_chapters", Tag.TAG_COMPOUND).getCompound(0).getLong("game_time") == 42L,
                "共有層schema追加: VillageProgressDataはschema欠損の旧tagを読み、版つきで保存し直せる");

        CompoundTag legacyTwice = new CompoundTag();
        CompoundTag twiceRow = new CompoundTag();
        twiceRow.putString("item", "minecraft:paper");
        twiceRow.putUUID("player", PLAYER_A);
        twiceRow.putString("player_name", "VS11A");
        twiceRow.putString("destination", "draft_seat");
        twiceRow.putLong("game_time", 64L);
        twiceRow.putString("source_kind", TwiceDiscardedData.KIND_TWICE_DISCARDED);
        twiceRow.put("item_snapshot", new CompoundTag());
        ListTag twiceRows = new ListTag();
        twiceRows.add(twiceRow);
        legacyTwice.put("records", twiceRows);
        CompoundTag twiceRoundTrip = TwiceDiscardedData.load(legacyTwice, level.registryAccess()).save(new CompoundTag(), level.registryAccess());
        ListTag twiceAggregates = twiceRoundTrip.getList("aggregate_counts", Tag.TAG_COMPOUND);
        check.expect(twiceRoundTrip.getInt("schema_version") == TwiceDiscardedData.CURRENT_SCHEMA_VERSION
                        && twiceRoundTrip.getList("records", Tag.TAG_COMPOUND).isEmpty()
                        && twiceAggregates.size() == 1
                        && twiceAggregates.getCompound(0).getInt("count") == 1,
                "共有層schema追加: TwiceDiscardedDataはschema欠損の旧tagを読み、普通のガラクタを種類×量へ畳んで版つきで保存し直せる");

        CompoundTag legacyChronicle = new CompoundTag();
        legacyChronicle.putInt("counter", 1);
        ListTag entries = new ListTag();
        entries.add(StringTag.valueOf("chapter01 complete"));
        legacyChronicle.put("entries", entries);
        CompoundTag chronicleRoundTrip = SharedChronicleData.load(legacyChronicle, level.registryAccess()).save(new CompoundTag(), level.registryAccess());
        check.expect(chronicleRoundTrip.getInt("schema_version") == SharedChronicleData.CURRENT_SCHEMA_VERSION
                        && chronicleRoundTrip.getInt("counter") == 1
                        && chronicleRoundTrip.getList("entries", Tag.TAG_STRING).size() == 1,
                "共有層schema追加: SharedChronicleDataはschema欠損の旧tagを読み、版つきで保存し直せる");
    }

    private static void verifySharedSchema(VerificationChecker check, ServerLevel level) {
        SharedWorldStateData data = level.getDataStorage().computeIfAbsent(
                SharedWorldStateData.factory(), SharedWorldStateData.DATA_NAME);
        CompoundTag backup = data.save(new CompoundTag(), level.registryAccess());
        try {
            data.linkMouth("understory:test_mouth", "understory:test_bin");
            data.assignDiscardSite(PLAYER_A, 123456789L);
            data.setVillageState(true, 2);

            CompoundTag saved = data.save(new CompoundTag(), level.registryAccess());
            SharedWorldStateData restored = SharedWorldStateData.load(saved, level.registryAccess());
            check.expect(restored.schemaVersion() == SharedWorldStateData.CURRENT_SCHEMA_VERSION,
                    "共有層スキーマ: schema_version が記録される");
            check.expect("understory:test_bin".equals(restored.mouthLinks().get("understory:test_mouth"))
                            && Long.valueOf(123456789L).equals(restored.discardSiteAssignments().get(PLAYER_A))
                            && restored.villageEstablished()
                            && restored.villageLevel() == 2,
                    "共有層スキーマ: 口紐付・捨て場位置割当・村成立状態をセーブ/ロード往復で読める");
        } finally {
            data.restoreFrom(backup, level.registryAccess());
        }
        check.expect(backup.equals(data.save(new CompoundTag(), level.registryAccess())),
                "共有層スキーマ: 起動時検証は既存ワールド状態を復元する");
    }

}
