package com.understory.worldgen;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.level.dimension.DimensionType;

import java.util.OptionalLong;

/**
 * H-01 スパイク：国次元の dimension_type。
 * 初期値は実験開始点であり、フィールド実験（タスク④）で確定して docs/57 へ書き戻す。
 * 前提：環礁ごとの環境光・空演出の個別制御は次元タイプ単一値ではなく別機構が担う（docs/40 §4.2）——
 * ここでは次元共通の下地として機能する値を検証する。
 */
public final class UnderstoryDimensionTypes {
    public static final ResourceKey<DimensionType> THE_UNDERSTORY_TYPE = ResourceKey.create(
            Registries.DIMENSION_TYPE,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "the_understory"));

    private UnderstoryDimensionTypes() {
    }

    public static void bootstrap(BootstrapContext<DimensionType> context) {
        context.register(THE_UNDERSTORY_TYPE, new DimensionType(
                OptionalLong.of(13000L), // fixedTime：実験初期値＝夕方固定（時刻進行させない正典方針の最小形）
                true,  // hasSkyLight：空あり（欠けた月・共有の空の前提）
                false, // hasCeiling：天井なし
                false, // ultraWarm：ネザー型ではない
                true,  // natural：通常挙動の次元として扱う
                1.0,   // coordinateScale：座標圧縮なし（ワールド固定レイアウトの前提——ADR-0006）
                true,  // bedWorks：ベッド爆破しない（リスポーン優先順位は別機構で制御——docs/32 §2.2）
                false, // respawnAnchorWorks
                -64,   // minY：オーバーワールド同型を初期値とする
                384,   // height
                384,   // logicalHeight
                BlockTags.INFINIBURN_OVERWORLD,
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "the_understory"), // effects：環礁別に空光を切り替える国専用描画系
                0.1f,  // ambientLight：実験初期値（薄暮感——視認性との両立をフィールド実験で確認）
                new DimensionType.MonsterSettings(false, false, UniformInt.of(0, 7), 0)
        ));
    }
}
