---
{
  "id": "HG-0329",
  "title": "検証停止前のchunk非同期処理settle",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "generation claim 0だけでなく生成task・保存・queue・lightingの静穏を確認してから検証serverを止める",
  "priority": 3,
  "issues": [404],
  "prs": [405],
  "refs": [
    "mod/src/main/java/com/understory/verify/VerificationShutdownService.java",
    "mod/src/main/java/com/understory/TheUnderstory.java",
    "scripts/run-vs-restart-regression.sh",
    "work/audits/shutdown_hang_404.md",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "supersedes",
      "target": "HG-0317"
    },
    {
      "rel": "references",
      "target": "HG-0328"
    },
    {
      "rel": "references",
      "target": "HG-0308"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---

# 検証停止前のchunk非同期処理settle

## 現在有効な前提

- generation claimが0でも、生成task・saveSync・queue sorter・lighting・server queue上の後処理は残りうる。
- 検証serverはこれらが静穏であることを2tick連続で確認してからhaltする。
- halt pending中はgameplay系のserver/player tickを進めない。待機のための追加tickでrestart fixtureをずらさない。
- 未settleでも強制haltしない。serverを通常tickへ残し、runner timeoutがthread dumpを取る。
- 再起動回帰がtimeoutしたときは `<log>.hang-diagnostic.txt` にprocess表・thread dump・server log末尾を残す。

## 残リスク

- 元のVS-37 hangそのもののthread dumpはない。旧判定の欠陥は再現ログで特定済みだが、別原因の残存hangは今後のdumpで切り分ける。
- 重い生成途中で検証が終わるとsettleに数十tickかかる。hangして回帰全体を失うより短いコストとして受け入れる。
- `MeasurementGameplayService` は計測adapterなので凍結対象へ入れていない。通常回帰ではmeasurement inactiveで実害はない。

## 次の行動

- 完了済み。参照のみ。別原因のhangが出たら `.hang-diagnostic.txt` のthread dumpから新Issueへ分ける。

## 要点

Issue #389の全件再起動回帰で、VS-37 writeが検証PASS後に `Saving worlds` から進まず300秒timeoutになるtransient hangを1回観測した。直接のthread dumpは取れなかったが、修正後のsettle計測で決定的な再現ログを得た。VS-60では停止要求時点で `claims=0` だったのに、次tickには最大 `claims=34390` の生成仕事が現れた。VS-37でも `claims=0 savePending=1` を観測した。したがってHG-0317の「generation claim 0を待つ」判定は、停止してよい条件として不十分だった。

NeoForge 1.21.1では停止開始後の `server.execute` がqueueへ入らずworker thread上でinline実行されうる。structure load通知もこの経路を使う。worldgen後処理が残ったままhaltすると、保存停止処理と非同期完了が衝突しうる。MC-311528の新しい版における `reentrantCount` 破壊は1.21.1へそのままは当てはまらないが、off-main inline実行が危険なことはsource上でも確認できる。

修正では、generation claim・pending generation task・saveSync・queue sorter・lightingを走査し、2tick連続の静穏後だけhaltする。あわせてsettle中のgameplay server/player tickを止める。これを入れないと、VS-56では待機中の100tick intermissionが進み、restart F11 fixtureが `CARRIED` からずれることを確認した。timeout時はrunnerがcwdからJava PIDを特定し、thread dumpを自動保存する。意図的な短timeoutでServer threadを含むdumpが残ることを確認済み。

## 完了証跡

- `work/audits/shutdown_hang_404.md` に原因分析と再現ログを記録
- 最終全件再起動回帰: 11件ALL PASS（workers=4 launcher=direct）
- 最終全件通常回帰: 50件ALL PASS（workers=4 launcher=direct）
- hang診断動作確認: `UNDERSTORY_RESTART_TIMEOUT_SECONDS=10` のVS-37でthread dump保存
- fast/standard gate: PASS
