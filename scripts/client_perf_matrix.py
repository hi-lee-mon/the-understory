#!/usr/bin/env python3
"""client性能matrixのlint・summary生成・scene teleport helper。

使い方:
  python3 scripts/client_perf_matrix.py scenes
  python3 scripts/client_perf_matrix.py check
  python3 scripts/client_perf_matrix.py generate-summary
  python3 scripts/client_perf_matrix.py selftest
"""
import csv
import json
import shutil
import subprocess
import sys
import tempfile
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MATRIX = ROOT / "work/shader_matrix/matrix.csv"
SUMMARY = ROOT / "work/shader_matrix/summary.md"
REEF_LAYOUTS = ROOT / "mod/src/main/resources/data/understory/understory_content/reef_layouts"

SCENES = {"boss", "curtain", "transfer", "village", "vista", "explore", "book", "ending", "combat",
          "chapter02_ship", "chapter02_fog_max", "chapter02_cargo_mountain"}
SHADERS = {"off", "complementary", "bsl", "sildur"}
DH_VALUES = {"off", "on"}
REQUIREMENTS = {"required", "optional", "supplemental"}
STATUSES = {"unmeasured", "measured", "blocked", "not_applicable"}
VISUAL_STATUSES = {"out_of_scope", "unmeasured", "measured", "blocked", "not_applicable"}
COLUMNS = [
    "run_id", "gate", "scene", "shader", "dh", "requirement", "status",
    "measured_on", "perf_csv", "gpu_csv", "visual_status", "visual_evidence", "machine", "notes",
]

SCENE_ANCHORS = {
    "boss": ("moon_forest", "picking_hill"),
    "curtain": ("moon_forest", "picking_hill"),
    "transfer": ("drift_beach", "landing_point"),
    "village": ("drift_beach", "village_center"),
    "vista": ("drift_beach", "scenic_cape"),
    "chapter02_ship": ("unread_harbor", "ship_deck_core"),
    "chapter02_fog_max": ("unread_harbor", "sorting_return_mail_section"),
    "chapter02_cargo_mountain": ("unread_harbor", "pier_cargo_mountain"),
}


def read_matrix(path=MATRIX):
    with open(path, encoding="utf-8-sig", newline="") as handle:
        return list(csv.DictReader(handle))


def load_anchor(reef_name, anchor_name, layouts_dir=REEF_LAYOUTS):
    path = layouts_dir / f"{reef_name}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    for anchor in data.get("anchors", []):
        if anchor.get("name") == anchor_name:
            return anchor["position"]
    raise KeyError(f"anchorが見つかりません: {reef_name}/{anchor_name}")


def scene_commands(layouts_dir=REEF_LAYOUTS):
    lines = []
    for scene, (reef, anchor) in SCENE_ANCHORS.items():
        pos = load_anchor(reef, anchor, layouts_dir)
        lines.append(
            f"{scene}: /execute in understory:the_understory run tp @s {pos['x']} {pos['y'] + 1} {pos['z']}"
        )
    return lines


def valid_repo_evidence_path(value):
    if not value or "\\" in value or Path(value).is_absolute():
        return False
    parts = Path(value).parts
    return ".." not in parts and value.startswith("work/shader_matrix/")


