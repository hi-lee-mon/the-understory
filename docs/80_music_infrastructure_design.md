# docs/80 章横断音楽stem・cue・読み上げBGM基盤設計

> **対象**：Issue #399。Chapter 1/2 の既存ボスへ同じ仕組みを適用でき、Chapter 3 以降へも拡張できる音楽基盤を定める。
>
> **関係**：正典の音楽方針は `docs/19_audio_direction.md` §1.1.1/§5/§6 が権威。本書はその実装境界と遷移規則を詰める設計書で、楽曲の主題・章別の有無・音質方針を変更しない。正典へ書き戻す規則は docs/19 §6.1/§6.2/§6.3 に反映する。

---

## 1. なぜ必要か

現行実装は `AmbientAudioService` が20tickごとに楽曲を選び、`ClientboundSoundEntityPacket` で単発再生を直接送る方式である。これは章テーマの間欠再生には足りるが、次のことができない。

1. boss戦で intro→loop→outro を音楽の区切りに合わせて繋げない
2. intermissionで自然にフェードアウトし、復帰時にintroを再生せずloopへ戻れない
3. 途中参加・次元移動・再起動後に同じ意味状態へ復帰できない
4. 結末blackoutでclientの音が止まった後、再開すべき楽曲を再構成できない
5. cue・結末・救出の重要SEに合わせて楽曲だけをduckできない
6. Chapter 2で暫定的に止めている港テーマを正式な `music.boss.02` へ置き換えられない

docs/19 §6.3 は boss曲を intro/loop/outro のstem構造と定めている。したがってこれは単なる音素材追加ではなく、Chapter 3以降の量産にも必要な横断基盤である。

## 2. この基盤がゲームへ与える面白さ

- bossの接近・開始・幕間・復帰・完了が、効果音だけでなく音楽の形でも読める
- 幕間で音楽が静かに退き、復帰で途中から戻ることで「舞台の間」が作れる
- 港テーマと座礁船の曲が入れ替わることで、平穏な港と未開封の手紙の山の対比が強くなる
- 読み上げBGMが通常探索曲へ配慮しながら乗ることで、書物を開く行為が物語の時間として特別になる
- 無音区画・blackoutで音楽まで確実に消え、復帰で二度鳴りしないことで、「静けさ」自体が演出として信頼できる

## 3. 成果を使う場所

- Chapter 1：月欠狼 boss曲 `music.boss.01`
- Chapter 2：座礁船 boss曲 `music.boss.02`、港テーマ `music.theme.02`、wave cue群
- Chapter 3以降：03の無BGM boss、05の歌姫・響界、06の借用曲に同じ優先順位を適用する
- measurement：server側の意味発火とclient側の実再生を分けて観測する
- Issue #26：将来の音楽生成アプリが出力すべきstem単位・長さ・遷移条件の仕様入力になる

## 4. 調査基準

### 4.1 正典からの制約

- 音の発火はserver権威。マルチで同じ世界状態へ同期する（docs/19 §2.5・ADR-0008）
- 独自音楽は常時再生ではなく、探索中は30〜90秒の無音を挟む間欠型（docs/19 §6.1）
- Chapter 2テーマは環境床と交代する間欠型（docs/19 §4.3）
- boss曲はstem構造。03・05はboss BGMを持たない（docs/19 §6.3）
- cueはSEで、MUSICカテゴリにしない（docs/19 §3.2.1）
- 読み上げBGMは語り形式別のMUSIC領域（docs/19 §6.2）
- 05・響界外では楽曲を含む付随音は発火抑制またはバス即時ミュート。字幕も残さない（docs/19 §1.1.1/§5）
- blackoutはclientの音全体を止める既存実装がある。音楽基盤はこれを無視できない

### 4.2 ゲーム音楽の一般手法

