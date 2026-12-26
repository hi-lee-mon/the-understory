# docs/80 章横断音楽stem・cue・読み上げBGM基盤設計

> **対象**：Issue #399。Chapter 1/2 の既存ボスへ同じ仕組みを適用でき、Chapter 3 以降へも拡張できる音楽基盤を定める。
>
> **関係**：音楽方針の正典は `docs/19_audio_direction.md` §1.1.1/§5/§6。本書はその実装境界と遷移規則を定める設計書であり、章別の楽曲有無・語り形式・幕の正典を変更しない。server/client権威の根拠は `docs/30_adr/0012_music_state_authority.md`。本書はADR-0012を覆さず、payload・scheduler・audience・reading sessionを実装可能な精度へ具体化する。

---

## 1. なぜ必要か

現行実装は `AmbientAudioService` が20tickごとに楽曲を選び、`ClientboundSoundEntityPacket` で単発再生を直接送る。章テーマの間欠再生には足りるが、次のことができない。

1. boss戦で intro→loop→outro を曲の区切りに合わせて繋げない
2. intermissionで自然にフェードアウトし、復帰時にintroを再生せずloopへ戻れない
3. 途中参加・再接続・server restart後に同じ意味状態へ復帰できない
4. 結末blackoutでclientの音が止まった後、再開すべき楽曲と再開しない楽曲を分けられない
5. cue・結末・救出の重要SEに合わせて楽曲だけをduckできない
6. Chapter 2で暫定的に止めている港テーマを正式な `music.boss.02` へ置き換えられない
7. loreの多くがバニラ `WRITTEN_BOOK` や讲台で開かれるため、`OpenBookPayload` だけでは読書sessionを捕捉できない

docs/19 §6.3 はboss曲を intro/loop/outro のstem構造と定めている。したがってこれは音素材追加ではなく、Chapter 3以降の量産にも必要な横断基盤である。

## 2. この基盤がゲームへ与える面白さ

- bossの開始・中断・復帰・完了が、効果音だけでなく音楽の形でも読める
- 死亡や離脱による中断では音楽が一度退き、舞台へ戻ったときにだけ再開する。一方、長時間離れたプレイヤーの探索楽曲まで永続的に奪わない
- 港テーマと座礁船の曲が入れ替わることで、平穏な港と読まれなかった手紙の山の対比が強くなる
- 読み上げBGMが通常探索曲へ配慮しながら乗ることで、書物を開く行為が物語の時間として特別になる
- 無音区画・blackoutで音楽まで確実に消え、復帰で二度鳴りしないことで、「静けさ」自体が演出として信頼できる

## 3. 成果を使う場所

- Chapter 1：月欠狼 boss曲 `music.boss.01`
- Chapter 2：座礁船 boss曲 `music.boss.02`、港テーマ `music.theme.02`、wave cue群
- Chapter 3以降：03の無BGM boss、05の歌姫・響界、06の借用曲に同じ優先順位を適用する
- measurement：server側の意味状態とclient側の実再生を分けて観測する
- Issue #26：将来の音楽生成アプリが出力すべきstem単位・長さ・遷移条件の仕様入力になる

## 4. 正典と実装からの制約

### 4.1 正典からの制約

- 共有層の音はserver権威。マルチで同じ世界状態へ同期する（docs/19 §2.5・ADR-0008）
- 独自音楽は常時再生ではなく、探索中は30〜90秒の無音を挟む間欠型（docs/19 §6.1）
- Chapter 2テーマは環境床と交代する間欠型（docs/19 §4.3）
- boss曲はstem構造。03・05はboss BGMを持たない（docs/19 §6.3）
- cueはSEで、MUSICカテゴリにしない（docs/19 §3.2.1）
- 読み上げBGMは語り形式別のMUSIC領域（docs/19 §6.2）
- 05・響界外では楽曲を含む付随音は発火抑制またはバス即時ミュート。字幕も残さない（docs/19 §1.1.1/§5）
- Chapter 1は正典上「幕間なし」で、月齢ループは連続時間の相変化。Chapter 2のP2→P3は貨物室開放・差出人のない手紙呈示による幕転換。死亡・離脱による中断は作者の置いた幕間ではなく巻き戻し/中断である（docs/48/03 §3.2〜§3.4）
- blackoutはclientの音全体を止める既存実装がある。音楽基盤はこれを無視できない

### 4.2 実装からの制約

- clientの `SoundEngine` は `TickableSoundInstance` を毎tick再評価し、`volume` を再計算して再生チャネルへ反映する。独自tickable楽曲instanceでfade/duckが可能
- `SoundManager.stop()` はinstanceとticking soundを全て止める。blackout後はclient側の現在再生だけを信用できない
- `SoundInstance` は再生位置をseekできない。途中から再開する設計は作らない
- `SoundManager.addListener` はsound engine受理後に反応する。実再生echoとducking開始にはこちらを使い、`PlaySoundEvent` 時点の推測を使わない
- loreの書物は少なくとも4経路で開かれる。手持ちのバニラ `WRITTEN_BOOK`、讲台、MOD独自 `OpenBookPayload`/`OpenInvitationPayload`、Patchouliである。`OpenBookPayload` だけを拡張しても全経路を捕捉できない

## 5. 採用する責務分離

**serverは意味状態、clientは再生ミキシングを持つ。**

| 層 | 持つもの | 持たないもの |
|---|---|---|
| server | 誰が対象か、boss/探索/抑制の意味状態、episode開始、blackout中か、再起動後の正しい状態、reading contextの形式解決 | fade中の音量、client再生位置、sound deviceの状態、読書overlayの最終的な重なり |
| client | stem遷移、crossfade、ducking、reading BGMの個別重なり、blackoutによる即時停止 | boss勝敗、参加者、章進行、無音区画の権威判定、reading形式の正本 |

serverが直接 `playSound` でstemを叩く方式は、fade・途中参加・blackout復帰で破綻するため採用しない。逆にclientがboss状態や書物の正体を推測する方式も、マルチで権威がずれるため採用しない。

## 6. 音楽意味状態モデル

serverがplayerごとに評価するsceneは以下へ揃える。

| scene | 意味 | 例 |
|---|---|---|
| `NONE` | 音楽なし | 現実次元、spectator、楽曲なし状態 |
| `EXPLORATION` | 探索・村・環礁の間欠楽曲 | `music.amb.00`、`music.theme.01/02`、`music.village` |
| `BOSS_COMBAT` | boss戦闘中 | intro付き開始、またはintermission/restartからのloop再開 |
| `BOSS_INTERMISSION` | boss戦の中断・幕間を観測している | loopを退かし、復帰時loopへ戻る準備 |
| `BOSS_OUTRO` | boss完了直後のoutro再生中 | outroが終わるとEXPLORATION等へ戻る |

抑制はsceneとは別の理由値として持つ。

| suppression | 意味 |
|---|---|
| `NONE` | 抑制なし |
| `SILENCE_ZONE` | 05・響界外・無音区画 |
| `UNSCORED_BOSS` | 03/05のようにboss BGMを持たない戦闘 |
| `ENDING_BLACKOUT` | 結末blackout中 |

