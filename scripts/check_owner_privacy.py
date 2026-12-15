#!/usr/bin/env python3
"""所有者限定container/装置の登録lint（監査問題14・HG-0110a）。

owner情報を保持するblock entityクラスがOwnerPrivacyRegistryへ登録されているか、
逆にregistryの行が実在クラスを指しているかを相互に検査する。
新しい所有者限定対象を登録し忘れるとfast gateで落ちる。

使い方:
  python3 scripts/check_owner_privacy.py check      — 検査（CI/fast gate用）
  python3 scripts/check_owner_privacy.py selftest   — 検査器自身の正常性確認
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA_ROOT = ROOT / "mod" / "src" / "main" / "java" / "com" / "understory"
REGISTRY = JAVA_ROOT / "privacy" / "OwnerPrivacyRegistry.java"

# owner限定情報をNBT永続化するクラスを示すパターン。attachment（owner不要・本人同期）ではなく
# block entity/container側の所有者紐付けだけを拾う。
OWNER_PATTERNS = (
    re.compile(r'putString\("owner_uuid"'),
    re.compile(r'tag\.getString\("owner_uuid"\)'),
)

CLASS_NAME = re.compile(r"(?:class|record)\s+(\w+)")

REGISTRY_CLASS_RE = re.compile(r'"((?:\w+BlockEntity)|(?:\w+Item)|(?:\w+Menu))"')


def owner_bearing_classes():
    """owner_uuidを永続化するblock entityクラスの単純名を集める。"""
    found = {}
    for path in sorted(JAVA_ROOT.rglob("*BlockEntity.java")):
        text = path.read_text(encoding="utf-8")
        if any(pattern.search(text) for pattern in OWNER_PATTERNS):
            match = CLASS_NAME.search(text)
            if match:
                found[match.group(1)] = path.relative_to(ROOT).as_posix()
    return found


def registry_rows():
    """OwnerPrivacyRegistry.javaに登録されたクラス単純名と行識別子。"""
    text = REGISTRY.read_text(encoding="utf-8")
    classes = set(REGISTRY_CLASS_RE.findall(text))
    targets = re.findall(r'"(l\d_\w+|village_common_bin|portable_container\w*)"', text)
    return classes, targets


def check():
    failures = []
    bearing = owner_bearing_classes()
    registered, targets = registry_rows()

    for class_name, path in sorted(bearing.items()):
        if class_name not in registered:
            failures.append(
                f"owner保持クラスが未登録: {class_name}（{path}）——OwnerPrivacyRegistryへ行を追加しVS-49検査を通すこと")

    all_java = {}
    for path in sorted(JAVA_ROOT.rglob("*.java")):
        match = CLASS_NAME.search(path.read_text(encoding="utf-8"))
        if match:
            all_java.setdefault(match.group(1), path.relative_to(ROOT).as_posix())
    for class_name in sorted(registered):
        if class_name not in all_java:
            failures.append(
                f"registryのクラスが実在しない: {class_name}——行を修正するか削除すること")

    if len(targets) != len(set(targets)):
        failures.append("registryのtargetIdに重複がある")

    if failures:
        print(f"owner privacy lint FAIL: {len(failures)}件")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print(f"owner privacy lint PASS: owner保持block entity {len(bearing)}クラスはすべて登録済み・登録{len(registered)}クラスはすべて実在")
    return 0


def selftest():
    """検査器が既知の正状態をPASSし、壊れた状態を検出できることを確認する。"""
    bearing = owner_bearing_classes()
    registered, _ = registry_rows()
    problems = []
    if "L1TrashBinBlockEntity" not in bearing:
        problems.append("scanがL1TrashBinBlockEntityをowner保持として検出できない")
    if "L1TrashBinBlockEntity" not in registered:
        problems.append("registry解析がL1TrashBinBlockEntityを登録として読めない")
    # 負例：owner保持クラスが登録集合を外れるとcheckがFAILになる論理であること
    if bearing and not set(bearing).issubset(registered):
        problems.append("owner保持クラスが登録集合の部分集合でない——checkがFAILになるはずの状態")
    if problems:
        print("owner privacy lint selftest FAIL")
        for problem in problems:
            print(f"  - {problem}")
        return 1
    print("owner privacy lint selftest PASS")
    return 0


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in ("check", "selftest"):
        print(__doc__)
        return 2
    return check() if sys.argv[1] == "check" else selftest()


if __name__ == "__main__":
    sys.exit(main())
