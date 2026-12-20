# Issue #505 小島の祠の床刻印の監査メモ

## 目的と判断

祠の床刻印は通常の立て看板で代用していた。正典では床へ刻まれた隠しロアなので、プレイヤーが祠へ入って足元を見下ろしたときに場所そのものを読む体験へ直す。レコード音源・盤面は既に自作assetへ済んでいるため、今回は床刻印だけへ限定した。

## 設計判断

- `environment_text` の配置schemaへ新しいフィールドは足さず、既存 `subject` の表示指定へ `floor_inscription` を加える。
- `floor_inscription` のときだけ、立て看板ではなく床へ寝かせた永続TextDisplay系entityを置く。通常の案内・落書きは従来の看板のままにする。
- 正典本文・配置ID・content ownerは変えない。床へ沿わせるため、祠の外壁側だった表示位置だけを内側の床へ寄せる。
- 旧版が生成した看板は、配置台帳のmaterialized位置にある同文看板だけを外す。近くへ同文を書いたプレイヤー設置物は触らない。
- save schema、content registry意味、measurement contractは変えない。

## 実装レビュー1回目

初回の移行清掃は「近傍にある同文看板」を広く消す形だった。プレイヤーが同じ文を写した看板まで消えうるため、台帳へ記録された旧生成位置だけを外す形へ修正した。VS-32では旧生成看板が消え、隣の同文プレイヤー設置物が残り、entityが重複しないことを固定した。この型をD261としてchecklistへ追加した。

## 実装レビュー2回目

構造物より先へ床刻印が実体化されると、床が未生成の間は高さ仮置きになる。既存entityを再利用するだけではずれが残るため、再materialize時に床面のcollision shape高さへ吸着し直すようにした。床が半blockでもfull blockでも同じ手順で乗る。さらにchecklist D146の観点では、既存entity採用時に位置だけ直して本文や向きを省略するとcanonical configureが効かない。`configure` はUUIDを変えない保存形式なので、新規・既存の両方へ毎回同じcanonical構成を適用する形へ修正した。

## 実装レビュー3回目

client側では配置IDを使わず、TextDisplayが同期する本文・向き・transformationだけで描画できることを確認した。rendererへserver専用custom fieldを読ませないので、#503で直したclient同期分離を再導入していない。通常の環境文字看板、配置codec、measurement登録へ影響しないことを確認した。クリティカル指摘なし。

## review checklist通過

主な確認はC5/C14、D25/D30/D31/D34/D260/D261、E5/E18、U3/U6。D260は接触hitboxを持たせない表示entityなので、今回は「接触判定を増やさない」側で確認した。D261は移行清掃の所有者証拠として直接関係する。画面assetは新規texture/modelを増やさないため `work/ui_specimen/` は更新しない。

## 検証

- `scripts/gradle-run.sh compileJava` PASS
- `python3 scripts/check_review_checklist_sync.py` PASS
- `python3 scripts/check_review_checklist_sync.py selftest` PASS
- `python3 scripts/review_context.py --selftest` PASS
- VS-32 最終 `pass=50 fail=0`（`/tmp/vs32_floor_final.log`）
- VS-16 `pass=36 fail=0`、VS-28 `pass=69 fail=0`、VS-35 `pass=95 fail=0`、VS-38 `pass=39 fail=0`（`/tmp/vs_floor_relevant_final.log`）
- fast gate PASS（`/tmp/gate_fast_floor1.log`）
- closeout後fast gate PASS（`/tmp/gate_fast_floor_closeout.log`）
- standard gate PASS（`/tmp/gate_standard_floor1.log`）

## 全件回帰の判断

codec/schema必須項目・保存schema・measurement contract・content registry意味は変更していない。配置JSONの既存フィールド値とruntime表示だけの変更なので、全件通常/再起動回帰は実施せず、環境文字・拾得・配置index・構造lifecycleをVS-32/16/28/35/38で確認する。

## 残リスク

- 文字は床へ寝かせた表示で、blockへ幾何学的に彫り込んだものではない。近距離では0.035blockだけ浮いて見える可能性がある。
- 実clientでの読みやすさ・向きは未確認。自動検証は寝かせたrotation・床面高さ・本文・永続化を固定するが、字形の実見えまでは見ていない。
