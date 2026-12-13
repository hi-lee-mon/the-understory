---
{
  "id": "HG-0206",
  "title": "環境更新の承認待ち",
  "type": "decision",
  "status": "blocked",
  "canonicality": "operational",
  "truth": "external",
  "updated": "2026-12-13",
  "summary": "実機検証用blueprint更新とminecraft-neoforge-client-testing skill更新がDevin側の承認待ち。ゲーム実装は止めない",
  "priority": 160,
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---

# 環境更新の承認待ち

## 要点

VS-25〜27の実機検証で必要になった環境改善が承認待ち。対象はblueprintへの `fonts-noto-cjk` / `xclip` / `ffmpeg` / `pulseaudio-utils` / `wmctrl` / `xdotool` / `scrot` / `tmux` 追加と、`minecraft-neoforge-client-testing` skillの音声キャプチャ等の更新。

ゲーム実装や監査フォローはこの承認を待たずに進める。実機検証で再び必要になったとき、未承認ならユーザーへ再提示する。