def validate_rows(rows, root=ROOT):
    errors = []
    seen = set()
    seen_run_ids = set()
    required_keys = set()
    for index, row in enumerate(rows, start=2):
        label = row.get("run_id") or f"line{index}"
        if None in row:
            errors.append(f"{label}: column数が多すぎます")
        for column in COLUMNS:
            if column not in row:
                errors.append(f"{label}: column不足 {column}")
            elif row[column] is None:
                errors.append(f"{label}: {column}の値が不足しています")
                row[column] = ""
        run_id = row.get("run_id", "")
        if not run_id:
            errors.append(f"line{index}: run_idがありません")
        if run_id in seen_run_ids:
            errors.append(f"{label}: run_idが重複しています")
        seen_run_ids.add(run_id)
        key = (row.get("gate"), row.get("scene"), row.get("shader"), row.get("dh"), row.get("requirement"))
        if key in seen:
            errors.append(f"{label}: gate/scene/shader/dh/requirementが重複しています")
        seen.add(key)
        if row.get("scene") not in SCENES:
            errors.append(f"{label}: unknown scene {row.get('scene')}")
        if row.get("shader") not in SHADERS:
            errors.append(f"{label}: unknown shader {row.get('shader')}")
        if row.get("dh") not in DH_VALUES:
            errors.append(f"{label}: unknown dh {row.get('dh')}")
        if row.get("requirement") not in REQUIREMENTS:
            errors.append(f"{label}: unknown requirement {row.get('requirement')}")
        if row.get("status") not in STATUSES:
            errors.append(f"{label}: unknown status {row.get('status')}")
        if row.get("visual_status") not in VISUAL_STATUSES:
            errors.append(f"{label}: unknown visual_status {row.get('visual_status')}")
        perf_csv = row.get("perf_csv", "").strip()
        gpu_csv = row.get("gpu_csv", "").strip()
        visual_evidence = row.get("visual_evidence", "").strip()
        for kind, value in (("perf_csv", perf_csv), ("gpu_csv", gpu_csv), ("visual_evidence", visual_evidence)):
            if value and not valid_repo_evidence_path(value):
                errors.append(f"{label}: {kind}はwork/shader_matrix以下のrepo相対path（/区切り）にしてください: {value}")
        if row.get("gate") == "a7" and row.get("requirement") == "required" and row.get("visual_status") == "out_of_scope":
            errors.append(f"{label}: A-7必須行のvisual_statusをout_of_scopeにできません")
        if row.get("visual_status") == "measured":
            if not visual_evidence:
                errors.append(f"{label}: visual measuredなのにvisual_evidenceがありません")
            elif not (root / visual_evidence).is_file():
                errors.append(f"{label}: visual_evidenceが存在しません: {visual_evidence}")
        elif visual_evidence:
            errors.append(f"{label}: visual measured以外の行にvisual_evidenceが書かれています")
        if row.get("status") in {"blocked", "not_applicable"} or row.get("visual_status") in {"blocked", "not_applicable"}:
            if not row.get("notes", "").strip():
                errors.append(f"{label}: blocked/not_applicableにはnotesの理由が必要です")
        if row.get("status") == "measured" and perf_csv:
            if Path(perf_csv).name != f"{run_id}_perf.csv":
                errors.append(f"{label}: perf_csv名は {run_id}_perf.csv にしてください")
        if gpu_csv and Path(gpu_csv).name != f"{run_id}_gpu.csv":
            errors.append(f"{label}: gpu_csv名は {run_id}_gpu.csv にしてください")
        if visual_evidence and not Path(visual_evidence).name.startswith(run_id):
            errors.append(f"{label}: visual_evidence名はrun_idで始めてください")
        if row.get("requirement") == "required":
            if row.get("status") == "not_applicable":
                errors.append(f"{label}: required行をnot_applicableにできません。測れない場合はblockedと理由を使います")
            required_keys.add((row.get("gate"), row.get("scene"), row.get("shader"), row.get("dh")))
        if row.get("status") == "measured":
            measured_on = row.get("measured_on", "").strip()
            if not measured_on:
                errors.append(f"{label}: measuredなのにmeasured_onがありません")
            else:
                try:
                    date.fromisoformat(measured_on)
                except ValueError:
                    errors.append(f"{label}: measured_onはYYYY-MM-DDにしてください: {measured_on}")
            if not perf_csv:
                errors.append(f"{label}: measuredなのにperf_csvがありません")
            if not row.get("machine", "").strip():
                errors.append(f"{label}: measuredなのにmachineがありません")
            for kind, value in (("perf_csv", perf_csv), ("gpu_csv", gpu_csv)):
                if value and not (root / value).is_file():
                    errors.append(f"{label}: {kind}が存在しません: {value}")
        elif perf_csv or gpu_csv or row.get("measured_on", "").strip():
            errors.append(f"{label}: measured以外の行に証跡が書かれています")

    expected = set()
    for scene in ("boss", "curtain", "transfer", "village"):
        for shader in ("off", "complementary", "bsl", "sildur"):
            expected.add(("t6", scene, shader, "off"))
    for shader in ("off", "complementary", "bsl", "sildur"):
        for dh in ("off", "on"):
            expected.add(("a7", "vista", shader, dh))
    missing = sorted(expected - required_keys)
    extra = sorted(required_keys - expected)
    for gate, scene, shader, dh in missing:
        errors.append(f"必須行不足: {gate}/{scene}/{shader}/dh-{dh}")
    for gate, scene, shader, dh in extra:
        errors.append(f"必須行として想定外: {gate}/{scene}/{shader}/dh-{dh}")
    return errors


