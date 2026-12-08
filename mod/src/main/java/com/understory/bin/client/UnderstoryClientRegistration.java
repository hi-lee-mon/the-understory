package com.understory.bin.client;

import com.understory.bin.UnderstoryMenus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** クライアント専用の UI 登録。Dist.CLIENT 側の Mod コンストラクタからだけ登録し、専用サーバーで画面クラスを読まない。 */
public final class UnderstoryClientRegistration {
    private UnderstoryClientRegistration() {
    }

    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(UnderstoryMenus.L1_BIN.get(), L1BinScreen::new);
    }
}
