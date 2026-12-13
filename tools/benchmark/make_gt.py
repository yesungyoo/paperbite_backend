"""정답(ground truth) 만들기 — 백엔드(PDFBox)와 독립된 pdfplumber 추출

python tools/benchmark/make_gt.py --split dev

- 자동 결과: bench/gt/auto/{id}.json (매번 다시 만들 수 있음)
- 사람 정답: bench/gt/{id}.json (없을 때만 auto를 복사해 만듦. 이후엔 덮어쓰지 않음)
  표·그림 확인을 마치면 "reviewed": true, 섹션 확인을 마치면 "sections_reviewed": true 로 바꾼다.
- 사람 정답에 섹션이 없으면(섹션 채점 추가 전에 만든 정답) auto의 섹션만 채워 넣는다.
"""
import argparse
import re
from collections import Counter
from statistics import median

import pdfplumber

from common import (GT_AUTO_DIR, GT_DIR, add_select_args, canonical_name, load_config,
                    pdf_path, read_json, safe_id, select_papers, write_json)

# 줄 시작 캡션 후보 (넓게): 종류 + 선택적 부록 글자 + 번호(.번호) + 구분자
CAPTION_RE = re.compile(
    r"^(Figure|Fig\.?|FIGURE|FIG\.|Table|TABLE)\s*"
    r"(?:([A-Z])\.?\s*(?=\d))?"
    r"(\d+(?:\.\d+)*)\s*([:.|])(?!\d)\s*(.*)$")

# 참고문헌 제목 (공백 제거 후 비교, 앞 번호 허용)
REFS_RE = re.compile(r"^(?:\d+\.?|[IVXLC]+\.)?(REFERENCES|REFERENCE|BIBLIOGRAPHY)$")

# 섹션 제목: 번호(아라비아 1~2자리 또는 로마 숫자) + 대문자로 시작하는 제목. 하위 번호(1.1)는 제외
SECTION_RE = re.compile(r"^(\d{1,2}|[IVX]{1,5})\.?\s+([A-Z][^\n]{1,79})$")
SECTION_NUMBER_RE = re.compile(r"^(?:\d{1,2}|[IVX]{1,5})\.?$")
# 굵은 글꼴 이름 (CMBX: LaTeX 굵은 글꼴, Medi: Times 계열 굵은 글꼴)
BOLD_FONT_RE = re.compile(r"Bold|BX|Black|Heavy|Semibold|Medi|Demi", re.I)
# 본문 글자보다 이만큼(pt) 크면 제목 글자로 봄
HEADING_SIZE_GAP = 0.8
ROMAN = {"I": 1, "V": 5, "X": 10}

# 캡션이 아니라 본문 문장일 가능성 ("Table 6. In this table ...")
BODY_START_RE = re.compile(
    r"^(In|As|We|This|These|Here|It|Our|From|Compared|Similarly|Note|See|Also|"
    r"Moreover|However|Thus|For|Since|When|With)\b")


# ---------- 페이지 → 줄 조각 ----------

