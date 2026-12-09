package com.understory.client;

import com.understory.compat.jei.UnderstoryJeiPlugin;
import com.understory.network.InvitationVisibilityPayload;
import com.understory.network.OpenInvitationPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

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
                payload.pages().stream().<Component>map(Component::literal).toList())));
    }
}
