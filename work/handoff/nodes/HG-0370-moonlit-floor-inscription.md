---
{
  "id": "HG-0370",
  "title": "小島の祠の床刻印",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "祠の床刻印だけを立て看板から床面へ寝かせた永続TextDisplay系entityへ移し、旧生成看板は台帳位置だけ移行除去する",
  "priority": 2,
  "issues": [505],
  "prs": [506],
  "refs": [
    "mod/src/main/java/com/understory/salvage/FloorInscriptionEntity.java",
    "mod/src/main/java/com/understory/salvage/ContentPlacementService.java",
    "mod/src/main/java/com/understory/verify/Vs32MoonlitIsletVerification.java",
    "work/audits/floor_inscription_505_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0205"
    },
    {
      "rel": "references",
      "target": "HG-0369"
    }
  ]
}
---

# 小島の祠の床刻印

## 現在有効な前提

- `moonlit_hidden_lore` だけ `subject=floor_inscription` を持ち、立て看板ではなく床面へ寝かせた永続TextDisplay系entityとして出る。
- 通常の `environment_text` は従来どおり立て看板。床刻印は例外的な表示形態で、案内・落書きへ広げない。
- 正典本文・配置ID・content owner・save schema・content registry意味は変えない。
- 旧版が生成した看板は配置台帳のmaterialized位置にある同文看板だけを外し、近くの同文プレイヤー設置物は残す。

## 残リスク

- 文字はblockへ彫り込んだものではなく、床面から0.035block浮いた床置き表示である。実clientでの読みやすさと向きは公開前プレイテストで確認する。

## 次の行動

- 完了済み。参照のみ。旧表現を移行除去するときはD261を確認し、近傍や同文だけでなく生成由来の証拠へ限定する。

## 要点

祠の床刻印は、プレイヤーが祠へ入って足元を見たときに「場所そのものへ刻まれた文」として読ませる。TextDisplay系entityは接触hitboxを持たせず、本文・向き・transformationはvanillaの同期済み表示dataへ寄せる。clientはcustom fieldを読まない。

## 完了条件

- 床刻印が1体だけ実在し、正典本文・床面高さ・寝かせた向き・NBT復元を保つ
- 通常の環境文字が立て看板のまま残る
- 旧生成看板だけが移行除去され、同文のプレイヤー設置物が残る
- 既存entity再利用でUUIDを保ち、canonical本文・向きへ再構成される
- VS-32/16/28/35/38とfast/standard gateがPASSする
- PR/CI/merge/Issue #505 close/risk受入が完了する

## 完了証跡

- VS-32 `pass=50 fail=0`（`/tmp/vs32_floor_final.log`）。
- VS-16 `pass=36 fail=0`、VS-28 `pass=69 fail=0`、VS-35 `pass=95 fail=0`、VS-38 `pass=39 fail=0`（`/tmp/vs_floor_relevant_final.log`）。
- review checklist sync/selftest、review_context selftest PASS。
- fast/standard gateの最終証跡はPR本文へ記録する。
- 詳細レビューは `work/audits/floor_inscription_505_2026-12-20.md`。
