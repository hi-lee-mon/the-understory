#!/usr/bin/env bash
# schema変更の全件回帰証跡を読む本文を解決するlocal検証用実装。
# pull_requestではPR本文、pushではmerge元PR本文をGitHub APIから引き、
# 取れないdirect pushではHEAD commit messageをfallbackにする。
# CIではGH_TOKENをcheckout済みPRコードへ渡さないため、同じロジックをworkflowへinlineしている。
set -euo pipefail

extract_pr_number() {
  local subject="$1"
  if [[ "$subject" =~ \(#([0-9]+)\)[[:space:]]*$ ]]; then
    printf '%s\n' "${BASH_REMATCH[1]}"
  elif [[ "$subject" =~ ^Merge\ pull\ request\ #([0-9]+)([[:space:]]|$) ]]; then
    printf '%s\n' "${BASH_REMATCH[1]}"
  fi
}

resolve_body() {
  local event_name="${UNDERSTORY_EVENT_NAME:-pull_request}"
  local pr_body="${UNDERSTORY_PR_BODY:-}"
  if [ "$event_name" != "push" ]; then
    printf '%s' "$pr_body"
    return 0
  fi

  local subject="${UNDERSTORY_SUBJECT:-}"
  local commit_body="${UNDERSTORY_COMMIT_BODY:-}"
  local commit_sha="${UNDERSTORY_COMMIT_SHA:-}"
  local resolved=""
  if [ -n "$commit_sha" ] && [ -n "${GH_TOKEN:-}" ] && [ -n "${UNDERSTORY_REPOSITORY:-}" ] && command -v gh >/dev/null 2>&1; then
    if associated="$(gh api "repos/${UNDERSTORY_REPOSITORY}/commits/${commit_sha}/pulls" --jq '.[0].body // empty' 2>/dev/null)" && [ -n "$associated" ]; then
      resolved="$associated"
    fi
  fi

  local pr_number=""
  if [ -z "$resolved" ]; then
    pr_number="$(extract_pr_number "$subject")"
    if [ -n "$pr_number" ] && [ -n "${GH_TOKEN:-}" ] && [ -n "${UNDERSTORY_REPOSITORY:-}" ] && command -v gh >/dev/null 2>&1; then
      if by_number="$(gh api "repos/${UNDERSTORY_REPOSITORY}/pulls/${pr_number}" --jq .body 2>/dev/null)"; then
        resolved="$by_number"
      else
        echo "schema regression body resolver warning: PR #${pr_number} の本文取得に失敗したためcommit messageへfallbackします" >&2
      fi
    fi
  fi

  if [ -n "$resolved" ]; then
    printf '%s' "$resolved"
  else
    printf '%s' "$commit_body"
  fi
}

selftest() {
  local failures=0
  local tmpdir
  tmpdir="$(mktemp -d)"
  trap 'rm -rf "$tmpdir"' RETURN

  mkdir -p "$tmpdir/bin"
  cat > "$tmpdir/bin/gh" <<'EOF'
#!/usr/bin/env bash
if [ "${MOCK_GH_FAIL:-}" = "1" ]; then
  exit 1
fi
if [ "${1:-}" = "api" ]; then
  case "${2:-}" in
    */commits/sha-associated/pulls)
      printf '全件回帰実施: associated fixture\n'
      exit 0
      ;;
    */commits/sha-no-pr/pulls)
      exit 0
      ;;
    */pulls/123)
      printf '全件回帰実施: number fixture\n'
      exit 0
      ;;
  esac
fi
exit 1
EOF
  chmod +x "$tmpdir/bin/gh"

  local got
  got="$(extract_pr_number '変更タイトル (#123)')"
  if [ "$got" != "123" ]; then
    echo "selftest failed: squash merge subject (#123) was not extracted: '$got'" >&2
    failures=$((failures + 1))
  fi
  got="$(extract_pr_number 'Merge pull request #456 from owner/branch')"
  if [ "$got" != "456" ]; then
    echo "selftest failed: merge commit subject #456 was not extracted: '$got'" >&2
    failures=$((failures + 1))
  fi
  got="$(extract_pr_number '参考 (#111) を含む変更 (#123)')"
  if [ "$got" != "123" ]; then
    echo "selftest failed: trailing squash PR number did not win over title reference: '$got'" >&2
    failures=$((failures + 1))
  fi
  got="$(extract_pr_number '件名だけでPR番号を末尾へ持たない (#123) extra')"
  if [ -n "$got" ]; then
    echo "selftest failed: non-trailing parenthesized number was treated as squash PR number: '$got'" >&2
    failures=$((failures + 1))
  fi
  got="$(extract_pr_number 'direct push without pr')"
  if [ -n "$got" ]; then
    echo "selftest failed: direct push subject unexpectedly produced PR number: '$got'" >&2
    failures=$((failures + 1))
  fi

  got="$(UNDERSTORY_EVENT_NAME=pull_request UNDERSTORY_PR_BODY=$'line1\n全件回帰実施' resolve_body)"
  if [ "$got" != $'line1\n全件回帰実施' ]; then
    echo "selftest failed: pull_request body was not preserved" >&2
    failures=$((failures + 1))
  fi

  got="$(UNDERSTORY_EVENT_NAME=push \
    UNDERSTORY_REPOSITORY=owner/repo \
    UNDERSTORY_COMMIT_SHA=sha-associated \
    UNDERSTORY_SUBJECT='direct-looking subject' \
    UNDERSTORY_COMMIT_BODY='fallback must not win' \
    GH_TOKEN=fixture \
    PATH="$tmpdir/bin:$PATH" \
    resolve_body)"
  if [ "$got" != '全件回帰実施: associated fixture' ]; then
    echo "selftest failed: push did not resolve commit-associated PR body: '$got'" >&2
    failures=$((failures + 1))
  fi

  got="$(UNDERSTORY_EVENT_NAME=push \
    UNDERSTORY_REPOSITORY=owner/repo \
    UNDERSTORY_COMMIT_SHA=sha-no-pr \
    UNDERSTORY_SUBJECT='変更タイトル (#123)' \
    UNDERSTORY_COMMIT_BODY='fallback must not win' \
    GH_TOKEN=fixture \
    PATH="$tmpdir/bin:$PATH" \
    resolve_body)"
  if [ "$got" != '全件回帰実施: number fixture' ]; then
    echo "selftest failed: push did not resolve PR body by subject number: '$got'" >&2
    failures=$((failures + 1))
  fi

  got="$(UNDERSTORY_EVENT_NAME=push \
    UNDERSTORY_REPOSITORY=owner/repo \
    UNDERSTORY_COMMIT_SHA=sha-no-pr \
    UNDERSTORY_SUBJECT='変更タイトル (#123)' \
    UNDERSTORY_COMMIT_BODY=$'fallback\n全件回帰実施' \
    GH_TOKEN=fixture \
    MOCK_GH_FAIL=1 \
    PATH="$tmpdir/bin:$PATH" \
    resolve_body 2>/dev/null)"
  if [ "$got" != $'fallback\n全件回帰実施' ]; then
    echo "selftest failed: PR lookup failure did not fall back to commit body: '$got'" >&2
    failures=$((failures + 1))
  fi

  got="$(UNDERSTORY_EVENT_NAME=push \
    UNDERSTORY_REPOSITORY=owner/repo \
    UNDERSTORY_SUBJECT='direct push without pr' \
    UNDERSTORY_COMMIT_BODY=$'direct\n全件回帰実施' \
    GH_TOKEN=fixture \
    PATH="$tmpdir/bin:$PATH" \
    resolve_body)"
  if [ "$got" != $'direct\n全件回帰実施' ]; then
    echo "selftest failed: direct push did not fall back to commit body: '$got'" >&2
    failures=$((failures + 1))
  fi

  if [ "$failures" -ne 0 ]; then
    return 1
  fi
  echo "schema regression body resolver selftest passed: commit-associated lookup, PR-number extraction/fallback, pull_request passthrough, and direct-push fallback are verified"
}

if [ "${1:-}" = "selftest" ]; then
  selftest
else
  resolve_body
fi
