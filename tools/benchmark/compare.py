"""두 실행 비교 (수정 전후 회귀 확인)

python tools/benchmark/compare.py baseline after-fix
"""
import argparse
import sys

from common import RUNS_DIR, read_json
from scoring import KINDS, SECTIONS, fmt_ratio
from verdicts import VERDICT_KO

KIND_KO = {"tables": "표", "figures": "그림", "sections": "섹션"}


def load(tag: str) -> dict:
    path = RUNS_DIR / tag / "summary.json"
    if not path.exists():
        sys.exit(f"실행 결과 없음: {path}")
    return read_json(path)


def delta_pct(a, b) -> str:
    if a is None or b is None:
        return ""
    d = (b - a) * 100
    return "" if abs(d) < 0.05 else f" ({d:+.1f}%p)"


def main():
    parser = argparse.ArgumentParser(description="두 측정 실행 비교")
    parser.add_argument("tag_a", help="기준 실행 (수정 전)")
    parser.add_argument("tag_b", help="비교 실행 (수정 후)")
    args = parser.parse_args()
    a, b = load(args.tag_a), load(args.tag_b)

    print(f"# {args.tag_a} → {args.tag_b}\n")
    print("| split | 종류 | 정탐/정답 | 오탐 | 정밀도 | 재현율 | 개수 오차율 |")
    print("|---|---|---|---|---|---|---|")
    for split in ("dev", "test", "all"):
        sa, sb = a["splits"].get(split), b["splits"].get(split)
        if not sa or not sb:
            continue
        if sa["papers"] != sb["papers"]:
            print(f"| {split} | (논문 수 다름 {sa['papers']}→{sb['papers']}) | | | | | |")
        for kind in KINDS + (SECTIONS,):
            if kind not in sa or kind not in sb:
                continue
            x, y = sa[kind], sb[kind]
            print(f"| {split} | {KIND_KO[kind]} | {x['tp']}/{x['gt']} → {y['tp']}/{y['gt']} | "
                  f"{x['fp']} → {y['fp']} | {fmt_ratio(y['precision'])}{delta_pct(x['precision'], y['precision'])} | "
                  f"{fmt_ratio(y['recall'])}{delta_pct(x['recall'], y['recall'])} | "
                  f"{fmt_ratio(y['count_error'])}{delta_pct(x['count_error'], y['count_error'])} |")
        for kind in sorted(sa.get("region", {}).keys() & sb.get("region", {}).keys()):
            x, y = sa["region"][kind], sb["region"][kind]
            pending = f", 판정 필요 {y['pending']}" if y["pending"] else ""
            print(f"| {split} | {KIND_KO[kind]} 영역 | 정상 {x['CORRECT']}/{x['gt']} → {y['CORRECT']}/{y['gt']}{pending} | | | "
                  f"성공률 {fmt_ratio(y['success_rate'])}{delta_pct(x['success_rate'], y['success_rate'])} | |")

    pa = {p["arxiv_id"]: p for p in a["papers"] if p["status"] == "ok"}
    pb = {p["arxiv_id"]: p for p in b["papers"] if p["status"] == "ok"}
    gained, lost, new_fp, fixed_fp, gt_changed = [], [], [], [], []
    region_better, region_worse, region_pending = [], [], []
    for aid in sorted(pa.keys() & pb.keys()):
        x, y = pa[aid], pb[aid]
        both_sections = "tp" in x.get(SECTIONS, {}) and "tp" in y.get(SECTIONS, {})
        for kind in KINDS + ((SECTIONS,) if both_sections else ()):
            if x[kind]["gt"] != y[kind]["gt"]:
                gt_changed.append(f"{y['name']} {KIND_KO[kind]} 정답 {x[kind]['gt']}→{y[kind]['gt']}")
            tx, ty = set(x[kind]["tp_names"]), set(y[kind]["tp_names"])
            label = "섹션 " if kind == SECTIONS else ""
            gained += [f"{y['name']}: {label}{n}" for n in sorted(ty - tx)]
            lost += [f"{y['name']}: {label}{n}" for n in sorted(tx - ty)]
            fx = {(i["caption"], i["reason"]) for i in x[kind]["fp_items"]}
            fy = {(i["caption"], i["reason"]) for i in y[kind]["fp_items"]}
            new_fp += [f"{y['name']}: {label}{c or 'null'}({r})" for c, r in sorted(fy - fx, key=str)]
            fixed_fp += [f"{y['name']}: {label}{c or 'null'}({r})" for c, r in sorted(fx - fy, key=str)]

        # 영역 판정: 같은 캡션의 판정이 어떻게 바뀌었나 (이미지가 바뀌어 아직 판정 안 된 것은 따로)
        for kind in x.get("region", {}).keys() & y.get("region", {}).keys():
            vx = {i["caption"]: i["verdict"] for i in x["region"][kind]["items"]}
            for i in y["region"][kind]["items"]:
                before, after = vx.get(i["caption"]), i["verdict"]
                name = f"{y['name']}: {i['caption']}"
                if after is None:
                    if before is not None:   # 판정했던 그림인데 이미지가 바뀜
                        region_pending.append(f"{name} (전: {VERDICT_KO[before]})")
                elif before != after and before is not None:
                    change = f"{name} {VERDICT_KO[before]} → {VERDICT_KO[after]}"
                    (region_better if after == "CORRECT" else region_worse).append(change)

    def section(title, items):
        print(f"\n## {title} ({len(items)})")
        for item in items:
            print(f"- {item}")

    section("새로 맞힌 것", gained)
    section("새로 놓친 것 (회귀)", lost)
    section("새 오탐", new_fp)
    section("사라진 오탐", fixed_fp)
    if region_better or region_worse or region_pending:
        section("영역이 좋아진 것", region_better)
        section("영역이 나빠진 것 (회귀)", region_worse)
        section("이미지가 바뀌어 판정 필요", region_pending)
    if gt_changed:
        section("정답이 바뀐 논문 (비교 주의)", gt_changed)
    only = sorted((pa.keys() ^ pb.keys()))
    if only:
        print(f"\n한쪽에만 있는 논문: {' '.join(only)}")
    if lost or region_worse:
        sys.exit(2)   # 회귀가 있으면 0이 아닌 종료 코드


if __name__ == "__main__":
    main()
