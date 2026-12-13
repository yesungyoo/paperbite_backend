"""caption 이름 기준 짝짓기와 지표 계산"""
from common import canonical_name

KINDS = ("tables", "figures")


def score_kind(extracted: list[dict], gt_entries: list[dict]) -> dict:
    """추출 목록 하나(표 또는 그림)를 정답과 비교

    TP: 정답에 있고 추출에도 있음 / FN: 정답에만 있음
    FP: 정답에 없는 caption, caption null, 같은 caption의 두 번째부터
    """
    gt_names = [e["name"] for e in gt_entries]
    gt_set = set(gt_names)
    seen: set[str] = set()
    tp_names, fp_items = [], []
    for item in extracted:
        name = canonical_name(item.get("caption"))
        info = {"caption": name, "index": item.get("index"), "imagePath": item.get("imagePath"),
                "sectionOrder": item.get("sectionOrder")}
        if name is None:
            fp_items.append({**info, "reason": "caption 없음"})
        elif name not in gt_set:
            fp_items.append({**info, "reason": "정답에 없음"})
        elif name in seen:
            fp_items.append({**info, "reason": "중복"})
        else:
            seen.add(name)
            tp_names.append(name)
    fn_names = [n for n in gt_names if n not in seen]
    return with_metrics({
        "gt": len(gt_names), "extracted": len(extracted),
        "tp": len(tp_names), "fp": len(fp_items), "fn": len(fn_names),
        "abs_diff": abs(len(extracted) - len(gt_names)),
        "tp_names": tp_names, "fp_items": fp_items, "fn_names": fn_names,
    })


def with_metrics(s: dict) -> dict:
    s["precision"] = s["tp"] / (s["tp"] + s["fp"]) if s["tp"] + s["fp"] else None
    s["recall"] = s["tp"] / s["gt"] if s["gt"] else None
    # 합계에서는 서로 상쇄되지 않도록 논문별 |추출-정답|을 더해서 나눔
    s["count_error"] = s["abs_diff"] / s["gt"] if s["gt"] else (0.0 if s["extracted"] == 0 else None)
    return s


def aggregate(paper_results: list[dict]) -> dict:
    """채점된 논문들의 합계 (표·그림 각각)"""
    out = {"papers": len(paper_results),
           "elapsed_sec": round(sum(p.get("elapsed_sec") or 0 for p in paper_results), 1)}
    for kind in KINDS:
        total = {k: 0 for k in ("gt", "extracted", "tp", "fp", "fn", "abs_diff")}
        for p in paper_results:
            for k in total:
                total[k] += p[kind][k]
        out[kind] = with_metrics(total)
    return out


def fmt_ratio(value) -> str:
    return "-" if value is None else f"{value * 100:.1f}%"
