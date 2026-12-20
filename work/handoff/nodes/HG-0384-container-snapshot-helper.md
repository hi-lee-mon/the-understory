---
{
  "id": "HG-0384",
  "title": "転移container退避/復元helperの共通集約",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "TransferServiceとForeignTransferServiceで重複していたcontainer退避/復元を共通helper ContainerSnapshots へ集約する",
  "priority": 3,
  "issues": [541],
  "prs": [542],
  "refs": [
    "mod/src/main/java/com/understory/transfer/ContainerSnapshots.java",
    "mod/src/main/java/com/understory/transfer/TransferService.java",
    "mod/src/main/java/com/understory/foreign/ForeignTransferService.java",
    "work/audits/container_snapshot_helper_541_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0382"
    }
  ]
}
---

# 転移container退避/復元helperの共通集約

## 現在有効な前提

- container退避/復元の実装は `com.understory.transfer.ContainerSnapshots` の1箇所だけ。`TransferService`（復路filter rollback）と `ForeignTransferService`（異物転移filter rollback）の双方が呼ぶ。
- 契約はsnapshot/restore両方向のdeep copy、restore範囲はcontainer sizeとsnapshot sizeの小さい方。javadocが正本。
- gameplay意味・save schema・content registry・measurement contractは変更しない。

## 残リスク

- なし。#139の入れ子容器ルール確定時に利用方法が変わりうるが、変更は1箇所で済む。

## 次の行動

- 完了済み。参照のみ。#139（携行証明）の実装が入るとき、container退避/復元の変更は `ContainerSnapshots` の1箇所だけを見ればよい。

## 要点

転移rollbackの正しさは品の消失・複製へ直結する。#535で並行実装が生まれた時点で重複が記録されており、#139（携行証明）の実装が入る前に変更単位を1箇所へ揃えた。改善メモの未対応行はこれで0件になる。

## 完了条件

- `snapshotContainer`/`restoreContainer` の実装が1箇所へ集約され、両serviceが共通helperを呼ぶ
- copy契約がjavadocで明示される
- 公開API・gameplay意味・save schema・measurement contractを変えない
- compile/JUnit・VS-28/29/31/35/38・全件通常/再起動回帰・fast/standard gateがPASSする
- 監査・handoff・risk受入・PR/CI/merge/closeoutが完了する
- 改善メモの該当行が対応済みへ更新される

## 完了証跡

- PR #542がmain `7348538` へマージ済み。CI build/review-evidence PASS、Devin Review実施済み（Completed analysis）で指摘なし。
- compile/JUnit 48件PASS、targeted VS-28/29/31/35/38 ALL PASS。
- 全件通常回帰50件ALL PASS aggregate `pass=2348 fail=0`、全件再起動回帰11件ALL PASS first/write `pass=378 fail=0`・restart/verify `pass=340 fail=0`。
- fast/standard gate PASS、RV-2026-12-20-40記録済み、改善メモ未対応0件。
