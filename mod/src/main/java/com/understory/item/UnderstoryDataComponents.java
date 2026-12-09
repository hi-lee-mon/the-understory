package com.understory.item;

import com.understory.TheUnderstory;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** H-04：カスタム DataComponent の登録 */
public final class UnderstoryDataComponents {
    public static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, TheUnderstory.MODID);

    /** 由来情報——誰が・どこで・何を捨てたか。実体共有・表示個別化の実体側 */
    public static final Supplier<DataComponentType<OriginData>> ORIGIN = COMPONENTS.registerComponentType("origin",
            builder -> builder.persistent(OriginData.CODEC).networkSynchronized(OriginData.STREAM_CODEC));

    /** VS-04/VS-05 の検証用状態——拾得図鑑へ登録済みの拾得物かどうかをスタック単位で持つ。 */
    public static final Supplier<DataComponentType<Boolean>> SALVAGE_REGISTERED = COMPONENTS.registerComponentType("salvage_registered",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    private UnderstoryDataComponents() {
    }
}
