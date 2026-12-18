package com.understory.letter;

import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition;

/** C2-04霧cellのpure計算。server同期・client描画・VS検証が同じ式を使う。 */
public final class UnreadHarborFogMath {
    private UnreadHarborFogMath() {
    }

    public static int cellCoord(int blockCoord, int cellSize) {
        return Math.floorDiv(blockCoord, cellSize);
    }

    public static int cellCenter(int cellCoord, int cellSize) {
        return cellCoord * cellSize + cellSize / 2;
    }

    public static boolean insideActive(ChapterFogRulesDefinition.FogChapter rule, int x, int z) {
        return rule != null && rule.activeRegion() != null && rule.activeRegion().containsXZ(x, z);
    }

    /** cell代表点（中心）が属する地域の最大density。active内で地域外なら1。 */
    public static int densityAtCell(ChapterFogRulesDefinition.FogChapter rule, int cellX, int cellZ) {
        if (rule == null || rule.cellSize() <= 0) {
            return 0;
        }
        return densityAtBlock(rule, cellCenter(cellX, rule.cellSize()), cellCenter(cellZ, rule.cellSize()));
    }

    public static int densityAtBlock(ChapterFogRulesDefinition.FogChapter rule, int x, int z) {
        if (!insideActive(rule, x, z)) {
            return 0;
        }
        int density = 1;
        for (ChapterFogRulesDefinition.FogDensityRegion region : rule.densityRegions()) {
            if (region.containsXZ(x, z)) {
                density = Math.max(density, region.density());
            }
        }
        return density;
    }

    /** density1を遠く薄く、density3を手前まで濃くする。shaderではなくvanilla fog距離へ掛ける係数。 */
    public static float fogFarScale(int density) {
        return switch (density) {
            case 3 -> 0.25F;
            case 2 -> 0.42F;
            case 1 -> 0.65F;
            default -> 1.0F;
        };
    }

    public static boolean activeCell(ChapterFogRulesDefinition.FogChapter rule, int cellX, int cellZ) {
        return densityAtCell(rule, cellX, cellZ) > 0;
    }

    public static boolean initialClearCell(ChapterFogRulesDefinition.FogChapter rule, int cellX, int cellZ) {
        if (!activeCell(rule, cellX, cellZ)) {
            return false;
        }
        int centerX = cellCenter(cellX, rule.cellSize());
        int centerZ = cellCenter(cellZ, rule.cellSize());
        for (ChapterFogRulesDefinition.FogRect region : rule.initialClearRegions()) {
            if (region.containsXZ(centerX, centerZ)) {
                return true;
            }
        }
        return false;
    }

    /** x/z矩形の中心を含むcell座標範囲。端のcellを拾いすぎないよう角ではなく中心基準。 */
    public static int[] cellRangeForRect(ChapterFogRulesDefinition.FogRect rect, int cellSize) {
        int centerX = rect.x() + rect.width() / 2;
        int centerZ = rect.z() + rect.length() / 2;
        return new int[] {
                cellCoord(rect.x(), cellSize),
                cellCoord(rect.z(), cellSize),
                cellCoord(rect.x() + rect.width() - 1, cellSize),
                cellCoord(rect.z() + rect.length() - 1, cellSize),
                centerX,
                centerZ
        };
    }
}
