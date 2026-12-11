package com.understory.mixin;

import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FreeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.IntBuffer;

/**
 * VS-27：Minecraftは複数font setのglyph検証を並列実行するが、FreeTypeのface操作は同時実行できない。
 * TTF系3系統を共存させるため、ネイティブ呼出しだけを既存のLIBRARY_LOCKで直列化する。
 */
@Mixin(com.mojang.blaze3d.font.TrueTypeGlyphProvider.class)
public abstract class TrueTypeGlyphProviderMixin {
    @Redirect(
            method = "getGlyph",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Load_Glyph(Lorg/lwjgl/util/freetype/FT_Face;II)I", remap = false),
            remap = false)
    private static int understory$serializeLoadGlyph(FT_Face face, int glyph, int flags) {
        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            return FreeType.FT_Load_Glyph(face, glyph, flags);
        }
    }

    @Redirect(
            method = "getGlyph",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Get_Char_Index(Lorg/lwjgl/util/freetype/FT_Face;J)I", remap = false),
            remap = false)
    private static int understory$serializeCharIndex(FT_Face face, long codepoint) {
        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            return FreeType.FT_Get_Char_Index(face, codepoint);
        }
    }

    @Redirect(
            method = "getSupportedGlyphs",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Get_First_Char(Lorg/lwjgl/util/freetype/FT_Face;Ljava/nio/IntBuffer;)J", remap = false),
            remap = false)
    private static long understory$serializeFirstChar(FT_Face face, IntBuffer glyphIndex) {
        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            return FreeType.FT_Get_First_Char(face, glyphIndex);
        }
    }

    @Redirect(
            method = "getSupportedGlyphs",
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/freetype/FreeType;FT_Get_Next_Char(Lorg/lwjgl/util/freetype/FT_Face;JLjava/nio/IntBuffer;)J", remap = false),
            remap = false)
    private static long understory$serializeNextChar(FT_Face face, long characterCode, IntBuffer glyphIndex) {
        synchronized (FreeTypeUtil.LIBRARY_LOCK) {
            return FreeType.FT_Get_Next_Char(face, characterCode, glyphIndex);
        }
    }
}
