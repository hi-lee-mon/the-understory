package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * HG-0108c：白紙の最終頁を開く同期。章ID・schema由来の選択肢・現在の結末・binder・欠片数・
 * 選択可否・server generationを運び、clientは選択肢を表示するだけで決定権を持たない。
 */
public record OpenEndingScreenPayload(
        String chapterId,
        String endingChoice,
        String binderName,
        int fragmentCount,
        int fragmentTotal,
        boolean canChoose,
        long generation,
        List<EndingChoice> choices) implements CustomPacketPayload {
    public static final Type<OpenEndingScreenPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "open_ending_screen"));

    public record EndingChoice(String id, String label, String hint) {
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenEndingScreenPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OpenEndingScreenPayload decode(RegistryFriendlyByteBuf buf) {
            String chapterId = buf.readUtf();
            String endingChoice = buf.readUtf();
            String binderName = buf.readUtf();
            int fragmentCount = buf.readVarInt();
            int fragmentTotal = buf.readVarInt();
            boolean canChoose = buf.readBoolean();
            long generation = buf.readVarLong();
            int size = buf.readVarInt();
            List<EndingChoice> choices = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                choices.add(new EndingChoice(buf.readUtf(), buf.readUtf(), buf.readUtf()));
            }
            return new OpenEndingScreenPayload(chapterId, endingChoice, binderName, fragmentCount, fragmentTotal,
                    canChoose, generation, List.copyOf(choices));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, OpenEndingScreenPayload value) {
            buf.writeUtf(value.chapterId());
            buf.writeUtf(value.endingChoice());
            buf.writeUtf(value.binderName());
            buf.writeVarInt(value.fragmentCount());
            buf.writeVarInt(value.fragmentTotal());
            buf.writeBoolean(value.canChoose());
            buf.writeVarLong(value.generation());
            buf.writeVarInt(value.choices().size());
            for (EndingChoice choice : value.choices()) {
                buf.writeUtf(choice.id());
                buf.writeUtf(choice.label());
                buf.writeUtf(choice.hint());
            }
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