payload上は抑制中もunderlying sceneを保持する。例えばblackout中のboss戦は `scene=BOSS_COMBAT, suppression=ENDING_BLACKOUT` であり、抑制解除後に同じboss episodeへ戻れる。ただし有限の探索episodeとoutroは抑制開始時点で中断扱いになり、解除後へ持ち越さない。

### 6.1 機械的な中断と演劇上の幕間

`BOSS_INTERMISSION` は音楽意味状態の名前であって、encounter状態をそのまま正典の幕間へ同一視しない。

- **機械的な中断**：死亡・全員離脱・観測者不在で戦闘が止まる状態。Chapter 1の `INTERLUDE`、Chapter 2の `INTERMISSION` が該当する。loopは退かすが、舞台を離れたparticipantへ永続的な無音を課さない
- **演劇上の幕間**：作者が置いた幕転換。Chapter 2のP2→P3が該当する。現行encounterでは `P3_OPEN` としてcombatが続くため `BOSS_INTERMISSION` へ写像しない。loopは止めず、`cue_bridge` とduckingで継ぎ目を作る
- 将来、10秒級の本格的な幕間を持つbossはproviderが明示的に authored intermission として `BOSS_INTERMISSION` を返す。その場合はparticipantがarena外へ出ても探索楽曲へ戻さない

この区別により、Chapter 1の「幕間なし」とChapter 2の幕転換を壊さず、死亡/離脱による待機で探索楽曲が永久に消える事故も防ぐ。

## 7. 通信とデータ配置

### 7.1 payload登録とprivacy

音楽基盤はcore gameplayの一部なので、payloadはoptionalではなくbaselineのversioned registrarへ登録する。未対応peerへの送信分岐は作らない。

| payload | privacy | 用途 |
|---|---|---|
| `MusicCatalogSyncPayload` | SHARED | track定義をlogin時とdatapack sync時へ送る |
| `MusicDirectionSyncPayload` | PERSONAL | player個別のscene・track・episode・suppressionを送る |
| `ReadingMusicContextPayload` | PERSONAL | narrative形式から解決したreading trackを、書物を開いた本人へ送る |

`MusicDirectionSyncPayload` は参加状態と位置を推測できるためPERSONAL、`ReadingMusicContextPayload` は読んでいる内容を推測できるためPERSONALとする。track catalogは全員同一の公開情報なのでSHAREDとする。

### 7.2 track catalog

track定義はserver datapackの `data/<namespace>/music_tracks/*.json` へ置き、既存の `SimpleJsonResourceReloadListener` 系パターンで読む。serverはこれを正本としてtrack選択し、login時と `OnDatapackSyncEvent` でclientへ送る。

server同期を採用する理由は、serverが選ぶtrack ID・長さ・音量とclientの再生解釈がずれるのを防ぐためである。ただし同期するのはmetadataだけであり、OGG素材そのものではない。新しいSoundEvent/OGGは従来どおりclientへ配布されるMOD/resourceに含める必要がある。server datapack差し替えでできるのは、既にclientへ存在するSoundEventを参照する曲構成・長さ・音量の調整までである。

各track fileは1曲1ファイルとし、track IDはresource keyと一致させる。schema例：

```json
{
  "schema_version": 1,
  "family": "boss",
  "volume": 0.34,
  "segments": {
    "intro": {"sound": "understory:music.boss.01.intro", "duration_ticks": 80, "looping": false},
    "loop": {"sound": "understory:music.boss.01.loop", "duration_ticks": 1520, "looping": true},
    "outro": {"sound": "understory:music.boss.01.outro", "duration_ticks": 180, "looping": false}
  }
}
```

`family` は `EXPLORATION/BOSS/READING`、segment keyは `INTRO/LOOP/OUTRO/BODY` の固定enumとする。自由JSONや任意文字列の役割上書きは許さない。BOSSは `LOOP` を必須、EXPLORATIONは有限 `BODY` を必須、READINGは短い `LOOP` を必須とする。bossでintro/outroを欠くことは移行期だけ許す。

初期catalogは実測済みの既存素材尺を使う。

| logical track ID | family | segment | sound event | duration ticks | volume |
|---|---|---|---|---|---|
| `understory:amb00` | EXPLORATION | body | `understory:music.amb.00` | 1280 | 0.22 |
| `understory:theme01` | EXPLORATION | body | `understory:music.theme.01` | 1440 | 0.26 |
| `understory:theme02` | EXPLORATION | body | `understory:music.theme.02` | 1360 | 0.25 |
| `understory:village` | EXPLORATION | body | `understory:music.village` | 1160 | 0.25 |
| `understory:boss01` | BOSS | loop | `understory:music.boss.01` | 1520 | 0.34 |

`understory:boss01` はMUS-01ではintro/outroなしのloop-only移行形とする。MUS-02で同じlogical trackへ正式な `.intro/.loop/.outro` を入れる。base SoundEvent `understory:music.boss.01` はMUS-02でaliasとして残さず、台帳・検証・参照を正式suffixへ揃える。音楽状態はsaveされないため、base ID削除によるworld互換問題は発生しない。

lintは少なくとも次を検査する。SoundEvent登録、sounds.jsonと実ファイル、music category・stream・stereo、必須segment、正のduration、OGG実尺とのずれ、LICENSES-AUDIO.md、measurement sound catalog、boss loop必須、字幕を付けないこと。

### 7.3 catalog reload

catalogにはserver runtime上の `revision` を付ける。reloadごとに増やし、login中clientへ再送する。reloadでepisode serialは進めない。有限episodeは途中で鳴らし直さない原則を壊すためである。

clientの扱いは次のとおりとする。

- 現在再生中の有限episodeは、同じSoundEventがcatalogへ残る限り最後まで鳴らす
- 現在のSoundEventがcatalogから消えた場合はstopし、そのepisodeを終了扱いにする
- boss loopだけはSoundEvent差し替えを同じepisode内でcrossfadeしてよい。loopには絶対的な楽曲位置の意味を持たせないためである
- 次回episode・次回stem遷移から新catalogを使う

### 7.4 `MusicDirectionSyncPayload` wire shape

自由JSONや汎用文字列を載せず、enum・ResourceLocation・整数へ分解する。

| field | 型 | 意味 |
|---|---|---|
| `scene` | enum ordinal | `NONE/EXPLORATION/BOSS_COMBAT/BOSS_INTERMISSION/BOSS_OUTRO` |
| `suppression` | enum ordinal | `NONE/SILENCE_ZONE/UNSCORED_BOSS/ENDING_BLACKOUT` |
| `track_id` | optional ResourceLocation | 現在のlogical track。無音待ち・intermission・無BGM bossではempty |
| `episode_serial` | VarInt | player session内で単調増加するepisode識別子 |
| `entry_mode` | enum ordinal | `START/RESUME`。boss combat以外ではclientが無視する |
| `episode_elapsed_ticks` | VarInt | serverが把握するepisode開始からの経過。有限episodeの遅れ再生を防ぐ |

