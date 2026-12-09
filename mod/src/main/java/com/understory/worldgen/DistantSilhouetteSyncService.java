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
            if (!"distant_silhouette".equals(layout.generationStatus())) {
                continue;
            }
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
        return new DistantSilhouetteSyncPayload(
                capePosition.x(),
                capePosition.y(),
                capePosition.z(),
                List.copyOf(silhouettes));
    }
}
