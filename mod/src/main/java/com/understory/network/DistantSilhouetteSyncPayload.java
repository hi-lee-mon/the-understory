package com.understory.network;

import com.understory.TheUnderstory;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** VS-13：見晴らしの岬と遠望シルエットの固定配置をクライアントへ同期する。 */
public record DistantSilhouetteSyncPayload(
        int capeX,
        int capeY,
        int capeZ,
        List<Silhouette> silhouettes) implements CustomPacketPayload {
    public static final Type<DistantSilhouetteSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "distant_silhouette_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DistantSilhouetteSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public DistantSilhouetteSyncPayload decode(RegistryFriendlyByteBuf buf) {
            int capeX = buf.readInt();
            int capeY = buf.readInt();
            int capeZ = buf.readInt();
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
            return new DistantSilhouetteSyncPayload(capeX, capeY, capeZ, List.copyOf(silhouettes));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, DistantSilhouetteSyncPayload value) {
            buf.writeInt(value.capeX());
            buf.writeInt(value.capeY());
            buf.writeInt(value.capeZ());
            buf.writeVarInt(value.silhouettes().size());
            for (Silhouette silhouette : value.silhouettes()) {
                buf.writeUtf(silhouette.reefId(), 64);
                buf.writeUtf(silhouette.chapterId(), 64);
                buf.writeInt(silhouette.x());
                buf.writeInt(silhouette.y());
                buf.writeInt(silhouette.z());
            }
        }
    };

    public record Silhouette(String reefId, String chapterId, int x, int y, int z) {
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