def page_segments(page, gcfg: dict, fonts: bool = False) -> list[dict]:
    """단어 좌표로 줄을 만들고, 단 사이처럼 크게 벌어진 곳에서 나눈 조각 목록

    fonts: 섹션 제목용. 글꼴 이름까지 읽고, 단어 간격을 좁게 보며(붙은 단어 분리),
           번호만 있는 조각은 뒤 조각과 떼지 않는다 ("1    Introduction")
    """
    words = page.extract_words(keep_blank_chars=False, use_text_flow=False,
                               x_tolerance=1.5 if fonts else 3,
                               extra_attrs=["size", "fontname"] if fonts else ["size"])
    words.sort(key=lambda w: (w["top"], w["x0"]))

    rows: list[list[dict]] = []
    row_mid = None
    for w in words:
        mid = (w["top"] + w["bottom"]) / 2
        if rows and abs(mid - row_mid) <= gcfg["line_tolerance_pt"]:
            rows[-1].append(w)
        else:
            rows.append([w])
            row_mid = mid

    segments = []
    for row in rows:
        row.sort(key=lambda w: w["x0"])
        gaps = [row[i + 1]["x0"] - row[i]["x1"] for i in range(len(row) - 1)]
        base = median(gaps) if len(gaps) >= 3 else 0
        limit = max(gcfg["column_gap_pt"], 3 * base)
        current = [row[0]]
        for w, gap in zip(row[1:], gaps):
            number_only = fonts and len(current) == 1 and SECTION_NUMBER_RE.match(current[0]["text"])
            same_heading = fonts and _bold(current[-1]) and _bold(w) and current[-1]["size"] == w["size"]
            # 제목과 옆 단 본문이 한 줄로 붙지 않도록 글자 크기가 바뀌는 곳에서 나눔 (작은 대문자처럼 붙은 글자는 제외)
            size_change = fonts and abs(current[-1]["size"] - w["size"]) >= 1.0 and gap > 6
            if size_change or (gap > limit and not (number_only or same_heading)):
                segments.append(_segment(page, current))
                current = [w]
            else:
                current.append(w)
        segments.append(_segment(page, current))

    # 2단 여부: 오른쪽 절반에서 시작하는 조각이 충분히 많으면 2단
    mid_x = page.width * 0.48
    right = sum(1 for s in segments if s["x0"] >= mid_x)
    two_col = len(segments) > 10 and right / len(segments) >= 0.25
    for s in segments:
        s["col"] = 1 if two_col and s["x0"] >= mid_x else 0
    segments.sort(key=lambda s: (s["col"], s["top"], s["x0"]))
    return segments


def _bold(word: dict) -> bool:
    return bool(BOLD_FONT_RE.search(word.get("fontname", "")))


def _segment(page, words: list[dict]) -> dict:
    return {
        "page": page.page_number,
        "x0": min(w["x0"] for w in words),
        "x1": max(w["x1"] for w in words),
        "top": min(w["top"] for w in words),
        "bottom": max(w["bottom"] for w in words),
        "text": " ".join(w["text"] for w in words),
        "size": max(w["size"] for w in words),
        "bold": sum(1 for w in words if _bold(w)) > len(words) / 2,
        "font": Counter(w.get("fontname", "") for w in words).most_common(1)[0][0],
        "chars": sum(len(w["text"]) for w in words),
    }


def is_refs_heading(text: str) -> bool:
    return bool(REFS_RE.match(re.sub(r"\s+", "", text).upper()))


def graphic_distance(page, bbox: list[float]) -> float:
    """캡션 줄과 가장 가까운 그림·선·사각형까지 거리(pt). 중복 후보 고를 때만 사용"""
    x0, top, x1, bottom = bbox
    best = float("inf")
    for o in page.images + page.rects + page.lines + page.curves:
        dx = max(o["x0"] - x1, x0 - o["x1"], 0)
        dy = max(o["top"] - bottom, top - o["bottom"], 0)
        best = min(best, (dx * dx + dy * dy) ** 0.5)
    return best


# ---------- 섹션 제목 ----------

