package com.understory.worldgen;

import com.understory.content.ReefLayoutDefinitions.InterstitialSpace;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefConnection;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.TerrainFeature;
import com.understory.content.ReefLayoutDefinitions.TerrainParameters;
import com.understory.navigation.NavigationRouteContent;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;



/** 地形生成のnoise数学——fbm/lattice/補間の純粋関数。IslandSkeletonからの責務分割（Issue #617）。 */
final class IslandNoiseMath {
    private IslandNoiseMath() {
    }

    static double fbm(double x, double z, double scale, long salt, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double total = 0.0;
        for (int octave = 0; octave < octaves; octave++) {
            sum += signedValueNoise(x, z, scale / (1 << octave), salt + octave * 1013) * amplitude;
            total += amplitude;
            amplitude *= 0.5;
        }
        return sum / total;
    }

    static double signedValueNoise(double x, double z, double scale, long salt) {
        double nx = x / scale;
        double nz = z / scale;
        int x0 = (int) Math.floor(nx);
        int z0 = (int) Math.floor(nz);
        double tx = fade(nx - x0);
        double tz = fade(nz - z0);
        double v00 = lattice(x0, z0, salt);
        double v10 = lattice(x0 + 1, z0, salt);
        double v01 = lattice(x0, z0 + 1, salt);
        double v11 = lattice(x0 + 1, z0 + 1, salt);
        return lerp(lerp(v00, v10, tx), lerp(v01, v11, tx), tz) * 2.0 - 1.0;
    }

    static double lattice(int x, int z, long salt) {
        long h = x * 0x632BE59BD9B4E019L ^ z * 0x9E3779B97F4A7C15L ^ salt;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return (h & 0xFFFFFF) / (double) 0xFFFFFF;
    }

    static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    static double smoothstep(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    static double wrapAngle(double angle) {
        while (angle > Math.PI) {
            angle -= Math.PI * 2.0;
        }
        while (angle < -Math.PI) {
            angle += Math.PI * 2.0;
        }
        return angle;
    }

    static double ellipseDistance(int x, int z, Position center, double radiusX, double radiusZ) {
        double dx = (x - center.x()) / radiusX;
        double dz = (z - center.z()) / radiusZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    static long saltFor(ReefLayoutDefinition layout) {
        return layout.chapterId().hashCode() * 0x9E3779B97F4A7C15L + layout.center().x() * 31L + layout.center().z();
    }

}