`transition_ticks` はpayloadへ入れない。crossfadeはADR-0012どおりclientの再生ミキシングなので、scene・entry・suppressionからclientが決める。

`episode_elapsed_ticks` を入れる理由は、SoundInstanceがseekできないためである。clientがまだ同じserialを再生していない場合、有限episodeは `elapsed<=10tick` のときだけ最初から始める。それを過ぎていたら途中から再生できないので開始しない。boss loopとreading loopではこの値を無視してよい。

`episode_serial` はplayer session内でだけ単調増加させればよい。logout/loginやserver restartでclient状態も消えるため、永続化や厳密な再開は不要である。serialそのものはsaveしない。

### 7.5 送信タイミング

- player login時：catalogを先に送り、その後に初回directionを送る
- scene・track・serial・entry・suppressionのどれかが変わったtick：即時送る
- 変化がない場合：playerごとの最後の送信から100tickごとにheartbeatを送る
- boss/抑制の評価は毎tick行う。探索episode schedulerは20tickごとでよい
- heartbeatは新しい発火としてmeasurementへ記録しない

## 8. server側 `MusicDirectionService`

### 8.1 評価順

playerごとに次の順で評価する。

1. Understory次元外またはspectatorなら `scene=NONE`
2. blackout audienceなら `suppression=ENDING_BLACKOUT` を付ける
3. silence zone providerがあれば `SILENCE_ZONE`、無BGM boss audienceなら `UNSCORED_BOSS` を付ける。複数ある場合は blackout > silence zone > unscored boss の順で1つだけ送る
4. boss providerのaudienceを評価する
5. bossがなければexploration eligibilityを評価する

suppressionを付けてもunderlying sceneの評価は止めない。有限episodeの中断処理だけを別途行う。

### 8.2 boss audience

共通条件：

- spectatorは対象外
- Understory次元外に出たplayerは対象外
- participantはcombat/outro中、同じUnderstory次元内ならarena外一時離脱でも対象。死亡中でもspectatorでなければ対象。ソロでは死亡がwipe/巻き戻しへ進むため、主にマルチで他者が戦っている間の継続を意味する
- arena observerはparticipantでなくてもboss音楽を受け取る
- 複数boss同時参加は正式対応しない。異常系ではparticipantとして紐付くbossをobserverより優先し、残りは章ID昇順で決定的に1件だけ選ぶ

Chapter別の初期境界：

| boss | combat/outroのobserver | intermissionのwitness |
|---|---|---|
| 月欠狼 | arena中心から60ブロック以内 | 同じく60ブロック以内 |
| 未読の座礁船 | `UnreadShipEncounterService.insideBossArena` のboss arena region内 | 同じくboss arena region内 |

機械的intermissionでは、participantでもwitness境界の外へ出たら `BOSS_INTERMISSION` の対象から外し、通常の探索状態へ戻す。これは意図的な修正である。participantを次元内どこでも無期限にintermission扱いすると、Chapter 2で一度wipeした後に別探索へ移ったplayerの音楽が、誰かが船へ戻るまで永久に止まる。witness境界内に残るplayerだけが間を観測し、離れたplayerは探索の呼吸へ戻る方が正しい。復帰してcombatへ戻れば、その時点でboss loopが探索曲を即時中断する。

### 8.3 boss episodeとentry

serverはbossごとにruntimeのcombat epochを持つ。epochはbossが非戦闘状態からcombatへ入ったときに始まり、intermissionを挟んでも継続し、完了・巻き戻しで終わる。

entry modeはplayerごとの履歴ではなく、送信時刻だけで決める純粋な時間関数とする。開戦epochの観測開始から2tick以内に送るdirectionだけが `entry=START` で、それ以降の送信はすべて `entry=RESUME` とする。この単純化で次の全ケースが正しく扱える。

- 開戦直後のarena進入者やlogin者も、2tick以内なら実質開戦audienceなので `START` でよい。intro冒頭のずれは知覚できない
- heartbeat再送・途中参加・arena外からの復帰・再接続・restart後再構成は、必ずepoch開始から2tickを過ぎているため自動的に `RESUME` になる。playerごとの「開戦時にいたか」の履歴管理は不要である
- server restart後は、たとえ保存された戦闘開始時刻が直近でも `START` を送らない。runtime baselineはepoch観測開始を「現在時刻」ではなく「過去完了」として初期化する
- intermissionからの復帰では同じcombat epochへ戻るが、payloadのepisode serialは再利用せず、再生episodeの発行ごとに新しく進める

episode serialはplayer session内で厳密に単調増加させ、一度使った値はboss・探索・outroのいずれでも再利用しない。bossではscene遷移とentry modeがclient動作を決めるため、serialへepoch同一性を持たせる必要はない。serialを減少させるとclientが「古いepisode」と誤認しうるため、単調性は厳密に守る。epochの同一性はserver内部でだけ管理し、entry modeの時間判定に使う。logoutでruntimeが消えた場合は新しいserialでよい。client側もworld unloadで状態を破棄するため、二重再生にはならない。

### 8.4 outro runtime

`BOSS_OUTRO` はencounterの `COMPLETED` そのものではなく、音楽用の有限なserver runtime状態である。

- Chapter 1：`RETURNING_LIGHT` への遷移を観測したときoutroを開始する。`COMPLETED` へ進んでもoutro長さまではruntimeを維持する
- Chapter 2：combat active状態またはintermissionから `COMPLETED` への遷移を観測したときoutroを開始する
- serverはbossごとに `outro_started_at/outro_ends_at` をruntimeへ持つ。saveしない
- server起動時に既に `RETURNING_LIGHT` または `COMPLETED` だった場合は、outro途中とみなしても再送しない。baselineを「発生済み」として初期化する
- outro中にblackoutやsilence suppressionが入った場合は有限episodeとして中断し、解除後も再送しない
- outroへ後から入ったplayerは、`episode_elapsed_ticks<=10` のときだけ最初から聞く。それ以降は聞かない
- outroがcatalogへ存在しないMUS-01移行期はruntimeを作らず、完了後は探索状態へ戻る

### 8.5 探索episode scheduler

探索曲は有限な間欠episodeであり、loopしない。episodeはplayerごとに独立しており、他playerと開始・位相を同期しない。バニラ音楽がclient個別の時間感覚で鳴るのと同じく、探索の音楽時間は個人の呼吸である。共有して揃えるのは世界イベントとしてのcue/SEだけであり、探索曲はserverが権威を持つが個別層の音としてplayerごとに評価・送信する。