- **horizontal resequencing**：曲をintro/loop/outro等の区画へ分け、拍・小節・区切りで遷移する
- **vertical remixing**：演奏レイヤーを増減する。Chapter 5の塔合奏では将来必要になるが、Chapter 1/2 bossの初回実装では必須にしない
- **sparse music**：静けさを残し、音楽が常に鳴り続けないようにする。本作の正典と一致する

### 4.3 NeoForge/Minecraft 1.21.1の実装制約

- clientの `SoundEngine` は `TickableSoundInstance` を毎tick再評価し、`volume` を再計算して再生チャネルへ反映する。したがって独自tickable楽曲instanceでfade/duckが可能
- `SoundManager.stop()` はinstanceとticking soundを全て止める。blackout後はclient側の現在再生だけを信用できない
- serverにはclientの実際の音量・再生状態が見えない。serverは「誰が何を聞くべきか」だけを権威化し、実際の混ぜ方はclientが持つべきである
- 音の実再生確認には既存の `SoundManager.addListener` 経路が使える。これはserverへの発火要求ではなくsound engine受理後に反応する

## 5. 採用する責務分離

**推奨・採用：serverは意味状態、clientは再生ミキシングを持つ。**

| 層 | 持つもの | 持たないもの |
|---|---|---|
| server | 誰が対象か、boss/探索/抑制の意味状態、episode開始、blackout中か、再起動後の正しい状態 | fade中の音量、client再生位置、sound deviceの状態 |
| client | stem遷移、crossfade、ducking、reading BGMの個別重なり、blackoutによる停止と再開 | boss勝敗、参加者、章進行、無音区画の権威判定 |

この分離により、マルチの世界状態はserverで一致しつつ、音楽の滑らかさはclient側で作れる。serverが直接 `playSound` でstemを叩く方式は、fade・途中参加・blackout復帰で破綻するため採用しない。

## 6. 音楽意味状態モデル

serverがplayerごとに評価する意味状態は以下へ揃える。

| scene | 意味 | 例 |
|---|---|---|
| `NONE` | 音楽なし | 現実次元、楽曲なし章、5章の無音域 |
| `EXPLORATION` | 探索・村・環礁の間欠楽曲 | `music.amb.00`、`music.theme.01/02`、`music.village` |
| `BOSS_COMBAT` | boss戦闘中 | intro付き開始、またはintermission/restartからのloop再開 |
| `BOSS_INTERMISSION` | boss幕間・戦闘離脱待ち | 音楽をfade outし、復帰時loopへ戻る準備 |
| `BOSS_OUTRO` | boss完了直後のoutro再生中 | outroが終わるとEXPLORATION等へ戻る |

抑制はsceneとは別の理由値として持つ。

| suppression | 意味 |
|---|---|
| `NONE` | 抑制なし |
| `SILENCE_ZONE` | 05・響界外・無音区画 |
| `UNSCORED_BOSS` | 03/05のようにboss BGMを持たない戦闘 |
| `ENDING_BLACKOUT` | 結末blackout中 |

抑制理由を分けるのは、`BOSS_INTERMISSION` と「無音だが戦闘中」、blackoutと5章の無音を検証・拡張しやすくするためである。

## 7. episode serial方式

探索曲はloopしない間欠再生なので、sceneが同じでも「新しい1回」を識別する必要がある。そこでserverはplayerごとに `episodeSerial` を持つ。

- serverが新しい楽曲episodeを始めるときだけ serial を増やす
- clientは未再生のserialを受けたときだけ再生を始める
- heartbeatで同じserialが届いても、自然に終了済みなら再生しない
- 有限の探索曲がblackoutやclient停止で途中切れた場合は、そのepisodeを終了扱いにして最初から鳴らし直さない。再生位置をseekできないため、残り数秒の曲を全尺で繰り返す方が演出を壊す
- boss loopはsceneが続く限りepisode未完扱いとし、blackoutや一時停止の後はheartbeatで再構成できる
- outroは一度きりの劇伴なので、blackoutやrestartで途中切れた場合は再送しない
- boss戦中は探索曲と違って30〜90秒の無音を挟まない。現行の単発再生は長い戦闘の途中で無音へ落ちることがあるため、loop stemで途切れを防ぐ

