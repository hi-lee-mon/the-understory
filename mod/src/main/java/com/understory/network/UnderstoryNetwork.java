package com.understory.network;

import com.understory.client.ClientInvitationHooks;
import com.understory.client.DistantSilhouetteRenderer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** VS-02：返礼表示とレシピ解禁同期のネットワーク登録。 */
public final class UnderstoryNetwork {
    private static final String VERSION = "1";

    private UnderstoryNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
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
    }
}