- 初回はloginまたはserver開始から160〜400tickの乱数後に開始候補へする
- episode候補時点の位置で、村 > 章テーマ > 共通環境曲 の順に選ぶ
- episode開始時に `episode_serial` を進め、開始時刻と終了予定をruntimeへ保持する
- episode終了または中断した時刻から、600〜1800tickの乱数を次の無音期間とする
- 再生中に村・環礁・共通曲の境界を跨いでも即時切替せず、自然終了まで鳴らす
- boss audienceへ入る・blackout対象になる・silence zoneへ入る・次元を出るなどのhard interruptionでは、そのepisodeを終了扱いにする。最初から鳴らし直さない
- 無音待ち中に上位の探索領域へ入った場合だけ、次回開始をその検出から100tick後へ繰り上げる。境目を往復しても100tick未満では始まらず、再生中episodeは切らない
- 次元外からの進入は「無領域から上位領域への進入」とみなし、同じ100tick繰り上げを適用する。往復路は本作の主運搬動線であり、帰還のたびに最長90秒の無音を課すと国の音楽的な顔が立たない。ただしこの繰り上げはepisodeを新たに始めるだけで、中断した有限episodeを復活させるものではない。login直後の初回遅延（160〜400tick）へは適用せず、ワールドの立ち上がりを優先する

初期領域の優先順位は現行を維持する。Chapter 1救出後の村では `understory:village`、港では `understory:theme02`、月の林では `understory:theme01`、それ以外では `understory:amb00` とする。村優先は現行のChapter 1 rescued条件と村中心42ブロック判定をMUS-01では変えない。将来の村発展条件は別Issueで扱う。

boss episodeが終わった後に探索episodeが即座に重なることを避けるため、boss loop/outroが終わった時点では次の探索開始を少なくとも200tick後へ遅らせる。この200tickは正典の30〜90秒を置き換えるものではなく、劇伴の余韻を切らない最小の息継ぎである。

### 8.6 港bedとtheme02の交代

環境床は引き続き `AmbientAudioService` が所有する。`MusicDirectionService` は床を直接操作しない。

`understory:theme02` のepisodeが有効な間、港bedの発火前に `MusicDirectionService` へ問い合わせて床を送らない。theme02が自然終了・boss interrupt・blackout interruptで終わった時点で占有を解除し、次回bed評価で床へ戻す。boss戦中に床そのものを止める必要はない。床は世界音であり、boss音楽と重なってよい。二重化を防ぐ対象はあくまでtheme02と港bedの交代関係だけである。

### 8.7 blackout audience

blackout抑制は `EndingBlackoutPayload` を受けたbinder/witnessと同じaudienceへ限定する。無関係なplayerまで止めない。

抑制窓とaudienceはどちらも既存の永続データから再構成でき、音楽用の新しい保存状態を作らない。

- **抑制窓**：`ChapterProgressData.ChapterRecord.blackoutEndsAt` / `blackoutTicksRemaining`。結末確定時に `now + blackoutTicks` で確定し、毎tick減算・永続化されている。server restart中でも窓の残りは失われない
- **audience**：`PlayerChapterStates.get(player).chapter(chapterId).recordWritten()`。結末確定時にbinder/witnessへだけ `markPersonalRecord` が書かれ、payload送信と同じ条件で記録される。既存の `ChapterEndingService.chapterRecordAudience` と同じ再構成パターンを音楽側でも使う

したがって `scene` 評価時に「いずれかの章で `blackoutTicksRemaining > 0`（または `blackoutEndsAt > now`）かつ、その章で対象playerが `recordWritten`」なら `suppression=ENDING_BLACKOUT` とする。blackout開始後に近づいただけのplayerはpayloadもrecordも受けていないので抑制しない。逆に半径外へ移動しても、payloadを受けたplayerは暗転が終わるまで抑制する。結末確定時にofflineだったplayerはrecordを持たず、loginしても抑制されない。

clientは `EndingBlackoutPayload` を受けた時点でMusicDirectorへ即時停止を通知してよい。ただしこれは遅延を減らすヒントであり、再開権威ではない。clientが独自の暗転終了時刻で再生を再開してはいけない。serverの次回directionで `suppression=NONE` へ戻ったときだけ再構成する。配信モードでclient visualの暗転長が圧縮されても、音楽再開には使わない。

### 8.8 suppressionと有限episode

hard interruptionの扱いを次表へ固定する。

| episode | blackout/silence/unscoredで中断 | boss開始で中断 | logout/次元移動 | suppression解除後 |
|---|---|---|---|---|
| 探索body | 中断して終了 | 中断して終了 | 中断して終了 | 再送しない |
| boss intro | loop episodeの一部として切れる | - | 切れる | introを返さずloop再開 |
| boss loop | 意味状態は継続 | - | 意味状態は継続 | `RESUME`で再構成可 |
| boss outro | 中断して終了 | - | 中断して終了 | 再送しない |
| reading loop | 停止 | bossそのものでは消さない | 停止 | 書物が開いていれば新しいsessionとして始められる |

serverは探索bodyとoutroを suppression/boss開始の時点で終了扱いにし、解除後のdirectionで同じ有限episodeを提示しない。boss loopだけはcombat epochが続く限り再構成対象とする。

## 9. client側 `MusicDirector`

### 9.1 再生模型

clientの `MusicDirector` は同期済みcatalogと最新directionから、非定位・`SoundSource.MUSIC` のtickable sound instanceを作る。instanceはrelativeで、player位置へ依存しない。world unload/logoutでは再生追跡を全て破棄する。

directionの適用は冪等とする。clientは受信した `(scene, track_id, episode_serial, suppression)` の組ごとに `PLAYING / FINISHED / 未到達` を内部記録する。現在再生中の組と同じdirectionがheartbeatで届いても何もしない。heartbeatは同じ組を繰り返し送るため、この冪等性がないと有限episodeが5秒ごとに頭から鳴り直る。

有限episode（探索body・outro）は、clientで自然終了した時点で `FINISHED` とし、同じserialを二度と再生しない。resource reloadやsound device切替で再生が失われた場合は `FINISHED` にせず再構成候補へ戻すが、有限episodeでは次のheartbeat受信時点で `episode_elapsed_ticks` が開始猶予10tickを超えているため、実際には再開しない。これは意図した挙動である——seekできない有限曲を中途から鳴らすくらいなら、次のepisodeを待つ方が聴感上も正典上も正しい。heartbeatによる喪失復帰が実際に機能するのは、長さを持たないboss loopだけである。

同時に前景へ置くprimary musicは1系統までとし、reading overlayだけを別系統で重ねる。crossfade中の旧instanceを含めても、長時間フェードが積み上がらないようフェード時間を短く保つ。

未知trackやcatalog未到着ではepisodeを捨てず、短時間だけ保留する。catalog到着後に `episode_elapsed_ticks` を見て再生可否を判断する。有限episodeで開始猶予10tickを過ぎていれば開始しない。

### 9.2 stem遷移

| direction | client動作 |
|---|---|
| `BOSS_COMBAT + START` | introがあればintroを開始し、終了でloopへ入る。introがなければ即loop |
| `BOSS_COMBAT + RESUME` | introを再生せずloopへ入る |
| `BOSS_INTERMISSION` | 現在のboss loop/introをfade outする。episodeは未完として保持する |
| intermission後の `BOSS_COMBAT + RESUME` | loopを最初から始める。loop位相の再現はしない |
| `BOSS_OUTRO` | loopをfadeしつつoutroを1回鳴らす。終了後は同じserialを再再生しない |
| `EXPLORATION` | `track_id` があれば有限bodyを1回鳴らす。emptyなら無音待ち |
| `NONE` | primary musicを止める |

