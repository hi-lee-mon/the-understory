# 正典トレーサビリティ対応表（第1章スコープ: TX-00/TX-01）

生成: `python3 scripts/check_canon_traceability.py --report`（HG-0109a）。手編集しない。

| TX-ID | 題名 | 種別 | lore page | 配置 | 状態 |
| --- | --- | --- | --- | --- | --- |
| TX-00-CIP01 | 幻想文字のかけら（N-ITEM-071） | 拾得物（刻印系——読めない字形の表示物） | - | tx00_cip01_rune_fragment.json | 対応あり |
| TX-00-F01 | 月の写し絵の頁（#1） | 書物（漂着文書） | prologue_f01_moon_picture.json | tx00_f01_moon_picture.json | 対応あり |
| TX-00-F02 | 宛名のない手紙（#2） | 書物 | prologue_f02_unaddressed_letter.json | tx00_f02_unaddressed_letter.json | 対応あり |
| TX-00-F03 | 祭りの半券／台本の断片（#3） | 書物 | prologue_f03_festival_ticket.json | tx00_f03_festival_ticket.json | 対応あり |
| TX-00-F04 | 作業日誌の破片（#4） | 書物 | prologue_f04_work_log.json | tx00_f04_work_log.json | 対応あり |
| TX-00-F05 | 歌詞の一節（#5） | 書物 | prologue_f05_song_verse.json | tx00_f05_song_verse.json | 対応あり |
| TX-00-F06 | 設計書めいた頁（#6） | 書物 | prologue_f06_design_note.json | tx00_f06_design_note.json | 対応あり |
| TX-00-FLV01 | 浜・窪地の由来物フレーバー群（#12） | フレーバー（アイテム説明文） | - | - | 語りlint通過（7行すべて実装確認） |
| TX-00-GRF01 | 帰り方の書き置き看板（#7） | 落書き（先達筆） | - | tx00_grf01_return_note.json | 対応あり |
| TX-00-GRF02 | 「箱を見失うな」の走り書き（#8） | 落書き（先達筆） | - | tx00_grf02_do_not_lose_bin.json | 対応あり |
| TX-00-GRF03 | 「同じ捨て方の物は同じ場所に集まる」気づきメモ（#9） | 落書き（先達筆） | - | tx00_grf03_same_discard_gather.json | 対応あり |
| TX-00-GRF04 | 「灯りのある方へ」の道標めいた書き置き（#10） | 落書き（先達筆） | - | tx00_grf04_toward_lights.json | 対応あり |
| TX-00-GRF05 | 警告めいた書き置き（#11） | 落書き（先達筆） | - | tx00_grf05_hollow_warning.json | 対応あり |
| TX-00-LET01 | 招待状「あんたが入れる箱の作り方」 | 手紙（返礼——ゴミ箱経路の初の着弾） | prologue_invitation.json | - | 対応あり |
| TX-00-NOMI01 | ノミの導入語り（#13） | ノミ（同行者の台詞） | - | - | 語りlint通過（17行すべて実装確認） |
| TX-00-REC01 | 00 §5・§6 小選択 | 図鑑 | - | - | 語りlint通過（2行すべて実装確認） |
| TX-01-END01 | 結末の欠片1 | 果樹園（CP） | chapter01_end01.json | - | 対応あり |
| TX-01-END02 | 結末の欠片2 | 月見の小屋（CP） | chapter01_end02.json | - | 対応あり |
| TX-01-END03 | 結末の欠片3 | 月読みの丘（CP） | chapter01_end03.json | - | 対応あり |
| TX-01-END04 | 結末の欠片4 | 前任の露営（寄り道1個——16 §4.1.4 確定） | chapter01_end04.json | - | 対応あり |
| TX-01-F01 | 絵本の頁1（#1） | 書物 | chapter01_fragment1.json | - | 対応あり |
| TX-01-F02 | 絵本の頁2（#2） | 書物 | chapter01_f02.json | - | 対応あり |
| TX-01-F03 | 絵本の頁3（#3） | 書物 | chapter01_f03.json | - | 対応あり |
| TX-01-F04 | 絵本の頁4（#4） | 書物 | chapter01_f04.json | - | 対応あり |
| TX-01-F05 | 隠された最終頁の草稿群（#5） | 書物 | chapter01_f05.json | - | 対応あり |
| TX-01-F06 | 絵本の頁5（#6） | 書物 | chapter01_f06.json | - | 対応あり |
| TX-01-F07 | 白紙の最終頁（#7） | 書物 | - | - | 手動台帳: 結末綴じの器——blank_final_page機構（chapter01_schemaのfinal_page/結末ライフサイクル）で実装 |
| TX-01-F08a | 最古の手紙（#8） | 書物 | chapter01_f08a.json | - | 対応あり |
| TX-01-F08b | 最新の手紙（#8） | 書物 | chapter01_f08b.json | - | 対応あり |
| TX-01-F09 | 読みかけの暦（#9） | 書物 | chapter01_f09.json | - | 対応あり |
| TX-01-F10 | 月下の小島の書物断片＋隠しロア（別枠） | 書物 | chapter01_f10.json | tx01_f10.json | 対応あり |
| TX-01-FLV01 | 摘み籠（#12） | フレーバー | chapter01_flv01.json | - | 語りlint通過（1行すべて実装確認） |
| TX-01-FLV02 | 宵の実の種（#13） | フレーバー | chapter01_flv02.json | - | 語りlint通過（1行すべて実装確認） |
| TX-01-FLV03 | 没の農具・使い古しの鍬（#13） | フレーバー | chapter01_flv03.json | - | 語りlint通過（1行すべて実装確認） |
| TX-01-FLV04 | 欠けた月の結晶（大もの） | フレーバー | chapter01_flv04.json | - | 語りlint通過（1行すべて実装確認） |
| TX-01-GRF01a | 立て札①（#10） | 環境文字 | - | tx01_grf01a.json | 対応あり |
| TX-01-GRF01b | 立て札②（#10） | 環境文字 | - | tx01_grf01b.json | 対応あり |
| TX-01-GRF01c | 立て札③（#10） | 環境文字 | - | tx01_grf01c.json | 対応あり |
| TX-01-GRF01d | 帰り径の看板（#10 系・拡張） | 環境文字 | - | tx01_grf01d.json | 対応あり |
| TX-01-GRF02 | 前任落書き①（#11） | 落書き | - | tx01_grf02.json | 対応あり |
| TX-01-GRF03 | 前任落書き②（#11） | 落書き | - | tx01_grf03.json | 対応あり |
| TX-01-GRF04 | 前任落書き③（#11） | 落書き | - | tx01_grf04.json | 対応あり |
| TX-01-GRF05 | 前任落書き④（#11） | 落書き | - | tx01_grf05.json | 対応あり |
| TX-01-GRF06 | 小島の落書き①（別枠） | 落書き | - | tx01_grf06.json | 対応あり |
| TX-01-GRF07 | 小島の落書き②（別枠） | 落書き | - | tx01_grf07.json | 対応あり |
| TX-01-NOMI01 | 翁救出後の語り | 語り | - | - | 語りlint通過（1行すべて実装確認） |
| TX-01-NOMI02 | 予告頁（本章クリア時の語り） | 語り | - | - | 機構記述行（抽出可能な行なし——variants表は別途検査） |
| TX-01-NOMI03 | 二度棄ての物置での語り | 語り | - | - | 語りlint通過（1行すべて実装確認） |
| TX-01-NOMI04 | 前任の露営での語り | 語り | - | - | 語りlint通過（1行すべて実装確認） |
| TX-01-REC01 | かすれたレコード（拾得イベント） | フレーバー | chapter01_rec01.json | tx01_rec01.json | 機構記述行（抽出可能な行なし——variants表は別途検査） |
| TX-01-SER01 | 翁救出直後の会話 | セリフ | - | - | 語りlint通過（2行すべて実装確認） |
| TX-01-SER02 | 獣の様子見（ボス遭遇前） | 語り | - | - | 語りlint通過（1行すべて実装確認） |
| TX-VIL-SER01 | 村の長「拾い人の翁」セリフ | 住人セリフ | - | - | 語りlint通過（4行すべて実装確認） |
| TX-VIL-SER02 | 雑貨屋「拾い子」セリフ | 住人セリフ | - | - | 語りlint通過（4行すべて実装確認） |
| TX-VIL-SER03 | 月見翁（救出後・農園）セリフ | 住人セリフ | - | - | 語りlint通過（3行すべて実装確認） |
| TX-VIL-SER04 | 灯台守（救出後・手紙屋）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間3行（0行は実装確認） |
| TX-VIL-SER05 | 祭囃子（救出後・祭り場）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間3行（0行は実装確認） |
| TX-VIL-SER06 | 鍛冶師（救出後・拾得鍛錬の名人の居場所）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間3行（0行は実装確認） |
| TX-VIL-SER07 | 歌姫（救出後）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間3行（0行は実装確認） |
| TX-VIL-SER08 | 縁の民（訪問客）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間2行（0行は実装確認） |
| TX-VIL-SER09 | 名を持たない住人セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間2行（0行は実装確認） |
| TX-VIL-SER10 | 住人の反応定型（着弾物への反応） | 住人セリフ（定型） | - | - | 語りlint通過・既知の隙間5行（0行は実装確認） |
| TX-VIL-SER11 | 原案の守（条件付き・「拾う」結末後のみ）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間4行（0行は実装確認） |
| TX-VIL-SER12 | 捨て場の番人（老婆）セリフ | 住人セリフ | - | - | 語りlint通過・既知の隙間3行（0行は実装確認） |

## 正典台帳行を持たない実装（impl-extra）

- chapter01_letter_scrap.json: TX-01-F03叙述の環境具現（何百枚もの木の葉の手紙）——独立台帳行なし
