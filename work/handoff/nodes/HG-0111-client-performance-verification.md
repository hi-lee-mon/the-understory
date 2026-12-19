---
{
  "id": "HG-0111",
  "title": "クライアント性能と描画検証",
  "type": "verification",
  "status": "blocked",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "手動計測packは整備済み。必須24行の実client計測はユーザー実施待ち",
  "priority": 110,
  "issues": [364],
  "prs": [365],
  "external_blocker": "ユーザーによる実client手動計測",
  "refs": [
    "docs/78_client_performance_measurement.md",
    "work/shader_matrix/matrix.csv",
    "docs/30_adr/0009_performance_policy.md",
    "docs/75_vertical_slice_implementation_design.md",
    "work/audits/2026-12-13_problem_inventory.md",
    "work/handoff/nodes/HG-0342-measurement-foreign-spatial-index.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0110"
    },
    {
      "rel": "next",
      "target": "HG-0112"
    }
  ]
}
---

# クライアント性能と描画検証

## 現在有効な前提
- client性能計測packはdocs/78・matrix・集計script・GPU samplerへ整備済みで、必須24行はすべて未測定である。

## 残リスク
- direct server検証だけでは、実client描画や物理的な重さを証明できない。
- Windows GPU samplerとLinux `nvidia-smi` 経路はfixture検証済みだが、実機end-to-endは未確認である。取得不能時はdocs/78の手動fallbackを使う。
- 計測中はmeasurement側のper-tick走査がserver tickへ乗る。foreign discoveryの全件scanはHG-0342で緩和したが、isle visit走査と構造変化時prime scanは残る。

## 次の行動
- ユーザーがdocs/78に従って実clientを手動計測し、`work/shader_matrix/matrix.csv` と証跡CSV/画面証跡を更新する。エージェントは自律実行しない。

## 自律自動化の検証記録（2026-12-16——結論:自律実行は行わない）

エージェント環境からのクライアント自動起動は技術的に困難で、かつユーザー環境を消費するため方針転換した。

試行と結果:
1. 直接起動（gradle runClientA）——失敗。エージェントのプロセス文脈からWindowServerへ届かず `glfwGetPrimaryMonitor failed`。エラーダイアログが操作待ちで残留するため自動化の敵にもなる
2. `-XstartOnFirstThread` 説——否定。フラグはJVMへ届いたが失敗は変わらず（原因はフラグでなくセッション分断）
3. Terminal.app経由——macOSの自動化権限(-1743)で拒否。権限付与はユーザー操作が必要な領域
4. `.app`バンドルを`open`で起動——`CGMainDisplayID`が display id 1 を返し、技術的には抜け道が存在することを確認

技術メモ（将来クライアントrun構成へJVM引数を足す人へ）:
- Groovyの`addAll 'string'`は文字列を文字単位に分解する。単一引数は必ず`.add`を使う
- macOSでGLFWを使うJVMは`-XstartOnFirstThread`が必要な場合がある（公式ランチャーは常時付与）。今回の検証では原因ではなかったが、手動実行で描画系の問題が出たら最初に試すこと

方針転換の理由（ユーザー確定）:
- 配信者の主戦場はWindowsであり、M-series Macの計測値は対象体験を代表しない
- 計測はゲーム画面の反復起動とGPU/CPU占有を伴い、ユーザーの作業環境を消費する
- 得られるのは参考値であり、合否の証拠にはなりにくい


## 計測pack整備（Issue #364 / PR #365——2026-12-17完了）

- `docs/78_client_performance_measurement.md` が手動計測の正本。固定条件、scene定義、world backup、shader/DH導入、CSV配置、VRAM fallback、閾値を勝手に決めない運用を書いた
- `work/shader_matrix/matrix.csv` はT-6核心16行・A-7遠望8行をrequired、T-6 DH on 16行をoptionalとする。現時点では必須24行はすべて未測定
- `scripts/client_perf_matrix.py check|selftest|generate-summary|scenes` がmatrix lint、summary生成、scene teleport例を担当する
- `scripts/watch_gpu_memory.py` はWindows `GPU Process Memory` とLinux `nvidia-smi` の補助sampler。localized counterや `[N/A]` は0として扱わず失敗させ、手動fallbackへ退ける
- `analyze_perf_log.py` と共通parser `client_perf_common.py` はF8 CSVからfps/frame ms/entitiesを集計する
- fast/standard gate PASS。実client計測は方針どおり未実施

## 要点

監査問題15。サーバー負荷は測っているが、配信者のクライアントで重いかどうかの証拠が弱い。Complementary以外とDistant Horizonsは未確認。

## 推奨方針

- 同じ観測点でFPS/frame time/描画実体数を記録する
- shader OFF/ON、Complementary/BSL/Sildur、Distant Horizons有無を行列化する
- 未確認組合せを完了扱いしない
