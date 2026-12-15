# HG-0108g：test章fixtureの作り方（開発文書）

VERIFY suite有効時だけ、本番planned章をtest playable化して端到端の章骨格を検証する仕組み。
第2章の実地形・実ボス・返信機構はここに置かない（Issue #140側の課題）。

## 構成

| 層 | 場所 | 役割 |
| --- | --- | --- |
| chapters_test | `mod/src/main/resources/data/understory/understory_content/chapters_test/` | planned本番章のtest override。ファイル名=canonical ID。VERIFYなし本番起動ではscan自体が走らない |
| lore_pages_test | `.../lore_pages_test/test/<suite>/` | suite別のtest断片。選択suiteのものだけ畳み込まれる |
| test adapter | `TestChapter02Adapter`（`chapter02_test`） | boss完了・参加者をfixtureから注入。`GameplayAdapters.registerForTest`で登録し、終了時`unregisterForTest`で外す |
| test effect | `test_chapter_clear` / `test_world_difference` | VERIFY起動時だけbootで`EndingEffectRegistry.registerForTest`に登録。本番typeの上書きは禁止 |
| fixture | `Vs47TestChapterEndToEndVerification` | boss完了→最終頁→選択→binder/witness→暗転→effect→村報→予告までの端到端 |

## 新しいtest章fixtureを作るときの手順

1. **override JSONを置く**——`chapters_test/<canonical_id>.json`。対象は本番chaptersのplanned章だけ（playable本番章は上書きできない）。`implementation_status=playable`でboss/ending/effects/post_clearを定義する。
2. **test専用IDを使う**——boss adapterはcontractの`scope=test` entry。canonical text idは`TX-TEST-`接頭辞（正典文言と混同しない）。fragment loreは`test/<suite>/`以下。
3. **test adapterを実装する**——`GameplayAdapter`を実装し、boss完了と参加者をfixtureから注入できるようにする。実地形がなくてもreef layoutのcenter/anchorで進行骨格を検証する。
4. **fixtureでregister/unregisterする**——`registerForTest`→検証→`unregisterForTest`。SavedData・村報・entity・attachmentはsnapshot/restoreで元へ戻す（E4/E30）。
5. **lintで止める**——`check_content_definitions.py`がtest overrideの構造・test境界・TX-TEST-接頭辞を検証する。bad例はselftestで固定する。

## 残課題（Issue #140側へ）

- 実地形（港reef layoutのstructure/anchor整備）
- 実ボス（entity/mob_stats/AI）と返信機構（第2章narrative_form=letterの体験本体）
- 正典文言（選択肢・村報・結末記録のcanon text contract entry）
- 本番effect（灯台の灯り・潮位変化など第2章固有の世界差分）
