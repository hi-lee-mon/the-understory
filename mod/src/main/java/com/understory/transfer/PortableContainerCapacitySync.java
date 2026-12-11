package com.understory.transfer;

import com.understory.network.PortableContainerSyncPayload;

import java.util.HashMap;
import java.util.Map;

/** 専用サーバー接続クライアントが受け取った携行品容量の読み取り専用キャッシュ。 */
public final class PortableContainerCapacitySync {
    private static volatile Map<String, Integer> clientCapacities = Map.of();

    private PortableContainerCapacitySync() {
    }

    public static void handlePayload(PortableContainerSyncPayload payload) {
        Map<String, Integer> capacities = new HashMap<>();
        for (PortableContainerSyncPayload.Entry entry : payload.entries()) {
            if (entry.capacity() > 0) {
                capacities.put(entry.itemId(), entry.capacity());
            }
        }
        clientCapacities = Map.copyOf(capacities);
    }

    static int clientCapacity(String itemId) {
        return clientCapacities.getOrDefault(itemId, 0);
    }

    /** サーバー切断後に前回接続先の容量を残さない。 */
    public static void clearClient() {
        clientCapacities = Map.of();
    }
}