intro→loopの接続はclient内のtickカウントで行う。serverはstemの切替を個別に送信しない。`duration_ticks` はsound asset実尺へ合わせ、lintで大きなずれを検査する。Minecraftのtick分解能による数十ms級のずれは許容し、楽曲側で拍の頭を急激に欠かないように作る。完璧なsample同期や複数client間のloop位相同期は目標にしない。

### 9.3 crossfade初期値

crossfadeはclient側の固定的な規則表を持つ。初期値は次とし、実client PoCで調整する。

| 遷移 | 扱い |
|---|---|
| 探索episode終了→次の探索episode | 30〜90秒の無音を挟むためcrossfadeしない |
| 探索→boss開始 | 探索を20tickでfade out、boss introは2tickで立ち上げる |
| boss combat→機械的intermission/探索 | loopを30tickでfade out |
| intermission→combat resume | loopを10tickでfade in |
| combat→outro | loopを10tickでfade outしつつ、outroを2tickで立ち上げる |
| blackout | 既存blackout hookと同じく即時停止 |
| silence zone | 正典の即時ミュートに従い即時停止 |
| unscored bossによる探索停止 | 10tickでfade out |
| reading overlay開始/終了 | 20tickでfade in/out |

boss開始の緊張を遅らせないため、introを20〜40tickかけてフェードインしない。外側の探索だけを20tickで退かし、introの頭はほぼ即時に入れる。探索間40tickは、通常経路では直接遷移がないため例外時の上限値とする。

### 9.4 バニラ音楽の抑制

Understory次元内のバニラ音楽は `SelectMusicEvent` で選択自体を止める。現行の `PlaySoundEvent` キャンセルは、バニラ `MusicManager` 内部では再生済み扱いになり、次元移動後の再評価へ影響しうる。MUS-01で選択段階の抑制へ置き換える。次元外ではバニラ音楽を妨げない。

## 10. boss stem遷移とChapter 1/2適用

### 10.1 共通規則

boss曲の実装SoundEventは明示的に分ける。

```
understory:music.boss.01.intro
understory:music.boss.01.loop
understory:music.boss.01.outro
understory:music.boss.02.intro
understory:music.boss.02.loop
understory:music.boss.02.outro
```

docs/19表中の `understory.music.boss.NN` は楽曲familyの論理名であり、実SoundEventはsuffix付きとする。Chapter 4/6も同じ命名へ拡張する。

| bossイベント | server scene | client動作 |
|---|---|---|
| 戦闘開始 | `BOSS_COMBAT` + `START` | introからloopへ |
| phase/幕の進行 | `BOSS_COMBAT`のまま | 曲を切り替えない |
| 機械的intermission | `BOSS_INTERMISSION`（witness内のみ） | loopをfade out |
| 復帰 | `BOSS_COMBAT` + `RESUME` | introを返さずloop |
| 完了 | `BOSS_OUTRO` | outroを1回 |
| 敗北/死亡による巻き戻し | encounterの実状態に従う | outroは鳴らさない |
| restart/途中参加 | encounterの現在状態に従う | 戦闘中ならloop、完了済みならboss曲なし |

phase別に別曲を増やさない。phase差はcue・攻撃SE・視覚・環境床が担う。将来Chapter 4/6で必要になった場合も、まず同じtrack schema内で検討し、本設計のChapter 1/2へは導入しない。

### 10.2 Chapter 1状態対応

| encounter状態 | music scene | 備考 |
|---|---|---|
| `PATROL` | 通常探索 | 接近だけではboss曲なし |
| `PATROL→ENGAGED` | `BOSS_COMBAT + START` | 開戦audienceだけintro |
| `ENGAGED` | `BOSS_COMBAT` | loop |
| `INTERLUDE` | witness内だけ `BOSS_INTERMISSION` | 正典の幕間ではなく機械的中断 |
| `RETURNING_LIGHT` | `BOSS_OUTRO`開始 | 光が還る演出と同時 |
| `COMPLETED` | outro未完なら`BOSS_OUTRO`継続、完了後は通常探索 | encounter状態だけへ追随してoutroを切らない |

### 10.3 Chapter 2状態対応

| encounter状態 | music scene | 備考 |
|---|---|---|
| `IDLE` | 通常探索 | 港テーマ |
| `ENGAGED/P1/P2/P3_OPEN/DELIVERABLE` | `BOSS_COMBAT` | act間で曲を切り替えない |
| `P2→P3_OPEN` | `BOSS_COMBAT`のまま | 演劇上の幕転換だがshort seamなのでloopを切らず、`cue_bridge`+duckingで繋ぐ |
| `INTERMISSION` | witness内だけ `BOSS_INTERMISSION` | 死亡・離脱による機械的中断 |
| `COMPLETED` | `BOSS_OUTRO`開始 | 最後の手紙を届けた完了点 |

MUS-01/MUS-02の間、Chapter 2は正式boss曲を持たない。この期間は `UNSCORED_BOSS` へ偽装せず、`BOSS_COMBAT` で `track_id` をemptyにして港テーマを止める移行形とする。`UNSCORED_BOSS` は03/05のような正典上の無BGM boss専用とする。MUS-03で正式 `music.boss.02` を接続し、この空track移行形を削除する。

### 10.4 intro長とtelegraph

音楽introの開始点は開戦telegraphの開始点へ揃える。共有cueと同じく、観測ずれはおおむね100ms以内を目指す。一方、introの総尺をChapter 2 `ENGAGED_TELEGRAPH_TICKS=30` へ一致させる必要はない。telegraphが終わって戦闘が始まっても、introの残りが曲としてloopへ橋渡ししてよい。作曲時の目安はintro 40〜80tickとし、正確な尺は素材とcatalogで管理する。

## 11. cueの設計

`event.<音色>.cue_open/bridge/pose` は章の音色で奏でる演劇器であり、MUSICへ混ぜない。server発火の共有SEとして、音楽stemとは別に鳴らす。cueは攻撃予備床・視覚一次・個別SEの代替ではなく増幅層なので、cueを足しても既存の多重化条件を削らない。

### 11.1 共通規則

| cue | 共通規則 | 初期適用 |
|---|---|---|
| `cue_open` | 開幕・開戦の「知らせ」。接近やarena滞留では鳴らさず、encounterが開戦状態へ入る1回だけ鳴らす | Chapter 1 `PATROL→ENGAGED`、Chapter 2 `IDLE→ENGAGED` の帆telegraph開始時 |
| `cue_bridge` | 作者の置いた幕/幕転換を繋ぐ「ツナギ」。死亡・離脱による機械的intermissionでは鳴らさない | Chapter 2 `P2→P3_OPEN` の貨物室開放時 |
| `cue_pose` | 重要な見得・止まりを増幅する「ツケ」。通常攻撃すべてへ付けず、高被害・応答要求・局面転換へ限定する | Chapter 2 郵袋投擲telegraph開始時。Chapter 1 満月窓開始時 |