def build_sections(pdf, end: dict | None, gcfg: dict) -> tuple[list[dict], list[dict]]:
    """본문(참고문헌 전)의 최상위 번호 섹션 제목과 검토 항목

    - 제목 글자: 본문 글자보다 큼 (큰 번호 제목이 하나도 없는 논문만 굵은 글꼴로 판단)
    - 번호는 1부터 1씩 (하나 건너뜀은 검토 항목). 1이 다시 나오면 앞은 목차로 보고 버림
    - 2번부터는 1번 제목과 글꼴·크기가 같아야 함 (그림 안의 굵은 글자 제외)
    - 번호 없는 큰 제목(Abstract, 부록 등)은 정답에 넣지 않고 검토 항목으로만 남김
    """
    segments = [seg for page in pdf.pages for seg in page_segments(page, gcfg, fonts=True)]
    if not segments:
        return [], []
    sizes = Counter()
    for seg in segments:
        sizes[round(seg["size"] * 2) / 2] += seg["chars"]
    body_size = sizes.most_common(1)[0][0]

    def before_end(seg):
        return end is None or (seg["page"], seg["col"], seg["top"]) < (end["page"], end["col"], end["top"])

    candidates = []
    for seg in segments:
        if not before_end(seg):
            break
        text = _join_small_caps(re.sub(r"\s+", " ", seg["text"]).strip())
        larger = seg["size"] >= body_size + HEADING_SIZE_GAP
        if seg["bold"] or larger:
            candidates.append((seg, text, larger, SECTION_RE.match(text)))
    use_size = any(larger and m for _, _, larger, m in candidates)

    sections, review, unnumbered = [], [], []
    for seg, text, larger, m in candidates:
        if not m:
            if larger and seg["bold"] and len(text.split()) <= 6 and text[:1].isupper() and not CAPTION_RE.match(text):
                unnumbered.append({"title": text, "page": seg["page"]})
            continue
        if use_size and not larger:
            continue
        no = _section_no(m.group(1))
        entry = {"no": no, "title": m.group(2).strip(), "page": seg["page"]}
        if sections and no != 1 and not _same_style(sections[0]["_seg"], seg):
            review.append({"name": None, "page": seg["page"], "reason": "1번 제목과 글꼴이 다른 번호 제목 후보",
                           "text": text})
            continue
        entry["_seg"] = seg
        last = sections[-1]["no"] if sections else 0
        if no == 1 and sections:
            review.append({"name": None, "page": sections[0]["page"],
                           "reason": f"섹션 1이 다시 나옴: 앞의 {len(sections)}개는 목차로 보고 버림"})
            sections = [entry]
        elif no == last + 1:
            sections.append(entry)
        elif no == last + 2:
            sections.append(entry)
            review.append({"name": f"섹션 {last + 1}", "page": seg["page"], "reason": "섹션 번호가 비어 있음"})
        else:
            review.append({"name": None, "page": seg["page"], "reason": "번호 순서 밖 제목 후보", "text": text})
    for entry in sections:
        del entry["_seg"]
    for u in unnumbered:
        review.append({"name": None, "page": u["page"], "reason": "번호 없는 제목 후보 (정답에 넣지 않음)",
                       "text": u["title"]})
    return sections, review


def _same_style(a: dict, b: dict) -> bool:
    return a["font"] == b["font"] and abs(a["size"] - b["size"]) <= 0.6


def _section_no(token: str) -> int:
    if token.isdigit():
        return int(token)
    total = 0
    for i, ch in enumerate(token):
        value = ROMAN[ch]
        total += -value if i + 1 < len(token) and ROMAN[token[i + 1]] > value else value
    return total


def _join_small_caps(text: str) -> str:
    """작은 대문자 제목 붙이기 (I NTRODUCTION → INTRODUCTION)"""
    return re.sub(r"\b([A-Z]) ([A-Z]{2,})\b", r"\1\2", text)


# ---------- 정답 생성 ----------

