package com.understory.worldgen;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/**
 * H-01 スパイク：noise_settings の最小構成＋対照実験変種。
 * 基底はバニラ公開ファクトリ `NoiseGeneratorSettings.overworld(context, ...)`（内部で protected な
 * NoiseRouterData.overworld を呼ぶ——mod から直接呼ぶことは 1.21.1 では不可のため本ファクトリ経由）。
 * 検証②「noise_settings が地形輪郭を制御できるか」のため、同一シード・同一ワールド内で同時計測できる
 * 対照変種を並列キーで登録する（スパイク用の検証資産であり製品には残さない）。
 * 国の地形そのもの（環礁骨格）は H-07 の方式（案C 骨格コード＋肌ノイズ）が担う。
 */
public final class UnderstoryNoiseSettings {
    /** 基底：オーバーワールド型（sea_level=63） */
    public static final ResourceKey<NoiseGeneratorSettings> THE_UNDERSTORY_NOISE = key("the_understory");
    /** 対照E1：海面+12（sea_level=75）——海/陸比が単調に変わるはず */
    public static final ResourceKey<NoiseGeneratorSettings> HIGHSEA_NOISE = key("the_understory_highsea");
    /** 対照E2：amplified——ルーター差で地形の起伏そのものが激変するはず */
    public static final ResourceKey<NoiseGeneratorSettings> AMPLIFIED_NOISE = key("the_understory_amplified");

    private static ResourceKey<NoiseGeneratorSettings> key(String path) {
        return ResourceKey.create(Registries.NOISE_SETTINGS,
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path));
    }

    private UnderstoryNoiseSettings() {
    }

    public static void bootstrap(BootstrapContext<NoiseGeneratorSettings> context) {
        // 自己レジストリ内のバニラ登録値は datagen のユニバーサルオーナ経由では束縛されないため、
        // 既存キーの複製参照はできない（1.21.1 datagen 実機検証で確認）——ファクトリで都度構築する
        NoiseGeneratorSettings baseline = NoiseGeneratorSettings.overworld(context, false, false);
        context.register(THE_UNDERSTORY_NOISE, baseline);

        // E1：海面だけを引き上げた変種（レコードアクセサ複製＋sea_level 差し替え）
        context.register(HIGHSEA_NOISE, new NoiseGeneratorSettings(
                baseline.noiseSettings(),
                baseline.defaultBlock(),
                baseline.defaultFluid(),
                baseline.noiseRouter(),
                baseline.surfaceRule(),
                baseline.spawnTarget(),
                75, // seaLevel：63→75
                baseline.disableMobGeneration(),
                baseline.aquifersEnabled(),
                baseline.oreVeinsEnabled(),
                baseline.useLegacyRandomSource()
        ));

        // E2：amplified ファクトリ変種——noise_router そのものが異なる
        context.register(AMPLIFIED_NOISE, NoiseGeneratorSettings.overworld(context, true, false));
    }
}
