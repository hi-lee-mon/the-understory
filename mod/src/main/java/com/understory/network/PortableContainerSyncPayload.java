package com.understory.network;

import com.understory.TheUnderstory;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** VS-28/R-50：携行品ごとの正典容量を、データパック内容としてクライアントへ同期する。 */
public record PortableContainerSyncPayload(List<Entry> entries) implements CustomPacketPayload {
    public static final Type<PortableContainerSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "portable_container_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PortableContainerSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PortableContainerSyncPayload decode(RegistryFriendlyByteBuf buf) {
            int count = buf.readVarInt();
            if (count < 0 || count > 128) {
                throw new DecoderException("portable container count out of range: " + count);
            }
            List<Entry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String itemId = buf.readUtf(128);
                int capacity = buf.readVarInt();
                if (capacity < 0 || capacity > 1024) {
                    throw new DecoderException("portable container capacity out of range: " + capacity);
                }
                entries.add(new Entry(itemId, capacity));
            }
            return new PortableContainerSyncPayload(List.copyOf(entries));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, PortableContainerSyncPayload value) {
            buf.writeVarInt(value.entries().size());
            for (Entry entry : value.entries()) {
                buf.writeUtf(entry.itemId(), 128);
                buf.writeVarInt(entry.capacity());
            }
        }
    };

    public record Entry(String itemId, int capacity) {
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
