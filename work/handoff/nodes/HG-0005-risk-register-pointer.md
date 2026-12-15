---
{
  "id": "HG-0005",
  "title": "リスク台帳入口",
  "type": "risk",
  "status": "active",
  "canonicality": "operational",
  "truth": "docs",
  "updated": "2026-12-15",
  "summary": "リスクの正本はdocs/42。Issue完了時・Phase境界・週次自己点検で受入/更新する",
  "standing": true,
  "priority": 5,
  "issues": [
    7
  ],
  "refs": [
    "docs/42_risk_register.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0003"
    }
  ]
}
---
# リスク台帳入口

## 現在有効な前提
- リスクの唯一の正本はdocs/42で、nodeは入口と現在の注意だけを持つ。
- Issue完了時はP1〜P5の受入走査が必須である。

## 残リスク
- closeoutで受入走査を省略すると、新しい前提・課題・リスクが台帳へ行化されずに消える。

## 次の行動
- Issueを閉じるたびにdocs/42 §3.2を実施し、完了票を追加する。

## 要点

リスク台帳は `docs/42_risk_register.md` が唯一の正本。ノードへリスク内容を大量に複写しない。Issue closeout時は新規リスク・前提・課題の行化を確認する。

## 現在特に関係するもの

監査ではschema・hidden chunk・性能証拠・配布形態の構造問題を扱う。個別の対応完了時には、対応PRで台帳行の状態を再確認する。
