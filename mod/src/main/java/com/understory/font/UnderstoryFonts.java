package com.understory.font;

import com.understory.TheUnderstory;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** VS-27：本文・かすれ文字・幻想文字の font id と最小分岐。 */
public final class UnderstoryFonts {
    public static final ResourceLocation BODY = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "body");
    public static final ResourceLocation FADED = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "faded");
    public static final ResourceLocation CIPHER = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "cipher");

    private UnderstoryFonts() {
    }

    public static Component body(String text) {
        return Component.literal(text).withStyle(style -> style.withFont(BODY));
    }

    public static Component faded(String text) {
        return Component.literal(text).withStyle(style -> style.withFont(FADED));
    }

    public static Component cipher(String text) {
        return Component.literal(text).withStyle(style -> style.withFont(CIPHER));
    }
}
