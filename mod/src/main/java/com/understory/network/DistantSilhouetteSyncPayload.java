package com.understory.network;

import com.understory.TheUnderstory;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** VS-13/S2-04：見晴らしの岬・遠望シルエット・小島からの復帰灯りをクライアントへ同期する。 */
public record DistantSilhouetteSyncPayload(
        int capeX,
        int capeY,
        int capeZ,
        int isletX,
        int isletY,
        int isletZ,
        List<Silhouette> silhouettes,
        List<VistaLight> vistaLights) implements CustomPacketPayload {
    public static final Type<DistantSilhouetteSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "distant_silhouette_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DistantSilhouetteSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public DistantSilhouetteSyncPayload decode(RegistryFriendlyByteBuf buf) {
            int capeX = buf.readInt();
            int capeY = buf.readInt();
            int capeZ = buf.readInt();
            int isletX = buf.readInt();
            int isletY = buf.readInt();
            int isletZ = buf.readInt();
            int count = buf.readVarInt();
            if (count < 0 || count > 32) {
                throw new DecoderException("distant silhouette count out of range: " + count);
            }
            List<Silhouette> silhouettes = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                silhouettes.add(new Silhouette(
                        buf.readUtf(64),
                        buf.readUtf(64),
                        buf.readInt(),
                        buf.readInt(),
                        buf.readInt()));
            }
            int lightCount = buf.readVarInt();
            if (lightCount < 0 || lightCount > 16) {
                throw new DecoderException("vista light count out of range: " + lightCount);
            }
            List<VistaLight> lights = new ArrayList<>(lightCount);
            for (int i = 0; i < lightCount; i++) {
                lights.add(new VistaLight(
                        buf.readUtf(64),
                        buf.readInt(),
                        buf.readInt(),
                        buf.readInt(),
                        buf.readInt(),
                        buf.readInt(),
                        buf.readInt()));
            }
            return new DistantSilhouetteSyncPayload(
                    capeX, capeY, capeZ, isletX, isletY, isletZ,
                    List.copyOf(silhouettes), List.copyOf(lights));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, DistantSilhouetteSyncPayload value) {
            buf.writeInt(value.capeX());
            buf.writeInt(value.capeY());
            buf.writeInt(value.capeZ());
            buf.writeInt(value.isletX());
            buf.writeInt(value.isletY());
            buf.writeInt(value.isletZ());
            buf.writeVarInt(value.silhouettes().size());
            for (Silhouette silhouette : value.silhouettes()) {
                buf.writeUtf(silhouette.reefId(), 64);
                buf.writeUtf(silhouette.chapterId(), 64);
                buf.writeInt(silhouette.x());
                buf.writeInt(silhouette.y());
                buf.writeInt(silhouette.z());
            }
            buf.writeVarInt(value.vistaLights().size());
            for (VistaLight light : value.vistaLights()) {
                buf.writeUtf(light.id(), 64);
                buf.writeInt(light.x());
                buf.writeInt(light.y());
                buf.writeInt(light.z());
                buf.writeInt(light.r());
                buf.writeInt(light.g());
                buf.writeInt(light.b());
            }
        }
    };

    public record Silhouette(String reefId, String chapterId, int x, int y, int z) {
    }

    public record VistaLight(String id, int x, int y, int z, int r, int g, int b) {
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
