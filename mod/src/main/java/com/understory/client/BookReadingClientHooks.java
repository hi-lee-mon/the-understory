package com.understory.client;

import com.understory.network.CloseBookPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** NAV-01：読書画面のcloseだけをserverへ返す。openの権威はserver側の発火点に残す。 */
public final class BookReadingClientHooks {
    private BookReadingClientHooks() {
    }

    public static void onScreenClosing(ScreenEvent.Closing event) {
        // 切断処理に伴う画面破棄では送信先が既に無いことがある。server側はlogoutで状態を掃除するため、
        // 接続が残る通常closeだけを送ればよい。
        if (isBookScreen(event.getScreen()) && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new CloseBookPayload());
        }
    }

    private static boolean isBookScreen(Screen screen) {
        if (screen instanceof UnderstoryBookScreen || screen instanceof BookViewScreen || screen instanceof BookEditScreen) {
            return true;
        }
        // Patchouli非導入環境でもクラス解決で落ちないよう、ここだけ名前で判定する。
        String className = screen.getClass().getName();
        return className.startsWith("vazkii.patchouli.") && className.contains("Book");
    }
}
