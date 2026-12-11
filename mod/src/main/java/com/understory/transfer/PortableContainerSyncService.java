package com.understory.transfer;

import com.understory.content.ContentDefinitions.PortableContainerDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.network.PortableContainerSyncPayload;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.List;

/** VS-28/R-50：携行品容量の正本をサーバーのデータパックへ置いたまま、表示用にクライアントへ配る。 */
public final class PortableContainerSyncService {
    private PortableContainerSyncService() {
    }

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        PortableContainerSyncPayload payload = createPayload();
        event.getRelevantPlayers().forEach(player -> PacketDistributor.sendToPlayer(player, payload));
    }

    /** 検証でも使う同期ペイロードの正本。 */
    public static PortableContainerSyncPayload createPayload() {
        List<PortableContainerSyncPayload.Entry> entries = UnderstoryContentManager.portableContainers().values().stream()
                .filter(definition -> definition.capacity() > 0)
                .sorted(Comparator.comparing(PortableContainerDefinition::itemId))
                .map(definition -> new PortableContainerSyncPayload.Entry(definition.itemId(), definition.capacity()))
                .toList();
        return new PortableContainerSyncPayload(entries);
    }
}