これにより、serverが状態を送り直しても二重再生になりにくい。serverはepisodeを開始したときだけ意味状態の変化として扱い、heartbeat自体を新しい発火へ誤記録しない。

## 8. boss stem遷移

### 8.1 stem定義

boss曲の実装SoundEventは明示的に分ける。

```
understory.music.boss.01.intro
understory.music.boss.01.loop
understory.music.boss.01.outro
understory.music.boss.02.intro
understory.music.boss.02.loop
understory.music.boss.02.outro
```

docs/19 §6.3の `music.boss.01`・`music.boss.02` は楽曲familyの論理名とし、実SoundEventは上記suffixを使う。これにより単独の `music.boss.01` をloopに再利用する曖昧さを避ける。Chapter 4/6も同じ命名へ拡張する。

track定義はデータ駆動とし、少なくとも以下を持つ。

```json
{
  "schema_version": 1,
  "track_id": "boss01",
  "family": "boss",
  "segments": {
    "intro": {"sound": "understory:music.boss.01.intro", "duration_ticks": 120, "looping": false},
    "loop": {"sound": "understory:music.boss.01.loop", "duration_ticks": 1520, "looping": true},
    "outro": {"sound": "understory:music.boss.01.outro", "duration_ticks": 180, "looping": false}
  },
  "volume": 0.34
}
```

探索曲は同じschemaで `family: "exploration"`・`segments.body` を持つ。読み上げBGMは `family: "reading"` として同じcatalogへ入れられるが、再生開始はserver sceneではなくclient-local overlayが決める。

長さは素材に合わせる。`looping: true` のsegmentは循環再生し、`duration_ticks` は検証・診断用で再生中の切替には使わない。intro/outro/bodyは有限で、clientが定義時間を数えて次へ進める。lintはJSON上のsound ID登録・必須segment・正のduration・OGG実尺との大きなずれを検査する。intro/outroを持たない曲も許すが、boss familyでloopを欠くことは許さない。

### 8.2 boss状態との対応

| bossイベント | server scene | client動作 |
|---|---|---|
| 戦闘開始 | `BOSS_COMBAT` + `entry=start` | introを再生し、終了後loopへ入る。introが無い曲は即loop |
| phase/幕の進行 | `BOSS_COMBAT`のまま | 曲を切り替えない。phase差はcue・SE・視覚が担う |
| intermission | `BOSS_INTERMISSION` | loopをfade outし、無音または環境床へ退く |
| 復帰 | `BOSS_COMBAT` + `entry=resume` | introを再生せずloopへ入る |
| 完了 | `BOSS_OUTRO` | outroを1回再生し、終了後に探索状態へ戻る |
| 敗北/死亡による巻き戻し | encounterの実状態に従う | 戦闘継続ならloop継続/再開、intermissionへ落ちたならfade out。outroは鳴らさない |
| restart/途中参加 | encounterの現在状態に従う | 戦闘中なら `entry=resume` でloop再開。完了済みならboss曲を鳴らさない |

phase別に別曲を増やさないのは、素材数を抑えるだけでなく、Chapter 1/2の正典がphase差を攻撃・天候・幕演出で担っているためである。将来Chapter 4/6で必要なら同じtrack schemaへlayerやvariantを追加できるが、本設計では導入しない。

### 8.3 Chapter 1/2の実状態との対応

接近だけではboss曲を始めない。接近の緊張は従来どおり環境音・視覚・`cue_open`が担い、music sceneはencounterが開戦状態へ入った時点で切り替える。接近専用の音楽状態を常設すると、覗きに行くだけでintroが何度も始まり、引き返し時に不自然な再戦感が出るためである。将来どうしても接近曲が必要な章では、track schemaへoptionalな `approach` segmentを足す。

