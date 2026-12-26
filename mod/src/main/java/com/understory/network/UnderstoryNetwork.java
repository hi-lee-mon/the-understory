package com.understory.network;

import com.understory.client.ClientInvitationHooks;
import com.understory.client.DistantSilhouetteRenderer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** VS-02：返礼表示とレシピ解禁同期のネットワーク登録。 */
public final class UnderstoryNetwork {
    private static final String VERSION = "2";
    private static final String BASELINE_VERSION = "1";

    private UnderstoryNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(BASELINE_VERSION);
        registrar.playToClient(
                InvitationVisibilityPayload.TYPE,
                InvitationVisibilityPayload.STREAM_CODEC,
                (payload, context) -> ClientInvitationHooks.handleVisibility(payload));
        registrar.playToClient(
                OpenInvitationPayload.TYPE,
                OpenInvitationPayload.STREAM_CODEC,
                (payload, context) -> ClientInvitationHooks.openInvitation(payload));
        registrar.playToClient(
                OpenBookPayload.TYPE,
                OpenBookPayload.STREAM_CODEC,
                (payload, context) -> ClientInvitationHooks.openBook(payload));
        registrar.playToClient(
                DistantSilhouetteSyncPayload.TYPE,
                DistantSilhouetteSyncPayload.STREAM_CODEC,
                (payload, context) -> DistantSilhouetteRenderer.handlePayload(payload));
        registrar.playToClient(
                MoonlightCycleSyncPayload.TYPE,
                MoonlightCycleSyncPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.MoonlightClientState.handle(payload));
        registrar.playToClient(
                OpenEndingScreenPayload.TYPE,
                OpenEndingScreenPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.EndingClientHooks.openEndingScreen(payload));
        registrar.playToClient(
                EndingBlackoutPayload.TYPE,
                EndingBlackoutPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.EndingClientHooks.handleBlackout(payload));
        registrar.playToClient(
                EndingVisualPayload.TYPE,
                EndingVisualPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.EndingClientHooks.handleVisual(payload));
        registrar.playToClient(
                TransferFxPayload.TYPE,
                TransferFxPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.TransferFxClient.handlePayload(payload));
        registrar.playToClient(
                PortableContainerSyncPayload.TYPE,
                PortableContainerSyncPayload.STREAM_CODEC,
                (payload, context) -> com.understory.transfer.PortableContainerCapacitySync.handlePayload(payload));
        registrar.playToClient(
                EdgeCompassTargetPayload.TYPE,
                EdgeCompassTargetPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.EdgeCompassClientState.handlePayload(payload));
        registrar.playToClient(
                MusicCatalogSyncPayload.TYPE,
                MusicCatalogSyncPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.MusicDirector.handleCatalog(payload));
        registrar.playToClient(
                MusicDirectionSyncPayload.TYPE,
                MusicDirectionSyncPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.MusicDirector.handleDirection(payload));
        registrar.playToClient(
                ReadingMusicContextPayload.TYPE,
                ReadingMusicContextPayload.STREAM_CODEC,
                (payload, context) -> com.understory.client.ReadingMusicOverlay.handleContext(payload));
        registrar.playToClient(
                FogCellSyncPayload.TYPE,
                FogCellSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> com.understory.client.UnreadHarborFogClientState.handlePayload(payload)));
        registrar.playToServer(
                SelectEndingPayload.TYPE,
                SelectEndingPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        com.understory.chapter.ChapterEndingService.handleSelect(player, payload.chapterId(), payload.endingChoice(), payload.generation());
                    }
                }));
        registrar.playToServer(
                RenameNamingStandPayload.TYPE,
                RenameNamingStandPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player().containerMenu instanceof com.understory.crafting.NamingStandMenu menu) {
                        menu.setItemName(payload.name());
                    }
                }));
        registrar.playToServer(
                CloseBookPayload.TYPE,
                CloseBookPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        com.understory.nomi.NomiService.noteReadingClosed(player);
                    }
                }));

        if (com.understory.MeasurementRuntime.measurementCollectionAvailable()) {
            registerMeasurementPayloads(registrar);
        }
    }

    private static void registerMeasurementPayloads(PayloadRegistrar registrar) {
        // HG-0107a：計測payloadはoptional登録し、未対応peerとの接続自体は拒否しない。
        PayloadRegistrar measurement = registrar.versioned(VERSION).optional();
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            measurement.playToClient(
                    MeasurementControlPayload.TYPE,
                    MeasurementControlPayload.STREAM_CODEC,
                    (payload, context) -> context.enqueueWork(() -> com.understory.client.MeasurementClientState.handleControl(payload)));
            measurement.playToClient(
                    MeasurementSyncMarkerPayload.TYPE,
                    MeasurementSyncMarkerPayload.STREAM_CODEC,
                    (payload, context) -> {
                        long ingressNanos = System.nanoTime();
                        context.enqueueWork(() -> com.understory.client.MeasurementClientState.handleSyncMarker(payload, ingressNanos));
                    });
        } else {
            measurement.playToClient(MeasurementControlPayload.TYPE, MeasurementControlPayload.STREAM_CODEC, (payload, context) -> { });
            measurement.playToClient(MeasurementSyncMarkerPayload.TYPE, MeasurementSyncMarkerPayload.STREAM_CODEC, (payload, context) -> { });
        }
        measurement.playToServer(
                MeasurementClientHelloPayload.TYPE,
                MeasurementClientHelloPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        com.understory.measurement.MeasurementService.of(player.getServer()).handleClientHello(player, payload);
                    }
                }));
        measurement.playToServer(
                MeasurementClientEventPayload.TYPE,
                MeasurementClientEventPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                        com.understory.measurement.MeasurementService.of(player.getServer()).handleEcho(player, payload);
                    }
                }));
    }
}
