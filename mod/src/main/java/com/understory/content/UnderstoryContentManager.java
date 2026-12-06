package com.understory.content;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.ChapterDefinition;
import com.understory.content.ContentDefinitions.GuidanceChannelDefinition;
import com.understory.content.ContentDefinitions.LorePageDefinition;
import com.understory.content.ContentDefinitions.MobStatsDefinition;
import com.understory.content.ContentDefinitions.PortableContainerDefinition;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * 静的コンテンツのデータ駆動ローダー。
 * data/understory/understory_content/ 配下の JSON を読み、章・頁・数値・導線・携行品容量・
 * 環礁アンカー配置の定義を登録する。章や環礁を足すときは骨格コードではなく JSON を足す。
 *
 * ロア取得状態・プレイヤー進行などの動的状態はここに置かない。
 */
public final class UnderstoryContentManager {
    private static final Gson GSON = new Gson();
    private static final String ROOT = "understory_content";

    private static volatile ContentData data = ContentData.EMPTY;

    private UnderstoryContentManager() {
    }

    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    public static Map<ResourceLocation, ChapterDefinition> chapters() {
        return data.chapters();
    }

    public static Map<ResourceLocation, LorePageDefinition> lorePages() {
        return data.lorePages();
    }

    public static Map<ResourceLocation, MobStatsDefinition> mobStats() {
        return data.mobStats();
    }

    public static Map<ResourceLocation, GuidanceChannelDefinition> guidanceChannels() {
        return data.guidanceChannels();
    }

    public static Map<ResourceLocation, PortableContainerDefinition> portableContainers() {
        return data.portableContainers();
    }

    public static Map<ResourceLocation, ReefLayoutDefinition> reefLayouts() {
        return data.reefLayouts();
    }

    public static ChapterDefinition chapter(ResourceLocation id) {
        return data.chapters().get(id);
    }

    public static LorePageDefinition lorePage(ResourceLocation id) {
        return data.lorePages().get(id);
    }

    public static PortableContainerDefinition portableContainer(ResourceLocation itemId) {
        String id = itemId.toString();
        for (PortableContainerDefinition definition : data.portableContainers().values()) {
            if (definition.itemId().equals(id)) {
                return definition;
            }
        }
        return null;
    }

    public static ReefLayoutDefinition reefLayout(ResourceLocation id) {
        return data.reefLayouts().get(id);
    }

    public record ContentData(
            Map<ResourceLocation, ChapterDefinition> chapters,
            Map<ResourceLocation, LorePageDefinition> lorePages,
            Map<ResourceLocation, MobStatsDefinition> mobStats,
            Map<ResourceLocation, GuidanceChannelDefinition> guidanceChannels,
            Map<ResourceLocation, PortableContainerDefinition> portableContainers,
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
        private static final ContentData EMPTY = new ContentData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    private record Prepared(Map<String, Map<ResourceLocation, JsonElement>> raw) {
    }

    private static final class Loader extends SimplePreparableReloadListener<Prepared> {
        @Override
        protected Prepared prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, Map<ResourceLocation, JsonElement>> raw = new HashMap<>();
            scan(resourceManager, "chapters", raw);
            scan(resourceManager, "lore_pages", raw);
            scan(resourceManager, "mob_stats", raw);
            scan(resourceManager, "guidance_channels", raw);
            scan(resourceManager, "portable_containers", raw);
            scan(resourceManager, "reef_layouts", raw);
            return new Prepared(raw);
        }

        private void scan(ResourceManager resourceManager, String directory, Map<String, Map<ResourceLocation, JsonElement>> raw) {
            Map<ResourceLocation, JsonElement> entries = new HashMap<>();
            SimpleJsonResourceReloadListener.scanDirectory(resourceManager, ROOT + "/" + directory, GSON, entries);
            raw.put(directory, entries);
        }

        @Override
        protected void apply(Prepared prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            ContentData loaded = new ContentData(
                    decode(prepared.raw().getOrDefault("chapters", Map.of()), ChapterDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("lore_pages", Map.of()), LorePageDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("mob_stats", Map.of()), MobStatsDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("guidance_channels", Map.of()), GuidanceChannelDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("portable_containers", Map.of()), PortableContainerDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("reef_layouts", Map.of()), ReefLayoutDefinition.CODEC));
            data = loaded;
            TheUnderstory.LOGGER.info(
                    "[UnderstoryContent] loaded: chapters={} lorePages={} mobStats={} guidance={} portableContainers={} reefLayouts={}",
                    loaded.chapters().size(), loaded.lorePages().size(), loaded.mobStats().size(),
                    loaded.guidanceChannels().size(), loaded.portableContainers().size(), loaded.reefLayouts().size());
        }

        private static <T> Map<ResourceLocation, T> decode(Map<ResourceLocation, JsonElement> raw, Codec<T> codec) {
            Map<ResourceLocation, T> decoded = new HashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : raw.entrySet()) {
                T value = codec.parse(JsonOps.INSTANCE, entry.getValue())
                        .result()
                        .orElseThrow(() -> new IllegalStateException("Understory コンテンツJSONの読み込みに失敗: " + entry.getKey()));
                decoded.put(entry.getKey(), value);
            }
            return Map.copyOf(decoded);
        }
    }
}