| encounter状態 | music scene | 備考 |
|---|---|---|
| 月欠狼 `PATROL` | 通常探索 | 接近のみではboss曲なし |
| 月欠狼 `PATROL→ENGAGED` | `BOSS_COMBAT` + `entry=start` | 開戦時のaudienceだけintro。途中参加者はresume |
| 月欠狼 `ENGAGED` | `BOSS_COMBAT` | loop |
| 月欠狼 `INTERLUDE` | `BOSS_INTERMISSION` | loopを退かす |
| 月欠狼 `RETURNING_LIGHT` | `BOSS_OUTRO`開始 | 光が還る40tickの演出と同時にoutroへ入る |
| 月欠狼 `COMPLETED` | outro未完なら`BOSS_OUTRO`継続、完了後は通常探索 | encounter状態だけへ追随してoutroを途中切断しない |
| 座礁船 `IDLE` | 通常探索 | 港テーマ |
| 座礁船 `ENGAGED/P1/P2/P3_OPEN/DELIVERABLE` | `BOSS_COMBAT` | act間で曲を切り替えない |
| 座礁船 `INTERMISSION` | `BOSS_INTERMISSION` | 死亡・離脱による幕間 |
| 座礁船 `COMPLETED` | `BOSS_OUTRO`開始 | 最後の手紙を届けた完了点 |

`BOSS_OUTRO`は音楽用の有限なserver runtime状態であり、encounterの `COMPLETED` そのものではない。outro長さをtrack定義から読み、開始時刻をserverが保持して終了後に通常探索へ戻す。再生位置やoutro途中経過は保存しないため、server restartでoutro途中だった場合は再送せず完了後の静けさへ戻る。

`entry=start` は開戦時にaudienceだったplayerへの初回送信に限る。戦闘途中に参加・観察・再接続したplayerには `entry=resume` を送り、introをずらして再生しない。

MUS-01では既存素材を壊さない移行形として、現行 `understory.music.boss.01` をintro/outroなしのloop-only boss01 trackに暫定利用してよい。MUS-02で正式stemを登録したらloopは `music.boss.01.loop` へ移し、base IDはlegacy aliasとして残さず台帳・検証・参照を正式suffixへ揃える。移行の中間形を恒久仕様にしない。

## 9. 優先順位と探索曲の切替

音楽sceneは以下の順で評価する。上位が成立したら下位を再生しない。

1. **抑制**：blackout対象者・無音区画内・無BGM bossの対象audience
2. **boss音楽**：playerが参加者、またはarena内観察者
3. **村の音楽**：救出後村の中で戦闘対象外
4. **章テーマ**：港・月齢などの環礁テーマ
5. **共通環境楽曲**：`music.amb.00`
6. **NONE**

boss観察者はarena内に限る。参加者はarena外へ一時離れても、同じUnderstory次元でencounter参加者である間はboss音楽の対象にする。次元外へ出た場合は対象外とし、通常の現実側音楽へ戻す。`UNSCORED_BOSS` も同じaudience範囲でのみ抑制し、無関係な探索者の章テーマまで止めない。blackout抑制は暗転payloadを受けるbinder/witnessと同じ audience に限る。

複数bossへ同時に参加することは通常発生しない。発生した場合は、参加者として紐付くbossを観察者状態より優先し、残りは章ID昇順で決定的に選ぶ。これは異常系の決めであって、同時boss戦を正式対応する意味ではない。

探索曲はboss・抑制と違って即時切替しない。再生中の有限な探索episodeは、村・環礁・共通曲の境界を跨いでも自然終了まで鳴らし、次のepisode開始時に現在位置の優先順位で選び直す。無音待ちの間に上位の探索sceneへ入った場合だけ、次回予定を数秒へ繰り上げてよい。これにより境目を往復しただけで長い曲が毎回途中で切れ、30〜90秒の静けさの正典が薄れることを防ぐ。boss開始・blackout・無音区画はこの猶予に入れず即時切替える。