cueのaudienceはその時点のboss music audienceへ合わせ、serverからdirectedに鳴らす。participantsがarena外へ一時離れていても戦闘の共有一拍を聞き逃さないようにするためである。cue自体は SoundSource BLOCKS のSEで、音楽カテゴリへ入れない。定位攻撃SEとは別に残し、cueが非定位に近い聞こえ方でも視覚一次と攻撃SEが方位情報を担う。

### 11.2 Chapter 1のbridge扱い

Chapter 1は正典上「幕間なし」であり、月齢ループは連続時間の相変化である。したがって `event.moon.cue_bridge` を `INTERLUDE` や月齢遷移へ自動付与しない。`INTERLUDE` は死亡/離脱による機械的中断であり、正典の幕間ではない。`world.moon.phase` は従来どおり環境の転相音として残し、cueはその増幅層とする。

MUS-04では `event.moon.cue_open` と `event.moon.cue_pose` を接続する。`event.moon.cue_bridge` は台帳上の語彙として残すが、Chapter 1では使用しない。Chapter 6の借用段や将来の正式な幕間で必要になったときだけ使う。

## 12. 読み上げBGM

### 12.1 sessionの権威と捕捉方式

読み上げBGMはserverの章状態ではなく、個人の読書・語り体験に従うclient-local overlayとする。ただし形式解決はserver側で行う。理由は3つある。

1. lore→形式の正本はserver datapack（`data/understory/understory_content/`）にあり、clientへ同期されていない。clientが手持ちItemStackの `SalvageObjectData.lorePageId` までは読めても、そこからnarrative formへは辿れない
2. itemを介さない開封経路——F11の差出人のない手紙（entity interaction）、予告頁の交付open（混合guidebookの一部分）、招待状の所有者/他人の区別——は、clientが開いた画面やitemだけからは判別できない。少なくともこれらはserverの明示signalが必須である
3. item系と非item系で方式を分けると検証経路が2重になる。server側で全経路を統一検出した方が、payload検証一本で網羅でき、clientは渡されたcontextをmixerへ流すだけで済む

`OpenBookPayload` へ `reading_form` を追加する案は採用しない。理由は3つある。

1. 通常の拾得loreはバニラ `WRITTEN_BOOK` であり、`OpenBookPayload` を通らない
2. 讲台は `LecternMenu`/`LecternScreen` 経路で、`OpenBookPayload` を通らない
3. `OpenBookPayload` は掲示板・名付け台・guidebook fallbackなど非reading用途にも使われ、無差別にmetadataを載せると参照UIまで音楽化しやすい

代わりに `ReadingMusicContextPayload(ResourceLocation track_id)` を使う。serverが書物・開封経路から形式を解決し、対象playerへcontextを送る。clientはcontextを20tickだけ保持し、対応するbook screenが開かれている間だけreading overlayを開始する。book screenがcloseされた時点で、再生中overlayのfade outに加えて未消化の保持contextも破棄する——直後に開かれた無関係な書物へ古いcontextが適用されないようにするためである。serverへstart/stopの永続sessionを作らず、`CloseBookPayload` も音楽用には拡張しない。これはstart/stop protocolではなく、開封metadataをclient-local mixingへ渡すcontext hintである。

### 12.2 server側の検出経路

少なくとも次をMUS-05で接続する。

| 経路 | 検出方法 | 形式解決 |
|---|---|---|
| 手持ちバニラ `WRITTEN_BOOK` | server側 `PlayerInteractEvent.RightClickItem` でstackを見る。clientはbook screen出現を確認するため、他modキャンセルで開かれなかった場合は20tickでcontextが消える | `SalvageObjectData.lorePageId` からlore定義を引く |
| 讲台 | `PlayerContainerEvent.Open` が `LecternMenu` のとき `menu.getBook()` を見る | 同じく `SalvageObjectData` |
| 返信written book | 同じitem/component経路 | `REPLY_LETTER` は `letter` |
| 手記の写し | 同じitem/component経路 | `JOURNAL_COPY` と `placementId` の `journalCopy(chapterId, player)` から原本章を解決し、その章のnarrative formを使う |
| F11差出人のない手紙 | `UnreadShipCargoService.interactSenderlessLetter` の明示open | `chapter02_unread_harbor` の `letter` |
| 招待状 | `InvitationCardItem.use` の明示open。所有者向け本文だけ | `letter`。他人向けの読めない1頁では鳴らさない |
| 予告頁の交付open | `ChapterEndingService` がtarget chapterを知っている場所で明示contextを送る | target chapterのnarrative form |
| 手記・拾得図鑑・掲示板・名付け台・Patchouli guidebook | 接続しない | 混合/参照UIなので単一形式へ決めない |

### 12.3 lore metadata

loreの形式は `LorePageDefinition` に optional の `reading_form` を追加して解決する。値は章の `narrative_form` と同じ `picture_book/letter/play/journal/poem/design_document` とする。未指定時は `content_owner` が章ならその章の `narrative_form` を使う。`content_owner=prologue` では章formへ倒せないため、序章の形式別断片6件には明示値を入れる。

これはcontent codecの additive optional項目である。必須項目追加ではないが、schema境界に触れるためMUS-05ではAGENTS.mdのルールどおり全件回帰を必須とする。本文やページ構造は変えない。

形式とtrackの対応は正典どおりとする。

| reading_form | logical track | sound event | 補足 |
|---|---|---|---|
| `picture_book` | `understory:reading_ehon` | `understory:music.reading.ehon` | 絵本の子守歌 |
| `letter` | `understory:reading_shokan` | `understory:music.reading.shokan` | 書簡の朗読BGM |
| `play` | `understory:reading_gikyoku` | `understory:music.reading.gikyoku` | 演目の囃子 |
| `journal` | `understory:reading_nisshi` | `understory:music.reading.nisshi` | 日誌・坑道の労働歌 |
| `poem` | `understory:reading_aria` | `understory:music.reading.aria` | 歌姫・詩系。無音区画では抑制を優先 |
| `design_document` | `understory:reading_sekkei` | `understory:music.reading.sekkei` | 静けさと紙音中心 |

### 12.4 loopとmixing

reading BGMは書物が開いている間だけ鳴る短いloopとする。finiteにすると長い書物で途中終了し、loop終了のたびに再接続が目立つ。目安は24〜40秒の seamless loopとし、正確な尺は素材とcatalogで管理する。close・次元移動・blackout・無音区画では止める。読書中の頁めくり速度や字幕時間とは同期しない。

`design_document` は無音ファイルにしない。薄い紙擦れ・部屋の静けさ・わずかな共鳴を持つ loop として作り、MUSIC領域へ置く意味を残す。ただし通常の旋律曲より音量と密度を大きく下げる。無音区画中は正典どおりreading BGMも止める。

mixingの初期値は次とする。

- readingが探索episodeへ乗る場合：探索episodeを0.35倍へ下げ、readingを前景化する。探索episode自体は中断せず、時間は進む
- boss combat/outro中：reading overlayを0.45倍へ下げ、boss loop/outroを残す。cueが来たら通常のduckingがさらに両方へ掛かる
- boss intermissionや探索無音待ちではreadingを通常音量で鳴らす
- blackout・無音区画ではduckではなく停止する

