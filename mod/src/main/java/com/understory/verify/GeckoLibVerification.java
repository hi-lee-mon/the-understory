package com.understory.verify;

import com.understory.TheUnderstory;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.constant.DefaultAnimations;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * VS-01：GeckoLib jarJar 同梱の導通確認。
 * 受入れ条件⑤は「最小のテストエンティティまたは API 初期化ログ」を認めるため、
 * サーバー起動時に軽量なダミー Animatable へコントローラーを登録し、API 初期化ログで確認する。
 */
public final class GeckoLibVerification {
    private static final String CONTROLLER_NAME = "vs01_smoke";

    private GeckoLibVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        SmokeAnimatable animatable = new SmokeAnimatable();
        AnimatableManager<?> manager = animatable.getAnimatableInstanceCache().getManagerForId(0);
        boolean controllerRegistered = manager.getAnimationControllers().containsKey(CONTROLLER_NAME);
        boolean modLoaded = ModList.get().isLoaded("geckolib");

        if (controllerRegistered && modLoaded) {
            TheUnderstory.LOGGER.info("[VS-01] PASS: GeckoLib animation controller registered (controller={}, source=jarJar)", CONTROLLER_NAME);
        } else {
            TheUnderstory.LOGGER.error("[VS-01] FAIL: GeckoLib verification failed (controllerRegistered={}, modLoaded={})", controllerRegistered, modLoaded);
        }
    }

    /** 描画・スポーンを伴わない最小 Animatable。ControllerRegistrar の登録経路だけを検証する。 */
    private static final class SmokeAnimatable implements GeoAnimatable {
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            controllers.add(new AnimationController<>(this, CONTROLLER_NAME, 0, state -> state.setAndContinue(DefaultAnimations.IDLE)));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return cache;
        }

        @Override
        public double getTick(Object object) {
            return 0;
        }
    }
}