def build_auto_gt(pdf_file, gcfg: dict) -> dict:
    candidates, refs_hits = [], []
    with pdfplumber.open(pdf_file) as pdf:
        first = pdf.pages[0]
        page_size = [round(float(first.width), 1), round(float(first.height), 1)]
        for page in pdf.pages:
            for seg in page_segments(page, gcfg):
                if is_refs_heading(seg["text"]):
                    refs_hits.append(seg)
                m = CAPTION_RE.match(seg["text"])
                if not m:
                    continue
                kind = "table" if m.group(1).lower() == "table" else "figure"
                letter, number, sep, rest = m.group(2), m.group(3), m.group(4), m.group(5)
                name = canonical_name(f"{'Table' if kind == 'table' else 'Figure'} "
                                      f"{letter + '.' if letter else ''}{number}")
                bodyish = sep == "." and bool(rest) and (
                    rest[0].islower() or bool(BODY_START_RE.match(rest)))
                candidates.append({
                    "kind": kind, "name": name, "page": seg["page"], "col": seg["col"],
                    "top": seg["top"], "sep": sep, "bodyish": bodyish,
                    "text": seg["text"][:100],
                    "bbox": [round(seg["x0"], 1), round(seg["top"], 1),
                             round(seg["x1"], 1), round(seg["bottom"], 1)],
                })

        review = []
        end = refs_hits[0] if refs_hits else None
        if not end:
            review.append({"name": None, "page": None, "reason": "참고문헌 제목 못 찾음 (전체를 본문으로 봄)"})
        elif len(refs_hits) > 1:
            pages = ", ".join(str(h["page"]) for h in refs_hits)
            review.append({"name": None, "page": end["page"],
                           "reason": f"참고문헌 제목 후보 여러 개 (p.{pages}), 첫 번째 사용"})

        def before_end(c):
            return end is None or (c["page"], c["col"], c["top"]) < (end["page"], end["col"], end["top"])

        body = [c for c in candidates if before_end(c)]
        after = [c for c in candidates if not before_end(c)]

        result = {"tables": [], "figures": []}
        for kind, key in (("table", "tables"), ("figure", "figures")):
            groups: dict[str, list[dict]] = {}
            for c in body:
                if c["kind"] == kind:
                    groups.setdefault(c["name"], []).append(c)
            for name, group in groups.items():
                if len(group) == 1:
                    chosen = group[0]
                    if chosen["bodyish"]:
                        review.append({"name": name, "page": chosen["page"],
                                       "reason": "본문 문장일 수 있음", "text": chosen["text"]})
                else:
                    # 본문 문장 같지 않고 그림·선에 가까운 후보 우선
                    for c in group:
                        c["dist"] = graphic_distance(pdf.pages[c["page"] - 1], c["bbox"])
                    chosen = min(group, key=lambda c: (c["bodyish"], c["dist"], c["page"]))
                    for c in group:
                        review.append({
                            "name": name, "page": c["page"],
                            "reason": f"같은 이름 {len(group)}번" + (" (선택)" if c is chosen else ""),
                            "text": c["text"]})
                result[key].append({"name": name, "page": chosen["page"], "bbox": chosen["bbox"]})
            result[key].sort(key=lambda e: _order_key(e["name"]))
            review.extend(_number_gaps(kind, [e["name"] for e in result[key]]))

        sections, section_review = build_sections(pdf, end, gcfg)

    return {
        "page_size_pt": page_size,
        "body_end_page": end["page"] if end else None,
        "body_end": {"page": end["page"], "col": end["col"], "top": round(end["top"], 1)} if end else None,
        "tables": result["tables"],
        "figures": result["figures"],
        "sections": sections,
        "review": review,
        "section_review": section_review,
        "excluded_after_refs": [{"name": c["name"], "page": c["page"]} for c in after],
    }


def _order_key(name: str):
    label = name.split(" ", 1)[1]
    parts = label.split(".")
    letter = parts[0] if parts[0].isalpha() else ""
    nums = [int(p) for p in parts if p.isdigit()]
    return (letter, nums)


def _number_gaps(kind: str, names: list[str]) -> list[dict]:
    """본문 번호(부록·하위 번호 제외)가 비어 있으면 검토 대상"""
    nums = sorted({int(n.split(" ")[1]) for n in names if n.split(" ")[1].isdigit()})
    if not nums:
        return []
    label = "Table" if kind == "table" else "Figure"
    missing = sorted(set(range(1, nums[-1] + 1)) - set(nums))
    return [{"name": f"{label} {n}", "page": None, "reason": "번호가 비어 있음 (못 찾았거나 원래 없음)"}
            for n in missing]


# ---------- 사람 정답 관리 ----------

