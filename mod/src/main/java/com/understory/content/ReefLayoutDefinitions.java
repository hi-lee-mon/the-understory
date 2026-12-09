package com.understory.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;

/**
 * VS-06：環礁アンカー配置表のスキーマ。
 * 章・環礁を足すときは骨格コードを改めず、この JSON 行を足す。
 * ここには固定レイアウトのみを置き、ワールドの生成状態やプレイヤー別の割当結果は置かない。
 */
public final class ReefLayoutDefinitions {
    private ReefLayoutDefinitions() {
    }

    public record Position(int x, int y, int z) {
        public static final Codec<Position> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("x").forGetter(Position::x),
                Codec.INT.fieldOf("y").forGetter(Position::y),
                Codec.INT.fieldOf("z").forGetter(Position::z)
        ).apply(instance, Position::new));

        public double horizontalDistanceTo(Position other) {
            return Math.hypot((double) other.x - x, (double) other.z - z);
        }

        /** 東を0度、南へ正とする水平方位角。 */
        public double horizontalAngleTo(Position other) {
            return Math.toDegrees(Math.atan2((double) other.z - z, (double) other.x - x));
        }
    }

    public record LayoutAnchor(
            String name,
            String kind,
            int sequence,
            Position position,
            String scaleBand) {
        public static final Codec<LayoutAnchor> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(LayoutAnchor::name),
                Codec.STRING.fieldOf("kind").forGetter(LayoutAnchor::kind),
                Codec.INT.fieldOf("sequence").forGetter(LayoutAnchor::sequence),
                Position.CODEC.fieldOf("position").forGetter(LayoutAnchor::position),
                Codec.STRING.fieldOf("scale_band").forGetter(LayoutAnchor::scaleBand)
        ).apply(instance, LayoutAnchor::new));
    }

    public record LayoutRegion(
            String name,
            String regionType,
            Position origin,
            Position size) {
        public static final Codec<LayoutRegion> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(LayoutRegion::name),
                Codec.STRING.fieldOf("region_type").forGetter(LayoutRegion::regionType),
                Position.CODEC.fieldOf("origin").forGetter(LayoutRegion::origin),
                Position.CODEC.fieldOf("size").forGetter(LayoutRegion::size)
        ).apply(instance, LayoutRegion::new));
    }

    /** VS-12 の UUID→座標割当が参照する、共有位置だけを定義する区画。 */
    public record AllocationRegion(
            String name,
            String purpose,
            Position origin,
            Position slotSize,
            int columns,
            int rows) {
        public static final Codec<AllocationRegion> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("name").forGetter(AllocationRegion::name),
                Codec.STRING.fieldOf("purpose").forGetter(AllocationRegion::purpose),
                Position.CODEC.fieldOf("origin").forGetter(AllocationRegion::origin),
                Position.CODEC.fieldOf("slot_size").forGetter(AllocationRegion::slotSize),
                Codec.INT.fieldOf("columns").forGetter(AllocationRegion::columns),
                Codec.INT.fieldOf("rows").forGetter(AllocationRegion::rows)
        ).apply(instance, AllocationRegion::new));

        public int slotCount() {
            return columns * rows;
        }

        public Position slotOrigin(int index) {
            if (index < 0 || index >= slotCount()) {
                throw new IndexOutOfBoundsException("捨て場スロット範囲外: " + index);
            }
            int column = index % columns;
            int row = index / columns;
            return new Position(
                    origin.x() + column * slotSize.x(),
                    origin.y(),
                    origin.z() + row * slotSize.z());
        }

        /** 区画の北西端でなく、利用者が立つ中心位置。Y は配置表の区画基準面の1段上。 */
        public Position slotCenter(int index) {
            Position slotOrigin = slotOrigin(index);
            return new Position(
                    slotOrigin.x() + slotSize.x() / 2,
                    slotOrigin.y() + 1,
                    slotOrigin.z() + slotSize.z() / 2);
        }
    }

    public record ReefRelation(
            String targetReef,
            String direction,
            int distance) {
        public static final Codec<ReefRelation> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("target_reef").forGetter(ReefRelation::targetReef),
                Codec.STRING.fieldOf("direction").forGetter(ReefRelation::direction),
                Codec.INT.fieldOf("distance").forGetter(ReefRelation::distance)
        ).apply(instance, ReefRelation::new));
    }

    public record ReefConnection(
            String id,
            String connectionType,
            String fromReef,
            String fromAnchor,
            String toReef,
            String toAnchor,
            Position fromPosition,
            Position toPosition,
            List<Position> waypoints,
            String direction,
            int distance) {
        public static final Codec<ReefConnection> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(ReefConnection::id),
                Codec.STRING.fieldOf("connection_type").forGetter(ReefConnection::connectionType),
                Codec.STRING.fieldOf("from_reef").forGetter(ReefConnection::fromReef),
                Codec.STRING.fieldOf("from_anchor").forGetter(ReefConnection::fromAnchor),
                Codec.STRING.fieldOf("to_reef").forGetter(ReefConnection::toReef),
                Codec.STRING.fieldOf("to_anchor").forGetter(ReefConnection::toAnchor),
                Position.CODEC.fieldOf("from_position").forGetter(ReefConnection::fromPosition),
                Position.CODEC.fieldOf("to_position").forGetter(ReefConnection::toPosition),
                Position.CODEC.listOf().optionalFieldOf("waypoints", List.of()).forGetter(ReefConnection::waypoints),
                Codec.STRING.fieldOf("direction").forGetter(ReefConnection::direction),
                Codec.INT.fieldOf("distance").forGetter(ReefConnection::distance)
        ).apply(instance, ReefConnection::new));
    }

    /** 環礁間の海域・淀み空間。接続の着点が属する空間として VS-13 が参照する。 */
    public record InterstitialSpace(
            String id,
            String spaceType,
            Position center,
            int radius,
            List<String> connectionIds) {
        public static final Codec<InterstitialSpace> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(InterstitialSpace::id),
                Codec.STRING.fieldOf("space_type").forGetter(InterstitialSpace::spaceType),
                Position.CODEC.fieldOf("center").forGetter(InterstitialSpace::center),
                Codec.INT.fieldOf("radius").forGetter(InterstitialSpace::radius),
                Codec.STRING.listOf().optionalFieldOf("connection_ids", List.of()).forGetter(InterstitialSpace::connectionIds)
        ).apply(instance, InterstitialSpace::new));
    }

    /** VS-07：骨格コードが読む島体パラメータ。半径0は配置アンカーから自動推定する。 */
    public record TerrainParameters(
            String shape,
            int radiusX,
            int radiusZ,
            int baseHeight,
            double relief,
            double edgeNoise,
            int shoreWidth) {
        public static final TerrainParameters DEFAULT = new TerrainParameters("generic", 0, 0, 64, 1.0, 0.12, 28);
        public static final Codec<TerrainParameters> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("shape", "generic").forGetter(TerrainParameters::shape),
                Codec.INT.optionalFieldOf("radius_x", 0).forGetter(TerrainParameters::radiusX),
                Codec.INT.optionalFieldOf("radius_z", 0).forGetter(TerrainParameters::radiusZ),
                Codec.INT.optionalFieldOf("base_height", 64).forGetter(TerrainParameters::baseHeight),
                Codec.DOUBLE.optionalFieldOf("relief", 1.0).forGetter(TerrainParameters::relief),
                Codec.DOUBLE.optionalFieldOf("edge_noise", 0.12).forGetter(TerrainParameters::edgeNoise),
                Codec.INT.optionalFieldOf("shore_width", 28).forGetter(TerrainParameters::shoreWidth)
        ).apply(instance, TerrainParameters::new));
    }

    public record ReefLayoutDefinition(
            String chapterId,
            String reefType,
            String generationStatus,
            Position center,
            String scaleBand,
            List<LayoutAnchor> anchors,
            List<LayoutRegion> regions,
            List<AllocationRegion> allocationRegions,
            List<ReefRelation> relations,
            List<ReefConnection> connections,
            List<InterstitialSpace> spaces,
            TerrainParameters terrain) {
        public static final Codec<ReefLayoutDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("chapter_id").forGetter(ReefLayoutDefinition::chapterId),
                Codec.STRING.fieldOf("reef_type").forGetter(ReefLayoutDefinition::reefType),
                Codec.STRING.fieldOf("generation_status").forGetter(ReefLayoutDefinition::generationStatus),
                Position.CODEC.fieldOf("center").forGetter(ReefLayoutDefinition::center),
                Codec.STRING.fieldOf("scale_band").forGetter(ReefLayoutDefinition::scaleBand),
                LayoutAnchor.CODEC.listOf().optionalFieldOf("anchors", List.of()).forGetter(ReefLayoutDefinition::anchors),
                LayoutRegion.CODEC.listOf().optionalFieldOf("regions", List.of()).forGetter(ReefLayoutDefinition::regions),
                AllocationRegion.CODEC.listOf().optionalFieldOf("allocation_regions", List.of()).forGetter(ReefLayoutDefinition::allocationRegions),
                ReefRelation.CODEC.listOf().optionalFieldOf("relations", List.of()).forGetter(ReefLayoutDefinition::relations),
                ReefConnection.CODEC.listOf().optionalFieldOf("connections", List.of()).forGetter(ReefLayoutDefinition::connections),
                InterstitialSpace.CODEC.listOf().optionalFieldOf("spaces", List.of()).forGetter(ReefLayoutDefinition::spaces),
                TerrainParameters.CODEC.optionalFieldOf("terrain", TerrainParameters.DEFAULT).forGetter(ReefLayoutDefinition::terrain)
        ).apply(instance, ReefLayoutDefinition::new));

        public LayoutAnchor anchor(String name) {
            for (LayoutAnchor anchor : anchors) {
                if (anchor.name().equals(name)) {
                    return anchor;
                }
            }
            return null;
        }
    }
}
