package com.understory.attachment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * H-15 スパイク：個人の捨て物統計——個別層プレイヤーデータの検証用最小幅。
 * 本実装では捨て物実体記録・由来情報・ガラクタ集約漂着統計・個人没腐度・同調圧力・再埋込み状態・
 * 没腐度変調パラメータ・捨て場増築段が入る（T-U2-02a）。スパイクでは機構成立の検証に必要な
 * 3フィールド（永続化・同期・copyOnDeath の動作確認に足る幅）のみを保持する。
 */
public record PlayerDiscards(int totalCount, String lastDescription, int expansionStage) {

    public static final PlayerDiscards EMPTY = new PlayerDiscards(0, "", 0);

    public static final Codec<PlayerDiscards> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("total_count").forGetter(PlayerDiscards::totalCount),
            Codec.STRING.fieldOf("last_description").forGetter(PlayerDiscards::lastDescription),
            Codec.INT.fieldOf("expansion_stage").forGetter(PlayerDiscards::expansionStage)
    ).apply(instance, PlayerDiscards::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerDiscards> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PlayerDiscards decode(RegistryFriendlyByteBuf buf) {
            return new PlayerDiscards(
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, PlayerDiscards value) {
            ByteBufCodecs.VAR_INT.encode(buf, value.totalCount);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.lastDescription);
            ByteBufCodecs.VAR_INT.encode(buf, value.expansionStage);
        }
    };
}
