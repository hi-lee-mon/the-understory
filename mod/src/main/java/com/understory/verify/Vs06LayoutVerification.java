package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.AllocationRegion;
import com.understory.content.ReefLayoutDefinitions.InterstitialSpace;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefConnection;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.ReefRelation;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * VS-06 自動検証——環礁アンカー配置表の受入れ条件をサーバー起動時に確認する。
 * 実行：-Dunderstory.vs06verify=true
 */
public final class Vs06LayoutVerification {
    private static final ResourceLocation DRIFT_BEACH = id("drift_beach");
    private static final ResourceLocation MOON_FOREST = id("moon_forest");
    private static final ResourceLocation MOONLIT_ISLET = id("moonlit_islet");
    private static final ResourceLocation DUMMY_NEXT_REEF = id("dummy_next_reef");
    private static final ResourceLocation UNREAD_HARBOR = id("unread_harbor");
    private static final ResourceLocation UNHELD_SQUARE = id("unheld_square");
    private static final ResourceLocation UNCHOSEN_MINE = id("unchosen_mine");
    private static final ResourceLocation UNSUNG_TOWER = id("unsung_tower");
    private static final ResourceLocation FINAL_SEAT = id("final_seat");
    private static final UUID ALLOCATION_TEST_PLAYER = UUID.fromString("a0600000-0000-4000-a000-000000000001");

    private Vs06LayoutVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs06verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        Checker check = new Checker();

        verifySchemaAndDataDrivenAddition(check);
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        ReefLayoutDefinition forest = UnderstoryContentManager.reefLayout(MOON_FOREST);
        if (beach != null) {
            verifyDriftBeach(check, beach);
        }
        if (forest != null) {
            verifyMoonForestDistances(check, forest);
        }
        if (beach != null && forest != null) {
            verifyConnectionsAndSpaces(check, beach, forest);
            verifyScenicCapeComposition(check, beach);
            verifyRelationsAndConnectionMeasurements(check);
        }

