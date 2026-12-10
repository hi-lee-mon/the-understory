package com.understory.salvage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Optional;
import java.util.UUID;

/**
 * VS-16：拾得実体と拾得後アイテムを結ぶ識別データ。
 * 世界一意品/個別層/由来共有の層分類、配置ID、ロア安定IDを保持する。
 */
public record SalvageObjectData(
        String placementId,
        String layer,
        Optional<String> lorePageId,
        Optional<UUID> targetUuid) {
    public static final String WORLD_UNIQUE = "world_unique";
    public static final String INDIVIDUAL = "individual";
    public static final String SHARED_ORIGIN = "shared_origin";

    public static final Codec<SalvageObjectData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("placement_id").forGetter(SalvageObjectData::placementId),
            Codec.STRING.fieldOf("layer").forGetter(SalvageObjectData::layer),
            Codec.STRING.optionalFieldOf("lore_page_id").forGetter(SalvageObjectData::lorePageId),
            UUIDUtil.CODEC.optionalFieldOf("target_uuid").forGetter(SalvageObjectData::targetUuid)
    ).apply(instance, SalvageObjectData::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, SalvageObjectData> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SalvageObjectData decode(RegistryFriendlyByteBuf buf) {
            String placementId = ByteBufCodecs.STRING_UTF8.decode(buf);
            String layer = ByteBufCodecs.STRING_UTF8.decode(buf);
            Optional<String> lorePageId = ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).decode(buf);
            Optional<UUID> targetUuid = ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).decode(buf);
            return new SalvageObjectData(placementId, layer, lorePageId, targetUuid);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, SalvageObjectData value) {
            ByteBufCodecs.STRING_UTF8.encode(buf, value.placementId);
            ByteBufCodecs.STRING_UTF8.encode(buf, value.layer);
            ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8).encode(buf, value.lorePageId);
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).encode(buf, value.targetUuid);
        }
    };
}