def markdown_summary(rows, root=ROOT):
    sys.path.insert(0, str(Path(__file__).parent))
    import client_perf_common

    lines = [
        "# client性能計測summary（生成ビュー）",
        "",
        "<!-- GENERATED FILE: edit work/shader_matrix/matrix.csv and run python3 scripts/client_perf_matrix.py generate-summary -->",
        "",
        "frame CSVは計測開始から全行を集計する。転移・幕の立ち上がりを逃さないため、shader切替後は待ってからF8を開始する。VRAMはGPU memory CSVの `Local Usage` max。空欄は未測定。",
        "",
        "| run_id | gate | scene | shader | DH | perf status | fps mean/min | frame ms mean/p95/max | entities max | VRAM MiB max | visual | measured_on |",
        "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |",
    ]
    for row in rows:
        fps = frame = entities = vram = ""
        if row.get("status") == "measured" and row.get("perf_csv"):
            stats = client_perf_common.analyze_frame_csv(root / row["perf_csv"], skip_head_ms=0)
            fps = f"{stats['fps_mean']:.0f}/{stats['fps_min']}"
            frame = f"{stats['frame_mean_ms']:.1f}/{stats['frame_p95_ms']:.1f}/{stats['frame_max_ms']:.1f}"
            entities = str(stats["entities_max"])
        if row.get("status") == "measured" and row.get("gpu_csv"):
            gpu = client_perf_common.analyze_gpu_csv(root / row["gpu_csv"])
            vram = f"{gpu['local_max_mib']:.0f}"
        visual = row.get("visual_status", "")
        if row.get("visual_status") == "measured" and row.get("visual_evidence"):
            visual += f" ({row['visual_evidence']})"
        lines.append(
            "| {run_id} | {gate} | {scene} | {shader} | {dh} | {status} | {fps} | {frame} | {entities} | {vram} | {visual} | {measured_on} |".format(
                run_id=row.get("run_id", ""), gate=row.get("gate", ""), scene=row.get("scene", ""),
                shader=row.get("shader", ""), dh=row.get("dh", ""), status=row.get("status", ""),
                fps=fps, frame=frame, entities=entities, vram=vram, visual=visual,
                measured_on=row.get("measured_on", ""),
            )
        )
    lines.extend([
        "",
        "## 解釈",
        "",
        "- ここは証跡台帳であり、client FPSの合格線を勝手に確定しない。閾値の新設・変更はユーザー承認が必要。",
        "- `unmeasured` は失敗ではなく未実施。公開前ゲートでは必須行の未測定を残さない。",
        "- VRAMは環境依存値。GPU memory helperが使えない環境では空欄またはblocked理由を残し、推測で埋めない。",
    ])
    return "\n".join(lines) + "\n"


def check(root=ROOT, matrix=MATRIX, summary=SUMMARY):
    rows = read_matrix(matrix)
    errors = validate_rows(rows, root)
    if summary.is_file():
        expected = markdown_summary(rows, root)
        if summary.read_text(encoding="utf-8") != expected:
            errors.append("summary.mdがmatrix.csvと不一致です。generate-summaryを実行してください")
    else:
        errors.append("summary.mdがありません")
    return errors


def write_summary(root=ROOT, matrix=MATRIX, summary=SUMMARY):
    rows = read_matrix(matrix)
    errors = validate_rows(rows, root)
    if errors:
        return errors
    summary.write_text(markdown_summary(rows, root), encoding="utf-8")
    return []


def fixture_frame_csv(path):
    path.write_text(
        "wall_ms,frame_nanos,fps,entities\n"
        "1000,0,60,10\n"
        "1016,16000000,60,10\n"
        "1032,16000000,60,11\n"
        "4000,20000000,50,12\n"
        "4020,20000000,50,12\n",
        encoding="utf-8",
    )


def fixture_gpu_csv(path):
    path.write_text(
        "wall_ms,local_usage_bytes,dedicated_usage_bytes,source\n"
        "1000,104857600,134217728,selftest\n"
        "2000,209715200,268435456,selftest\n",
        encoding="utf-8",
    )


