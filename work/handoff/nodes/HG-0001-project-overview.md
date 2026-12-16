---
{
  "id": "HG-0001",
  "title": "プロジェクト概要",
  "type": "orientation",
  "status": "active",
  "canonicality": "operational",
  "truth": "docs",
  "updated": "2026-12-15",
  "summary": "The Understoryは「棄てられたものの国」を舞台にするNeoForge次元MOD。章=配信エピソード、捨てる文法、個別/共有層、非言語誘導が柱",
  "priority": 1,
  "refs": [
    "docs/10_game_design_document.md",
    "docs/11_world_bible.md",
    "docs/17_streaming_design.md",
    "docs/30_adr/0002_tech_stack.md"
  ],
  "links": [
    {
      "rel": "next",
      "target": "HG-0002"
    }
  ]
}
---

# プロジェクト概要

## 現在有効な前提
- The UnderstoryはNeoForge/MC 1.21.1/Java 21の次元MODで、章=配信エピソード・捨てる文法・個別/共有層・非言語誘導が柱である。
- 世界観・進行・配信要件の正本はdocsで、このnodeは入口だけである。

## 残リスク
- このnodeの短い要約を正典として使うと、docs側の確定済みニュアンスを取り落とす。

## 次の行動
- 設計判断へ入る前に、関係するdocs/ADRへ辿る。

## 要点

- MOD「The Understory（棄てられたものの国）」は、第2のTwilight Forestを目指す大型次元MOD。
- 世界観は、選ばれなかったもの・消されたものが流れ着く次元。各章は一つの「棄てられた物語」。
- 入口は「捨てる」文法に一本化され、由来物を捨てることで国へ入る。
- ターゲットはYouTuber/VTuber。章は配信エピソードとして設計する。
- 技術基盤は NeoForge / Minecraft 1.21.1 / Java 21。

## 詳細の正本

世界観・進行・配信要件は `docs/` が正本。このノードは入口用の短い案内であり、本文を正典として使わない。