## 10. crossfadeとducking

### 10.1 crossfade

- scene切替は即時停止しない。原則20〜40tickのcrossfadeとする。初期値は探索間40tick、boss状態変化20tickとし、PoCで調整する
- intro→loopはstemの切れ目で切り替えるため、intro末尾に短いtailを作り、clientでloop先頭を重ねすぎない
- intermissionはloopを20〜40tickでfade outする。環境床はserverの床制御が別に持つため、clientは床を直接操作しない

### 10.2 ducking

duckingはclientの音楽バスへ掛ける。serverの発火音量は変えない。

- config `audio.ducking_amount_db`・`audio.ducking_release_ms` を実装する。docs/63の暫定値 -8dB・1500msを初期値とし、実client計測で調整する
- 対象音がclientのsound engineへ受理されたときにduck開始する。パケット到着だけではduckしない
- 対象はclient resource側のデータ定義 `assets/understory/audio/ducking_rules.json` とし、幕切れ・結末・救出・boss cue・頁綴じの重要音へ限定する。すべてのmob攻撃音へ広げない。lintでSoundEvent IDの実在とcueがMUSICへ混入していないことを検査する
- `music.reading.*` を含む音楽全体へ掛けるが、blackout・無音抑制中はduckではなく停止する

cueはMUSICではなくSEのままとする。`event.wave.cue_*` はboss曲へ混ぜず、wave/sail質感のSEとして発火し、必要な瞬間だけboss loopをduckして読みやすくする。

### 10.3 cueの共通規則

`event.<音色>.cue_open/bridge/pose` は章の音色で奏でる演劇器であり、新しい攻撃SEの代替ではない。音楽stemへ編集で埋め込まず、発火点をserverが持ち、共有の一拍として必要なaudienceへ送る。対象音の役割はdocs/19 §3.2.1・docs/48/03 §3.3の柝用途に従う。

| cue | 共通規則 | 座礁船への初回適用 |
|---|---|---|
| `cue_open` | 開幕・開戦の「知らせ」。接近やarena滞留では鳴らさず、encounterが開戦状態へ入る1回だけ鳴らす | `IDLE→ENGAGED`の帆telegraph開始時 |
| `cue_bridge` | 作者の置いた幕/幕転換を繋ぐ「ツナギ」。死亡・離脱による巻き戻しintermissionでは鳴らさない | `P2→P3_OPEN`の貨物室開放時 |
| `cue_pose` | 重要な見得・止まりを増幅する「ツケ」。小さな通常攻撃すべてへ付けず、高被害・応答要求・局面転換へ限定する | 郵袋投擲telegraph開始時。通常の手紙 wave・文字の群れ湧出には付けない |

Chapter 1の月音色cueも同じ機能対応に従う。Chapter 1は正典上「幕間なし」の連続相なので、`cue_bridge` を単なる `INTERLUDE` へ自動付与しない。月齢loopの接続点へ使うかはMUS-04で正典読み合わせを行い、不要なら未使用のまま残す。cueを鳴らしても攻撃予備床・視覚一次・個別SEは省略しない。cueは増幅層であり、45/04の多重化条件をcueだけで満たしたことにしない。

## 11. Chapter 2暫定抑制からの移行

C2-09では正式boss曲が無いため、座礁船の戦闘・intermission中に港テーマを止めている。MUS-03で以下へ置き換える。

1. `music.boss.02.intro/loop/outro` を登録・生成する
2. `UnreadShipEncounterService` の状態をmusic sceneへ接続する
3. encounter参加者とarena内観察者へ `BOSS_COMBAT` を配る
4. `unreadShipMusicSuppressed` の暫定分岐を削除する
5. `COMPLETED`後はoutroを1回だけ鳴らし、終了後は港テーマまたは床へ戻す

