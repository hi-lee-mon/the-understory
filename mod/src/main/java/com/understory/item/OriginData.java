package com.understory.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Optional;
import java.util.UUID;

/**
 * H-04 スパイク：由来情報コンポーネント——「誰が・どこで・何を捨てたか」の実体側データ。
 * 正典モデル＝実体は共有・表示のみ個別化（ADR-0003/0004・docs/32 §6）。
 * ownerName は捨てた時点の名のスナップショット（表示「◯◯の物」用——改名しても由来は当時の名を語る）。
 */
public record OriginData(
        Optional<UUID> ownerUuid,
        String ownerName,
        String discardedLocation,
        String originType,
        String flavor) {

    public static final Codec<OriginData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.optionalFieldOf("owner_uuid").forGetter(OriginData::ownerUuid),
            Codec.STRING.fieldOf("owner_name").forGetter(OriginData::ownerName),
            Codec.STRING.fieldOf("discarded_location").forGetter(OriginData::discardedLocation),
            Codec.STRING.fieldOf("origin_type").forGetter(OriginData::originType),
            Codec.STRING.fieldOf("flavor").forGetter(OriginData::flavor)
    ).apply(instance, OriginData::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, OriginData> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OriginData decode(RegistryFriendlyByteBuf buf) {
            Optional<UUID> ownerUuid = ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).decode(buf);
            String ownerName = ByteBufCodecs.STRING_UTF8.decode(buf);
            String discardedLocation = ByteBufCodecs.STRING_UTF8.decode(buf);
            String originType = ByteBufCodecs.STRING_UTF8.decode(buf);
            String flavor = ByteBufCodecs.STRING_UTF8.decode(buf);
            return new OriginData(ownerUuid, ownerName, discardedLocation, originType, flavor);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, OriginData value) {
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).encode(buf, value.ownerUuid);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.ownerName);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.discardedLocation);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.originType);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.flavor);
        }
    };

    /** 検証用の簡易ファクトリ */
    public static OriginData of(UUID ownerUuid, String ownerName, String location, String type, String flavor) {
        return new OriginData(Optional.ofNullable(ownerUuid), ownerName, location, type, flavor);
    }

    /** 由来不明（誰かの物）——所有者を持たない由来物 */
    public static OriginData unknown(String location, String type, String flavor) {
        return new OriginData(Optional.empty(), "", location, type, flavor);
    }
}