        TheUnderstory.LOGGER.info("[VS-06] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs06halt", "true"))) {
            TheUnderstory.LOGGER.info("[VS-06] verification complete — halting server");
            server.halt(false);
        }
    }

    private static void verifySchemaAndDataDrivenAddition(Checker check) {
        Map<ResourceLocation, ReefLayoutDefinition> layouts = UnderstoryContentManager.reefLayouts();
        check.expect(layouts.containsKey(DRIFT_BEACH) && layouts.containsKey(MOON_FOREST) && layouts.containsKey(MOONLIT_ISLET),
                "配置表ロード: 漂着浜・月の林・月下の小島を JSON から読める");
        check.expect(layouts.containsKey(DUMMY_NEXT_REEF),
                "章量産: ダミー環礁を骨格コード改変なしに JSON 追加で読める");
        ReefLayoutDefinition beach = layouts.get(DRIFT_BEACH);
        check.expect(beach != null
                        && beach.center() != null
                        && !beach.reefType().isBlank()
                        && !beach.anchors().isEmpty()
                        && !beach.relations().isEmpty(),
                "配置表スキーマ: 環礁ID・種別・中心座標・着点アンカー・方位/距離を保持");
        boolean uniqueAnchorNames = true;
        for (ReefLayoutDefinition layout : layouts.values()) {
            uniqueAnchorNames &= layout.anchors().stream().map(LayoutAnchor::name).distinct().count() == layout.anchors().size();
        }
        check.expect(uniqueAnchorNames, "配置表スキーマ: アンカー名は環礁内で一意");
    }

    private static void verifyDriftBeach(Checker check, ReefLayoutDefinition beach) {
        List<String> expected = List.of(
                "landing_point", "nomi_seat_rock", "tidepool_scatter", "communal_heap",
                "predecessor_shore", "stagnant_hollow", "scenic_cape", "return_point");
        List<LayoutAnchor> critical = criticalAnchors(beach);
        boolean sequence = critical.size() == 8;
        boolean forwardShape = true;
        for (int i = 0; i < expected.size() && i < critical.size(); i++) {
            LayoutAnchor anchor = critical.get(i);
            sequence &= anchor.name().equals(expected.get(i)) && anchor.sequence() == i + 1;
        }
        for (int i = 0; i + 1 < 7 && i + 1 < critical.size(); i++) {
            forwardShape &= critical.get(i + 1).position().z() > critical.get(i).position().z();
        }
        check.expect(sequence, "漂着浜: 正典の場所系列8地点を順序どおり定義");
        check.expect(forwardShape, "漂着浜: 場所1〜7が浜の端から奥へ一方通行に近い位置関係");
        long branchCount = beach.anchors().stream().filter(anchor -> anchor.kind().equals("branch")).count();
        check.expect(branchCount == 2
                        && beach.anchor("rocky_shadow") != null
                        && beach.anchor("cape_foot_rune_fragment") != null,
                "漂着浜: 枝部屋2点（磯の陰・岬足下のかけら）を定義");

        LayoutRegion village = null;
        for (LayoutRegion region : beach.regions()) {
            if (region.regionType().equals("village")) {
                village = region;
            }
        }
        LayoutAnchor villageCenter = beach.anchor("village_center");
        LayoutAnchor communalHeap = beach.anchor("communal_heap");
        LayoutAnchor scenicCape = beach.anchor("scenic_cape");
        check.expect(village != null && villageCenter != null && contains(village, villageCenter.position()),
                "漂着浜: 村区画が浜区画内の領域として含まれる");
        check.expect(villageCenter != null && communalHeap != null && scenicCape != null
                        && villageCenter.position().x() < communalHeap.position().x()
                        && villageCenter.position().x() < scenicCape.position().x(),
                "漂着浜: 村は海側の主軸を振り返った浜の奥側に配置");

        AllocationRegion allocation = null;
        for (AllocationRegion region : beach.allocationRegions()) {
            if (region.purpose().equals("player_discard_site")) {
                allocation = region;
            }
        }
        check.expect(allocation != null && allocation.slotCount() > 0
                        && allocation.slotSize().x() > 0 && allocation.slotSize().z() > 0,
                "自分の捨て場: UUID割当に使えるスロット領域を浜区画内へ定義");
        if (allocation != null && communalHeap != null) {
            boolean sharedAnchorsClear = true;
            for (LayoutAnchor anchor : beach.anchors()) {
                sharedAnchorsClear &= !contains(allocation, anchor.position());
            }
            check.expect(sharedAnchorsClear && (village == null || !overlaps(allocation, village)),
                    "自分の捨て場: 共有地点・村区画と重複しない割当領域");
            double heapClearance = horizontalDistanceToRectangle(allocation, communalHeap.position());
            int inlandEdge = allocation.origin().x() + allocation.columns() * allocation.slotSize().x();
            Position allocationCenter = new Position(
                    allocation.origin().x() + allocation.columns() * allocation.slotSize().x() / 2,
                    allocation.origin().y(),
                    allocation.origin().z() + allocation.rows() * allocation.slotSize().z() / 2);
            check.expect(inlandEdge < communalHeap.position().x()
                            && heapClearance >= 20 && heapClearance <= 80
                            && allocationCenter.horizontalDistanceTo(beach.center()) <= 130,
                    "自分の捨て場: 共同堆積の丘の生成域を避けた浜内側の近接領域");
            int slotIndex = Math.floorMod(ALLOCATION_TEST_PLAYER.hashCode(), allocation.slotCount());
            Position slotOrigin = allocation.slotOrigin(slotIndex);
            check.expect(slotIndex >= 0 && slotIndex < allocation.slotCount() && contains(allocation, slotOrigin),
                    "自分の捨て場: UUIDから決定論的に区画内スロット座標を引ける");
        }
    }

    private static void verifyMoonForestDistances(Checker check, ReefLayoutDefinition forest) {
        List<String> expected = List.of(
                "letter_path_entrance", "approach_path", "unwritten_orchard",
                "moon_view_hut", "moon_reading_hill", "picking_hill");
        List<LayoutAnchor> critical = criticalAnchors(forest);
        boolean sequence = critical.size() == 6;
        for (int i = 0; i < expected.size() && i < critical.size(); i++) {
            sequence &= critical.get(i).name().equals(expected.get(i)) && critical.get(i).sequence() == i + 1;
        }
        check.expect(sequence, "月の林: 正典CP6地点をクリティカルパス順で定義");
        check.expect(forest.anchor("twice_discarded_storage") != null
                        && forest.anchor("predecessor_camp") != null
                        && UnderstoryContentManager.reefLayout(MOONLIT_ISLET) != null,
                "月の林: 補助3箇所（物置・露営・月下の小島）を定義");

        boolean segmentDistances = critical.size() == 6;
        double total = 0;
        for (int i = 0; i + 1 < critical.size(); i++) {
            double distance = critical.get(i).position().horizontalDistanceTo(critical.get(i + 1).position());
            total += distance;
            segmentDistances &= distance >= 30 && distance <= 60;
        }
        check.expect(segmentDistances, "距離照合: 01章の場所間が30〜60B");
        check.expect(total >= 150 && total <= 250,
                "距離照合: 01章の総歩距が150〜250m（計測値 " + Math.round(total) + "m）");
    }

    private static void verifyConnectionsAndSpaces(Checker check, ReefLayoutDefinition beach, ReefLayoutDefinition forest) {
        ReefConnection connection = null;
        for (ReefConnection candidate : beach.connections()) {
            if (candidate.id().equals("drift_beach_to_moon_forest")) {
                connection = candidate;
            }
        }
        check.expect(connection != null
                        && connection.fromReef().equals(DRIFT_BEACH.toString())
                        && connection.toReef().equals(MOON_FOREST.toString())
                        && beach.anchor(connection.fromAnchor()) != null
                        && forest.anchor(connection.toAnchor()) != null,
                "環礁間接続: 浜→林の参照先アンカーを解決できる");
        if (connection != null) {
            LayoutAnchor entrance = forest.anchor("letter_path_entrance");
            LayoutAnchor crossingStart = beach.anchor("forest_crossing_start");
            check.expect(entrance != null && crossingStart != null
                            && connection.toPosition().equals(entrance.position())
                            && connection.fromPosition().equals(crossingStart.position()),
                    "環礁間接続: 土手/橋めいた流れの両端着点座標を保持");
        }

        InterstitialSpace sea = null;
        InterstitialSpace stagnation = null;
        for (InterstitialSpace space : beach.spaces()) {
            if (space.spaceType().equals("sea")) {
                sea = space;
            }
            if (space.spaceType().equals("stagnation")) {
                stagnation = space;
            }
        }
        check.expect(sea != null && stagnation != null
                        && sea.connectionIds().contains("drift_beach_to_moon_forest")
                        && stagnation.connectionIds().contains("drift_beach_to_moon_forest"),
                "環礁間空間: 海域・淀み空間を配置表に保持し接続へ紐付ける");
        final InterstitialSpace seaSpace = sea;
        final InterstitialSpace stagnationSpace = stagnation;
        if (connection != null && seaSpace != null && stagnationSpace != null) {
            boolean crossesSea = false;
            boolean crossesStagnation = false;
            List<Position> path = new ArrayList<>();
            path.add(connection.fromPosition());
            path.addAll(connection.waypoints());
            path.add(connection.toPosition());
            for (int i = 0; i + 1 < path.size(); i++) {
                Position start = path.get(i);
                Position end = path.get(i + 1);
                int steps = Math.max(1, (int) Math.ceil(start.horizontalDistanceTo(end)));
                for (int step = 0; step <= steps; step++) {
                    double ratio = (double) step / steps;
                    Position sample = new Position(
                            (int) Math.round(start.x() + (end.x() - start.x()) * ratio),
                            (int) Math.round(start.y() + (end.y() - start.y()) * ratio),
                            (int) Math.round(start.z() + (end.z() - start.z()) * ratio));
                    crossesSea |= contains(seaSpace, sample);
                    crossesStagnation |= contains(stagnationSpace, sample);
                }
            }
            check.expect(crossesSea && crossesStagnation
                            && connection.waypoints().stream().allMatch(point -> contains(seaSpace, point) || contains(stagnationSpace, point)),
                    "環礁間空間: 接続路が海域/淀み空間を通り、中継点はいずれかに属する");
        }
    }

    private static void verifyScenicCapeComposition(Checker check, ReefLayoutDefinition beach) {
        LayoutAnchor cape = beach.anchor("scenic_cape");
        check.expect(cape != null && cape.position().y() >= 75,
                "見晴らしの岬: 環礁群を見渡す高台として定義");
        if (cape == null) {
            return;
        }
        List<ResourceLocation> canonicalTargets = List.of(
                MOON_FOREST, UNREAD_HARBOR, UNHELD_SQUARE, UNCHOSEN_MINE, UNSUNG_TOWER, FINAL_SEAT);
        boolean present = true;
        List<Double> bearings = new ArrayList<>();
        double farthestDistance = 0;
        ResourceLocation farthest = null;
        boolean eastOfCape = true;
        for (ResourceLocation targetId : canonicalTargets) {
            ReefLayoutDefinition target = UnderstoryContentManager.reefLayout(targetId);
            present &= target != null;
            if (target == null) {
                continue;
            }
            Position targetPosition = target.center();
            eastOfCape &= targetPosition.x() > cape.position().x();
            bearings.add(cape.position().horizontalAngleTo(targetPosition));
            double distance = cape.position().horizontalDistanceTo(targetPosition);
            if (distance > farthestDistance) {
                farthestDistance = distance;
                farthest = targetId;
            }
        }
        check.expect(present && eastOfCape,
                "見通し構図: 月の林・港・広場・鉱山・塔・原案の座が岬の海側に並ぶ");
        bearings.sort(Double::compareTo);
        boolean separated = bearings.size() == canonicalTargets.size();
        for (int i = 0; i + 1 < bearings.size(); i++) {
            separated &= bearings.get(i + 1) - bearings.get(i) >= 5.0;
        }
        double span = bearings.isEmpty() ? 0 : bearings.getLast() - bearings.getFirst();
        check.expect(separated && span >= 45,
                "見通し構図: 環礁群が一列に重ならず世界の目次として方位分布する");
        check.expect(FINAL_SEAT.equals(farthest),
                "見通し構図: 原案の座が最遠の白い気配として配置");
        ReefLayoutDefinition harbor = UnderstoryContentManager.reefLayout(UNREAD_HARBOR);
        ReefLayoutDefinition finalSeat = UnderstoryContentManager.reefLayout(FINAL_SEAT);
        check.expect(harbor != null && finalSeat != null
                        && harbor.generationStatus().equals("distant_silhouette")
                        && finalSeat.generationStatus().equals("distant_silhouette"),
                "見通し構図: 未訪問環礁は遠望シルエットとして区別");
    }

    private static void verifyRelationsAndConnectionMeasurements(Checker check) {
        boolean relationDistances = true;
        boolean relationDirections = true;
        boolean connectionDistances = true;
        boolean connectionDirections = true;
        boolean uniqueConnectionIds = true;
        Set<String> connectionIds = new HashSet<>();
        for (ReefLayoutDefinition layout : UnderstoryContentManager.reefLayouts().values()) {
            for (ReefConnection connection : layout.connections()) {
                uniqueConnectionIds &= connectionIds.add(connection.id());
            }
        }
        boolean spaceConnectionReferences = true;
        for (ReefLayoutDefinition layout : UnderstoryContentManager.reefLayouts().values()) {
            for (InterstitialSpace space : layout.spaces()) {
                for (String connectionId : space.connectionIds()) {
                    spaceConnectionReferences &= connectionIds.contains(connectionId);
                }
            }
        }
        for (Map.Entry<ResourceLocation, ReefLayoutDefinition> entry : UnderstoryContentManager.reefLayouts().entrySet()) {
            ReefLayoutDefinition source = entry.getValue();
            for (ReefRelation relation : source.relations()) {
                ReefLayoutDefinition target = UnderstoryContentManager.reefLayout(ResourceLocation.parse(relation.targetReef()));
                if (target == null) {
                    relationDistances = false;
                    relationDirections = false;
                    continue;
                }
                double actualDistance = source.center().horizontalDistanceTo(target.center());
                relationDistances &= Math.abs(actualDistance - relation.distance()) <= 2.0;
                relationDirections &= directionSignMatches(relation.direction(), source.center().horizontalAngleTo(target.center()));
            }
            for (ReefConnection connection : source.connections()) {
                double actualDistance = connection.fromPosition().horizontalDistanceTo(connection.toPosition());
                connectionDistances &= Math.abs(actualDistance - connection.distance()) <= 2.0;
                connectionDirections &= directionSignMatches(connection.direction(), connection.fromPosition().horizontalAngleTo(connection.toPosition()));
            }
        }
        check.expect(relationDistances, "相互配置: 記録された距離が中心座標と一致");
        check.expect(relationDirections, "相互配置: 記録された方位が中心座標の東西南北と一致");
        check.expect(connectionDistances && connectionDirections,
                "環礁間接続: 宣言された方位/距離が着点座標と一致");
        check.expect(uniqueConnectionIds && spaceConnectionReferences,
                "環礁間空間: connection_ids が一意な接続定義へ解決できる");
    }

    private static boolean directionSignMatches(String direction, double angle) {
        boolean eastComponent = angle > -67.5 && angle < 67.5;
        boolean westComponent = angle > 112.5 || angle < -112.5;
        boolean northComponent = angle < 0;
        boolean southComponent = angle > 0;
        if (direction.contains("east") && !eastComponent) {
            return false;
        }
        if (direction.contains("west") && !westComponent) {
            return false;
        }
        if (direction.contains("north") && !northComponent) {
            return false;
        }
        return !direction.contains("south") || southComponent;
    }

    private static List<LayoutAnchor> criticalAnchors(ReefLayoutDefinition layout) {
        return layout.anchors().stream()
                .filter(anchor -> anchor.kind().equals("critical_path"))
                .sorted(Comparator.comparingInt(LayoutAnchor::sequence))
                .toList();
    }

    private static boolean contains(LayoutRegion region, Position position) {
        return position.x() >= region.origin().x() && position.x() < region.origin().x() + region.size().x()
                && position.y() >= region.origin().y() && position.y() < region.origin().y() + region.size().y()
                && position.z() >= region.origin().z() && position.z() < region.origin().z() + region.size().z();
    }

    private static boolean contains(InterstitialSpace space, Position position) {
        return space.center().horizontalDistanceTo(position) <= space.radius();
    }

    private static boolean contains(AllocationRegion region, Position position) {
        return position.x() >= region.origin().x() && position.x() < region.origin().x() + region.columns() * region.slotSize().x()
                && position.z() >= region.origin().z() && position.z() < region.origin().z() + region.rows() * region.slotSize().z();
    }

    private static boolean overlaps(AllocationRegion allocation, LayoutRegion region) {
        int allocationMaxX = allocation.origin().x() + allocation.columns() * allocation.slotSize().x();
        int allocationMaxZ = allocation.origin().z() + allocation.rows() * allocation.slotSize().z();
        int regionMaxX = region.origin().x() + region.size().x();
        int regionMaxZ = region.origin().z() + region.size().z();
        return allocation.origin().x() < regionMaxX && allocationMaxX > region.origin().x()
                && allocation.origin().z() < regionMaxZ && allocationMaxZ > region.origin().z();
    }

    private static double horizontalDistanceToRectangle(AllocationRegion region, Position position) {
        int maxX = region.origin().x() + region.columns() * region.slotSize().x();
        int maxZ = region.origin().z() + region.rows() * region.slotSize().z();
        int dx = position.x() < region.origin().x() ? region.origin().x() - position.x()
                : position.x() >= maxX ? position.x() - maxX + 1 : 0;
        int dz = position.z() < region.origin().z() ? region.origin().z() - position.z()
                : position.z() >= maxZ ? position.z() - maxZ + 1 : 0;
        return Math.hypot(dx, dz);
    }

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean ok, String label) {
            pass += ok ? 1 : 0;
            fail += ok ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-06] {}: {}", label, ok ? "PASS" : "FAIL");
        }
    }
}
