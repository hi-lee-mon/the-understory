---
{
  "id": "HG-0328",
  "title": "検証TickTask delayの棚卸しとtick scheduler",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "検証のTickTask delayをVerificationTickSchedulerへ置き換え、実待機と現在tick continuationを分けた",
  "priority": 3,
  "issues": [389],
  "prs": [403],
  "refs": [
    "mod/src/main/java/com/understory/verify/VerificationTickScheduler.java",
    "mod/src/main/java/com/understory/verify/VerificationServerContinuation.java",
    "mod/src/main/java/com/understory/discard/DiscardHeapService.java",
    "work/audits/ticktask_delay_inventory_389.md",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0308"
    },
    {
      "rel": "references",
      "target": "HG-0327"
    },
    {
      "rel": "references",
      "target": "HG-0317"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---

# 検証TickTask delayの棚卸しとtick scheduler

## 現在有効な前提

- `TickTask` へ未来tickを渡しても、`MinecraftServer.haveTime()` が true の間は同じtickへ前倒し実行されうる。
- 検証で1tick以上待つときは `VerificationTickScheduler.schedule(server, delayTicks, runnable)` を使う。`delayTicks=0` は禁止。
- イベントや `CompletableFuture` callbackからの再入回避は遅延ではない。`VerificationServerContinuation.run(server, runnable)` を使い、実待機と混ぜない。
- VS-55/56/57のrestart preload後40tick待ちはschedulerで数える。条件待ちだけ各suiteのtick counterを使う。
- 本番 `DiscardHeapService` の新規実体follow-up syncもserver tick後段のカウンタで次tickへ行う。
- 再起動検証で永続entityを使うときは、block chunk読込とは別にentity section readinessを確認する。VS-37は配置chunkをforced+`ENTITY_TICKING`へして `areEntitiesLoaded` を待つ。

## 残リスク

- 修正対象の未来tick `TickTask` 利用は除去済み。同型の新規利用はE42で防ぐ。
- 全件再起動回帰中に1回だけ観測した、generation claim 0後のVS-37保存停止hangは本Issueでは未解決。HG-0317の残件どおりIssue #404で切り分ける。

## 次の行動

- 完了済み。参照のみ。保存停止hangの追跡はIssue #404。

## 要点

main `cd65ca9` 時点で18ファイル（検証17 suite + 本番1 service）がdelay目的の`TickTask`を使っていた。検証側は用途を分け、実待機は`VerificationTickScheduler`、起動やchunk future callbackの再入回避は`VerificationServerContinuation`へ置き換えた。VS-17へ実際に5tickまたいだことを示す断言を入れた。

真の待機へ直したことで2件の潜伏依存が見えた。VS-18はfresh entityを同tickにvisible scanできる前提だったため、配達anchor周辺のentity visibility明示と1tick後continuationで直した。VS-07はchunk生成の`+1`を実待機化すると、依存生成だけ済んだchunkがunloadされて再生成され、generation p95が68.77msへ歪んだ。main対照はp95 10.93ms、重複full 0件だった。この箇所は遅延ではなく同一tick continuationと分類し、修正後はVS-07 `pass=30 fail=0`・最終全件ではp95 10.35msで50件ALL PASSになった。さらに全件再起動回帰ではVS-37の配置実体が`count=2`となり、D192の再発としてentity section readiness待ちを追加した。

## 完了証跡

- VS-17: `pass=22 fail=0`。`elapsed=5` のPASSログあり。
- VS-18: `pass=32 fail=0`
- VS-55 restart regression: first `pass=42 fail=0` / restart `pass=7 fail=0`
- VS-37 restart regression: write `pass=4 fail=0` / verify `pass=50 fail=0`
- VS-07/08/09/10/13/52 targeted regression: 6件ALL PASS。VS-07 `pass=30 fail=0`、`p95=15.62ms generationMSPT=10.56ms`
- 全件通常回帰: 50件ALL PASS（workers=4 launcher=direct）。VS-07 `pass=30 fail=0`、`p95=10.35ms generationMSPT=10.43ms`
- 全件再起動回帰: 11件ALL PASS（workers=4 launcher=direct）
- fast/standard gate: PASS
