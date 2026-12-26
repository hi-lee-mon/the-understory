package com.understory.audio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * MUS-04：ducking rulesの純粋判定（docs/80 §13）。client resource `assets/understory/audio/ducking_rules.json` を
 * parseし、対象音の一致判定とenvelope計算だけを行う。Minecraft/clientへ依存しない——fixtureで固定するための純粋層。
 */
public final class DuckingRules {
    private final Set<String> targets;

    private DuckingRules(Set<String> targets) {
        this.targets = targets;
    }

    /** json文本をparseする。schema不正・未知key・重複・空・wildcardを厳格に拒否する。 */
    public static DuckingRules parse(String jsonText) {
        try {
            return parseInner(jsonText);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            // 値の型が不正な場合（schema_versionがobjectやnull等）もgetAsInt/getAsStringは
            // IllegalStateException/ClassCastExceptionを投げる——resource packで上書きされた不正jsonが
            // clientをクラッシュさせないよう、すべてIllegalArgumentExceptionへ収束する
            throw new IllegalArgumentException("ducking_rules.jsonの値が不正です: " + exception.getMessage());
        }
    }

    private static DuckingRules parseInner(String jsonText) {
        JsonObject root;
        try {
            root = JsonParser.parseString(jsonText).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("ducking_rules.jsonがjsonではありません: " + exception.getMessage());
        }
        if (!root.has("schema_version") || !root.get("schema_version").isJsonPrimitive()
                || !root.get("schema_version").getAsJsonPrimitive().isNumber()
                || root.get("schema_version").getAsInt() != 1) {
            throw new IllegalArgumentException("ducking_rules.jsonのschema_versionは1である必要があります");
        }
        JsonElement targetsElement = root.get("targets");
        if (targetsElement == null || !targetsElement.isJsonArray()) {
            throw new IllegalArgumentException("ducking_rules.jsonにtargets arrayがありません");
        }
        JsonArray array = targetsElement.getAsJsonArray();
        if (array.isEmpty()) {
            throw new IllegalArgumentException("ducking_rules.jsonのtargetsが空です");
        }
        Set<String> targets = new LinkedHashSet<>();
        for (JsonElement element : array) {
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("ducking targetは文字列である必要があります: " + element);
            }
            String id = element.getAsString();
            if (id.contains("*")) {
                throw new IllegalArgumentException("ducking targetにwildcardは使えません——列挙で広がりすぎを防ぐ: " + id);
            }
            if (!id.startsWith("understory:")) {
                throw new IllegalArgumentException("ducking targetはunderstory namespaceである必要があります: " + id);
            }
            if (!targets.add(id)) {
                throw new IllegalArgumentException("ducking targetが重複しています: " + id);
            }
        }
        return new DuckingRules(Set.copyOf(targets));
    }

    public boolean shouldDuck(String soundId) {
        return targets.contains(soundId);
    }

    public Set<String> targets() {
        return targets;
    }

    /** dB量をgain床へ変換する——-8dBなら約0.398。 */
    public static double duckFloor(double amountDb) {
        return Math.pow(10.0, amountDb / 20.0);
    }

    /**
     * triggerからelapsedMs後のgain。即座に床まで下がり、releaseMsかけて線形に1.0へ戻る単純envelope。
     * 実測調整は実client PoC（ユーザー依頼形式）——ここでは決定的で検証可能な形だけを保つ。
     */
    public static double gain(long elapsedMs, double amountDb, long releaseMs) {
        if (elapsedMs < 0) {
            return 1.0;
        }
        double floor = duckFloor(amountDb);
        if (releaseMs <= 0) {
            return 1.0;
        }
        if (elapsedMs >= releaseMs) {
            return 1.0;
        }
        return floor + (1.0 - floor) * ((double) elapsedMs / (double) releaseMs);
    }
}
