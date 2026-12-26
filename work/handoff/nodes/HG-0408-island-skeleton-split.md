---
{
  "id": "HG-0408",
  "title": "IslandSkeletonの責務分割",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-22",
  "summary": "島骨格1238行をfacade＋4責務クラス（noise数学/汎用feature/漂着浜/月の森）へ分割——公開APIと地形生成結果は不変",
  "priority": 3,
  "issues": [617],
  "prs": [618],
  "refs": [
    "work/audits/island_split_617_2026-12-22.md",
    "mod/src/main/java/com/understory/worldgen/IslandSkeleton.java",
    "mod/src/main/java/com/understory/worldgen/IslandNoiseMath.java",
    "mod/src/main/java/com/understory/worldgen/IslandTerrainFeatures.java",
    "mod/src/main/java/com/understory/worldgen/DriftBeachSkeleton.java",
    "mod/src/main/java/com/understory/worldgen/MoonForestSkeleton.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# IslandSkeletonの責務分割

## 現在有効な前提

- 地形生成の外部APIは`IslandSkeleton`へ向けたまま——heightAt/firstAirYAt/swimShallowsInfluence/surfaceKind系の呼び出し側は分割を意識しない
- 依存方向は層状一方向：noise数学←汎用feature←地区別地形←高度場の芯
- 渡水導線の地形調整はx-high #607確定後に入る——この分割は挙動を変えていない

## 残リスク

- 定数21個はmainへ残置——地区別へ寄せると接続側との共有が切れるため（依存方向を保つ判断）
- PathSample/SegmentSampleはmainのmember record——feature機構と接続の両方が使う共有型

## 次の行動

- 漂着浜/月の森の地形へ触れる変更は該当クラス側で行い、mainへ戻さない。新規章の地形は汎用feature機構で作る
