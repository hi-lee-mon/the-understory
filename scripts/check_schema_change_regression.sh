#!/usr/bin/env bash
# codec/schema必須項目を変えるPRでは全件回帰を必須化する（2026-12-15改善）。
# 背景：HG-0108aでcontent_ownerを必須化した際、選択的回帰ではVS-38の合成JSON不整合が4Issue潜伏した。
# schema形状を変えるdiffを含むPRは、PR本文へ `全件回帰実施` の証跡記載を要求する。
# local実行でdiff baseがないときはskip（CIではUNDERSTORY_DIFF_BASEが入る）。
set -euo pipefail
cd "$(dirname "$0")/.."

base="${UNDERSTORY_DIFF_BASE:-}"
if [ -z "$base" ]; then
  echo "schema change regression check skipped: UNDERSTORY_DIFF_BASEなし（local fast gate）"
  exit 0
fi

watched_regex='^(mod/src/main/java/com/understory/content/ContentDefinitions\.java|mod/src/main/java/com/understory/content/UnderstoryContentManager\.java|scripts/check_content_definitions\.py|work/schema/|work/measurement/event_contract\.json|mod/src/main/java/com/understory/chapter/ChapterProgressData\.java|mod/src/main/java/com/understory/attachment/)'

changed="$(git diff --name-only "${base}..HEAD" | grep -E "$watched_regex" || true)"
if [ -z "$changed" ]; then
  echo "schema change regression check passed: codec/schema形状ファイルの変更なし"
  exit 0
fi

body="${UNDERSTORY_PR_BODY:-}"
if grep -q '全件回帰実施' <<<"$body"; then
  echo "schema change regression check passed: 全件回帰実施の証跡あり"
  exit 0
fi

echo "codec/schema形状を変えるdiffがあります:" >&2
printf '  %s\n' $changed >&2
echo "選択的回帰ではsuite間の潜伏不整合を取りこぼします（HG-0108a→VS-38の4Issue潜伏事故）。" >&2
echo "全件の通常回帰と再起動回帰を実施し、PR本文へ \`全件回帰実施\` と結果を記載してください。" >&2
exit 1