def gt_paths(arxiv_id: str):
    sid = safe_id(arxiv_id)
    return GT_AUTO_DIR / f"{sid}.json", GT_DIR / f"{sid}.json"


def ensure_gt(cfg: dict, arxiv_id: str, force: bool = False, quiet: bool = False) -> tuple[dict | None, str]:
    """사람 정답을 돌려줌. 상태: ok | created | no_pdf"""
    auto_path, human_path = gt_paths(arxiv_id)
    # 섹션 채점 추가 전에 만든 auto는 다시 만든다
    stale = auto_path.exists() and "sections" not in read_json(auto_path)
    if force or stale or not auto_path.exists():
        pdf_file = pdf_path(cfg, arxiv_id)
        if not pdf_file.exists():
            if human_path.exists():
                return read_json(human_path), "ok"
            return None, "no_pdf"
        auto = {"arxiv_id": arxiv_id, "generated_by": "make_gt.py", **build_auto_gt(pdf_file, cfg["gt"])}
        write_json(auto_path, auto)
    auto = read_json(auto_path)

    if human_path.exists():
        human = read_json(human_path)
        if "sections" not in human and "sections" in auto:
            # 섹션 채점 추가 전에 만든 정답: 표·그림은 그대로 두고 섹션만 채움
            human.update(sections=auto["sections"], section_review=auto.get("section_review", []),
                         sections_reviewed=False)
            write_json(human_path, human)
        if not quiet:
            _print_diff(arxiv_id, auto, human)
        return human, "ok"

    human = {"arxiv_id": arxiv_id, "reviewed": False, "sections_reviewed": False,
             **{k: v for k, v in auto.items() if k != "arxiv_id"}}
    write_json(human_path, human)
    return human, "created"


def _print_diff(arxiv_id: str, auto: dict, human: dict) -> None:
    for key in ("tables", "figures"):
        a = {e["name"] for e in auto[key]}
        h = {e["name"] for e in human[key]}
        if a != h:
            print(f"    [{arxiv_id}] auto와 사람 정답 차이 ({key}): "
                  f"auto만 {sorted(a - h) or '-'} / 사람만 {sorted(h - a) or '-'}")


def needs_review(gt: dict) -> bool:
    return not gt.get("reviewed", False)


def sections_need_review(gt: dict) -> bool:
    return not gt.get("sections_reviewed", False)


def main():
    parser = argparse.ArgumentParser(description="pdfplumber로 표·그림·섹션 정답 생성")
    add_select_args(parser)
    parser.add_argument("--force", action="store_true", help="auto 정답을 다시 생성 (사람 정답은 그대로)")
    args = parser.parse_args()
    cfg = load_config()

    pending = []
    for p in select_papers(args.split, args.ids):
        aid = p["arxiv_id"]
        gt, status = ensure_gt(cfg, aid, force=args.force)
        if status == "no_pdf":
            print(f"  -- {aid} {p['name']}: PDF 없음 ({pdf_path(cfg, aid)}) → download.py 먼저")
            continue
        flag = ""
        if status == "created":
            flag = "  ← 새로 만듦, 검토 필요"
        elif needs_review(gt) or sections_need_review(gt):
            flag = "  ← 검토 필요" + (" (섹션)" if not needs_review(gt) else "")
        review_n = len(gt.get("review", [])) + len(gt.get("section_review", []))
        print(f"  {aid:<11} {p['name']:<12} 표 {len(gt['tables']):>3}  그림 {len(gt['figures']):>3}  "
              f"섹션 {len(gt.get('sections', [])):>2}  본문 끝 p.{gt.get('body_end_page')}  검토 항목 {review_n}{flag}")
        if needs_review(gt) or sections_need_review(gt):
            pending.append(aid)

    if pending:
        print(f"\n검토 필요 {len(pending)}편: bench/gt/{{id}}.json 확인 후 "
              f"\"reviewed\": true (표·그림), \"sections_reviewed\": true (섹션) 로 변경")
        print("  " + " ".join(pending))


if __name__ == "__main__":
    main()
