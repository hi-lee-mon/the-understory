package com.understory.network;

import com.understory.TheUnderstory;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** C2-04：共有霧cellの局所同期。cell状態は共有層で個人情報を含まない。 */
public record FogCellSyncPayload(
        String chapterId,
        String mode,
        int cellSize,
        List<Entry> cells) implements CustomPacketPayload {
    public static final int MAX_CELLS = 256;
    public static final Type<FogCellSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "fog_cell_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FogCellSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public FogCellSyncPayload decode(RegistryFriendlyByteBuf buf) {
            String chapterId = buf.readUtf(64);
            String mode = buf.readUtf(16);
            int cellSize = buf.readVarInt();
            int count = buf.readVarInt();
            if (count < 0 || count > MAX_CELLS) {
                throw new DecoderException("fog cell count out of range: " + count);
            }
            if (cellSize <= 0 || cellSize > 64) {
                throw new DecoderException("fog cell size out of range: " + cellSize);
            }
            List<Entry> cells = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                cells.add(new Entry(buf.readVarInt(), buf.readVarInt(), buf.readByte(), buf.readBoolean()));
            }
            return new FogCellSyncPayload(chapterId, mode, cellSize, List.copyOf(cells));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, FogCellSyncPayload value) {
            buf.writeUtf(value.chapterId(), 64);
            buf.writeUtf(value.mode(), 16);
            buf.writeVarInt(value.cellSize());
            buf.writeVarInt(value.cells().size());
            for (Entry entry : value.cells()) {
                buf.writeVarInt(entry.cellX());
                buf.writeVarInt(entry.cellZ());
                buf.writeByte(entry.density());
                buf.writeBoolean(entry.cleared());
            }
        }
    };

    public record Entry(int cellX, int cellZ, int density, boolean cleared) {
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
