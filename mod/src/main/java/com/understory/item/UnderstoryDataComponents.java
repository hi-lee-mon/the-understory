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

    /** VS-04/VS-05 の旧検証用状態。判定には使わず、旧アイテムNBTの読込互換だけに残す。 */
    public static final Supplier<DataComponentType<Boolean>> SALVAGE_REGISTERED = COMPONENTS.registerComponentType("salvage_registered",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** S2-02：没腐度経済で後付けされた没腐汚染。アイテム種別と由来を保ったまま復路不可へ接続する。 */
    public static final Supplier<DataComponentType<Boolean>> MOLD_CONTAMINATED_DYNAMIC = COMPONENTS.registerComponentType("mold_contaminated_dynamic",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** VS-05 の検証用状態——没腐汚染が浄化済みかどうかをスタック単位で持つ。 */
    public static final Supplier<DataComponentType<Boolean>> MOLD_PURIFIED = COMPONENTS.registerComponentType("mold_purified",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** VS-16：拾得実体・拾得後アイテムを配置ID・層・ロア安定IDへ結ぶ。 */
    public static final Supplier<DataComponentType<com.understory.salvage.SalvageObjectData>> SALVAGE_OBJECT = COMPONENTS.registerComponentType("salvage_object",
            builder -> builder.persistent(com.understory.salvage.SalvageObjectData.CODEC).networkSynchronized(com.understory.salvage.SalvageObjectData.STREAM_CODEC));

    /** VS-18：由来物を誰が返却のために持っているか。アイテムへ永続化する最小状態。 */
    public static final Supplier<DataComponentType<String>> ORIGIN_DELIVERY_STATE = COMPONENTS.registerComponentType("origin_delivery_state",
            builder -> builder.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    /** VS-05 の検証用状態——N-ITEM-027 が拾い直し完了（使用済み）かどうかをスタック単位で持つ。 */
    public static final Supplier<DataComponentType<Boolean>> RECLAIM_COMPLETED = COMPONENTS.registerComponentType("reclaim_completed",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** S2-03：白紙の名札で名を与えられ、拾い直しへ近づいた拾得物/没素材。 */
    public static final Supplier<DataComponentType<Boolean>> NAMED_SALVAGE = COMPONENTS.registerComponentType("named_salvage",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** VS-22：追体験の写し。記録アイテムなので器に入っていても死亡喪失へ巻き込まない。 */
    public static final Supplier<DataComponentType<Boolean>> JOURNAL_COPY = COMPONENTS.registerComponentType("journal_copy",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** VS-21：没腐の塊が静まった後にだけ付く露出印。拾得時にインベントリへは残さない。 */
    public static final Supplier<DataComponentType<Boolean>> SMALL_ENCOUNTER_EXPOSED = COMPONENTS.registerComponentType("small_encounter_exposed",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** HG-0108c：白紙の最終頁が属する章ID。複数章の頁が混ざっても対応章へだけ使えるようにする。 */
    public static final Supplier<DataComponentType<String>> FINAL_PAGE_CHAPTER = COMPONENTS.registerComponentType("final_page_chapter",
            builder -> builder.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8));

    /** C2-07：誤配で届いた手紙。二度棄て時に通常の座行き記録と区別する。 */
    public static final Supplier<DataComponentType<Boolean>> MISDELIVERED_LETTER = COMPONENTS.registerComponentType("misdelivered_letter",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    /** C2-08：灯台守からの返信として届いたwritten book。将来の鍛錬素材判定が任意の署名本と区別できるようにする。 */
    public static final Supplier<DataComponentType<Boolean>> REPLY_LETTER = COMPONENTS.registerComponentType("reply_letter",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    private UnderstoryDataComponents() {
    }
}
