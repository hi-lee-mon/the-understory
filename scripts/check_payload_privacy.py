#!/usr/bin/env python3
"""payloadのプライバシー区分lint（監査問題14・HG-0110c）。

1. UnderstoryNetwork.javaのplayToClient登録がすべてPayloadPrivacyRegistryへ宣言されているか
2. personal区分payloadをbroadcast（sendToAllPlayers等）で送るコードがないか
3. registryのpayloadクラスが実在するか

使い方:
  python3 scripts/check_payload_privacy.py check      — 検査（CI/fast gate用）
  python3 scripts/check_payload_privacy.py selftest   — 検査器自身の正常性確認
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA_ROOT = ROOT / "mod" / "src" / "main" / "java" / "com" / "understory"
NETWORK = JAVA_ROOT / "network" / "UnderstoryNetwork.java"
REGISTRY = JAVA_ROOT / "privacy" / "PayloadPrivacyRegistry.java"

REGISTER_RE = re.compile(r"playToClient\(\s*(\w+)\.TYPE")
REGISTRY_ROW_RE = re.compile(r'new Row\("(\w+)",\s*PrivacyClass\.(\w+)')
BROADCAST_RE = re.compile(r"sendToAllPlayers|sendToAll\(")


def registered_payloads():
    """UnderstoryNetwork.javaでplayToClient登録されたpayloadクラス名。"""
    return set(REGISTER_RE.findall(NETWORK.read_text(encoding="utf-8")))


def registry_rows():
    """PayloadPrivacyRegistry.javaの行（payload名→区分）。"""
    rows = {}
    for name, klass in REGISTRY_ROW_RE.findall(REGISTRY.read_text(encoding="utf-8")):
        rows[name] = klass
    return rows


def broadcast_usages():
    """broadcast送信している箇所とpayload名の候補。"""
    hits = []
    for path in sorted(JAVA_ROOT.rglob("*.java")):
        if "verify" in path.parts:
            continue
        text = path.read_text(encoding="utf-8")
        for match in BROADCAST_RE.finditer(text):
            line_start = text.rfind("\n", 0, match.start()) + 1
            line = text[line_start:text.find("\n", match.start())]
            payload = re.search(r"(\w+Payload)", line)
            hits.append((path.relative_to(ROOT).as_posix(), payload.group(1) if payload else "?", line.strip()))
    return hits


def check():
    failures = []
    registered = registered_payloads()
    rows = registry_rows()

    for payload in sorted(registered):
        if payload not in rows:
            failures.append(f"playToClient登録のpayloadが未宣言: {payload}——PayloadPrivacyRegistryへ行を追加すること")

    for payload in sorted(rows):
        if payload not in registered:
            failures.append(f"registryのpayloadがplayToClient登録にない: {payload}——行を修正するか削除すること")

    for path, payload, line in broadcast_usages():
        if payload in rows and rows[payload] == "PERSONAL":
            failures.append(f"personal区分payloadのbroadcast: {payload}（{path}）——{line}")
        elif payload not in rows:
            failures.append(f"未宣言payloadのbroadcast: {payload}（{path}）——registryへ宣言すること")

    if failures:
        print(f"payload privacy lint FAIL: {len(failures)}件")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print(f"payload privacy lint PASS: playToClient {len(registered)}件すべて宣言済み・personal broadcastなし")
    return 0


def selftest():
    registered = registered_payloads()
    rows = registry_rows()
    problems = []
    if "OpenInvitationPayload" not in registered:
        problems.append("UnderstoryNetwork解析がOpenInvitationPayloadを読めない")
    if rows.get("OpenInvitationPayload") != "PERSONAL":
        problems.append("registry解析がOpenInvitationPayload=PERSONALを読めない")
    if rows.get("MoonlightCycleSyncPayload") != "SHARED":
        problems.append("registry解析がMoonlightCycleSyncPayload=SHAREDを読めない")
    if registered and not set(registered).issubset(set(rows)):
        problems.append("登録payloadがregistryの部分集合でない——checkがFAILになるはずの状態")
    if problems:
        print("payload privacy lint selftest FAIL")
        for problem in problems:
            print(f"  - {problem}")
        return 1
    print("payload privacy lint selftest PASS")
    return 0


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in ("check", "selftest"):
        print(__doc__)
        return 2
    return check() if sys.argv[1] == "check" else selftest()


if __name__ == "__main__":
    sys.exit(main())