## 13. ducking

duckingはclientの音楽バスへ掛ける。serverの発火音量は変えない。

- config `audio.ducking_amount_db`・`audio.ducking_release_ms` をMUS-04で実装する。docs/63の暫定値 -8dB・1500msを初期値とし、実client計測で調整する
- 対象音がclientのsound engineへ受理されたときにduck開始する。パケット到着だけではduckしない
- 対象はclient resource `assets/understory/audio/ducking_rules.json` とする。server catalogへ含めない。duckingは意味状態でなくclient mixingの調整であり、MOD/resourceとしてclientへ配布されるべきものだからである
- ducking対象は幕切れ・結末・救出・boss cue・頁綴じなどの重要音へ限定する。すべてのmob攻撃音へ広げない
- `music.reading.*` を含む音楽全体へ掛けるが、blackout・無音抑制中はduckではなく停止する

初期対象は少なくとも `event.curtain.fall`、`event.rescue.return`、`event.letter.final`、`event.forge.final`、`event.bell.final`、`ui.page.bind`、`event.wave.cue_*`、`event.moon.cue_*` とする。`ui.page.bind` は読書操作でも鳴りうるため、綴じ音の重要性と読書中の過度な変動の両方を実client PoCで確認する。通常の頁めくり・封切り・語り気配SEは対象にしない。

lintはSoundEvent IDの実在、cueがMUSICへ混入していないこと、対象が広すぎないことを検査する。

## 14. measurementと検証

- `se.server_fired` は従来どおりserverが実際に発火した音の記録とし、client-side MusicDirectorがstemを切り替えただけの行へ流用しない。heartbeat・再送も記録しない
- clientは実際にsound engineへ受理された音だけを既存 `SE_FIRED` echoで返す。boss stemのsound IDはcatalogと突合できるため、measurement contractを広げなくても実再生証拠に使える
- server-side verificationではpayloadのscene/track/serial/entry/suppression/elapsedをassertする。intro→loop・復帰・outroの実再生系列はclient実機またはclient echoで確認し、server検証だけで音が鳴った扱いにしない
- server意味状態そのものをmeasurementへ残したくなった場合は `se.server_fired` を汚用せず、別eventの追加をMUS-06で検討する。初回実装ではpayload検証を優先し、measurement contractを広げない
- `VerificationPlayers.CapturingPackets` を拡張し、catalog/direction/reading contextの最終payloadを検査できるようにする
- 実client PoCではstem遷移の成立だけでなく、探索曲＋環境床＋SE、boss loop＋cue＋SE、reading overlay＋探索曲が同時に鳴る場面でミックス全体がクリップしないことを実キャプチャ（LUFS/true peak）で確認する。前景/背景の音量比率はこの計測で調整する（review checklist E23）

少なくとも次の回帰を設ける。

1. 探索：zone選択、境界跨ぎで即時切替しない、30〜90秒の無音、上位領域への100tick繰り上げ
2. 港bed：theme02再生中はbedを発火せず、終了・中断後に床へ戻る
3. Chapter 1：開始START、intermission退避、復帰RESUME、完了outro、restart再構成
4. Chapter 2：combat状態対応、P2→P3で曲を切らない、intermission witness境界、完了outro
5. blackout：audience限定、即時停止、boss loopだけ復帰、有限探索episodeとoutroは復帰しない
6. reading：手持ちwritten book・讲台・F11・返信・招待状・予告頁でcontextが出、guidebook/掲示板/arbitrary written bookでは出ない
7. privacy：catalog=SHARED、direction/reading=PERSONAL
8. measurement：direction送信が `se.server_fired` を汚染しない、client echoは実受理音だけである

## 15. 実装分割

MUS-01は大きいが、探索曲とboss曲を別々の権威へ残したまま移行するとhard interruptionが壊れるため、ここではMUS-01A/01Bへ分けない。分けると片方が旧direct sound packet、もう片方が新MusicDirectorを持ち、boss開始時の探索停止・blackout復帰の責務が重複する。MUS-01を「観測可能な音楽全般の移行」として1回で閉じ、stem素材・cue・readingは後続へ分ける。

| ID | 範囲 | 主な受入れ条件 | 依存 |
|---|---|---|---|
| **MUS-01** | 音楽意味状態・track catalog・direction sync・client MusicDirector・crossfade・既存探索曲とloop-only boss01の移行・blackout最小統合 | 既存の港/月齢/村/環境楽曲がdirect sound packet方式から状態同期方式へ移る。boss01はintro/outroなしloop-onlyで連続再生される。Chapter 2は空track移行で港テーマ抑制を保つ。港bedとtheme02の交代が保たれる。blackout audienceで音楽が止まり、有限探索曲は復帰しない。バニラ音楽は `SelectMusicEvent` で抑制される | なし |
| **MUS-02** | `music.boss.01` stemsと月欠狼接続 | intro/loop/outro素材・SoundEvent・catalogを登録し、START/RESUME/outro/restart/途中参加を検証できる。base `music.boss.01` を残さない | MUS-01 |
| **MUS-03** | `music.boss.02` stemsと座礁船接続・暫定空track削除 | Chapter 2で正式boss曲が鳴り、MUS-02と同じ遷移を検証できる。P2→P3で曲を切らずcue接続準備ができる | MUS-01 |
| **MUS-04** | wave/moon cueとducking config/rule | `cue_open/bridge/pose` が正しい発火点でSEとして鳴り、boss loopへ混ざらない。client sound engine受理時に重要音だけduckする。docs/63 configを実装する | MUS-02/03 |
| **MUS-05** | reading form metadata・reading context検出・reading BGM素材 | 手持ちwritten book・讲台・F11・返信・招待状・予告頁で形式別BGMが始まり、closeで終わる。`reading_form` optional項目をschemaへ追加し、全件回帰を通す。guidebook/掲示板/arbitrary written bookでは鳴らない | MUS-01 |
| **MUS-06** | 無音区画・blackout・multiplayer/performance総合 | silence provider interface、blackout復帰、複数playerの個別状態、heartbeat負荷、client echo/実機計測を統合検証する。05連携はinterfaceと代表検証まで | MUS-01〜05 |

### 15.1 MUS-01実装Issueへ入れる受入条件

MUS-01 Issueには少なくとも次を書く。

1. `data/understory/music_tracks/` のcatalog loader、lint、SHARED syncがlogin/reloadで動く
2. `MusicDirectionSyncPayload` がbaseline登録され、PERSONAL privacyへ登録される
3. serverがboss/抑制を毎tick、探索を20tickごとに評価し、変化即時・heartbeat 100tickで送る
4. client MusicDirectorがfinite explorationとloop-only bossを状態同期で再生し、旧 `ClientboundSoundEntityPacket` 直送の音楽経路を削除する
5. 既存4曲の尺・音量が現行実測値どおりcatalogへ入り、zone跨ぎ・30〜90秒無音・theme02/港bed交代が保たれる
6. Chapter 1 loop-only bossが開戦で始まり、intermissionで退き、復帰/restartでloopへ戻る
7. Chapter 2の暫定抑制が従来どおり効くが、`UNSCORED_BOSS` を名乗らない空track移行として実装される
8. blackout audienceだけが抑制され、boss loop以外の有限episodeを再送しない
9. payloadが `se.server_fired` を汚染しない
10. 通常回帰・再起動回帰・音lintが通る

