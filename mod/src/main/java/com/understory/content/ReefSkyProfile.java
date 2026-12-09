package com.understory.content;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;

/**
 * VS-14：環礁別の空光プロファイル。
 * 見え方はクライアント表示層だけの定義であり、サーバー権威のワールド時刻・月齢状態を持たない。
 */
public record ReefSkyProfile(
        ResourceLocation biome,
        boolean customSky,
        int skyColor,
        float starBrightness,
        int moonPhase,
        float moonRotationDegrees,
        float moonAlpha,
        boolean useWorldMoonPhase,
        float skyRedScale,
        float skyGreenScale,
        float skyBlueScale) {

    public static ReefSkyProfile fromJson(ResourceLocation id, JsonObject json) {
        ResourceLocation biome = ResourceLocation.parse(GsonHelper.getAsString(json, "biome"));
        boolean customSky = GsonHelper.getAsBoolean(json, "custom_sky", false);
        int skyColor = parseColor(GsonHelper.getAsString(json, "sky_color", "#000000"));
        float starBrightness = GsonHelper.getAsFloat(json, "star_brightness", 0.0f);
        if (starBrightness < 0.0f || starBrightness > 1.0f) {
            throw new JsonParseException(id + ": star_brightness must be 0.0..1.0");
        }
        int moonPhase = GsonHelper.getAsInt(json, "moon_phase", 5);
        if (moonPhase < 0 || moonPhase > 7) {
            throw new JsonParseException(id + ": moon_phase must be 0..7");
        }
        float moonRotation = GsonHelper.getAsFloat(json, "moon_rotation_degrees", 165.0f);
        float moonAlpha = GsonHelper.getAsFloat(json, "moon_alpha", 1.0f);
        if (moonAlpha < 0.0f || moonAlpha > 1.0f) {
            throw new JsonParseException(id + ": moon_alpha must be 0.0..1.0");
        }
        boolean useWorldMoonPhase = GsonHelper.getAsBoolean(json, "use_world_moon_phase", false);
        JsonObject light = GsonHelper.getAsJsonObject(json, "sky_light_scale", new JsonObject());
        return new ReefSkyProfile(
                biome,
                customSky,
                skyColor,
                starBrightness,
                moonPhase,
                moonRotation,
                moonAlpha,
                useWorldMoonPhase,
                scale(light, "red"),
                scale(light, "green"),
                scale(light, "blue"));
    }

    private static float scale(JsonObject json, String key) {
        float value = GsonHelper.getAsFloat(json, key, 1.0f);
        if (value < 0.0f || value > 1.5f) {
            throw new JsonParseException("sky_light_scale." + key + " must be 0.0..1.5");
        }
        return value;
    }

    private static int parseColor(String value) {
        if (!value.matches("#[0-9a-fA-F]{6}")) {
            throw new JsonParseException("sky_color must be #rrggbb: " + value);
        }
        return Integer.parseInt(value.substring(1), 16);
    }

    public float skyRed() {
        return ((skyColor >> 16) & 0xff) / 255.0f;
    }

    public float skyGreen() {
        return ((skyColor >> 8) & 0xff) / 255.0f;
    }

    public float skyBlue() {
        return (skyColor & 0xff) / 255.0f;
    }
}
