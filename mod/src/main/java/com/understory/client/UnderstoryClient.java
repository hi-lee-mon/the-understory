package com.understory.client;

import com.understory.TheUnderstory;
import com.understory.foreign.UnderstoryEntities;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** クライアント側初期化——由来札ツールチップ等の表示個別化はクライアントでのみ動かす */
@Mod(value = TheUnderstory.MODID, dist = Dist.CLIENT)
public class UnderstoryClient {
    public UnderstoryClient(IEventBus modEventBus) {
        com.understory.item.PortableContainerRegistrationAccess.install(stack -> {
            net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
            return player != null && com.understory.registry.SalvageRegistryService.isRegistered(player, stack);
        });
        NeoForge.EVENT_BUS.addListener(OriginTooltipHandler::onItemTooltip);
        NeoForge.EVENT_BUS.addListener(ClientInvitationHooks::onRecipesUpdated);
        NeoForge.EVENT_BUS.addListener(ClientInvitationHooks::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(DistantSilhouetteRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(SalvagePickupHud::onRenderGui);
        NeoForge.EVENT_BUS.addListener(DistantSilhouetteRenderer::onLoggedOut);
        NeoForge.EVENT_BUS.addListener(EndingClientHooks::onRenderGui);
        NeoForge.EVENT_BUS.addListener(EndingClientHooks::onPlaySound);
        NeoForge.EVENT_BUS.addListener(UnderstoryAudioClientHooks::onSelectMusic);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> MusicDirector.onClientTick());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> ReadingMusicOverlay.onClientTick());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> MusicDirector.reset());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ReadingMusicOverlay.reset());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> com.understory.music.MusicCatalogSyncService.ClientCatalog.clear());
        NeoForge.EVENT_BUS.addListener(TransferFxClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(TransferFxClient::onComputeFov);
        NeoForge.EVENT_BUS.addListener(TransferFxClient::onRenderFog);
        NeoForge.EVENT_BUS.addListener(UnreadHarborFogClientState::onRenderFog);
        NeoForge.EVENT_BUS.addListener(UnreadHarborFogClientState::onComputeFogColor);
        NeoForge.EVENT_BUS.addListener(TransferFxClient::onRenderGui);
        NeoForge.EVENT_BUS.addListener(BookReadingClientHooks::onScreenClosing);
        if (com.understory.MeasurementRuntime.measurementCollectionAvailable()) {
            NeoForge.EVENT_BUS.addListener(MeasurementClientState::onScreenClosing);
        }
        NeoForge.EVENT_BUS.addListener(TransferFxClient::clear);
        NeoForge.EVENT_BUS.addListener(EndingClientHooks::clear);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> MoonlightClientState.clear());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> com.understory.transfer.PortableContainerCapacitySync.clearClient());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> EdgeCompassClientState.clear());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientPerfSampler.clear());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> UnreadHarborFogClientState.reset());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> DuckingController.reset());
        NeoForge.EVENT_BUS.addListener(ClientPerfSampler::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientPerfSampler::onRenderFrame);
        modEventBus.addListener(UnderstoryClient::onClientSetup);
        modEventBus.addListener(UnderstoryClient::registerMenuScreens);
        modEventBus.addListener(UnderstoryClient::registerRenderers);
        modEventBus.addListener(UnderstoryClient::registerDimensionSpecialEffects);
        modEventBus.addListener(UnderstoryClient::registerClientReloadListeners);
        modEventBus.addListener(UnderstoryClient::registerKeyMappings);
    }


    private static void registerKeyMappings(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) {
        event.register(ClientPerfSampler.toggleKey());
    }

    private static void registerMenuScreens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        event.register(com.understory.menu.UnderstoryMenus.SALVAGE_FORGE.get(),
                com.understory.client.screens.SalvageForgeScreen::new);
        event.register(com.understory.menu.UnderstoryMenus.NAMING_STAND.get(),
                com.understory.client.screens.NamingStandScreen::new);
    }

    /** VS-26：借用した草本植物テクスチャの透明部分を黒い板へ変えない。 */
    private static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get(), net.minecraft.client.renderer.RenderType.cutout());
            net.minecraft.client.renderer.ItemBlockRenderTypes.setRenderLayer(
                    com.understory.block.UnderstoryBlocks.EVE_FRUIT_CROP.get(), net.minecraft.client.renderer.RenderType.cutout());
            // S2-01：縁の羅針盤はサーバー同期した最寄り対象へ向く。対象種別はモデル上の色・形差分で読む。
            net.minecraft.client.renderer.item.ItemProperties.register(
                    com.understory.item.UnderstoryItems.EDGE_COMPASS.get(),
                    net.minecraft.resources.ResourceLocation.withDefaultNamespace("angle"),
                    new net.minecraft.client.renderer.item.CompassItemPropertyFunction((level, stack, entity) ->
                            EdgeCompassClientState.targetGlobalPos()));
            net.minecraft.client.renderer.item.ItemProperties.register(
                    com.understory.item.UnderstoryItems.EDGE_COMPASS.get(),
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "target_type"),
                    (stack, level, entity, seed) -> EdgeCompassClientState.targetTypeValue());
            DuckingController.registerSoundListener();
            if (com.understory.MeasurementRuntime.measurementCollectionAvailable()) {
                MeasurementClientState.registerSoundListener();
            }
        });
    }

    /** VS-14：国次元の環礁別空光制御。登録キーは dimension_type の effects 名と一致させる。 */
    private static void registerDimensionSpecialEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "the_understory"),
                new UnderstorySkyEffects());
    }

    /** VS-14：空光プロファイルは描画資産なのでサーバー同期でなくクライアント資産リロードで読む。 */
    private static void registerClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new ReefSkyProfiles.Loader());
        // MUS-04：ducking rulesはclient resource——reloadでcacheを落として読み直す
        event.registerReloadListener(new net.minecraft.server.packs.resources.SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(net.minecraft.server.packs.resources.ResourceManager manager,
                                   net.minecraft.util.profiling.ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void prepared, net.minecraft.server.packs.resources.ResourceManager manager,
                                 net.minecraft.util.profiling.ProfilerFiller profiler) {
                DuckingController.invalidate();
            }
        });
    }

    /** H-06：異物ブロック表示はバニラ BlockDisplayRenderer をそのまま流用 */
    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(UnderstoryEntities.FOREIGN_BLOCK_DISPLAY.get(), ForeignBlockDisplayRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.SALVAGE_OBJECT.get(), SalvageObjectRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.FLOOR_INSCRIPTION.get(), FloorInscriptionRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.NOMI.get(), NomiGeoRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.MOLDER_MASS.get(), MolderMassRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.WAITING_BEAST.get(), WaitingBeastRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.MOON_WOLF.get(), MoonWolfGeoRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.SEALED_LETTER.get(), SealedLetterRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.UNREAD_CHARACTER.get(),
                context -> new net.minecraft.client.renderer.entity.ThrownItemRenderer<>(context, 0.78F, false));
        event.registerEntityRenderer(UnderstoryEntities.UNREAD_SHIP_CORE.get(), UnreadShipCoreRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.LETTER_PROJECTILE.get(), UprightItemDisplayRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.MAILBAG_PROJECTILE.get(), UprightItemDisplayRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.SENDERLESS_LETTER.get(), SealedLetterRenderer::new);
        event.registerEntityRenderer(UnderstoryEntities.SHIP_ARMOR_LETTER.get(), UprightItemDisplayRenderer::new);
    }

    /** 床刻印はvanillaのTextDisplay描画をそのまま使い、向きと大きさだけをserver側の表示dataで決める。 */
    public static class FloorInscriptionRenderer extends net.minecraft.client.renderer.entity.DisplayRenderer.TextDisplayRenderer {
        public FloorInscriptionRenderer(EntityRendererProvider.Context context) {
            super(context);
        }
    }

    /** C2-05：核心・飛来物・装甲片は床置きでなく、item本来の向きで見せる。 */
    public static class UprightItemDisplayRenderer extends DisplayRenderer.ItemDisplayRenderer {
        public UprightItemDisplayRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        protected float displayScale() {
            return 1.0F;
        }

        @Override
        public void render(net.minecraft.world.entity.Display.ItemDisplay entity, float entityYaw, float partialTicks,
                           com.mojang.blaze3d.vertex.PoseStack poseStack,
                           net.minecraft.client.renderer.MultiBufferSource buffer, int packedLight) {
            poseStack.pushPose();
            float scale = displayScale();
            poseStack.scale(scale, scale, scale);
            super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
            poseStack.popPose();
        }
    }

    /** C2-05：boss核心は小物でなく船の心臓として読める大きさへ揃え、静止道具に見えないよう緩く脈動させる。 */
    public static class UnreadShipCoreRenderer extends UprightItemDisplayRenderer {
        public UnreadShipCoreRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        protected float displayScale() {
            return 1.75F;
        }

        @Override
        public void render(net.minecraft.world.entity.Display.ItemDisplay entity, float entityYaw, float partialTicks,
                           com.mojang.blaze3d.vertex.PoseStack poseStack,
                           net.minecraft.client.renderer.MultiBufferSource buffer, int packedLight) {
            poseStack.pushPose();
            float age = entity.tickCount + partialTicks;
            poseStack.translate(0.0D, 0.12D + Math.sin(age * 0.07D) * 0.045D, 0.0D);
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees((age * 2.4F) % 360.0F));
            super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
            poseStack.popPose();
        }
    }

    /** C2-04：静止手紙は床へ落ちた紙片として flat に見せる。mob由来変換でも同じ見た目を保つ。 */
    public static class SealedLetterRenderer extends DisplayRenderer.ItemDisplayRenderer {
        public SealedLetterRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void render(net.minecraft.world.entity.Display.ItemDisplay entity, float entityYaw, float partialTicks,
                           com.mojang.blaze3d.vertex.PoseStack poseStack,
                           net.minecraft.client.renderer.MultiBufferSource buffer, int packedLight) {
            poseStack.pushPose();
            poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F - entityYaw));
            poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90.0F));
            poseStack.translate(0.0, -0.08, 0.0);
            super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
            poseStack.popPose();
        }
    }

    /** VS-16：拾得物はバニラ ItemDisplayRenderer を使い、個別層の可視性はサーバー側 broadcast 制御で絞る。 */
    public static class SalvageObjectRenderer extends DisplayRenderer.ItemDisplayRenderer {
        public SalvageObjectRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void render(net.minecraft.world.entity.Display.ItemDisplay entity, float entityYaw, float partialTicks,
                           com.mojang.blaze3d.vertex.PoseStack poseStack,
                           net.minecraft.client.renderer.MultiBufferSource buffer, int packedLight) {
            poseStack.pushPose();
            if (entity instanceof com.understory.salvage.SalvageObjectEntity salvage
                    && salvage.isMoonlitTrialCore()) {
                // 小島の核は正典上の「大もの」。持ち品IDは通常の結晶のまま、世界内の見えと接触判定を同じ倍率で大きくする。
                poseStack.translate(0.0, 0.22, 0.0);
                float scale = com.understory.salvage.SalvageObjectEntity.MOONLIT_TRIAL_CORE_SCALE;
                poseStack.scale(scale, scale, scale);
            }
            super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
            poseStack.popPose();
        }
    }

    /** バニラ BlockDisplayRenderer のコンストラクタは protected——公開するだけの薄い子クラス */
    public static class ForeignBlockDisplayRenderer extends DisplayRenderer.BlockDisplayRenderer {
        public ForeignBlockDisplayRenderer(EntityRendererProvider.Context context) {
            super(context);
        }
    }
}