def selftest():
    from client_perf_common import analyze_frame_csv, analyze_gpu_csv

    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        (root / "work/shader_matrix/runs").mkdir(parents=True)
        matrix = root / "work/shader_matrix/matrix.csv"
        summary = root / "work/shader_matrix/summary.md"
        shutil.copy(MATRIX, matrix)
        errors = validate_rows(read_matrix(matrix), root)
        if errors:
            raise AssertionError(f"clean matrix should pass: {errors}")

        rows = read_matrix(matrix)
        frame_path = root / "work/shader_matrix/runs/t6_boss_off_dh-off_perf.csv"
        gpu_path = root / "work/shader_matrix/runs/t6_boss_off_dh-off_gpu.csv"
        fixture_frame_csv(frame_path)
        fixture_gpu_csv(gpu_path)
        rows[0].update({
            "status": "measured",
            "measured_on": "2026-12-17",
            "perf_csv": "work/shader_matrix/runs/t6_boss_off_dh-off_perf.csv",
            "gpu_csv": "work/shader_matrix/runs/t6_boss_off_dh-off_gpu.csv",
            "machine": "selftest-machine",
        })
        with open(matrix, "w", encoding="utf-8", newline="") as handle:
            writer = csv.DictWriter(handle, fieldnames=COLUMNS, lineterminator="\n")
            writer.writeheader()
            writer.writerows(rows)
        errors = validate_rows(read_matrix(matrix), root)
        if errors:
            raise AssertionError(f"measured row should pass: {errors}")
        stats = analyze_frame_csv(frame_path, skip_head_ms=2000)
        if stats["fps_min"] != 50 or stats["entities_max"] != 12 or round(stats["frame_p95_ms"], 1) != 20.0:
            raise AssertionError(f"unexpected frame stats: {stats}")
        gpu = analyze_gpu_csv(gpu_path)
        if round(gpu["local_max_mib"]) != 200:
            raise AssertionError(f"unexpected gpu stats: {gpu}")
        text = markdown_summary(read_matrix(matrix), root)
        if "sample" in text or "200" not in text or "unmeasured" not in text:
            raise AssertionError("summary output missing expected values")

        bad = read_matrix(matrix)
        bad[0]["scene"] = "unknown_scene"
        errors = validate_rows(bad, root)
        if not any("unknown scene" in error for error in errors):
            raise AssertionError("unknown scene should fail")
        bad = read_matrix(matrix)
        bad[1]["status"] = "measured"
        errors = validate_rows(bad, root)
        if not any("measuredなのにperf_csv" in error for error in errors):
            raise AssertionError("measured without evidence should fail")
        bad = read_matrix(matrix)
        del bad[0]
        errors = validate_rows(bad, root)
        if not any("必須行不足" in error for error in errors):
            raise AssertionError("missing required row should fail")
        bad = read_matrix(matrix)
        bad[1]["status"] = "blocked"
        errors = validate_rows(bad, root)
        if not any("notesの理由" in error for error in errors):
            raise AssertionError("blocked without notes should fail")
        bad = read_matrix(matrix)
        bad[1]["status"] = "not_applicable"
        bad[1]["notes"] = "test"
        errors = validate_rows(bad, root)
        if not any("required行をnot_applicable" in error for error in errors):
            raise AssertionError("required not_applicable should fail")
        bad = read_matrix(matrix)
        bad[0]["perf_csv"] = "work\\shader_matrix\\runs\\bad.csv"
        errors = validate_rows(bad, root)
        if not any("repo相対path" in error for error in errors):
            raise AssertionError("backslash evidence path should fail")
        bad = read_matrix(matrix)
        bad[0]["notes"] = None
        errors = validate_rows(bad, root)
        if not any("notesの値が不足" in error for error in errors):
            raise AssertionError("missing trailing cell should fail explicitly")
        bad = read_matrix(matrix)
        a7_index = next(i for i, row in enumerate(bad) if row["gate"] == "a7")
        evidence = root / "work/shader_matrix/visual/a7_vista_off_dh-off.png"
        evidence.parent.mkdir(parents=True, exist_ok=True)
        evidence.write_bytes(b"png")
        bad[a7_index]["visual_status"] = "measured"
        bad[a7_index]["visual_evidence"] = "work/shader_matrix/visual/a7_vista_off_dh-off.png"
        errors = validate_rows(bad, root)
        if errors:
            raise AssertionError(f"visual measured row should pass: {errors}")

        result = subprocess.run(
            [sys.executable, str(ROOT / "scripts/watch_gpu_memory.py"), "selftest"],
            check=False, text=True, capture_output=True,
        )
        if result.returncode != 0:
            raise AssertionError(result.stdout + result.stderr)
    print("client perf matrix selftest passed: matrix validation, frame/gpu analysis, summary output, and gpu parser fixtures are verified")
    return 0


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    command = sys.argv[1]
    if command == "scenes":
        print("scene teleport例（creativeで実行。yはanchor+1。curtain/transferの座標は演出・着弾の確認目安で、実sceneは進行・次元転移を使う）:")
        for line in scene_commands():
            print(line)
        return 0
    if command == "check":
        errors = check()
        if errors:
            for error in errors:
                print(error, file=sys.stderr)
            print(f"client perf matrix check failed errors={len(errors)}", file=sys.stderr)
            return 1
        print("client perf matrix check passed: required combinations, evidence references, and generated summary are consistent")
        return 0
    if command == "generate-summary":
        errors = write_summary()
        if errors:
            for error in errors:
                print(error, file=sys.stderr)
            return 1
        print("generated work/shader_matrix/summary.md")
        return 0
    if command == "selftest":
        return selftest()
    print(f"unknown command: {command}", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
