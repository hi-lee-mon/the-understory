package com.understory.letter;

import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition.FogChapter;
import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition.FogDensityRegion;
import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition.FogMob;
import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition.FogRect;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnreadHarborFogMathTest {
    @Test
    void cellCoordinatesUseFloorDivisionAndCenterCellPositions() {
        assertEquals(-1, UnreadHarborFogMath.cellCoord(-1, 16));
        assertEquals(-1, UnreadHarborFogMath.cellCoord(-16, 16));
        assertEquals(-2, UnreadHarborFogMath.cellCoord(-17, 16));
        assertEquals(-8, UnreadHarborFogMath.cellCenter(-1, 16));
        assertEquals(8, UnreadHarborFogMath.cellCenter(0, 16));
    }

    @Test
    void densityDefaultsToOneInsideActiveAndUsesMaximumOverlappingRegion() {
        FogChapter rule = rule(new FogRect("clear", 80, 80, 16, 16));

        assertEquals(0, UnreadHarborFogMath.densityAtBlock(rule, -1, 0));
        assertEquals(2, UnreadHarborFogMath.densityAtBlock(rule, 5, 5));
        assertEquals(3, UnreadHarborFogMath.densityAtBlock(rule, 20, 20));
        assertEquals(1, UnreadHarborFogMath.densityAtBlock(rule, 40, 40));
        assertEquals(2, UnreadHarborFogMath.densityAtCell(rule, 0, 0));
        assertEquals(3, UnreadHarborFogMath.densityAtCell(rule, 1, 1));
    }

    @Test
    void initialClearUsesCellCentersRatherThanOverlap() {
        FogRect fixed = new FogRect("gate", 398, -105, 18, 15);
        FogChapter fixedRule = rule(fixed);

        assertTrue(UnreadHarborFogMath.initialClearCell(fixedRule, 25, -7));
        assertFalse(UnreadHarborFogMath.initialClearCell(fixedRule, 25, -6));

        FogRect betweenCenters = new FogRect("gate", 398, -101, 18, 11);
        FogChapter brokenRule = rule(betweenCenters);
        assertFalse(UnreadHarborFogMath.initialClearCell(brokenRule, 25, -7));
        assertFalse(UnreadHarborFogMath.initialClearCell(brokenRule, 25, -6));
    }

    @Test
    void oldSaveWithoutInitialBitStillSeesInitialCellAsCleared() {
        FogChapter rule = rule(new FogRect("gate", 398, -105, 18, 15));
        UnreadHarborFogData oldSave = UnreadHarborFogData.create();

        assertFalse(oldSave.isCleared(25, -7));
        assertTrue(UnreadHarborFogService.visualCleared(oldSave, rule, 25, -7));
    }

    @Test
    void rectScanRangeIsCornerSpanningAndCenterFilteringHappensLater() {
        int[] range = UnreadHarborFogMath.cellRangeForRect(new FogRect("gate", 398, -105, 18, 15), 16);

        assertArrayEquals(new int[] {24, -7, 25, -6}, range);
    }

    @Test
    void fogScaleIsStableForDensitiesAndUnknownValues() {
        assertEquals(0.25F, UnreadHarborFogMath.fogFarScale(3));
        assertEquals(0.42F, UnreadHarborFogMath.fogFarScale(2));
        assertEquals(0.65F, UnreadHarborFogMath.fogFarScale(1));
        assertEquals(1.0F, UnreadHarborFogMath.fogFarScale(0));
        assertEquals(1.0F, UnreadHarborFogMath.fogFarScale(99));
    }

    private static FogChapter rule(FogRect initialClear) {
        return new FogChapter(
                "understory:test_reef",
                16,
                5,
                new FogRect("active", 0, -128, 512, 256),
                List.of(initialClear),
                List.of(
                        new FogDensityRegion("medium", 0, 0, 32, 32, 2),
                        new FogDensityRegion("dense", 16, 16, 16, 16, 3)),
                List.of(),
                List.of(),
                new FogMob("understory:unread_character", 8.0D, 5, 8, 2, 2.0D, 8, 0.8D, 0.02D, 600, 96));
    }
}