### 15.2 MUS-02以降の起票メモ

- MUS-02/03では音素材生成・sounds.json・LICENSES-AUDIO・measurement sound catalog・lintを必ず同時更新する
- MUS-04ではcue SoundEventを新規登録し、docs/19のSE表と字幕・measurement catalogを揃える。cue導入で攻撃予備床や視覚一次を削らない
- MUS-05では `LorePageDefinition.reading_form` のcodec追加がschema境界になるため、全件回帰を必須と明記する
- MUS-06では実client performance測定をユーザー手動で行い、自動起動しない

## 16. 却下した案

| 案 | 却下理由 |
|---|---|
| serverが各stemを直接 `playSound` する | crossfade・途中参加・blackout復帰・抑制解除をclient側で制御できず、二重再生/無音固定を起こしやすい |
| clientがboss stateを独自推測する | マルチで参加者・arena・intermissionの権威がずれ、server権威原則に反する |
| `OpenBookPayload` へreading metadataを載せる | バニラwritten bookと讲台を捕捉できず、非readingの書物UIを過剰に音楽化する |
| client screen classからreading formを推測する | `BookViewScreen` は元ItemStack identityを失うため、lore IDやjournal copyを確実に復元できない |
| readingをserver側start/stop sessionにする | close検知はclientが権威であり、blackout/次元移動/画面遷移でserver状態だけが残りやすい。形式解決だけserverへ寄せれば足りる |
| phaseごとに新規曲を作る | 素材数と作曲負荷が大きく、正典がphase差をcue/SE/視覚へ置いていることと不整合 |
| 機械的intermissionのparticipantを次元内全域で無音にする | wipe後に探索へ移ったplayerの音楽が復帰不能に近い形で止まり、正典の幕間でもない待機へ過剰な演劇性を与える |
| 再生位置まで保存する | save schemaを重くする割に演出上の価値が小さい。SoundInstance seekもできない |
| loop位相を複数clientで完全同期する | seekできず、途中参加者を無音にする割に価値が小さい。共有同期が必要な一拍はcue/SEで担ぐ |
| MUS-01を探索とbossへ分割する | boss開始時の探索中断とblackout復帰が2系統へ分かれ、移行期に二重権威を作る |

## 17. 残リスク

- stem素材の作曲品質はIssue #26の本筋であり、MUS-02/03では構造を先に証明する。プロシージャル仮素材で構造が通ってもR-61を完全には解消しない
- duckingの実数値はdocs/19の暫定キーどおり実client PoC待ち
- reading BGMの音質と `design_document` の密度は実clientでの聞き比べが必要。無音に近づけすぎるとMUSIC登録の意味が薄れ、厚くすると設計書の静けさを壊す
- 05の響界実装は未着手なので、MUS-06では抑制interfaceと代表検証だけ作り、完全な05連携はChapter 5実装Issueへ残す
- Chapter 2のP2→P3を音楽的に止めない判断は、実際のstemとcueが入った後に実clientで確認する。loopが開場演出を潰すなら、`cue_bridge`区間だけ追加duckで調整する。曲そのものは切り替えない

## 18. 未決論点20件への決定

| # | 決定 |
|---|---|
| 1 | catalogはserver同期する。ただし同期するのはmetadataで、OGG/SoundEvent本体はclient配布物。server datapackでは既存音参照の構成・長さ・音量を調整できる |
| 2 | directionはscene/suppression/optional track_id/episode_serial/entry_mode/episode_elapsed_ticksへ分解する。transition_ticksはclient権威なので載せない |
| 3 | core機能なのでbaseline登録。optional分岐は作らない |
| 4 | 再生中episodeはzoneを跨いでも自然終了。無音待ちで上位領域へ入った場合だけ100tick後へ繰り上げる |
| 5 | theme02占有は `MusicDirectionService` が持ち、`AmbientAudioService` の港bed発火前に参照する。boss/blackout中断で占有を即時解除する |
| 6 | blackout payloadはclient即時停止のヒント。再開はserver directionだけを権威にする。client visualの圧縮終了時刻を使わない |
| 7 | outroはboss runtimeの `outro_started_at/outro_ends_at` だけを持ち、saveしない。server起動時に既に完了/RETURNING_LIGHTなら再送しない |
| 8 | combat/outroのparticipantは次元内ならarena外・死亡中も対象。spectatorと次元外は除外。機械的intermissionはwitness境界内だけに限定し、外へ出たparticipantは探索へ戻す |
| 9 | 複数boss同時参加はunsupported。異常系はparticipant優先・章ID昇順で決定的に1件だけ選ぶ |
| 10 | `UNSCORED_BOSS` は正典上無BGMのboss audienceへだけ適用する。Chapter 2移行期の空trackには使わない |
| 11 | `OpenBookPayload` は変更しない。`ReadingMusicContextPayload` を使い、serverが形式を解決してcontextだけ送る |
| 12 | reading BGMは24〜40秒目安の短いloop。closeまで鳴らし、finiteにはしない |
| 13 | `design_document` は無音ファイルにせず、薄い紙音と静けさを持つ低密度loopにする |
| 14 | ducking ruleはclient resource `assets/understory/audio/ducking_rules.json` に置く。server catalogへ含めない |
| 15 | boss introは2tickで立ち上げ、遅らせない。探索→bossでは探索だけ20tickで退かす。loop退避30tick、resume 10tickを初期値とする |
| 16 | intro開始点はtelegraph開始へ揃えるが、総尺を30tickへ合わせない。作曲目安は40〜80tick |
| 17 | MUS-02でbase `music.boss.01` を削除し、aliasを残さない |
| 18 | Chapter 1で `cue_bridge` は使わない。`cue_open` は開戦、`cue_pose` は満月窓開始へ使う |
| 19 | reading familyもserver catalogへ入れる。serverが形式からlogical trackを解決してcontextへ載せるため |
| 20 | server検証はpayload意味状態、client実再生は既存 `SE_FIRED` echoと実client PoCで見る。`se.server_fired` をstem transitionへ使わない |

## 19. Issue #399受入れ条件への対応

- Chapter 1/2へ同じstem基盤を適用する設計：§5〜§11・§15
- Chapter 2暫定抑制の正式移行案：§10.3・§15
- 音楽/cue/read BGMの優先順位・停止・再開・restart挙動：§6〜§14
- 実装Issue分割：§15
- x-highで修正した主要点：機械的intermissionのaudience限定、reading context専用payload、elapsed-based finite episode guard、crossfadeのclient固定値、catalog reloadでserialを進めないこと
