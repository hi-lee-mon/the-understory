package com.understory.worldgen;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.network.DistantSilhouetteSyncPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** VS-13：遠望専用シルエットの配置を、データパック同期へ乗せる。 */
public final class DistantSilhouetteSyncService {
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");
    private static final ResourceLocation MOONLIT_ISLET = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moonlit_islet");

    private DistantSilhouetteSyncService() {
    }

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        DistantSilhouetteSyncPayload payload = createPayload();
        if (payload == null) {
            return;
        }
        event.getRelevantPlayers().forEach(player -> PacketDistributor.sendToPlayer(player, payload));
    }

    /** 検証でも使う同期ペイロードの正本。配置表が欠ける場合だけ null。 */
    public static DistantSilhouetteSyncPayload createPayload() {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            return null;
        }
        LayoutAnchor cape = beach.anchor("scenic_cape");
        if (cape == null) {
            return null;
        }
        List<Map.Entry<ResourceLocation, ReefLayoutDefinition>> entries = new ArrayList<>(
                UnderstoryContentManager.reefLayouts().entrySet());
        entries.sort(Comparator.comparing(entry -> entry.getKey().toString()));
        List<DistantSilhouetteSyncPayload.Silhouette> silhouettes = new ArrayList<>();
        for (Map.Entry<ResourceLocation, ReefLayoutDefinition> entry : entries) {
            ReefLayoutDefinition layout = entry.getValue();
            // generation_statusではなくview_landmarkを正本にする。Chapter 2のように
            // slice layoutへ昇格した後も、未訪問の遠景として灯台の気配を残せるようにする。
            LayoutAnchor landmark = null;
            for (LayoutAnchor anchor : layout.anchors()) {
                if ("view_landmark".equals(anchor.kind())) {
                    landmark = anchor;
                    break;
                }
            }
            if (landmark == null) {
                continue;
            }
            Position position = landmark.position();
            silhouettes.add(new DistantSilhouetteSyncPayload.Silhouette(
                    entry.getKey().toString(),
                    layout.chapterId(),
                    position.x(),
                    position.y(),
                    position.z()));
        }
        if (silhouettes.isEmpty()) {
            return null;
        }
        Position capePosition = cape.position();
        Position isletPosition = anchorPosition(MOONLIT_ISLET, "moonlit_vista_rim");
        List<DistantSilhouetteSyncPayload.VistaLight> vistaLights = new ArrayList<>();
        addVistaLight(vistaLights, "forest_return", MOON_FOREST, "west_shallows_edge", 82, 226, 142);
        addVistaLight(vistaLights, "village_lights", DRIFT_BEACH, "village_center", 255, 145, 48);
        addVistaLight(vistaLights, "beach_cape", DRIFT_BEACH, "scenic_cape", 105, 190, 255);
        return new DistantSilhouetteSyncPayload(
                capePosition.x(),
                capePosition.y(),
                capePosition.z(),
                isletPosition == null ? 0 : isletPosition.x(),
                isletPosition == null ? 0 : isletPosition.y(),
                isletPosition == null ? 0 : isletPosition.z(),
                List.copyOf(silhouettes),
                List.copyOf(vistaLights));
    }

    private static Position anchorPosition(ResourceLocation reefId, String anchorName) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null || reef.anchor(anchorName) == null) {
            return null;
        }
        return reef.anchor(anchorName).position();
    }

    private static void addVistaLight(
            List<DistantSilhouetteSyncPayload.VistaLight> lights,
            String id,
            ResourceLocation reefId,
            String anchorName,
            int r,
            int g,
            int b) {
        Position pos = anchorPosition(reefId, anchorName);
        if (pos != null) {
            lights.add(new DistantSilhouetteSyncPayload.VistaLight(id, pos.x(), pos.y() + 3, pos.z(), r, g, b));
        }
    }
}
