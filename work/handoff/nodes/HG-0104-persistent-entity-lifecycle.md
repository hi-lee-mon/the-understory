---
{
  "id": "HG-0104",
  "title": "永続実体とhidden chunkの共通基盤",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "固定NPC・拾得表示・環境物語の重複/消失を防ぐ共通マテリアライズ基盤を設計済み。実装はa/b/cへ分割",
  "priority": 40,
  "issues": [201, 202, 203, 204],
  "refs": [
    "work/scrum/review_checklist.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0103"
    },
    {
      "rel": "next",
      "target": "HG-0105"
    }
  ]
}
---

# 永続実体とhidden chunkの共通基盤

## 要点

監査問題04。hidden chunkの実体がvisible entity storageへ入らず、住人・拾得表示・看板で重複やmissing誤判定が再発した。個別修正ではなく共通の実体再構成サービスが必要。

## 設計結果（Issue #201）

推奨案は共通基盤案B。正典変更は不要で、実装不足として進める。主要契約は次のとおり。

1. visible entity storageと既にメモリへあるhidden entity sectionを同じscan結果へ合成し、`isRemoved()`を除外する
2. keepはvisible優先、同種内ではUUID順でdeterministicに決める
3. 静的実体はアンカー周辺、mobile実体は村や林のbounded areaだけを見る
4. 必要なentity sectionが未ロードなら新規生成せずdeferredとし、短い再試行と関連chunk loadで再開する
5. 台帳なし旧実体は採用して台帳を埋める。spawn失敗時はmaterializedを進めない
6. taken/superseded/acquiredでは再生成しないだけでなく、scanできた残余実体をretireする
7. mobile NPCの位置正本は現在の身体で、初期postへ強制復帰しない
8. 環境物語はentity scanへ無理に乗せず、配置台帳・正典位置・自己修復の契約だけ共通化する
9. `sectionStorage`依存は1クラスへ隔離する
10. ContentPlacementDataは初版schema v3のまま。UUID保存が必要な場合だけ別PRでv4を検討する

## 実装分割

- Issue #202 HG-0104a：共通scan/dedupe/defer/retire基盤と拾得表示
- Issue #203 HG-0104b：固定NPCと待ちぼうけの獣の移行
- Issue #204 HG-0104c：環境物語lifecycle、foreign leftover/edge compass、4系統回帰

## 検証方針

VS-35/VS-37/再起動回帰を中心に、hidden・chunk再読込・再起動を固定する。次元往復はVS-28のfake player往復へ件数assertを足すことを第一候補とする。
