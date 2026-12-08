package com.understory;

import com.mojang.logging.LogUtils;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.bin.UnderstoryBlockEntities;
import com.understory.bin.UnderstoryMenus;
import com.understory.block.UnderstoryBlocks;
import com.understory.data.UnderstoryDataGenerators;
import com.understory.foreign.OverlayService;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.verify.DataLayerVerification;
import com.understory.verify.DebugCommands;
import com.understory.verify.DiscardSiteVerification;
import com.understory.verify.VisibilityVerification;
import com.understory.verify.TransferVerification;
import com.understory.verify.DimensionVerification;
import com.understory.verify.GeckoLibVerification;
import com.understory.verify.Vs15Verification;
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
        UnderstoryDataComponents.COMPONENTS.register(modEventBus);
        UnderstoryAttachments.ATTACHMENTS.register(modEventBus);
        UnderstoryEntities.ENTITIES.register(modEventBus);
        UnderstoryBlocks.BLOCKS.register(modEventBus);
        UnderstoryBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        UnderstoryMenus.MENUS.register(modEventBus);
        UnderstoryItems.ITEMS.register(modEventBus);
        modEventBus.addListener(UnderstoryItems::addCreative);
        // スパイク検証用の開発コマンド（/understory ...）——クライアント実機検証で使用
        NeoForge.EVENT_BUS.addListener(DebugCommands::register);
        modEventBus.addListener(UnderstoryDataGenerators::gatherData);
        // VS-01：GeckoLib jarJar 同梱の API 初期化ログ（受入れ条件⑤）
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
        // VS-11：静的コンテンツ JSON のデータ駆動ロードとスキーマ検証
        NeoForge.EVENT_BUS.addListener(com.understory.content.UnderstoryContentManager::onAddReloadListener);
        NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs11SchemaVerification::onServerStarted);
        // VS-06：環礁アンカー配置表の検証
        NeoForge.EVENT_BUS.addListener(com.understory.verify.Vs06LayoutVerification::onServerStarted);
        // VS-12：自分の捨て場の割当・生成・着弾解決の検証
        NeoForge.EVENT_BUS.addListener(DiscardSiteVerification::onServerStarted);
        // VS-15：L1 ゴミ箱の投入分類・記録・招待状通知・ポスト受取の検証
        NeoForge.EVENT_BUS.addListener(Vs15Verification::onServerStarted);
        NeoForge.EVENT_BUS.addListener(Vs15Verification::onInvitationTrigger);
        NeoForge.EVENT_BUS.addListener(VisibilityVerification::onServerTick);
        // H-06 案A2——偽地形オーバーレイの送信制御
        NeoForge.EVENT_BUS.addListener(OverlayService::onChunkWatch);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) -> OverlayService.onServerTick(e.getServer()));
    }
}
