package com.understory.client;

import com.understory.compat.jei.UnderstoryJeiPlugin;
import com.understory.network.InvitationVisibilityPayload;
import com.understory.network.OpenBookPayload;
import com.understory.network.OpenInvitationPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RecipesUpdatedEvent;

/** 招待状パケットのクライアント反映。 */
@OnlyIn(Dist.CLIENT)
public final class ClientInvitationHooks {
    private ClientInvitationHooks() {
    }

    public static void handleVisibility(InvitationVisibilityPayload payload) {
        UnderstoryJeiPlugin.setL2RecipeUnlocked(payload.unlocked());
    }

    public static void openInvitation(OpenInvitationPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new BookViewScreen(new BookViewScreen.BookAccess(
                payload.pages().stream().<Component>map(com.understory.font.UnderstoryFonts::body).toList())));
    }

    public static void openBook(OpenBookPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        BookViewScreen screen = new BookViewScreen(new BookViewScreen.BookAccess(
                payload.pages().stream().<Component>map(com.understory.font.UnderstoryFonts::body).toList()));
        minecraft.setScreen(screen);
        if (!payload.pages().isEmpty()) {
            screen.setPage(payload.initialPage());
        }
    }

    /** レシピ同期完了時に hidden 状態を再適用し、初回ログイン時の表示競合を防ぐ。 */
    public static void onRecipesUpdated(RecipesUpdatedEvent event) {
        UnderstoryJeiPlugin.refreshVisibility();
    }

    /** ワールド/サーバーを抜けたら前回の解禁状態を持ち越さない。 */
    public static void onLoggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        UnderstoryJeiPlugin.resetVisibility();
    }
}
