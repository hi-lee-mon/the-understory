---
{
  "id": "HG-0104",
  "title": "永続実体とhidden chunkの共通基盤",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "共通基盤・拾得表示・固定NPC/待ちぼうけの獣・環境物語・foreign表示を移行し、hidden/chunk再読込/次元往復/再起動の回帰を固定した",
  "priority": 40,
  "issues": [201, 202, 203, 204],
  "prs": [205, 206, 210, 212],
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

## 現在有効な前提
- 永続実体・拾得表示・固定NPC/待ちぼうけの獣・環境物語・foreign表示は共通lifecycleへ移行済みである。

## 残リスク
- 将来の新しい永続実体が共通lifecycleを bypass すると、hidden chunk問題が再発する。

## 次の行動
- 完了済み。新しい永続実体や拾得表示を追加するときは共通lifecycleを使う。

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

- Issue #202 HG-0104a：共通scan/dedupe/defer/retire基盤と拾得表示——**完了（PR #206）**
- Issue #203 HG-0104b：固定NPCと待ちぼうけの獣の移行——**完了（PR #210）**
- Issue #204 HG-0104c：環境物語lifecycle、foreign leftover/edge compass、4系統回帰——**完了（PR #212）**

## HG-0104a 実装結果（Issue #202 / PR #206）

- `PersistentEntityLifecycleService` がvisible/hidden entity sectionのscan、visible優先+UUID順dedupe、bounded deferred retry、park/wake、retireを担当する
- `salvage_object` は台帳なし初回だけ同期生成し、台帳済み配置はsections未ロード時に新規生成せずdeferredへ進む
- 拾得時とtaken/acquired終端で、同じ配置ID/対象者の残余表示をhiddenまで含めてretireする
- deferred retryは現在のデータ駆動配置へ解決し直し、配置削除・別type・別dimension化では復活させない。位置変更またぎでは旧位置も合成したbounded areaを見る
- 検証は通常回帰vs16/17/20/28/35/36と再起動vs35/vs37でPASS。最終Devin Reviewは0 findings

## HG-0104b 実装結果（Issue #203 / PR #210）

- 固定NPCと待ちぼうけの獣は共通 `PersistentEntityLifecycleService` のscan/dedupe/deferred契約へ移し、配置アンカーではなく確認した身体位置をlast-seen台帳へ残す
- mobile実体は未読sectionがある間に新規生成せず、台帳なし旧bodyは採用する。join時は配置・join位置・last-seenを合成したbounded areaで活動域外bodyも畳む
- 撃破済みの獣はmissing修復と区別するterminal状態としてschema v4へ記録し、chunk再読込で復活させない
- join後のdeferred監査では、旧候補がchunk unloadで見えない状態と実際の消滅を区別する。未読候補の台帳確定を待つ間も、既読の重複は先に1体へ畳む
- 検証はVS-35 `pass=83 fail=0`、VS-22 `pass=67 fail=0`、build/schema/handoff PASS。最終Devin Reviewは0 findings、CI PASS

## HG-0104c 実装結果（Issue #204 / PR #212）

- 環境物語はentity scanへ乗せず、台帳位置・正典位置・自己修復・失敗時に台帳を進めない契約へ揃えた。自分が生成した看板は文章一致で判別して再利用し、文章の違う看板はプレイヤー設置物として上書き・除去・乗り越ししない
- foreign leftoverと縁の羅針盤は共通のbounded visible/hidden scanへ移した。近接chunk未読時は新規生成せず、visible/hidden duplicateを1表示へ畳む。leftover半径4、compass半径8だけを見るため定常負荷は増やさない
- 残置品の表示位置は現在の地表から毎回求め、既存表示も地形の上下へ追従させる。地形隆起後に埋まったまま再利用しない
- VS-29にhidden縁の羅針盤、visible/hidden leftover duplicate、地形追従を固定。VS-35に環境物語probe、所有判別、欠損修復、再起動後修復を固定。再起動用の欠損はrestart回帰の1回目だけ作り、通常VERIFY起動で開発worldを汚さない
- 検証はbuild/schema/handoff PASS、通常回帰vs20/vs23/vs28/vs29/vs35 ALL PASS（vs29は最終pass46）、再起動回帰vs35/vs37 ALL PASS。最終Devin Reviewは指摘1件を修正済みでCI PASS

## 4系統回帰行列

| 系統 | 固定場所 | 内容 |
|---|---|---|
| hidden chunk | VS-29 / VS-35 | VS-29でhidden縁の羅針盤とhidden leftover duplicate、VS-35でhidden salvage/NPC/待ちぼうけの獣のscan・dedupeを確認する |
| chunk再読込 | VS-29 / VS-35 | VS-29で異物再訪時のleftover復帰、VS-35で同配置NPC joinの畳み込みと環境物語の修復/移行を確認する |
| 次元往復 | VS-29 | overworld→Understory→overworldの再入・帰還後に羅針盤同期とleftover回収が壊れないことを確認する |
| サーバー再起動 | restart VS-35 / restart VS-37 | restart VS-35で村の環境物語がchunk読込経由で正典位置へ重複なく修復され、restart VS-37でlegacy/typed永続fixtureが読み戻されることを確認する |

## 次の実施

HG-0104は完了。監査の推奨順どおり、次はHG-0105で配置台帳の索引化を設計・実装する。配置ID正規化や索引本体はここで扱い、HG-0104の実体lifecycle契約へは原則として手を広げない。

## 検証方針

VS-35/VS-37/再起動回帰を中心に、hidden・chunk再読込・再起動を固定する。次元往復はVS-28のfake player往復へ件数assertを足すことを第一候補とする。
