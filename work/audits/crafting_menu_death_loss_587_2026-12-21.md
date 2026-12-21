# 監査: 作業台UI入力品の死亡時消失観測 (Issue #587)

## 熟考3問への回答

1. **なぜやらないといけないか**——#544で修正済みのはずの「作業台入力品の喪失計算すり抜け」が実機で再観測された。死亡喪失の回収可能性は正典の核であり、品が無になるなら最重クラスのbug
2. **どんな面白さか**——死亡の痛みと「取り返せる」救済の緊張。消えるなら痛みだけが残り意味が崩れる
3. **どこで使われるか**——`DeathRespawnService`/`DeathLossCalculator`とVS-04系検証。全プレイヤーの死亡体験

## 結論: bugなし——遺留物は正しく配置されていた（確認位置ずれのartifact）

### 検証の流れ

1. **コード監査**: `LivingDeathEvent`は`ServerPlayer.die`の先頭で発火し、menu closeより必ず先。抽出順序・喪失計算・遺留物配置・custody復元の全経路に欠落なし。custom menu（SalvageForgeMenu/NamingStandMenu）は`ItemCombinerMenu`継承で抽出対象に含まれる
2. **fixture再現（VS-04追加）**: 観測と同じ構成（vanilla CraftingMenu入力1＋cursor3、全て未登録salvage）で`verifyVanillaCraftingMenuDeathLoss`を追加——pass=22 fail=0で正しく動作（遺留物1個・保持3個）
3. **実機の精密再現（4試行）**: 同一構成3回＋変種（入力4のみ）1回、すべて死亡座標そのものの遺留物へ正確に1個配置。item entityの散逸なし
4. **前回worldのNBT検証（決定的証拠）**: 前回「消失」と判断された品は、確認した`(200,100,203)`ではなく**隣接する`(199,100,203)`と`(201,100,203)`の遺留物へ1個ずつ正しく入っていた**。前回は死亡座標と遺留物配置位置のずれ（placement fallback）を確認せず空と判断したartifact

### 残余の観察（bugではないが挙動として記録）

- 遺留物の配置は死亡座標が`canBeReplaced`でない場合に近傍検索でずれる。ずれた場合でも回収可能だが、プレイヤーが「どこに置かれたか」を見失う可能性はある——視認性/導線の問題としては改善メモの対象候補（緊急度低）

## 再発防止

- VS-04に`verifyVanillaCraftingMenuDeathLoss`を追加し、vanilla CraftingMenu入力経路の喪失計算・遺留物配置・保持復元を固定（これまではcustom menu経路のみカバーしていた）
- 検証時の教訓: 「遺留物が空」は確認位置のずれを先に疑う——配置は近傍検索でずれ得る。testing agentの手順へ反映済み

## PR Review対応記録

（なし——1回で指摘なしの場合はこの記述のまま）

## 残リスク

なし。死亡喪失の全経路（inventory/cursor/2x2/作業台menu/custom menu）がfixtureで固定された
