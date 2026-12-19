package com.understory.verify;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.LorePageDefinition;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.PlacementIndex;
import com.understory.content.TestPlacementActivation;
import com.understory.content.ContentDefinitions.PlacementAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.village.MoonForestContentService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** HG-0105a 自動検証——静的配置indexのアルゴリズム境界とtext_style schema。実行：-Dunderstory.vs38verify=true */
public final class Vs38PlacementIndexVerification {
    private static final String DIMENSION = "understory:the_understory";

    private Vs38PlacementIndexVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs38verify", "false"))) {
            return;
        }
        VerificationChecker check = new VerificationChecker("VS-38", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        verifyProductionIndex(check);
        verifyTextStyle(check);
        verifyDynamicLedger(check, event.getServer().registryAccess());
        verifyLootChestReverseLookup(check, event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL), event.getServer().registryAccess());
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        verifyTestPlacementIsolation(check, level);
        verifyActivationPrecedence(check, level);
        verifySyntheticIndex(check);
        check.finish("vs38");
    }

    private static void verifyProductionIndex(VerificationChecker check) {
        PlacementIndex index = UnderstoryContentManager.placementIndex();
        check.expect(index.size() == UnderstoryContentManager.placements().size(),
                "本番index: 全配置がid索引へ入る");
        boolean positionsMatch = true;
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            Optional<PlacementIndex.IndexedPlacement> indexed = index.byId(entry.getKey());
            Optional<Position> expected = resolveIndependently(entry.getValue());
            if (indexed.isEmpty() || expected.isEmpty()
                    || !indexed.orElseThrow().position().equals(expected.orElseThrow())) {
                positionsMatch = false;
                break;
            }
        }
        check.expect(positionsMatch, "本番index: 静的position/anchor基準座標が従来解決と一致する");
        long verificationOnly = UnderstoryContentManager.placements().values().stream()
                .filter(PlacementDefinition::verificationOnly)
                .count();
        boolean verificationIsTestRooted = UnderstoryContentManager.placements().entrySet().stream()
                .filter(entry -> entry.getValue().verificationOnly())
                .allMatch(entry -> entry.getKey().getPath().startsWith("test/"));
        check.expect(verificationOnly == 10L && verificationIsTestRooted,
                "検証配置index: test rootのverification_only 10件をindexへ保持し本番判定側で隔離できる");
    }

    /** index側と同じhelperを呼ばず、配置JSON+環礁anchorから検証側で基準座標を再構成する。 */
    private static Optional<Position> resolveIndependently(PlacementDefinition placement) {
        if (placement.position().isPresent() == placement.anchor().isPresent()) {
            return Optional.empty();
        }
        if (placement.position().isPresent()) {
            return placement.position();
        }
        PlacementAnchor anchorRef = placement.anchor().orElseThrow();
        var reef = UnderstoryContentManager.reefLayout(ResourceLocation.parse(anchorRef.reef()));
        if (reef == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = reef.anchor(anchorRef.name());
        if (anchor == null) {
            return Optional.empty();
        }
        Position base = anchor.position();
        Position offset = anchorRef.offset();
        return Optional.of(new Position(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z()));
    }

    private static void verifyTextStyle(VerificationChecker check) {
        String addressWallId = "understory:chapter02/unread_harbor/tx02_grf01_address_wall";
        long graffitiCount = UnderstoryContentManager.placements().entrySet().stream()
                .filter(entry -> entry.getKey().getPath().contains("_grf"))
                .count();
        boolean graffitiStyleFollowsCanon = UnderstoryContentManager.placements().entrySet().stream()
                .filter(entry -> entry.getKey().getPath().contains("_grf"))
                .allMatch(entry -> addressWallId.equals(entry.getKey().toString())
                        ? "normal".equals(entry.getValue().textStyle())
                        : "faded".equals(entry.getValue().textStyle()));
        boolean fadedOnlyEnvironmentText = UnderstoryContentManager.placements().values().stream()
                .filter(placement -> "faded".equals(placement.textStyle()))
                .allMatch(placement -> "environment_text".equals(placement.type()));
        check.expect(graffitiCount > 0 && graffitiStyleFollowsCanon && fadedOnlyEnvironmentText,
                "text_style: 落書きは正典例外だけnormalで他はfaded、fadedはenvironment_textだけに使う");

        PlacementDefinition decodedDefault = PlacementDefinition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"type":"environment_text","position":{"x":0,"y":64,"z":0},"text":"本文","content_owner":"test"}
                """)).result().orElseThrow();
        check.expect("normal".equals(decodedDefault.textStyle()),
                "text_style: 省略時は normal になる");
        PlacementDefinition decodedFull = PlacementDefinition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"type":"environment_text","position":{"x":1,"y":64,"z":-2},"text":"本文","subject":"notice","text_style":"faded","verification_id":"vs38","verification_only":true,"content_owner":"test","item_id":"minecraft:oak_sign","layer":"world_unique","owner_name":"所有者","discarded_location":"浜","origin_type":"がらくた","flavor":"紙"}
                """)).result().orElseThrow();
        PlacementDefinition roundTrip = PlacementDefinition.CODEC.parse(JsonOps.INSTANCE,
                PlacementDefinition.CODEC.encodeStart(JsonOps.INSTANCE, decodedFull).result().orElseThrow()).result().orElseThrow();
        check.expect(decodedFull.equals(roundTrip) && "faded".equals(roundTrip.textStyle()) && roundTrip.verificationOnly()
                        && roundTrip.verificationId().filter("vs38"::equals).isPresent(),
                "text_style: 18項目codecが平坦JSONのまま往復する");

        PlacementDefinition invalid = synthetic("environment_text", "subject", 0, 0, "broken");
        check.expect(throwsIllegalState(() -> UnderstoryContentManager.validatePlacements(
                        Map.of(ResourceLocation.fromNamespaceAndPath("understory", "invalid_style"), invalid), Map.<ResourceLocation, LorePageDefinition>of(), Map.<ResourceLocation, ReefLayoutDefinition>of())),
                "text_style: 未定義値は配置validationで失敗する");
        PlacementDefinition fadedStructure = synthetic("structure", "archive", 0, 0, "faded");
        check.expect(throwsIllegalState(() -> UnderstoryContentManager.validatePlacements(
                        Map.of(ResourceLocation.fromNamespaceAndPath("understory", "invalid_faded_structure"), fadedStructure), Map.<ResourceLocation, LorePageDefinition>of(), Map.<ResourceLocation, ReefLayoutDefinition>of())),
                "text_style: fadedはenvironment_text以外へ付けられない");
    }

    private static void verifyDynamicLedger(VerificationChecker check, HolderLookup.Provider registries) {
        ContentPlacementData data = ContentPlacementData.create();
        String prefix = "discard_object:index_test:";
        UUID player = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
        data.markMaterializedAt(prefix + "1", 4, 10L);
        data.markMaterializedAt(prefix + "2", 4, 20L);
        data.markMaterializedAt(prefix + "10", 4, 30L);
        data.markMaterializedAt("discard_object:index_test2:99", 4, 40L);
        check.expect(data.latestMaterializedGeneration(prefix).orElseThrow() == 10,
                "動的台帳: generation問合せは一致prefixだけを見て99を拾わない");
        check.expect(data.materializedPlacementIdsAt(30L).equals(List.of(prefix + "10"))
                        && data.materializedPlacementIdsAt(40L).equals(List.of("discard_object:index_test2:99")),
                "動的台帳: 実体化座標の逆索引は対象IDだけを返す");
        data.markMaterializedAt(prefix + "2", 4, 25L);
        check.expect(data.materializedPlacementIdsAt(20L).isEmpty()
                        && data.materializedPlacementIdsAt(25L).equals(List.of(prefix + "2")),
                "動的台帳: 実体化座標が移ると逆索引も古い座標から外れる");
        data.supersedeMaterializedPrefixExcept(prefix, prefix + "2", 4);
        check.expect(data.isSuperseded(prefix + "1") && data.isSuperseded(prefix + "10")
                        && !data.isSuperseded("discard_object:index_test2:99")
                        && data.latestMaterializedGeneration(prefix).orElseThrow() == 2,
                "動的台帳: prefix supersedeはkeepと類似prefix外を混ぜない");
        data.markTaken(prefix + "10", player, 100L, 4);
        data.markTaken("discard_object:index_test2:99", player, 100L, 4);
        check.expect(data.latestTakenGeneration(prefix).orElseThrow() == 10,
                "動的台帳: taken generationも類似prefix外を拾わない");
        CompoundTag saved = data.save(new CompoundTag(), registries);
        ListTag rows = saved.getList("placements", Tag.TAG_COMPOUND);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            ids.add(rows.getCompound(i).getString("placement_id"));
        }
        List<String> sorted = new ArrayList<>(ids);
        java.util.Collections.sort(sorted);
        check.expect(saved.getInt("schema_version") == 6 && ids.equals(sorted),
                "動的台帳: SavedData schema v6でも行順は順序付きkeyへ揃う");
        data.clearPlacementPrefixForVerification(prefix);
        check.expect(data.materializedPosition(prefix + "1").isEmpty()
                        && data.materializedPosition(prefix + "2").isEmpty()
                        && data.materializedPosition(prefix + "10").isEmpty()
                        && data.materializedPosition("discard_object:index_test2:99").isPresent()
                        && data.materializedPlacementIdsAt(10L).isEmpty()
                        && data.materializedPlacementIdsAt(25L).isEmpty()
                        && data.materializedPlacementIdsAt(30L).isEmpty()
                        && data.materializedPlacementIdsAt(40L).equals(List.of("discard_object:index_test2:99")),
                "動的台帳: prefix clearは対象世代だけを消し類似prefixを残す");
    }

    /** 配置定義が動いた後も、台帳へ残る実体化座標の宝箱からloot_chestを逆引きできることを確認する。 */
    private static void verifyLootChestReverseLookup(VerificationChecker check, ServerLevel level, HolderLookup.Provider registries) {
        String dimension = level.dimension().location().toString();
        Optional<PlacementIndex.IndexedPlacement> chest = UnderstoryContentManager.placementIndex()
                .ofType(dimension, "loot_chest").stream()
                .filter(indexed -> ContentPlacementService.isPlacementActive(level, indexed.definition()))
                .findFirst();
        if (chest.isEmpty()) {
            check.expect(false, "宝箱逆引き: 有効なloot_chest配置がある");
            return;
        }
        PlacementIndex.IndexedPlacement indexed = chest.orElseThrow();
        String placementId = indexed.id().toString();
        Position base = indexed.position();
        BlockPos movedPos = null;
        for (int y = 200; y <= 296 && movedPos == null; y += 16) {
            BlockPos candidate = new BlockPos(base.x() + 32, y, base.z() + 32);
            if (level.getBlockState(candidate).isAir()) {
                movedPos = candidate;
            }
        }
        if (movedPos == null) {
            check.expect(false, "宝箱逆引き: 検証用の空気位置を確保できる");
            return;
        }
        boolean outsideStaticChunk = Math.floorDiv(movedPos.getX(), 16) != Math.floorDiv(base.x(), 16)
                && Math.floorDiv(movedPos.getZ(), 16) != Math.floorDiv(base.z(), 16);
        ContentPlacementData liveData = ContentPlacementService.placementData(level.getServer());
        CompoundTag snapshot = liveData.save(new CompoundTag(), registries);
        BlockState original = level.getBlockState(movedPos);
        boolean reverseMatches = false;
        try {
            level.setBlock(movedPos, Blocks.CHEST.defaultBlockState(), 3);
            liveData.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, movedPos.asLong());
            reverseMatches = placementId.equals(MoonForestContentService.lootChestAt(level, movedPos));
        } finally {
            level.setBlock(movedPos, original, 3);
            liveData.restoreFrom(snapshot, registries);
        }
        check.expect(outsideStaticChunk && reverseMatches,
                "宝箱逆引き: 静的indexのchunk外でも台帳座標の既存宝箱から配置IDを返す");
    }

    /** VERIFY=vs38 ではVS-35 probeがloadedでもinactiveであり、direct materializeからも復活しないことを確認する。 */
    private static void verifyTestPlacementIsolation(VerificationChecker check, ServerLevel level) {
        String probeId = "understory:test/vs35/lifecycle_probe";
        PlacementDefinition probe = UnderstoryContentManager.placements().get(ResourceLocation.parse(probeId));
        boolean inactive = probe != null && !ContentPlacementService.isPlacementActive(level, probe);
        boolean directBlocked = probe != null
                && ContentPlacementService.resolvePosition(probe)
                        .map(pos -> !ContentPlacementService.materialize(level, probeId, probe, pos))
                        .orElse(false);
        boolean notMaterialized = !ContentPlacementService.placementData(level.getServer()).isMaterialized(probeId);
        check.expect(inactive && directBlocked && notMaterialized,
                "検証配置分離: 別suiteのprobeはloadedでもinactiveでdirect materializeも拒否される");
        long testRootCount = UnderstoryContentManager.placements().keySet().stream()
                .filter(id -> id.getPath().startsWith("test/"))
                .count();
        long activeTestCount = UnderstoryContentManager.placements().values().stream()
                .filter(PlacementDefinition::verificationOnly)
                .filter(placement -> ContentPlacementService.isPlacementActive(level, placement))
                .count();
        check.expect(testRootCount == 10L && activeTestCount == 0L,
                "検証配置分離: VERIFY=vs38ではtest root 10件を読むがvs16/vs35 probeは0件active");
    }

    /** system propertyは起動設定なので、検証内だけ一時変更して優先順を固定し、必ず復元する。 */
    private static void verifyActivationPrecedence(VerificationChecker check, ServerLevel level) {
        List<String> keys = new ArrayList<>(List.of(
                TestPlacementActivation.SUITE_PROPERTY,
                TestPlacementActivation.VERIFY_SUITE_PROPERTY,
                TestPlacementActivation.ALL_PROPERTY,
                TestPlacementActivation.LEGACY_VS16_PROPERTY,
                "understory.vs16verify",
                "understory.vs20verify",
                "understory.vs38verify"));
        for (String key : System.getProperties().stringPropertyNames()) {
            if (key.startsWith("understory.") && key.endsWith("verify") && !keys.contains(key)) {
                keys.add(key);
            }
        }
        Map<String, String> before = new HashMap<>();
        for (String key : keys) {
            before.put(key, System.getProperty(key));
        }
        try {
            clear(keys);
            System.setProperty(TestPlacementActivation.VERIFY_SUITE_PROPERTY, "vs38");
            check.expect(TestPlacementActivation.selectedSuite().filter("vs38"::equals).isPresent()
                            && TestPlacementActivation.testRootIncluded()
                            && TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: VERIFY経路は対象suiteだけを選びverification listener登録も有効にする");

            System.setProperty(TestPlacementActivation.SUITE_PROPERTY, " ");
            check.expect(throwsIllegalState(() -> TestPlacementActivation.selectedSuite()),
                    "suite有効化: 空白の明示suiteは無指定へ黙って戻さず失敗する");
            System.clearProperty(TestPlacementActivation.SUITE_PROPERTY);

            System.setProperty(TestPlacementActivation.SUITE_PROPERTY, "all");
            PlacementDefinition vs35Probe = UnderstoryContentManager.placements().get(
                    ResourceLocation.parse("understory:test/vs35/lifecycle_probe"));
            check.expect(TestPlacementActivation.selectedSuite().filter("all"::equals).isPresent()
                            && vs35Probe != null && ContentPlacementService.isPlacementActive(level, vs35Probe),
                    "suite有効化: 明示testPlacementSuite=allだけが全test配置を選ぶ");

            System.setProperty(TestPlacementActivation.SUITE_PROPERTY, "vs-extra");
            check.expect(TestPlacementActivation.selectedSuite().filter("vs-extra"::equals).isPresent(),
                    "suite有効化: suite名は検証scriptと同じkebab-caseを許す");

            System.setProperty(TestPlacementActivation.SUITE_PROPERTY, "vs35");
            check.expect(vs35Probe != null && ContentPlacementService.isPlacementActive(level, vs35Probe),
                    "suite有効化: 明示suiteとverification_idが一致するtest配置だけactiveになる");
            System.setProperty(TestPlacementActivation.SUITE_PROPERTY, "vs16");
            check.expect(vs35Probe != null && !ContentPlacementService.isPlacementActive(level, vs35Probe),
                    "suite有効化: verification_idが一致しないtest配置はactiveにならない");

            System.clearProperty(TestPlacementActivation.SUITE_PROPERTY);
            System.setProperty(TestPlacementActivation.LEGACY_VS16_PROPERTY, "true");
            System.setProperty(TestPlacementActivation.ALL_PROPERTY, "true");
            check.expect(TestPlacementActivation.selectedSuite().filter("vs38"::equals).isPresent(),
                    "suite有効化: VERIFYはlegacy指定と明示allより優先される");

            System.clearProperty(TestPlacementActivation.VERIFY_SUITE_PROPERTY);
            System.setProperty("understory.vs38verify", "false");
            System.clearProperty(TestPlacementActivation.ALL_PROPERTY);
            TestPlacementActivation.resetLegacyVerifyScanForVerification();
            check.expect(TestPlacementActivation.selectedSuite().filter("vs16"::equals).isPresent()
                            && !TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: legacy vs16placementsはtest rootだけを有効にしverification harnessは起動しない");

            System.clearProperty(TestPlacementActivation.LEGACY_VS16_PROPERTY);
            System.setProperty(TestPlacementActivation.SUITE_PROPERTY, "vs16");
            check.expect(TestPlacementActivation.selectedSuite().filter("vs16"::equals).isPresent()
                            && !TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: 明示testPlacementSuiteはtest rootだけを有効にしverification harnessは起動しない");
            System.clearProperty(TestPlacementActivation.SUITE_PROPERTY);
            System.setProperty(TestPlacementActivation.LEGACY_VS16_PROPERTY, "true");

            System.setProperty(TestPlacementActivation.ALL_PROPERTY, "true");
            check.expect(TestPlacementActivation.selectedSuite().filter("all"::equals).isPresent()
                            && !TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: 明示testPlacements=trueはlegacy指定より優先してallとして読みverification harnessは起動しない");
            System.clearProperty(TestPlacementActivation.LEGACY_VS16_PROPERTY);
            check.expect(TestPlacementActivation.selectedSuite().filter("all"::equals).isPresent()
                            && !TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: 明示testPlacements=trueだけallとして読みverification harnessは起動しない");

            System.clearProperty(TestPlacementActivation.ALL_PROPERTY);
            System.setProperty("understory.vs16verify", "true");
            System.setProperty("understory.vs20verify", "true");
            TestPlacementActivation.resetLegacyVerifyScanForVerification();
            check.expect(throwsIllegalState(() -> TestPlacementActivation.selectedSuite()),
                    "suite有効化: 複数VERIFYの曖昧な指定は黙って選ばず失敗する");

            System.clearProperty("understory.vs16verify");
            System.clearProperty("understory.vs20verify");
            TestPlacementActivation.resetLegacyVerifyScanForVerification();
            check.expect(TestPlacementActivation.selectedSuite().isEmpty()
                            && !TestPlacementActivation.testRootIncluded()
                            && !TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: VERIFYや明示指定がなければtest rootを読まずverification harnessも起動しない");

            System.setProperty("understory.vs16verify", "true");
            TestPlacementActivation.resetLegacyVerifyScanForVerification();
            check.expect(TestPlacementActivation.verificationSuiteActive(),
                    "suite有効化: legacy VERIFY propertyはverification listener登録を有効にする");
            System.clearProperty("understory.vs16verify");
            TestPlacementActivation.resetLegacyVerifyScanForVerification();
        } finally {
            for (String key : keys) {
                String value = before.get(key);
                if (value == null) {
                    System.clearProperty(key);
                } else {
                    System.setProperty(key, value);
                }
            }
            TestPlacementActivation.resetLegacyVerifyScanForVerification();
        }
    }

    private static void clear(List<String> keys) {
        for (String key : keys) {
            System.clearProperty(key);
        }
    }

    private static void verifySyntheticIndex(VerificationChecker check) {
        Map<ResourceLocation, PlacementDefinition> placements = new HashMap<>();
        for (int i = 0; i < 1000; i++) {
            String type = i % 3 == 0 ? "environment_text" : (i % 3 == 1 ? "structure" : "salvage_object");
            String subject = i == 1 ? null : (i == 2 ? "" : (i % 5 == 0 ? "special" : "common"));
            int x = i == 0 ? -1 : (i % 50) * 16;
            int z = i == 0 ? -1 : (i / 50) * 16;
            placements.put(ResourceLocation.fromNamespaceAndPath("understory", "synthetic_" + i),
                    synthetic(type, subject, x, z, "normal"));
        }
        long started = System.nanoTime();
        PlacementIndex index = PlacementIndex.build(placements, Map.of());
        long buildNanos = System.nanoTime() - started;
        check.expect(index.size() == 1000, "1000件fixture: 全件がindexへ入る");
        check.expect(index.inChunk(DIMENSION, 0, 10).size() == 1
                        && index.inChunk(DIMENSION, -1, -1).size() == 1
                        && index.inChunk(DIMENSION, -100, -100).isEmpty(),
                "1000件fixture: chunk索引は対象1件・負座標境界・範囲外0件を返す");
        check.expect(index.nearHorizontally(DIMENSION, 0, 160, 16).size() == 6
                        && index.inAreaHorizontally(DIMENSION, -16, 144, 16, 176).size() == 6,
                "1000件fixture: 半径/AABBの近傍問合せは6件へ絞られ全件へ戻らない");
        check.expect(index.ofType(DIMENSION, "environment_text").size() == 334
                        && index.ofType(DIMENSION, "structure").size() == 333
                        && index.ofType(DIMENSION, "salvage_object").size() == 333,
                "1000件fixture: type索引の件数がfixture境界と一致する");
        check.expect(index.ofTypeAndSubject(DIMENSION, "environment_text", "special").size() == 67
                        && index.ofTypeAndSubject(DIMENSION, "structure", "special").size() == 66
                        && index.ofTypeAndSubject(DIMENSION, "salvage_object", "special").size() == 67,
                "1000件fixture: type+subject索引の件数がfixture境界と一致する");
        check.expect(index.ofTypeAndNoSubject(DIMENSION, "structure").size() == 1
                        && index.ofTypeAndSubject(DIMENSION, "salvage_object", "").size() == 1,
                "1000件fixture: subjectなしと空文字subjectを混ぜない");
        check.expect(throwsUnsupported(() -> index.inChunk(DIMENSION, 0, 10).clear())
                        && throwsUnsupported(() -> index.ofType(DIMENSION, "structure").clear())
                        && throwsUnsupported(() -> index.nearHorizontally(DIMENSION, 0, 160, 16).clear()),
                "1000件fixture: 公開一覧はimmutableのまま返る");
        long queryStarted = System.nanoTime();
        int total = 0;
        for (int i = 0; i < 1000; i++) {
            total += index.inChunk(DIMENSION, i % 50, i / 50).size();
            total += index.ofType(DIMENSION, "structure").size();
            total += index.nearHorizontally(DIMENSION, 0, 160, 16).size();
        }
        long queryNanos = System.nanoTime() - queryStarted;
        TheUnderstory.LOGGER.info("[VS-38] synthetic index reference timing: buildNs={} queryNs={} queryTotal={}",
                buildNanos, queryNanos, total);
    }

    private static PlacementDefinition synthetic(String type, String subject, int x, int z, String textStyle) {
        return new PlacementDefinition(
                type,
                DIMENSION,
                Optional.of(new Position(x, 64, z)),
                Optional.empty(),
                "minecraft:paper",
                "world_unique",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "",
                "",
                "",
                "",
                "environment_text".equals(type) ? Optional.of("本文") : Optional.empty(),
                Optional.ofNullable(subject),
                textStyle,
                Optional.empty(),
                false,
                "test",
                Optional.empty(),
                false);
    }

    private static boolean throwsIllegalState(Runnable runnable) {
        try {
            runnable.run();
            return false;
        } catch (IllegalStateException expected) {
            return true;
        }
    }

    private static boolean throwsUnsupported(Runnable runnable) {
        try {
            runnable.run();
            return false;
        } catch (UnsupportedOperationException expected) {
            return true;
        }
    }
}