`P3_OPEN`/`DELIVERABLE` は戦闘中のままとし、曲を切り替えない。`INTERMISSION` ではloopを退かす。死亡でactが巻き戻ってもintroへ戻さない。

## 12. 読み上げBGM

読み上げBGMはserverの章状態ではなく、個人の読書・語り体験に従うためclient-local overlayとする。

- すべてのbook openで鳴らさない。語り形式が判明した読み上げ・予告頁・物語書物でのみ鳴らす。停止はbook close・明示された語り列の終了・次元移動・blackoutのうち最も早いものとする。通常の書物器では語り列の終了を推測せず、closeを基本の停止条件とする
- 形式は `narrative_form` または開封payloadの明示metadataから決める。class名や頁数から推測しない
- 探索曲が鳴っている間はcrossfadeまたはduckで読み上げBGMを前景化する。serverのexploration episode自体は中断しない
- boss戦中は読み上げBGMがboss曲を消さない。boss loopを残しつつduckし、cueの読みやすさを優先する
- blackout・無音区画では読み上げBGMも止める

### 12.1 字幕・語りとの同期境界

本作はVOを採用せず、語りは音節的気配SE＋字幕・テキスト表示で成立する（docs/18 §2.6.3）。そのため読み上げBGMを文字・頁・気配SEへ一拍単位で同期させない。同期の単位は**読書session**だけとし、書物器または予告頁が開いて語り形式が確定したときに開始し、close・次元移動・blackoutで終わる。頁めくり速度・読み上げの間・字幕表示時間はdocs/18とaccessibility configの管轄であり、BGMのテンポ・再生位置へ影響しない。

読み上げBGMは短いloopとしてよい。書物が開いている間は静かに循環させ、closeで20〜40tick fade outする。頁めくり・封を切る・語り気配SEは読書体験の一部なので、それだけで音楽全体を強くduckしない。duck対象へ含めるのは結末・幕・boss cueなど読書の外側で重要な一拍だけとする。

現行 `OpenBookPayload` は頁と初期頁だけを持ち、形式を持たない。実装Issueではpayloadへ任意の `reading_form` を足すか、別payloadで語り開始を表すかを決める。推奨は**別の `ReadingMusicStart/Stop` payloadではなく、book/previewを開くpayloadに形式metadataを載せる**ことである。語りの再生時間が必要になった時点でdurationを追加できる。

形式metadataはcontent registryの `narrative_form` と対応させる。推奨対応は以下である。

| narrative_form | reading BGM | 補足 |
|---|---|---|
| `picture_book` | `music.reading.ehon` | 絵本の子守歌 |
| `letter` | `music.reading.shokan` | 書簡の朗読BGM |
| `play` | `music.reading.gikyoku` | 演目の囃子 |
| `journal` | `music.reading.nisshi` | 日誌・坑道の労働歌 |
| `poem` | `music.reading.aria` | 歌姫・詩系。無音区画では suppression を優先する |
| `design_document` | `music.reading.sekkei` | 静けさと紙音中心 |

`design_document` は「楽曲をほとんど持たない静けさ」が正典側の声色なので、通常のloop音楽として厚く鳴らさない。05ではdocs/48/02に「読む音は世界側に置かない」というニュアンスがあるが、docs/19 §1.1.1では無音区画の楽曲を即時ミュートと定めているため、本基盤では**無音区画中はreading BGMも止める**ことを既定とする。救出後の詩/アリアの例外はChapter 5実装側で響界状態を見て決める。

## 13. 無音区画・blackout・restart

### 13.1 無音区画

- serverが抑制状態を明示し、clientは音楽を即時または短いfadeで止める
- 「停止だけして再開条件を忘れる」実装にしない。抑制解除後は同じ意味状態へ戻る
- boss戦中に無音区画へ入った場合、boss曲は抑制されるが戦闘状態は進行する。復帰時は `entry=resume` でloopへ戻る

### 13.2 blackout

