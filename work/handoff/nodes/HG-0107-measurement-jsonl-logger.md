---
{
  "id": "HG-0107",
  "title": "行動・性能・イベント計測ロガー",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-14",
  "summary": "設計レビューと実装分割が完了。次はIssue #244 HG-0107aで計測基盤とsession lifecycleを実装する",
  "priority": 55,
  "issues": [243, 244, 245, 246, 247, 248, 249, 250, 251, 252],
  "prs": [],
  "refs": [
    "docs/41_playtest_plan.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0106"
    },
    {
      "rel": "next",
      "target": "HG-0108"
    }
  ]
}
---

# 行動・性能・イベント計測ロガー

## 要点

監査問題06。docs/41 §3.2-2・§6.6の48イベントが48/48未実装であり、L2/L3判定の分母を作れない。Issue #243の設計レビューと実装分割は完了。正典変更は不要と判断した。

## 設計結果（Issue #243）

推奨案は「サーバー権威JSONL基盤＋必要最小のclient echo＋catalog/lint/集計script」。主要契約は次のとおり。

1. `MeasurementService` は `MinecraftServer` ごとの実体とし、`MeasurementEvents` catalogと `emit` 1入口へ集約する。ゲーム正本へログは保存せず、必要最小の発火状態だけ typed `PlayerMeasurementState` attachment schema v1 へ持つ
2. session fileは `{tester_id}_{session_id}_{build}_{seed}.jsonl`、APPENDのみ。再接続でmetaを重複させず、通常logout/server stopを `player.quit` と誤変換しない。終端は個人chapter clear後のlogoutか運用確定だけ
3. client helloを最大100 tick待ち、初期session行をbufferする。早期切断ではlogin/logoutを落とさず、再接続ごとに `config.state`→`session.login` を書く
4. writerは単一writer thread・queue上限・drop計測・writeごとflush・server stop drain。partial lineは集計で欠測扱いする
5. privacyは匿名ID/fallback擬似IDへ限定し、UUID・player名・Discord ID・自由長文をJSONLへ書かない
6. 三段ゲート（config・JVM property・build marker）でだけ有効化し、measurement payloadはoptional登録、送信前にchannel確認、本番OFFではcommandも出力も発火させない
7. client echoは `fps_sample/ui_bind_close/inspect_lore/se_fired/sync_echo` のwhitelistだけ。自由JSONは受けない
8. `multi.event.sync` はclient OS時計を使わず、server単一の単調時計とecho RTTで推定する
9. zone idは計測用の安定ID。共同堆積plotと正式な自分の捨て場を分け、M-00-3/`discard.first_view` は共同堆積plot、M-V-3/`discard.generated` は正式な自分の捨て場側へ寄せる
10. 迷子判定の正典適合は計測へ混ぜず、独立Issue NAV-01で修正する。HG-0107cはその修正済み判定へ接続するだけにする
11. `foreign.discovered` は生成/所有者紐付ではなく、共有異物の近接発見、個別保証/culminated異物の初回近接・接触proxyで出す
12. boss幕間は正典enumを変えず `result=flee` + `data.end_state=interlude` とする
13. `perf.gen` のwall latencyを `ms_per_chunk` へ偽装しない。厳密per-chunk CPUは初期スコープではjustified_deferredとし、T-1判定保留リスクを残す

## 実装Issue分割

- Issue #244 HG-0107a：計測基盤・session lifecycle・公開gate——**次に着手**
- Issue #245 HG-0107b：転移・死亡・招待状・環礁来訪
- Issue #246 NAV-01：迷子判定の正典適合（計測と並行するgameplay修正）
- Issue #247 HG-0107c：navigation計測。NAV-01依存
- Issue #248 HG-0107d：気づき・拾得・moment
- Issue #249 HG-0107e：ボス・結末
- Issue #250 HG-0107f：没腐度・長期観測
- Issue #251 HG-0107g：client echo・performance・multi sync
- Issue #252 HG-0107h：catalog/lint・集計script・最終証明。全件完了後

実施順は #244 を先頭にしつつ、#246 NAV-01と #245/#248/#249/#250/#251 を並行可能な作業列として扱う。#247だけはNAV-01依存、#252は全件完了後。PR競合を避けるため実際のマージは直列で進める。

## レビュー結果

- 設計レビューr1：48イベント個別表、network/公開build gate、マルチ時計同期、session再接続、`perf.gen` の非偽装、Issue分割依存を指摘
- 設計レビューr2：M-00-3と正式な自分の捨て場の逆転、`ms_per_chunk` へのwall latency混入、HG-0107cへのgameplay修正内包、hello待機中切断/再接続、M-ID担当境界、集計安全側ガードを指摘
- 追加自己レビュー：`foreign.discovered` の生成時紐付誤発火、boss幕間の正典enum外result、session meta先頭破損時の追記停止を修正
- 最終レビュー：指摘0件で受理。NeoForge 21.1の `NetworkRegistry.hasChannel` 正確なAPIシグネチャはHG-0107a実装時に型定義で確認する
- checklistへD93/D94/D95を追加済み
