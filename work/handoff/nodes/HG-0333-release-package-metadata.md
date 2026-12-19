---
{
  "id": "HG-0333",
  "title": "公開jar metadata・命名・権利表記",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "公開jarの版数・命名・mods metadata・LICENSE/第三者表記を正典へ揃え、build済みjar検査をfast/standard gateへ接続する",
  "priority": 5,
  "issues": [411],
  "prs": [412],
  "refs": [
    "LICENSE",
    "THIRD_PARTY_NOTICES.md",
    "LICENSES-AUDIO.md",
    "mod/gradle.properties",
    "mod/build.gradle",
    "mod/src/main/templates/META-INF/neoforge.mods.toml",
    "scripts/check_release_package.py",
    "scripts/run-verification-gate.sh",
    "docs/43_release_plan.md",
    "docs/76_security_supply_chain.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0332"
    }
  ]
}
---

# 公開jar metadata・命名・権利表記

## 現在有効な前提

- `mod_version=0.2.0`。alpha/beta期の版数は docs/43 §3.6 の `{major}.{minor}.{build}` 系に従う。
- build jar名は `understory-1.21.1-0.2.0.jar`。命名規則は `understory-{mc_version}-{mod_version}.jar`。
- mods.tomlのdescriptionはspike説明を持たず、現在のThe Understoryを説明する。
- root `LICENSE` はMIT本体とhi-lee-mon著作権表示を持ち、`THIRD_PARTY_NOTICES.md` / `LICENSES-AUDIO.md` への参照を含む。
- `THIRD_PARTY_NOTICES.md` はRounded M+フォントとjarJar同梱GeckoLibを区別して記録する。GeckoLib版は `gradle.properties` の `geckolib_version` と一致させる。
- fast gateは `scripts/check_release_package.py check/selftest` を実行し、standard gateはbuild後に `verify-built-jar` で実jarを開く。
- built jar検査はjar名、mods.toml、build metadata、root権利ファイル、font OFL、jarJar同梱GeckoLib license、repo正本とのbyte一致、複数jar/古い命名を見る。

## 残リスク

- `com.understory.verify` / measurementクラスは公開jarへ残ったまま。Issue #411の非目標であり、dev-only分離はHG-0112の後続Issueで行う。
- 署名、GitHub Release/Modrinth/CurseForge公開手順、private vulnerability reporting、GitHub Advanced Security設定は未完了。
- Dependabot PR #208/#209の採否は本Issueで判断していない。
- 公開jar検査はmetadata/rightsの整合を見るが、EULA上の再配布物分類やpublicページ文言まで網羅するものではない。

## 次の行動

- 完了済み。HG-0112の次実装Issueとして、dev-only verification/measurement分離を優先する。公開操作そのものはユーザー判断が必要なPhase 5側へ残す。
- GeckoLib版を上げるときは `gradle.properties`・`THIRD_PARTY_NOTICES.md`・実jarの3点一致をlintで確認する。font/audio台帳を更新したときはbuild済みjarへ正本どおり入ることを `verify-built-jar` で確認する。

## 要点

Issue #411では、HG-0112の最初の小さい slice として、公開jarのmetadata・命名・権利表記を正典へ揃えた。対象をdev-only分離より先へ選んだ理由は、public配布物の外側から見えるbasicな不整合を小さく閉じられ、後続の配布workflowや署名でも同じlintを再利用できるためである。

`LICENSE` にはMIT本文だけでなく、第三者成果物の帰属を `THIRD_PARTY_NOTICES.md` / `LICENSES-AUDIO.md` へ辿る参照を入れた。これはdocs/43 §4.4の「LICENSE側は権利台帳を参照する」条件を満たすためである。第三者表記では、Rounded M+ fontとGeckoLibを混ぜず、対象path・著作権表示・license本文の場所を個別に書く。

レビューでは、GeckoLib版の三重管理、jar内rights fileのstale copy、selftestがwrong reasonでfailしても通ること、LICENSEの台帳参照漏れを修正した。selftestはvalid fixtureと、static/jar命名/license/license-reference/spike/GeckoLib/version/byte-diff/multi-jar悪例が期待理由でfailすることを確認する。

## 完了証跡

- `python3 scripts/check_release_package.py check` PASS
- `python3 scripts/check_release_package.py selftest` PASS
- `python3 scripts/check_release_package.py verify-built-jar` PASS（`understory-1.21.1-0.2.0.jar`）
- fast gate PASS
- standard gate PASS（asset再生成一致・Gradle build・公開package artifact・公開build gate・production startup smoke・startup smoke `vs15/vs02/vs03/vs04/vs05`・VS-37再起動・OSV audit）
- 全件通常/再起動回帰は未実施。runtime game logic・保存schema・content registryを変更しないため。
