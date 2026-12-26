package com.understory;

import com.mojang.logging.LogUtils;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlockEntities;
import com.understory.block.UnderstoryBlocks;
import com.understory.data.UnderstoryDataGenerators;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.network.UnderstoryNetwork;
import com.understory.verify.DataLayerVerification;
import com.understory.verify.DebugCommands;
import com.understory.verify.DiscardSiteVerification;
import com.understory.verify.VisibilityVerification;
import com.understory.verify.TransferVerification;
import com.understory.verify.DimensionVerification;
import com.understory.verify.GeckoLibVerification;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(TheUnderstory.MODID)
public class TheUnderstory {
    public static final String MODID = "understory";
    public static final Logger LOGGER = LogUtils.getLogger();

    public TheUnderstory(IEventBus modEventBus, ModContainer modContainer) {
        // docs/63 §2 アクセシビリティ・コンフィグ層——CLIENTは個人の画面・SERVERはワールド機構値。
        // COMMONは置かない（G-AC-08）。
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT, com.understory.config.UnderstoryConfig.CLIENT_SPEC);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, com.understory.config.UnderstoryConfig.SERVER_SPEC);
        UnderstoryDataComponents.COMPONENTS.register(modEventBus);
        UnderstoryAttachments.ATTACHMENTS.register(modEventBus);
        UnderstoryEntities.ENTITIES.register(modEventBus);
        UnderstoryBlocks.BLOCKS.register(modEventBus);
        UnderstoryBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        com.understory.sound.UnderstorySoundEvents.SOUND_EVENTS.register(modEventBus);
        UnderstoryItems.ITEMS.register(modEventBus);
        com.understory.menu.UnderstoryMenus.MENUS.register(modEventBus);
        com.understory.crafting.UnderstoryRecipes.TYPES.register(modEventBus);
        com.understory.crafting.UnderstoryRecipes.SERIALIZERS.register(modEventBus);
        com.understory.worldgen.UnderstoryWorldgenCodecs.DENSITY_FUNCTIONS.register(modEventBus);
        com.understory.worldgen.UnderstoryWorldgenCodecs.BIOME_SOURCES.register(modEventBus);
        com.understory.worldgen.UnderstoryWorldgenCodecs.SURFACE_RULES.register(modEventBus);
        com.understory.worldgen.feature.UnderstoryFeatures.FEATURES.register(modEventBus);
        boolean testContentActive = com.understory.content.TestPlacementActivation.testRootIncluded();
        boolean verificationListenersActive = com.understory.content.TestPlacementActivation.verificationSuiteActive();
        boolean measurementListenersActive = MeasurementRuntime.measurementCollectionAvailable();
        // HG-0108g：test suite有効時だけ、test scopeのeffect typeをbootで登録する。
        // 本番起動（test suiteなし）では登録されず、chapters_testも読まれないためtest章は存在しない。
        if (testContentActive) {
            com.understory.chapter.effect.EndingEffectRegistry.registerForTest(
                    new com.understory.chapter.effect.handlers.TestChapterClearEffectHandler());
            com.understory.chapter.effect.EndingEffectRegistry.registerForTest(
                    new com.understory.chapter.effect.handlers.TestWorldDifferenceEffectHandler());
        }
        // HG-0106d：配達サービスはprobe接口だけを持ち、進行側が保護条件を登録する。
        com.understory.encounter.MolderMassService.registerDeliveryProtection();
        com.understory.encounter.MoonWolfService.registerDeliveryProtection();
        com.understory.prologue.PrologueService.registerDeliveryProtection();
        // スパイク検証用の開発コマンド（/understory ...）。
        // 製品環境では登録しない——検証用の生成・転移・世界改変コマンドを公開サーバーへ残さない。
        if (VerificationRuntime.verificationClassesPresent()
                && (!net.neoforged.fml.loading.FMLEnvironment.production
                || Boolean.parseBoolean(System.getProperty("understory.debugCommands", "false")))) {
            NeoForge.EVENT_BUS.addListener(DebugCommands::register);
        }
        modEventBus.addListener(UnderstoryDataGenerators::gatherData);
        modEventBus.addListener(UnderstoryNetwork::register);
        modEventBus.addListener(UnderstoryEntities::registerAttributes);
        // HG-0107a：計測基盤。公開buildでは登録経路自体を持たず、playtest buildだけ3段gate付きで有効化する。
        if (measurementListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementCommands::register);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onServerStarted);
        }
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, com.understory.verify.VerificationShutdownService::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.VerificationTickScheduler::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.VerificationTickScheduler::onServerStopping);
        }
        if (measurementListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onChunkLoad);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onPlayerLoggedIn);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onPlayerLoggedOut);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onServerStopping);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementService::onServerStopped);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onPlayerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onPlayerRespawn);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onInvitationTrigger);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onPlayerLoggedOut);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onServerStopped);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onPlayLevelSoundAtEntity);
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementGameplayService::onPlayLevelSoundAtPosition);
            if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
                NeoForge.EVENT_BUS.addListener(com.understory.client.MeasurementClientState::onClientTick);
            }
        }
        // VS-01：GeckoLib jarJar 同梱の API 初期化ログ（受入れ条件⑤）
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(GeckoLibVerification::onServerStarted);
            // H-01 検証フック（次元登録・チャンク生成の実機確認）は NeoForge バス側
            NeoForge.EVENT_BUS.addListener(DimensionVerification::onServerStarted);
            // H-15/H-04 検証フック（データ層の機構成立確認）
            NeoForge.EVENT_BUS.addListener(DataLayerVerification::onServerStarted);
            // H-03 検証フック（転移骨格の機構成立確認）
            NeoForge.EVENT_BUS.addListener(TransferVerification::onServerStarted);
            // H-06 検証フック（可視性モデル 案B の判定・永続化）
            NeoForge.EVENT_BUS.addListener(VisibilityVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.CarryFilterVerification::onServerStarted);
        }
        // VS-11：静的コンテンツ JSON のデータ駆動ロードとスキーマ検証
        NeoForge.EVENT_BUS.addListener(com.understory.content.UnderstoryContentManager::onAddReloadListener);
        NeoForge.EVENT_BUS.addListener(com.understory.navigation.NavigationRouteContent::onAddReloadListener);
        NeoForge.EVENT_BUS.addListener(com.understory.music.MusicTrackCatalog::onAddReloadListener);
        NeoForge.EVENT_BUS.addListener(com.understory.music.MusicCatalogSyncService::onDatapackSync);
        if (measurementListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.measurement.MeasurementContent::onAddReloadListener);
        }
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onAttackEntity);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(com.understory.music.ReadingMusicService::onContainerOpen);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onArrowLoose);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onBreakSpeed);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(com.understory.nomi.NomiService::onServerStopped);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs11SchemaVerification::onServerStarted);
            // VS-06：環礁アンカー配置表の検証
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs06LayoutVerification::onServerStarted);
            // VS-12：自分の捨て場の割当・生成・着弾解決の検証
            NeoForge.EVENT_BUS.addListener(DiscardSiteVerification::onServerStarted);
            // VS-15：L1 ゴミ箱の投入・記録・通知・ポスト検証
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs15L1TrashBinVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs49OwnerPrivacyVerification::onServerStarted);
        }
        // VS-02：招待状トリガーから返礼配送・レシピ解禁へ結線
        NeoForge.EVENT_BUS.addListener(com.understory.trashbin.InvitationRewardService::onInvitationTrigger);
        NeoForge.EVENT_BUS.addListener(com.understory.trashbin.InvitationRewardService::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(com.understory.trashbin.InvitationRewardService::onAdvancementProgressed);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs02LargeTrashBinVerification::onServerStarted);
        }
        // VS-03：村の共同箱の最小実体化（アンカーへの機能接触点配置）と帰還検証
        NeoForge.EVENT_BUS.addListener(com.understory.transfer.VillageCommonBinService::onServerStarted);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs03ReturnMouthVerification::onServerStarted);
        }
        // VS-04：国での死亡喪失・没腐遺留物・3点リスポーン制御
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, com.understory.death.DeathRespawnService::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(com.understory.death.DeathRespawnService::onLivingDrops);
        NeoForge.EVENT_BUS.addListener(com.understory.death.DeathRespawnService::onPlayerClone);
        NeoForge.EVENT_BUS.addListener(com.understory.death.DeathRespawnService::onRespawnPosition);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs04DeathRespawnVerification::onServerStarted);
        }
        // VS-05：復路の持ち込みフィルタ・器容量・残置検証。不可区分の器への事前封じ込めも行う
        NeoForge.EVENT_BUS.addListener(com.understory.transfer.CarryInteractionGuard::onItemStackedOnOther);
        NeoForge.EVENT_BUS.addListener(com.understory.transfer.PortableContainerSyncService::onDatapackSync);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs05CarryFilterVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs07IslandSkeletonVerification::onServerStarted);
        }
        // VS-13：遠望シルエット配置のクライアント同期
        NeoForge.EVENT_BUS.addListener(com.understory.worldgen.DistantSilhouetteSyncService::onDatapackSync);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs13ReefConnectionVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs08BeachSkeletonVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs14ReefSkyVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs09MoonForestVerification::onServerStarted);
        }
        // VS-16：salvage_object 配置の冪等実体化
        NeoForge.EVENT_BUS.addListener(com.understory.salvage.ContentPlacementService::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(com.understory.persistence.PersistentEntityLifecycleService::onChunkTicketLevelUpdated);
        addGameplayServerTickListener(com.understory.salvage.ContentPlacementService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.salvage.ContentPlacementService::onServerStopping);
        NeoForge.EVENT_BUS.addListener(com.understory.village.VillageNpcService::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(com.understory.moonlight.MoonlightEnvironmentService::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(com.understory.moonlight.MoonlightEnvironmentService::onLivingDeath);
        // VS-10：村区画の灯り・共同箱着座・村成立状態の結線
        NeoForge.EVENT_BUS.addListener(com.understory.village.VillageDistrictService::onServerStarted);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs10VillageSkeletonVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs16SalvageObjectVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs16SalvageObjectVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs17DiscardHeapVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs18OriginDeliveryVerification::onServerStarted);
        }
        // VS-19：ノミの随伴・出会い・迷子リカバリ
        addGameplayPlayerTickListener(com.understory.nomi.NomiService::onPlayerTick);
        addGameplayPlayerTickListener(com.understory.prologue.PrologueService::onPlayerTick);
        // VS-22：村初到達・固定NPC対話・器の接触点・手記写し
        addGameplayPlayerTickListener(com.understory.village.VillageContentService::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.village.VillageContentService::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(com.understory.village.VillageContentService::onRightClickBlock);
        addGameplayServerTickListener(com.understory.village.VillageDailyLifeService::onServerTick);
        addGameplayServerTickListener(com.understory.village.EdgeResidentVisitService::onServerTick);
        addGameplayServerTickListener(com.understory.village.EdgeDumpKeeperService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.village.EdgeDumpKeeperService::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(com.understory.village.VillageDailyLifeService::onEntityJoinLevel);
        addGameplayPlayerTickListener(com.understory.village.MoonForestContentService::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.village.MoonForestContentService::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(com.understory.chapter.ChapterEndingService::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(com.understory.village.MoonForestContentService::onRightClickBlock);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs19NomiVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs19NomiVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs20PrologueVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs20PrologueVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs21SmallEncounterVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs21SmallEncounterVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs22VillageCoreVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs22VillageCoreVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs23MoonForestVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs23MoonForestVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs24MoonlightEnvironmentVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs24MoonlightEnvironmentVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs25MoonWolfVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs25MoonWolfVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs26ChapterEndingVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs27FontTransferFxVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs28EndToEndVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs29ForeignChunkVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs30MolderEconomyVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs31SalvageCraftingVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs32MoonlitIsletVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs32MoonlitIsletVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs33MoonForestDensityVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs33MoonForestDensityVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs34PresentationPolishVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs35StructureVillageVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs35StructureVillageVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs36SaveSchemaVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs37RestartPersistenceVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs38PlacementIndexVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs39MeasurementFoundationVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs40MeasurementGameplayVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs41DiscoveryMeasurementVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs42BossEndingMeasurementVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs42BossEndingMeasurementVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs43NavigationMeasurementVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs44ClientPerformanceMeasurementVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs45MolderMeasurementVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs46ChapterForecastVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs47TestChapterEndToEndVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs48AccessibilityConfigVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs50VillagerReactionVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs50VillagerReactionVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs51CommonBinDiscardVerification::onVillagerReaction);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs51CommonBinDiscardVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs52UnreadHarborTerrainVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs53UnreadHarborStructureVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs54Chapter2ContentDeliveryVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs55LetterFogVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs56UnreadShipBossVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs57Chapter2EndingVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs58LetterReplyVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs59CompassAttunementVerification::onServerStarted);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs60Chapter2FinalPolishVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs61MusicDirectionVerification::onServerTick);
            NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs62MusicSilenceMultiplayerVerification::onServerTick);
        }
        // C2-04：開封・共有霧cell・読まれなかった文字
        addGameplayPlayerTickListener(com.understory.letter.LetterOpeningService::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.LetterOpeningService::onLivingDamagePre);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.LetterOpeningService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.LetterOpeningService::onServerStopping);
        addGameplayServerTickListener(com.understory.letter.UnreadHarborFogService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.UnreadHarborFogService::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.UnreadHarborFogService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.UnreadHarborFogService::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.UnreadHarborFogService::onServerStopping);
        addGameplayServerTickListener(com.understory.letter.UnreadCharacterSwarmService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.letter.UnreadCharacterSwarmService::onServerStopping);
        // C2-05：未読の座礁船 boss encounter
        addGameplayServerTickListener(com.understory.encounter.UnreadShipEncounterService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.UnreadShipEncounterService::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.UnreadShipEncounterService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.UnreadShipEncounterService::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.UnreadShipEncounterService::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.UnreadShipEncounterService::onServerStopping);
        // S2-02：個人没腐度経済・住人敵対化・素材の精
        addGameplayPlayerTickListener(com.understory.molder.MolderEconomyService::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.MolderEconomyService::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.MolderEconomyService::onIncomingDamage);
        addGameplayServerTickListener(com.understory.molder.ResidentMolderService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ResidentMolderService::onAttackEntity);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ResidentMolderService::onLivingKnockBack);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ResidentMolderService::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ResidentMolderService::onLivingDamagePre);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ResidentMolderService::onLivingDeath);
        addGameplayServerTickListener(com.understory.molder.ScrapSpiritService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ScrapSpiritService::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ScrapSpiritService::onLivingDamagePre);
        NeoForge.EVENT_BUS.addListener(com.understory.molder.ScrapSpiritService::onLivingDeath);
        // S2-05：環境床と間欠楽曲のサーバー権威コントローラ
        addGameplayServerTickListener(com.understory.sound.AmbientAudioService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.sound.AmbientAudioService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.sound.AmbientAudioService::onServerStopping);
        // MUS-01：音楽意味状態の評価とdirection送信（docs/80 §8）
        addGameplayServerTickListener(com.understory.music.MusicDirectionService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.music.MusicDirectionService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.music.MusicDirectionService::onServerStopping);
        // MUS-06——silence zone providerへ実区画registryを接続する。Chapter 5が本番区画を登録するまで
        // registryは空で、空では抑制しない（interfaceと代表検証まで。docs/80 §15 MUS-06）
        com.understory.music.MusicDirectionService.registerSilenceZoneProvider(com.understory.music.SilenceZoneRegistry::inSilenceZone);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppingEvent event) -> com.understory.music.SilenceZoneRegistry.clear());
        addGameplayServerTickListener(com.understory.sound.UnreadHarborAmbienceService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.sound.UnreadHarborAmbienceService::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(com.understory.sound.UnreadHarborAmbienceService::onServerStopping);
        // VS-24：月光環境・45秒月齢・待ちぼうけの獣
        addGameplayServerTickListener(com.understory.moonlight.MoonlightEnvironmentService::onServerTick);
        // VS-25：月欠狼の対峙・幕間・巻き戻し・救出演出
        addGameplayServerTickListener(com.understory.encounter.MoonWolfService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.MoonWolfService::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.MoonWolfService::onPlayerLoggedIn);
        // VS-26：結末綴じ・幕切れ・月見翁救出・村変化
        addGameplayServerTickListener(com.understory.chapter.ChapterEndingService::onServerTick);
        addGameplayPlayerTickListener(com.understory.chapter.ChapterEndingService::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.discard.DiscardHeapService::onServerStopping);
        addGameplayServerTickListener(event -> com.understory.discard.DiscardHeapService.onServerTick(event));
        // VS-18：由来物スナップショットの未配達キューと章内配達
        NeoForge.EVENT_BUS.addListener(com.understory.discard.OriginDeliveryService::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(com.understory.discard.OriginDeliveryService::onEntityJoinLevel);
        addGameplayServerTickListener(com.understory.discard.OriginDeliveryService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.discard.OriginDeliveryService::onServerStopping);
        // VS-21：窪地の没腐の塊。由来物配達の後で論理遭遇へ結ぶ。
        addGameplayServerTickListener(com.understory.encounter.MolderMassService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.MolderMassService::onLivingDeath);
        // S2-04：月下の小島の固定核小遭遇。序章とは別台帳だが同じ塊実体を使う。
        addGameplayServerTickListener(com.understory.encounter.MoonlitTrialService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.understory.encounter.MoonlitTrialService::onLivingDeath);
        if (verificationListenersActive) {
            NeoForge.EVENT_BUS.addListener(VisibilityVerification::onServerTick);
        }
        // S2-01：縁の地・異物チャンク・縁の羅針盤・片道入口フォールバック。
        // H-06 案A2の本実装として、偽表示送信・実ブロック追従・採掘/設置抑制を扱う。
        addGameplayPlayerTickListener(ForeignChunkService::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(ForeignChunkService::onPlayerLogout);
        addGameplayServerTickListener(ForeignChunkService::onServerTick);
        addGameplayServerTickListener(com.understory.transfer.TransferSafetyService::onServerTick);
        NeoForge.EVENT_BUS.addListener(ForeignChunkService::onChunkWatch);
        NeoForge.EVENT_BUS.addListener(ForeignChunkService::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(ForeignChunkService::onBlockPlace);
        NeoForge.EVENT_BUS.addListener(ForeignChunkService::onBlockMultiPlace);
    }

    /**
     * 検証終了後のchunk settle中はgameplay serviceを止める。
     * 追加tickで進行状態を動かすと、再起動fixtureが検証終了時点の保存対象からずれる。
     */
    private static void addGameplayServerTickListener(
            java.util.function.Consumer<net.neoforged.neoforge.event.tick.ServerTickEvent.Post> listener) {
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) -> {
            if (!GameplayHaltState.isHaltPending(event.getServer())) {
                listener.accept(event);
            }
        });
    }

    /** player位置や入力を見る周期処理も、検証終了後のsettle中は進めない。 */
    private static void addGameplayPlayerTickListener(
            java.util.function.Consumer<net.neoforged.neoforge.event.tick.PlayerTickEvent.Post> listener) {
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) -> {
            net.minecraft.server.MinecraftServer server = event.getEntity().getServer();
            if (server == null || !GameplayHaltState.isHaltPending(server)) {
                listener.accept(event);
            }
        });
    }
}
