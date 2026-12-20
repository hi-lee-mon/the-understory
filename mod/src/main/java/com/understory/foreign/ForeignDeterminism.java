package com.understory.foreign;

/** foreign領域の配置や抽選へ使う決定論hash。同じseedと入力から常に同じ値を返すため、実装を1箇所へ固定する。 */
final class ForeignDeterminism {
    private ForeignDeterminism() {
    }

    static long hash(String value, long salt) {
        long hash = 1125899906842597L;
        for (int i = 0; i < value.length(); i++) {
            hash = 31 * hash + value.charAt(i);
        }
        hash ^= salt * 0x9E3779B97F4A7C15L;
        hash ^= hash >>> 29;
        hash *= 0xbf58476d1ce4e5b9L;
        hash ^= hash >>> 32;
        return hash;
    }
}
