---
{
  "id": "HG-0111",
  "title": "クライアント性能と描画検証",
  "type": "verification",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "FPS/frame time/VRAM/実体数とshader 3系統+Distant Horizonsの検証行列を作る",
  "priority": 110,
  "refs": [
    "docs/30_adr/0009_performance_policy.md",
    "docs/75_vertical_slice_implementation_design.md",
    "work/audits/2026-12-13_problem_inventory.md"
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
- サーバー側性能計測はあるが、配信者clientのFPS/frame time/VRAM/描画実体数とshader行列は未整備である。

## 残リスク
- direct server検証だけでは、実client描画や物理的な重さを証明できない。
- 計測中はmeasurement側のper-tick走査（isle visit・foreign discoveryが全サイト対象・20Hz）がserver tickへ乗る。本番では無効化されるため計測値は悲観側へずれうる（2026-12-16レビューで確認）。

## 次の行動
- ユーザーが都合のよい時に手動で回せる計測手順書+補助スクリプトを用意する（自律実行しない——2026-12-16 ユーザー確定）。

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

## 要点

監査問題15。サーバー負荷は測っているが、配信者のクライアントで重いかどうかの証拠が弱い。Complementary以外とDistant Horizonsは未確認。

## 推奨方針

- 同じ観測点でFPS/frame time/描画実体数を記録する
- shader OFF/ON、Complementary/BSL/Sildur、Distant Horizons有無を行列化する
- 未確認組合せを完了扱いしない
