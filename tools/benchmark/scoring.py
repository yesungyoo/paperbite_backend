"""caption 이름 기준 짝짓기와 지표 계산 (섹션은 번호·제목 기준)"""
import re

from common import canonical_name
from verdicts import summarize

KINDS = ("tables", "figures")
SECTIONS = "sections"
SECTION_TITLE_RE = re.compile(r"^\s*(\d+)\s+(.*)$")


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


def score_sections(titles: list[str], gt_sections: list[dict]) -> dict:
    """추출한 섹션 제목("3 Model Architecture")을 정답 섹션 번호·제목과 비교

    TP: 번호가 같고 제목이 같거나 한쪽이 다른 쪽의 앞부분 (두 줄 제목이 잘린 경우)
    FP: 정답에 없는 제목 (본문 줄을 제목으로 잡은 것, FULL_TEXT 포함), 같은 섹션의 두 번째부터
    """
    gt_names = [f"{e['no']} {e['title']}" for e in gt_sections]
    seen: set[int] = set()
    tp_names, fp_items = [], []
    for index, title in enumerate(titles):
        info = {"caption": title, "index": index, "imagePath": None, "sectionOrder": index + 1}
        m = SECTION_TITLE_RE.match(title or "")
        match = None
        if m:
            no, got = int(m.group(1)), _norm(m.group(2))
            for i, e in enumerate(gt_sections):
                want = _norm(e["title"])
                if e["no"] == no and got and want and (got.startswith(want) or want.startswith(got)):
                    match = i
                    break
        if match is None:
            fp_items.append({**info, "reason": "정답에 없음"})
        elif match in seen:
            fp_items.append({**info, "reason": "중복"})
        else:
            seen.add(match)
            tp_names.append(gt_names[match])
    fn_names = [n for i, n in enumerate(gt_names) if i not in seen]
    return with_metrics({
        "gt": len(gt_names), "extracted": len(titles),
        "tp": len(tp_names), "fp": len(fp_items), "fn": len(fn_names),
        "abs_diff": abs(len(titles) - len(gt_names)),
        "tp_names": tp_names, "fp_items": fp_items, "fn_names": fn_names,
        "titles": titles,
    })


def _norm(text: str) -> str:
    return re.sub(r"[^a-z0-9]", "", text.lower())


def scored_kinds(paper_results: list[dict]) -> tuple[str, ...]:
    """채점된 종류. 섹션은 모든 논문에 섹션 정답이 있을 때만"""
    has_sections = bool(paper_results) and all("tp" in p.get(SECTIONS, {}) for p in paper_results)
    return KINDS + ((SECTIONS,) if has_sections else ())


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
    for kind in scored_kinds(paper_results):
        total = {k: 0 for k in ("gt", "extracted", "tp", "fp", "fn", "abs_diff")}
        for p in paper_results:
            for k in total:
                total[k] += p[kind][k]
        out[kind] = with_metrics(total)

    # 영역 판정 합계 (판정 대상 종류만)
    region_kinds = set.intersection(*(set(p.get("region", {})) for p in paper_results)) if paper_results else set()
    if region_kinds:
        out["region"] = {}
        for kind in sorted(region_kinds):
            items = [i for p in paper_results for i in p["region"][kind]["items"]]
            out["region"][kind] = summarize(items, sum(p["region"][kind]["gt"] for p in paper_results))
    return out


def fmt_ratio(value) -> str:
    return "-" if value is None else f"{value * 100:.1f}%"
