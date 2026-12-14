"""영역 판정: 사람이 추출 이미지를 보고 매긴 판정을 저장·재사용

캡션 이름이 맞아도 엉뚱한 영역을 잘랐을 수 있으므로, 이름 기준으로 맞힌 그림(정탐)마다
사람이 아래 중 하나로 판정한다. 판정은 (논문, 종류, 캡션, 이미지 해시)로 저장하므로
다음 실행에서 이미지가 같으면 그대로 쓰고, 이미지가 바뀐 것만 다시 판정한다.

- CORRECT       그림 전체가 정상으로 잘림
- PARTIAL       그림 일부가 잘려 나감
- OVER_CROP     본문이나 옆 표·그림이 섞임 (나란히 놓인 그림이 한 장으로 잘린 경우 포함)
- WRONG_REGION  다른 그림이나 관계없는 영역

놓친 캡션(MISSING)은 캡션 재현율로, 다른 캡션과 같은 이미지(중복)는 해시로 자동으로 센다.

python tools/benchmark/verdicts.py import $HOME\\Downloads\\verdicts-v5.json   (review.html에서 저장한 판정 넣기)
python tools/benchmark/verdicts.py import 판정.json --tag v7                    (해시 앞 12자리만 있는 판정: v7 결과에서 캡션·해시 찾기)
python tools/benchmark/verdicts.py stats                                       (저장된 판정 수)
"""
import argparse
from datetime import datetime
from pathlib import Path

from common import BENCH_DIR, RUNS_DIR, read_json, safe_id, write_json

VERDICT_DIR = BENCH_DIR / "verdicts"
VERDICTS = ("CORRECT", "PARTIAL", "OVER_CROP", "WRONG_REGION")
VERDICT_KO = {"CORRECT": "정상", "PARTIAL": "일부 잘림", "OVER_CROP": "영역 침범", "WRONG_REGION": "엉뚱한 영역"}


def _path(arxiv_id: str) -> Path:
    return VERDICT_DIR / f"{safe_id(arxiv_id)}.json"


def _key(kind: str, caption: str, image_hash: str) -> str:
    return f"{kind}|{caption}|{image_hash}"


def load(arxiv_id: str) -> dict:
    """{키: {"verdict", "note", "updated"}}"""
    path = _path(arxiv_id)
    return read_json(path).get("items", {}) if path.exists() else {}


def lookup(store: dict, kind: str, caption: str, image_hash: str | None) -> str | None:
    if not image_hash:
        return None
    entry = store.get(_key(kind, caption, image_hash))
    return entry["verdict"] if entry else None


def region_items(arxiv_id: str, kind: str, images: list[dict], tp_names: list[str]) -> list[dict]:
    """이름으로 맞힌 이미지마다 판정 붙이기 (같은 캡션이 여럿이면 첫 번째만, 나머지는 이미 오탐)"""
    store = load(arxiv_id)
    tp = set(tp_names)
    seen: set[str] = set()
    items = []
    for info in images:
        caption = info.get("caption")
        if info["kind"] != kind or caption not in tp or caption in seen:
            continue
        seen.add(caption)
        items.append({
            "caption": caption,
            "imagePath": info.get("imagePath"),
            "hash": info.get("hash"),
            "duplicate": any(r.startswith("같은 이미지") for r in info.get("reasons", [])),
            "verdict": lookup(store, kind, caption, info.get("hash")),
        })
    return items


def summarize(items: list[dict], gt: int) -> dict:
    counts = {v: sum(1 for i in items if i["verdict"] == v) for v in VERDICTS}
    pending = sum(1 for i in items if i["verdict"] is None)
    return {
        "gt": gt,
        "matched": len(items),
        "judged": len(items) - pending,
        "pending": pending,
        "duplicate": sum(1 for i in items if i["duplicate"]),
        **counts,
        # 영역 성공률: 정답 그림 중 이름도 맞고 영역도 정상인 비율
        "success_rate": counts["CORRECT"] / gt if gt else None,
    }


def _resolve(items: list[dict], tag: str) -> list[dict]:
    """해시 앞부분만 있는 판정(판정 이미지 파일 이름의 12자리)을 실행 결과의 캡션·전체 해시로 채운다.
    한 논문·종류 안에서 앞부분이 하나로만 맞을 때만 채우고, 아니면 그대로 둔다(건너뜀)."""
    summary = read_json(RUNS_DIR / tag / "summary.json")
    known: dict[tuple[str, str], list[dict]] = {}
    for paper in summary.get("papers", []):
        for kind, group in paper.get("region", {}).items():
            known[(paper["arxiv_id"], kind)] = group.get("items", [])
    resolved = []
    for item in items:
        prefix = item.get("hash") or ""
        if len(prefix) < 32:
            matches = [i for i in known.get((item.get("arxiv_id"), item.get("kind")), [])
                       if prefix and (i.get("hash") or "").startswith(prefix)]
            if len(matches) == 1:
                item = {**item, "hash": matches[0]["hash"], "caption": matches[0]["caption"]}
            else:
                item = {**item, "hash": None}
        resolved.append(item)
    return resolved


def import_file(path: Path, tag: str | None = None) -> tuple[int, int]:
    """판정 파일을 논문별 저장소에 합친다. (추가·변경 수, 건너뜀 수)
    tag를 주면 해시 앞부분만 있는 판정을 그 실행 결과로 채운다."""
    data = read_json(path)
    items = data.get("items", [])
    if tag:
        items = _resolve(items, tag)
    by_paper: dict[str, list[dict]] = {}
    skipped = 0
    for item in items:
        if item.get("verdict") not in VERDICTS or not item.get("hash") or not item.get("caption"):
            skipped += 1
            continue
        by_paper.setdefault(item["arxiv_id"], []).append(item)

    now = datetime.now().isoformat(timespec="seconds")
    changed = 0
    for arxiv_id, items in by_paper.items():
        store = load(arxiv_id)
        for item in items:
            key = _key(item["kind"], item["caption"], item["hash"])
            if store.get(key, {}).get("verdict") != item["verdict"] or item.get("note"):
                store[key] = {"verdict": item["verdict"], "note": item.get("note", ""), "updated": now}
                changed += 1
        write_json(_path(arxiv_id), {"arxiv_id": arxiv_id, "items": store})
    return changed, skipped


def main():
    parser = argparse.ArgumentParser(description="영역 판정 넣기·확인")
    sub = parser.add_subparsers(dest="cmd", required=True)
    imp = sub.add_parser("import", help="review.html에서 저장한 판정 파일 넣기")
    imp.add_argument("file", type=Path)
    imp.add_argument("--tag", help="해시 앞부분만 있는 판정을 채울 실행 이름")
    sub.add_parser("stats", help="논문별 저장된 판정 수")
    args = parser.parse_args()

    if args.cmd == "import":
        changed, skipped = import_file(args.file, args.tag)
        print(f"판정 {changed}개 저장 (건너뜀 {skipped}개): {VERDICT_DIR}")
        print("숫자 반영: python tools/benchmark/run.py --split all --tag <tag> --rescore")
    else:
        for path in sorted(VERDICT_DIR.glob("*.json")):
            items = read_json(path).get("items", {}).values()
            counts = {v: sum(1 for i in items if i["verdict"] == v) for v in VERDICTS}
            print(f"  {path.stem:<11} " + "  ".join(f"{VERDICT_KO[v]} {n}" for v, n in counts.items()))


if __name__ == "__main__":
    main()
