package com.understory.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuckingRulesTest {
    private static final String VALID = """
            {
              "schema_version": 1,
              "targets": [
                "understory:event.curtain.fall",
                "understory:event.wave.cue_open"
              ]
            }
            """;

    @Test
    void validRulesParseAndMatchExactly() {
        DuckingRules rules = DuckingRules.parse(VALID);
        assertTrue(rules.shouldDuck("understory:event.curtain.fall"));
        assertTrue(rules.shouldDuck("understory:event.wave.cue_open"));
        // 完全一致——prefixや別chapterのcueへは広がらない
        assertFalse(rules.shouldDuck("understory:event.curtain.fall2"));
        assertFalse(rules.shouldDuck("understory:event.moon.cue_open"));
        assertFalse(rules.shouldDuck("understory:event.wave.cue_op"));
        // 音楽・通常のmob攻撃音は対象にしない
        assertFalse(rules.shouldDuck("understory:music.boss.01"));
    }

    @Test
    void wildcardIsRejected() {
        String json = VALID.replace("understory:event.wave.cue_open", "understory:event.wave.cue_*");
        assertThrows(IllegalArgumentException.class, () -> DuckingRules.parse(json));
    }

    @Test
    void foreignNamespaceIsRejected() {
        String json = VALID.replace("understory:event.wave.cue_open", "minecraft:entity.player.attack.strong");
        assertThrows(IllegalArgumentException.class, () -> DuckingRules.parse(json));
    }

    @Test
    void duplicateIsRejected() {
        String json = VALID.replace("\"understory:event.wave.cue_open\"", "\"understory:event.wave.cue_open\",\n                \"understory:event.curtain.fall\"");
        // curtain.fallの重複になる
        assertThrows(IllegalArgumentException.class, () -> DuckingRules.parse(json));
    }

    @Test
    void emptyTargetsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> DuckingRules.parse("{\"schema_version\":1,\"targets\":[]}"));
    }

    @Test
    void wrongSchemaVersionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> DuckingRules.parse("{\"schema_version\":2,\"targets\":[\"understory:event.curtain.fall\"]}"));
    }

    @Test
    void malformedJsonIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> DuckingRules.parse("not json"));
    }

    @Test
    void nonPrimitiveSchemaVersionIsRejectedWithoutCrash() {
        // resource packで上書きされた不正json——schema_versionがobjectやnullでも
        // IllegalArgumentExceptionへ収束し、clientをクラッシュさせない
        assertThrows(IllegalArgumentException.class,
                () -> DuckingRules.parse("{\"schema_version\":{\"nested\":1},\"targets\":[\"understory:event.curtain.fall\"]}"));
        assertThrows(IllegalArgumentException.class,
                () -> DuckingRules.parse("{\"schema_version\":null,\"targets\":[\"understory:event.curtain.fall\"]}"));
        assertThrows(IllegalArgumentException.class,
                () -> DuckingRules.parse("{\"schema_version\":\"1\",\"targets\":[\"understory:event.curtain.fall\"]}"));
    }

    @Test
    void nonStringTargetIsRejectedWithoutCrash() {
        assertThrows(IllegalArgumentException.class,
                () -> DuckingRules.parse("{\"schema_version\":1,\"targets\":[42]}"));
        assertThrows(IllegalArgumentException.class,
                () -> DuckingRules.parse("{\"schema_version\":1,\"targets\":\"notarray\"}"));
    }

    @Test
    void duckFloorConvertsDbToGain() {
        // -8dB ≈ 0.398
        assertEquals(0.398, DuckingRules.duckFloor(-8.0), 0.001);
        assertEquals(1.0, DuckingRules.duckFloor(0.0), 0.0001);
    }

    @Test
    void gainEnvelopeReleasesLinearlyToOne() {
        // 即座に床まで下がり、releaseMsかけて線形に戻る
        assertEquals(DuckingRules.duckFloor(-8.0), DuckingRules.gain(0, -8.0, 1500), 0.0001);
        double mid = DuckingRules.gain(750, -8.0, 1500);
        assertEquals((0.398 + 1.0) / 2.0, mid, 0.01);
        assertEquals(1.0, DuckingRules.gain(1500, -8.0, 1500), 0.0001);
        assertEquals(1.0, DuckingRules.gain(2000, -8.0, 1500), 0.0001);
        // trigger前はduckしない
        assertEquals(1.0, DuckingRules.gain(-1, -8.0, 1500), 0.0001);
    }
}
