# measurement配布境界の棚卸し（2026-12-19）

対象：HG-0112の残件「measurementクラスを公開runtimeから分離するか、公開同梱する正式判断を行う」。Issue #413ではverify分離だけを行い、measurement物理分離は非目標だった。

## 現状の事実

- build済み公開jar `understory-1.21.1-0.2.0.jar` には `com/understory/measurement/` が29 entryある。
- measurement関連だがpackage外にあるclassは11 entryある。`PlayerMeasurementState`、`MeasurementClientState`、4種類のmeasurement payloadとinner classである。
- production側から `com.understory.measurement` への直接参照は32ファイルある。
- 直接呼び出しは少なくとも95箇所ある。内訳は `MeasurementGameplayService` の41メソッド76呼び出し、`MeasurementService.of(...)` 経由の4メソッド19呼び出し。
- 参照は転移、死亡、拾得、没腐、boss、結末、手紙、村、外国生成、音、UI、羅針盤などgameplay本体へ広く入っている。
- `PlayerMeasurementState` は保存attachmentでもあり、classを取り除くと旧save/保存schema互換の問題へ踏み込む。
- measurement payloadはnetwork version `2` のoptional登録。client echoとserver制御に使う。
- 現行の有効化条件は `config.enabled`・`-Dunderstory.measurement.playtest=true`・build marker `playtest=true` の3条件AND。公開buildはmarker falseで、property/configだけでは有効化できない。
- `MeasurementCommands` は登録event自体は常時登録されるが、実行時の `shouldRegister()` がgate active時だけcommandを追加する。
- measurement listener、reload listener、client listener、measurement payload登録は、現行では公開buildでもclassがあれば登録経路へ入る。実際の収集はgate inactiveで止まる。
- 隣接する開発計測として `ClientPerfSampler` がある。こちらはnetwork measurementではなくローカルCSV計測で、`!FMLEnvironment.production` または `understory.debugCommands=true` で動く。公開jarではdebug propertyを無効化する方向とずれる可能性があるが、HG-0111の手動client計測へ使う経路なので、今回のmeasurement配布判断とは分けて扱う。

## なぜ必要か

公開jarへ行動計測の実装が残ると、次の不安が残る。

- 配布物へ開発・観測用コードが混ざり、E6の「開発用機能を製品環境へ残さない」に見た目上反する。
- optional payloadやclient echoの経路が公開buildにも存在し、将来の変更で事故ったときの露出面が広い。
- プレイヤーの行動データを扱う仕組みなので、単なるdebug commandより説明責任が重い。

一方で、現行の計測は公開build marker falseで止まる。privacyの主敵は「悪意あるサーバー運営者」ではなく「公開buildで意図せず計測が有効化される事故」である。悪意ある運営者はMODを改造できるため、class除去だけでは完全には防げない。

## ゲームへ与える意味

このIssue自体は面白さを増やさない。ただし、L2/L3の観測で得る「迷い・気づき・転移・boss・結末」のデータ基盤を、公開物へ不用意に晒さないまま維持できる。観測を安全に続けられることが、後続章の面白さを裏から支える。

## どこで使われるか

- HG-0112：公開パッケージ判断の残件。
- docs/76：公開時のsecurity運用。
- HG-0107：measurement仕様と三段gateの正本。
- 将来のL2/L3：playtest buildでだけ計測を有効化する運用。

## 物理除去の見積もり

完全な物理除去を `com/understory/measurement/` 0件と定義すると、次のいずれかが必要になる。

1. production gameplay側へ95箇所のclass存在guardを入れる。変更は機械的だが、gameplay本体へ雑な条件分岐が広がり、将来のhook追加でguard漏れを起こしやすい。
2. production側bridge/facadeを新設し、95箇所の呼び出しを移す。bridgeは約45メソッドの表面を持ち、measurement実装側と二重のAPI管理になる。
3. measurement packageへpublic shellを残し、内部実装だけ分離する。実装の大部分は外せるが、`MeasurementService` などのclass名は残るため「measurement class 0件」ではない。

加えて `MeasurementClientState`、4種類のmeasurement payload、network登録、`PlayerMeasurementState` の保存互換を扱う必要がある。verify分離より1段大きく、単純なjar excludeではない。

## 推奨判断

推奨は、**公開jarへのmeasurement同梱を現行アルファ期の正式判断として受け入れつつ、公開buildでは計測経路を登録しない hardened inclusion** とする。

理由：

- 完全な物理除去はgameplay本体の広い変更になり、第2章以降の実装リスクを増やす。
- privacy上の主敵である誤有効化は既に3条件ANDで止まっている。
- network/listener/client/reload経路をplaytest buildだけへ限定すれば、公開buildの露出面はclass presenceより小さくできる。
- `PlayerMeasurementState` は保存互換に関わるため、物理除去は単純な配布整理では済まない。

正式判断の文章は「公開jarにはmeasurement実装classが残るが、公開buildでは収集・出力・client echo・measurement payload登録を行わない。playtest buildだけで有効化する。物理分離は将来、保存migrationとhook抽象化を別Issueで扱う」という形がよい。

## 推奨実装slice

1. `MeasurementRuntime` のような製品側helperを作り、build marker `playtest=true` をmeasurement classへ依存せず判定できるようにする。
2. measurement listener、command listener、reload listener、client listener、measurement payload登録をplaytest buildだけへ限定する。
3. 公開buildではmeasurement payloadがnetwork optional versionへ登録されないことをsource lintで固定する。
4. `check_measurement_release_gate.py` を拡張し、三段gateに加えて「公開buildでmeasurement登録経路がguardされている」ことをstatic検査する。
5. docs/76とHG-0112へ同梱正式判断と残存物理分離条件を書く。
6. measurement VSは `-PunderstoryPlaytest=true` で実行しているため、playtest buildでは従来どおり登録・収集できることをVS-39/VS-40系で確認する。

## 非目標にすべきもの

- 95箇所のgameplay hook抽象化。
- `PlayerMeasurementState` の保存migration。
- measurement payload protocolの再設計。
- public向けprivacy告知文や同意UI。
- Modrinth/CurseForge公開操作。

## 残る問い

- hardened inclusionだけで十分か、将来の公開アルファまでに完全物理除去を必須にするか。
- `MeasurementClientState` とmeasurement payloadもplaytest buildだけ登録する場合、public clientがplaytest serverへ混ざったときの挙動をどこまで保証するか。
- 物理除去をやる場合、保存schema互換を保ったまま `PlayerMeasurementState` をどう扱うか。

現時点の推奨は、完全物理除去を公開アルファの必須条件にしない。公開アルファ前のG-3判定で、hardened inclusionの運用証跡と残存リスクをユーザーへ示して再確認する。