- blackout開始時、clientの音楽は止まる。server側は `suppression=ENDING_BLACKOUT` を返す
- serverのheartbeatを待つと最大数秒遅れるため、`EndingBlackoutPayload` を受けたclient側hookでもMusicDirectorへ即時停止を通知する。再開判断はserverの次回directionに委ね、clientがblackout終了時刻だけで再生を再開しない
- blackout終了後、boss loopなど継続すべきepisodeだけを再構成する。有限の探索episodeとoutroは中断扱いで再送しない
- outro中にblackoutが起きることは通常ない。起きた場合はblackoutを優先し、outroを再送しない

### 13.3 restart/途中参加

- 再生位置は保存しない。音楽は演出状態であり、世界の進行履歴ではないためである
- serverは永続化されたboss/章/ending状態だけからsceneを再計算する
- 戦闘中ならloop再開、intermissionなら無音、完了後ならboss曲なしへ戻る。introは新規戦闘開始時だけ鳴らす

## 14. 通信とデータ配置

推奨する通信は2種類である。

1. **track catalog sync**：track定義（sound ID・長さ・音量）をserverからclientへ送る。login時とdatapack sync時に送る
2. **music direction sync**：player個別のscene・track・episode serial・entry mode・suppressionを送る。変化時に即時、補修用に間隔heartbeatでも送る

heartbeat間隔は100tickを推奨する。これはmeasurement perf sampleと同程度で、blackout後の復帰遅延を数秒以内へ収める。状態変化は即時送信するため、通常操作の遅延には影響しない。datapack reloadでcatalogが変わったときはcatalog revisionを上げ、clientは消えたtrackの再生を止めて再評価する。serverも影響するepisodeのserialを進め、古いdurationのまま進行しない。

payloadはplayerへだけ届くが、位置やboss参加状態を含むため `PayloadPrivacyRegistry` ではPERSONAL扱いにする。track catalogは共有情報なのでSHARED扱いにする。

`MusicDirectionSyncPayload` の最小項目は `scene`・`track_id`・`episode_serial`・`entry_mode`・`suppression`・`transition_ticks` とする。clientはcatalog未到着や未知trackの場合、そのepisodeを捨てずに保留し、catalog到着後に再生可否を再評価する。

clientの楽曲instanceは `SoundSource.MUSIC`・非定位・relative で作り、バニラの楽曲音量設定に従わせる。stem instanceは `TickableSoundInstance` とし、毎tickのfade係数とduck係数を乗算した音量へ更新する。world unload/logout時にはclient側の再生追跡を全て破棄する。serverへ再生失敗を送り返す必要はない。

マルチではscene変化を同じserver tickに送るため、戦闘開始・完了の切り替わりはほぼ揃う。一方、loop再生の位相までは揃えない。MinecraftのSoundInstanceには再生位置seekがなく、途中加入者へ無音を強いてまで位相を合わせる価値は小さい。共有の発火点一致が必要なcue・鐘・結末音は従来どおりserver発火のSEで担い、音楽stemの位相同期とは分ける。

## 15. measurementと検証

- `se.server_fired` は従来どおりserverが実際に発火した音の記録とし、client-side MusicDirectorがstemを切り替えただけの行へ流用しない。heartbeat・再送も記録しない
- clientは実際にsound engineへ受理されたstemだけ `se.fired` echoを返す。serverからの要求を実再生と混同しない
- server-side verificationではpayloadのscene/serial/entry/suppressionをassertする。intro→loop・復帰・outroの実再生系列はclient実機またはclient echoで確認し、server検証だけで音が鳴った扱いにしない
- server意味状態そのものをmeasurementへ残したくなった場合は `se.server_fired` を汚用せず、別eventの追加をMUS-06で検討する。初回実装ではpayload検証を優先し、measurement contractを広げない
- 少なくとも次の回帰を追加する
  - Chapter 1：開始intro→loop、intermissionで停止、復帰loop、完了outro、restart再構成
  - Chapter 2：`music.boss.02`適用、港テーマ抑制解除、intermission復帰でintro非再生
  - blackout：音楽停止後にboss loopなど継続対象だけ復帰し、中断した有限探索episodeとoutroは復帰しない
  - reading BGM：boss loopを消さずduckする
  - 無音抑制：発火せず、字幕も出ない

