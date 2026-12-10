package com.understory.client;

import com.understory.TheUnderstory;
import com.understory.foreign.UnderstoryEntities;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** クライアント側初期化——由来札ツールチップ等の表示個別化はクライアントでのみ動かす */
@Mod(value = TheUnderstory.MODID, dist = Dist.CLIENT)
public class UnderstoryClient {
    public UnderstoryClient(IEventBus modEventBus) {
        NeoForge.EVENT_BUS.addListener(OriginTooltipHandler::onItemTooltip);
        NeoForge.EVENT_BUS.addListener(ClientInvitationHooks::onRecipesUpdated);
        NeoForge.EVENT_BUS.addListener(ClientInvitationHooks::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(DistantSilhouetteRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(SalvagePickupHud::onRenderGui);
        NeoForge.EVENT_BUS.addListener(DistantSilhouetteRenderer::onLoggedOut);
        modEventBus.addListener(UnderstoryClient::registerRenderers);
        modEventBus.addListener(UnderstoryClient::registerDimensionSpecialEffects);
        modEventBus.addListener(UnderstoryClient::registerClientReloadListeners);
    }

    /** VS-14：国次元の環礁別空光制御。登録キーは dimension_type の effects 名と一致させる。 */
    private static void registerDimensionSpecialEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "the_understory"),
                new UnderstorySkyEffects());
    }

    /** VS-14：空光プロファイルは描画資産なのでサーバー同期でなくクライアント資産リロードで読む。 */
    private static void registerClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new ReefSkyProfiles.Loader());
    }

    /** H-06：異物ブロック表示はバニラ BlockDisplayRenderer をそのまま流用 */
    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(UnderstoryEntities.FOREIGN_BLOCK_DISPLAY.get(), ForeignBlockDisplayRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.SALVAGE_OBJECT.get(), SalvageObjectRenderer::new);
    }

    /** VS-16：拾得物はバニラ ItemDisplayRenderer を使い、個別層の可視性はサーバー側 broadcast 制御で絞る。 */
    public static class SalvageObjectRenderer extends DisplayRenderer.ItemDisplayRenderer {
        public SalvageObjectRenderer(EntityRendererProvider.Context context) {
            super(context);
        }
    }

    /** バニラ BlockDisplayRenderer のコンストラクタは protected——公開するだけの薄い子クラス */
    public static class ForeignBlockDisplayRenderer extends DisplayRenderer.BlockDisplayRenderer {
        public ForeignBlockDisplayRenderer(EntityRendererProvider.Context context) {
            super(context);
        }
    }
}
