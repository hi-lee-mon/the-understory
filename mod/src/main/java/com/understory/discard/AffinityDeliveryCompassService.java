package com.understory.discard;

import com.understory.attachment.PlayerChapterStates;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * C2-08：第2章クリア者の縁の羅針盤が指す、自分の未回収アフィニティ配達物。
 * 休眠chunkへ正確な配置位置を探しに行かず、未着弾recordはslot anchorの近似だけを使う。
 */
public final class AffinityDeliveryCompassService {
    public static final String CHAPTER_ID = "chapter02_unread_harbor";
    public static final String ATTUNEMENT_HOOK = "chapter02_compass_attunement";
    public static final String ATTUNEMENT_NOTICE_PENDING_HOOK = "chapter02_compass_attunement_notice_pending";
    private static final ResourceLocation UNREAD_HARBOR_REEF = ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor");
    private static final String WAREHOUSE_ANCHOR = "harbor_warehouse";
    private static final int HARBOR_GUIDE_RANGE = 160;

    private AffinityDeliveryCompassService() {
    }

    public record Target(BlockPos pos, double distanceSqr, boolean exactPosition, String deliveryId) {
    }

    public static boolean hasAttunement(ServerPlayer player) {
        return PlayerChapterStates.get(player).chapter(CHAPTER_ID).hookFlag(ATTUNEMENT_HOOK);
    }

    /** activeな第2章アフィニティ配達だけを見る。target候補がなければ倉庫方向も出さない。 */
    public static Optional<Target> resolveTarget(ServerPlayer player) {
        if (!hasAttunement(player)) {
            return Optional.empty();
        }
        MinecraftServer server = player.getServer();
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(UNREAD_HARBOR_REEF);
        BlockPos warehouse = anchorPosition(layout, WAREHOUSE_ANCHOR);
        if (layout == null || warehouse == null) {
            return Optional.empty();
        }

        List<Candidate> candidates = new ArrayList<>();
        for (OriginDeliveryData.DeliveryRecord record : OriginDeliveryService.deliveryData(server).recordsForOwner(player.getUUID())) {
            if (!isActiveChapter02Delivery(record)) {
                continue;
            }
            Optional<ChapterAffinityService.DecodedDestination> decoded = ChapterAffinityService.decode(record.destination);
            if (decoded.isEmpty() || !CHAPTER_ID.equals(decoded.orElseThrow().destinationId())) {
                continue;
            }
            BlockPos pos;
            boolean exact = OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status) && record.hasPosition;
            if (exact) {
                pos = BlockPos.of(record.position);
            } else {
                pos = anchorPosition(layout, decoded.orElseThrow().slot().anchor());
                if (pos == null) {
                    continue;
                }
            }
            candidates.add(new Candidate(record, pos, exact, horizontalDistanceSqr(player.blockPosition(), pos)));
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }

        double warehouseDistance = horizontalDistanceSqr(player.blockPosition(), warehouse);
        double rangeSqr = (double) HARBOR_GUIDE_RANGE * HARBOR_GUIDE_RANGE;
        if (warehouseDistance > rangeSqr) {
            return Optional.of(new Target(warehouse, warehouseDistance, false, ""));
        }

        Candidate nearest = candidates.stream()
                .filter(candidate -> candidate.distanceSqr() <= rangeSqr)
                .min(Comparator.comparingDouble(Candidate::distanceSqr)
                        .thenComparingInt(candidate -> candidate.record().sequence)
                        .thenComparing(candidate -> candidate.record().id))
                .orElse(null);
        if (nearest == null) {
            return Optional.of(new Target(warehouse, warehouseDistance, false, ""));
        }
        return Optional.of(new Target(nearest.pos(), nearest.distanceSqr(), nearest.exact(), nearest.record().id));
    }

    private static boolean isActiveChapter02Delivery(OriginDeliveryData.DeliveryRecord record) {
        return record != null
                && OriginDeliveryData.isActiveInFlow(record.status)
                && record.activeMemoryCount > 0
                && record.destination != null
                && record.destination.startsWith(CHAPTER_ID + "/");
    }

    private static BlockPos anchorPosition(ReefLayoutDefinition layout, String name) {
        LayoutAnchor anchor = layout == null ? null : layout.anchor(name);
        if (anchor == null) {
            return null;
        }
        return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    private static double horizontalDistanceSqr(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private record Candidate(OriginDeliveryData.DeliveryRecord record, BlockPos pos, boolean exact, double distanceSqr) {
    }
}