## 16. 実装分割

| ID | 範囲 | 主な受入れ条件 |
|---|---|---|
| **MUS-01** | 音楽意味状態・track catalog・client MusicDirector・crossfade・既存探索曲とloop-only boss01暫定移行 | 既存の港/月齢/村/環境楽曲がdirect sound packet方式から状態同期方式へ移り、通常回帰が通る。blackout抑制の最小検証がある。港bedとtheme02の交代はMusicDirectionService側のepisode占有を `AmbientAudioService` が参照して保つ |
| **MUS-02** | `music.boss.01` stemsと月欠狼接続 | intro/loop/outro、intermission、復帰、restart、途中参加を検証できる |
| **MUS-03** | `music.boss.02` stemsと座礁船接続・暫定抑制解除 | Chapter 2で正式boss曲が鳴り、MUS-02と同じ遷移を検証できる |
| **MUS-04** | wave/moon cue・ducking config/rule | cueはSE層のままで、boss loopがcueを埋めない。docs/63の暫定configを実装し、重要音だけduckする |
| **MUS-05** | 読み上げBGM素材と接続 | 形式metadataから形式別BGMを選び、探索曲/boss曲との重なりを制御できる。`music.reading.*` の素材登録・生成・台帳を含む |
| **MUS-06** | 無音区画・blackout・multiplayer/performance総合 | 抑制・復帰・複数playerの個別状態・ heartbeat負荷・measurement証跡を統合検証する |

MUS-01はChapter 1/2に固有のstem素材が無くても作れる。MUS-02でstem実運用を証明し、MUS-03でC2-09の暫定抑制を外す順が安全である。MUS-04以降は並行可能だが、cue実装はChapter 2のwave cue登録を伴うためMUS-03の後が自然である。

## 17. 却下した案

| 案 | 却下理由 |
|---|---|
| serverが各stemを直接 `playSound` する | crossfade・途中参加・blackout復帰・抑制解除をclient側で制御できず、二重再生/無音固定を起こしやすい |
| clientがboss stateを独自推測する | マルチで参加者・arena・intermissionの権威がずれ、server権威原則に反する |
| phaseごとに新規曲を作る | 素材数と作曲負荷が大きく、正典がphase差をcue/SE/視覚へ置いていることと不整合 |
| reading BGMを全book openで鳴らす | 通常の参照行為まで音楽化し、読み上げ演出の特別感を薄める |
| boss戦中にreading BGMへ完全切替する | cueとbossの感情山場を削る。読書中もbossの時間は続いている |
| 再生位置まで保存する | save schemaを重くする割に演出上の価値が小さい。再開はloopの意味状態で十分 |

## 18. 残リスクと未決

- stem素材の作曲品質はIssue #26の本筋であり、MUS-02/03では構造を先に証明する。プロシージャル仮素材で構造が通ってもR-61を完全には解消しない
- duckingの実数値はdocs/19の暫定キーどおり実client PoC待ち
- reading BGMの具体的な開始条件は、語り再生実装が未整備なためMUS-05で再確認する
- 05の響界実装は未着手なので、MUS-06では抑制interfaceと代表検証だけ作り、完全な05連携はChapter 5実装Issueへ残す

## 19. Issue #399受入れ条件への対応

- Chapter 1/2へ同じstem基盤を適用する設計：§5〜§9・§16
- Chapter 2暫定抑制の正式移行案：§11
- 音楽/cue/read BGMの優先順位・停止・再開・restart挙動：§6〜§13。正典書き戻しはdocs/19 §6.1/§6.2/§6.3
- 実装Issue分割：§16
