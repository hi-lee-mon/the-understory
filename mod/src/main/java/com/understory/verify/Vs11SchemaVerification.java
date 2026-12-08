package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.transfer.CarryFilter;
import com.understory.transfer.CarrySchema;
import com.understory.world.SharedWorldStateData;
import io.netty.buffer.Unpooled;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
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
import java.util.UUID;

/**
 * VS-11 自動検証——データスキーマ着地の受入れ条件をサーバー起動時に確認する。
 * 実行：-Dunderstory.vs11verify=true
 */
public final class Vs11SchemaVerification {
    private static final ResourceLocation PROLOGUE = id("prologue");
    private static final ResourceLocation CHAPTER01 = id("chapter01_moon_forest");
    private static final ResourceLocation DUMMY_CHAPTER = id("dummy_next_chapter");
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
        Checker check = new Checker();

        verifyCarryClassification(check);
        verifyPortableContainer(check);
        verifyContentData(check);
        verifyLoreLayerSeparation(check, level);
        verifyPlayerSchema(check, level);
        verifySharedSchema(check, level);

        TheUnderstory.LOGGER.info("[VS-11] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs11halt", "true"))) {
            TheUnderstory.LOGGER.info("[VS-11] verification complete — halting server");
            server.halt(false);
        }
    }

    private static void verifyCarryClassification(Checker check) {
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

    private static void verifyPortableContainer(Checker check) {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
                new ItemStack(Items.FLINT, 3),
                new ItemStack(Items.PAPER, 3),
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
        overfilled.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStack(Items.FLINT, 7))));
        check.expect(!CarrySchema.fitsPortableContainerCapacity(overfilled),
                "動的検査: 容量超過判定");
    }

    private static void verifyContentData(Checker check) {
        Map<ResourceLocation, ContentDefinitions.ChapterDefinition> chapters = UnderstoryContentManager.chapters();
        check.expect(chapters.containsKey(PROLOGUE) && chapters.containsKey(CHAPTER01),
                "章定義スキーマ: 序章+第1章の代表データを読める");
        check.expect(UnderstoryContentManager.lorePages().containsKey(LORE_PROLOGUE)
                        && UnderstoryContentManager.lorePages().containsKey(LORE_CH01),
                "断片/頁ロアスキーマ: 序章+第1章の代表データを読める");
        check.expect(UnderstoryContentManager.mobStats().containsKey(MOON_WOLF),
                "ボス・モブ数値スキーマ: 第1章代表データを読める");
        check.expect(UnderstoryContentManager.guidanceChannels().containsKey(GUIDANCE_BEACH),
                "導線チャネルスキーマ: 序章代表データを読める");

        ContentDefinitions.ChapterDefinition chapter01 = chapters.get(CHAPTER01);
        check.expect(chapter01 != null
                        && chapter01.placeSequence().contains("moon_forest")
                        && chapter01.endingChoices().contains("return_the_moon"),
                "章定義スキーマ: 場所系列・結末選択肢を一般形で読める");
        ContentDefinitions.GuidanceChannelDefinition guidance = UnderstoryContentManager.guidanceChannels().get(GUIDANCE_BEACH);
        check.expect(guidance != null
                        && guidance.primaryChannels().contains("C1")
                        && List.of("気配", "示唆", "明示").contains(guidance.strength()),
                "導線チャネルスキーマ: C1〜C8と強度三段階を宣言的に読める");

        ContentDefinitions.ChapterDefinition dummy = chapters.get(DUMMY_CHAPTER);
        check.expect(dummy != null && dummy.placeSequence().contains("dummy_atoll"),
                "章量産: ダミー章を骨格コード改変なしに JSON 追加で読める");
    }

    private static void verifyLoreLayerSeparation(Checker check, ServerLevel level) {
        boolean staticDefinitionHasNoAcquisitionState = true;
        for (RecordComponent component : ContentDefinitions.LorePageDefinition.class.getRecordComponents()) {
            String name = component.getName().toLowerCase();
            if (name.contains("acquired") || name.contains("state") || name.contains("owner")) {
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

    private static void verifyPlayerSchema(Checker check, ServerLevel level) {
        ItemStack namedPaper = new ItemStack(Items.PAPER, 3);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("往復確認の手紙"));
        PlayerDiscards value = PlayerDiscards.EMPTY
                .withDiscardSiteGenerated(true)
                .withMolderDegree(3)
                .withDiscoveredForeignObject("understory:foreign/test")
                .withDiscard(new PlayerDiscards.DiscardRecord(
                        "minecraft:paper",
                        3,
                        1200L,
                        "named",
                        "chapter01",
                        (CompoundTag) namedPaper.save(level.registryAccess())))
                .withAcquiredLore(LORE_CH01.toString());

        CompoundTag encoded = (CompoundTag) PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, value).result().orElseThrow();
        PlayerDiscards roundTrip = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded)
                .result()
                .orElse(PlayerDiscards.EMPTY);
        check.expect(value.equals(roundTrip),
                "個別層スキーマ: Codec セーブ/ロード往復で同じ値を読める");
        check.expect(roundTrip.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && encoded.contains("schema_version"),
                "個別層スキーマ: schema_version が記録される");
        check.expect(roundTrip.discardHistory().size() == 1
                        && roundTrip.discardStatistics().getOrDefault("total_count", 0) == 3
                        && ItemStack.parse(level.registryAccess(), roundTrip.discardHistory().getFirst().itemNbt())
                                .map(restored -> restored.is(Items.PAPER)
                                        && restored.getCount() == 3
                                        && restored.has(DataComponents.CUSTOM_NAME)
                                        && restored.get(DataComponents.CUSTOM_NAME).getString().equals("往復確認の手紙"))
                                .orElse(false)
                        && roundTrip.acquiredLoreIds().contains(LORE_CH01.toString()),
                "個別層スキーマ: 投棄履歴/投棄統計・拾得履歴を書込み/読出しできる");

        RegistryFriendlyByteBuf networkBuffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        PlayerDiscards.STREAM_CODEC.encode(networkBuffer, value);
        check.expect(value.equals(PlayerDiscards.STREAM_CODEC.decode(networkBuffer)),
                "個別層スキーマ: 同期StreamCodec往復で同じ値を読める");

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

    private static void verifySharedSchema(Checker check, ServerLevel level) {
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

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean ok, String label) {
            pass += ok ? 1 : 0;
            fail += ok ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-11] {}: {}", label, ok ? "PASS" : "FAIL");
        }
    }
}
