package com.understory.client;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.understory.TheUnderstory;
import com.understory.content.ReefSkyProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.client.multiplayer.ClientLevel;

import java.util.HashMap;
import java.util.Map;

/** VS-14：assets 側の空光プロファイルを読み、現在バイオームから表示プロファイルを引く。 */
public final class ReefSkyProfiles {
    private static volatile Map<ResourceLocation, ReefSkyProfile> profiles = Map.of();

    private ReefSkyProfiles() {
    }

    public static ReefSkyProfile profileAt(ClientLevel level, BlockPos pos) {
        return level.getBiome(pos).unwrapKey()
                .map(key -> profiles.get(key.location()))
                .orElse(null);
    }

    public static Map<ResourceLocation, ReefSkyProfile> profiles() {
        return profiles;
    }

    public static final class Loader extends SimpleJsonResourceReloadListener {
        public Loader() {
            super(new Gson(), "sky_light_profiles");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> entries, ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<ResourceLocation, ReefSkyProfile> loaded = new HashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : entries.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    TheUnderstory.LOGGER.error("[VS-14] sky light profile is not an object: {}", entry.getKey());
                    continue;
                }
                JsonObject json = entry.getValue().getAsJsonObject();
                ReefSkyProfile profile = ReefSkyProfile.fromJson(entry.getKey(), json);
                loaded.put(profile.biome(), profile);
            }
            profiles = Map.copyOf(loaded);
            TheUnderstory.LOGGER.info("[VS-14] sky light profiles loaded: {}", loaded.keySet());
        }
    }
}
