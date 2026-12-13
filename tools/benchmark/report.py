"""보고서 생성: report.md, review.html (summary.json은 run.py에서 저장)"""
import base64
import html
import io
from pathlib import Path

from PIL import Image

from scoring import KINDS, SECTIONS, fmt_ratio

KIND_KO = {"tables": "표", "figures": "그림", "sections": "섹션"}


# ---------- 사람 측정값 비교 ----------

def expected_check(papers: list[dict], expected: dict | None) -> dict | None:
    if not expected:
        return None
    by_id = {p["arxiv_id"]: p for p in papers}
    groups = []
    for g in expected.get("groups", []):
        members = [by_id[i] for i in g["ids"] if i in by_id and by_id[i]["status"] == "ok"]
        if len(members) != len(g["ids"]):
            groups.append({"label": g["label"], "skipped": "측정 안 된 논문 있음"})
            continue
        rows = []
        for kind in KINDS:
            auto_tp = sum(p[kind]["tp"] for p in members)
            auto_gt = sum(p[kind]["gt"] for p in members)
            exp = g[kind]
            known = [k for k in expected.get("known_wrong_region", [])
                     if k["kind"] == kind and k["arxiv_id"] in g["ids"]
                     and k["caption"] in by_id[k["arxiv_id"]][kind]["tp_names"]]
            if auto_gt != exp["gt"]:
                verdict = f"정답 개수 다름 ({auto_gt - exp['gt']:+d}) → 정답 파일(bench/gt) 확인 필요"
            elif auto_tp == exp["tp"]:
                verdict = "일치"
            elif auto_tp - exp["tp"] == len(known):
                verdict = f"영역 오류 {len(known)}건이 자동 측정에선 정탐 (예상된 차이)"
            else:
                verdict = f"정탐 차이 {auto_tp - exp['tp']:+d} → 짝짓기 규칙 또는 추출 결과 확인 (논문별 표 참고)"
            rows.append({"kind": kind, "auto_tp": auto_tp, "auto_gt": auto_gt,
                         "exp_tp": exp["tp"], "exp_gt": exp["gt"], "verdict": verdict})
        groups.append({"label": g["label"], "rows": rows})

    known_rows = []
    for k in expected.get("known_wrong_region", []):
        p = by_id.get(k["arxiv_id"])
        if not p or p["status"] != "ok":
            continue
        flagged = [s for s in p["suspicious"] if s["kind"] == k["kind"] and s["caption"] == k["caption"]]
        known_rows.append({
            **k, "name": p["name"],
            "matched": k["caption"] in p[k["kind"]]["tp_names"],
            "flagged": bool(flagged),
            "reasons": flagged[0]["reasons"] if flagged else [],
        })
    return {"groups": groups, "known_wrong_region": known_rows}


# ---------- report.md ----------

def write_markdown(summary: dict, path: Path) -> None:
    lines = [f"# 표·그림·섹션 추출 측정: {summary['tag']}", "",
             f"- 일시: {summary['created_at']}",
             f"- 서버: {summary['server_url']}",
             f"- 대상: {len(summary['papers'])}편 "
             f"(채점 {sum(p['status'] == 'ok' for p in summary['papers'])}편)",
             "- 짝짓기: caption 이름 기준. 영역이 틀린 경우는 아래 의심 목록과 review.html로 확인",
             "- 섹션: 번호와 제목 기준 (두 줄 제목이 잘린 경우는 앞부분이 같으면 정탐)", ""]

    lines += ["## split별 합계", "",
              "| split | 종류 | 정탐/정답 | 추출 | 오탐 | 정밀도 | 재현율 | 개수 오차율 | 논문 | 시간(s) |",
              "|---|---|---|---|---|---|---|---|---|---|"]
    for split, agg in summary["splits"].items():
        for kind in KINDS + (SECTIONS,):
            if kind not in agg:
                continue
            s = agg[kind]
            lines.append(f"| {split} | {KIND_KO[kind]} | {s['tp']}/{s['gt']} | {s['extracted']} | {s['fp']} | "
                         f"{fmt_ratio(s['precision'])} | {fmt_ratio(s['recall'])} | "
                         f"{fmt_ratio(s['count_error'])} | {agg['papers']} | {agg['elapsed_sec']} |")
    lines.append("")

    ec = summary.get("expected_check")
    if ec:
        lines += ["## 사람 측정값과 비교", "",
                  "| 그룹 | 종류 | 자동 정탐/정답 | 사람 정탐/정답 | 판단 |", "|---|---|---|---|---|"]
        for g in ec["groups"]:
            if "skipped" in g:
                lines.append(f"| {g['label']} | - | - | - | {g['skipped']} |")
                continue
            for r in g["rows"]:
                lines.append(f"| {g['label']} | {KIND_KO[r['kind']]} | {r['auto_tp']}/{r['auto_gt']} | "
                             f"{r['exp_tp']}/{r['exp_gt']} | {r['verdict']} |")
        if ec["known_wrong_region"]:
            lines += ["", "사람이 영역 오류로 센 항목:", ""]
            for k in ec["known_wrong_region"]:
                state = "정탐으로 잡힘" if k["matched"] else "정탐 아님"
                flag = f"의심 표시됨 ({'; '.join(k['reasons'])})" if k["flagged"] else "의심 표시 안 됨 → 눈 확인 필요"
                lines.append(f"- {k['name']} {k['caption']}: {state}, {flag}")
        lines.append("")

    lines += ["## 논문별", "",
              "| arXiv | 이름 | split | 표 정탐/정답 | 표 오탐 | 그림 정탐/정답 | 그림 오탐 | 섹션 정탐/정답 | 섹션 오탐 "
              "| 의심 | 시간(s) | 상태 |",
              "|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for p in summary["papers"]:
        if p["status"] != "ok":
            lines.append(f"| {p['arxiv_id']} | {p['name']} | {p['split']} | - | - | - | - | - | - | - | "
                         f"{p.get('elapsed_sec') or '-'} | {p['status']}: {p.get('error', '')} |")
            continue
        t, f, s = p["tables"], p["figures"], p.get(SECTIONS, {})
        sec = (f"{s['tp']}/{s['gt']} | {s['fp']}") if "tp" in s else "- | -"
        state = ", ".join(x for x, pending in (("표·그림 정답 검토 전", not p["gt_reviewed"]),
                                               ("섹션 정답 검토 전", not p.get("sections_reviewed", True))) if pending)
        lines.append(f"| {p['arxiv_id']} | {p['name']} | {p['split']} | {t['tp']}/{t['gt']} | {t['fp']} | "
                     f"{f['tp']}/{f['gt']} | {f['fp']} | {sec} | {len(p['suspicious'])} | {p['elapsed_sec']} | {state} |")
    lines.append("")

    details = []
    for p in summary["papers"]:
        if p["status"] != "ok":
            continue
        parts = []
        for kind in KINDS + ((SECTIONS,) if "tp" in p.get(SECTIONS, {}) else ()):
            s = p[kind]
            if s["fn_names"]:
                parts.append(f"  - {KIND_KO[kind]} 놓침: {', '.join(s['fn_names'])}")
            if s["fp_items"]:
                fps = ", ".join(f"{i['caption'] or 'null'}({i['reason']})" for i in s["fp_items"])
                parts.append(f"  - {KIND_KO[kind]} 오탐: {fps}")
        if parts:
            details += [f"- **{p['name']}** ({p['arxiv_id']})", *parts]
    if details:
        lines += ["### 놓친 것·오탐", "", *details, ""]

    lines += ["## 의심 이미지", ""]
    sus = [(p, s) for p in summary["papers"] if p["status"] == "ok" for s in p["suspicious"]]
    if sus:
        lines += ["| 논문 | 종류 | caption | 크기 | 이유 | 경로 |", "|---|---|---|---|---|---|"]
        for p, s in sus:
            size = "×".join(map(str, s.get("size", []))) or "-"
            lines.append(f"| {p['name']} | {KIND_KO[s['kind']]} | {s['caption'] or 'null'} | {size} | "
                         f"{'; '.join(s['reasons'])} | {s['imagePath'] or '-'} |")
    else:
        lines.append("없음")
    lines.append("")

    lines += ["## 정답 검토 필요", ""]
    pending = [p for p in summary["papers"]
               if p.get("gt_reviewed") is False or p.get("sections_reviewed") is False]
    if pending:
        for p in pending:
            keys = [k for k, todo in (("\"reviewed\": true", p.get("gt_reviewed") is False),
                                      ("\"sections_reviewed\": true", p.get("sections_reviewed") is False)) if todo]
            lines.append(f"- {p['name']} ({p['arxiv_id']}): bench/gt/{p['arxiv_id']}.json 확인 후 {', '.join(keys)}")
            reviews = (p.get("gt_review", []) if p.get("gt_reviewed") is False else []) + \
                      (p.get("section_review", []) if p.get("sections_reviewed") is False else [])
            for r in reviews:
                where = f"p.{r['page']}" if r.get("page") else ""
                text = f" — `{r['text']}`" if r.get("text") else ""
                lines.append(f"  - {r.get('name') or ''} {where} {r['reason']}{text}")
    else:
        lines.append("없음")
    lines.append("")

    lines += ["## 추출한 섹션 제목", ""]
    for p in summary["papers"]:
        sec = p.get(SECTIONS)
        if sec is not None:
            titles = " / ".join(sec["titles"]) if sec["titles"] else "-"
            lines.append(f"- **{p['name']}** {len(sec['titles'])}개: {titles}")
    lines.append("")

    path.write_text("\n".join(lines), encoding="utf-8", newline="\n")


# ---------- review.html ----------

def _img_data_uri(img: Image.Image, max_px: int) -> str:
    img = img.convert("RGB")
    img.thumbnail((max_px, max_px))
    buf = io.BytesIO()
    img.save(buf, format="JPEG", quality=80)
    return "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode("ascii")


def _card(src: str | None, title: str, sub: str) -> str:
    body = f'<img src="{src}" loading="lazy">' if src else '<div class="noimg">이미지 없음</div>'
    return (f'<figure>{body}<figcaption><b>{html.escape(title)}</b>'
            f'<br><span>{html.escape(sub)}</span></figcaption></figure>')


def write_html(summary: dict, path: Path, storage_dir: Path, pdf_dir_fn, hcfg: dict) -> None:
    import pdfplumber   # 페이지 렌더링

    known = {(k["arxiv_id"], k["kind"], k["caption"])
             for k in (summary.get("expected_check") or {}).get("known_wrong_region", [])}
    sections = []
    for p in summary["papers"]:
        if p["status"] != "ok":
            continue
        missed = [(kind, n) for kind in KINDS for n in p[kind]["fn_names"]]
        cards = {}   # imagePath → (제목, 이유들)
        for kind in KINDS:
            for i in p[kind]["fp_items"]:
                key = i["imagePath"] or f"{kind}-{i['index']}"
                cards.setdefault(key, [f"{KIND_KO[kind]} {i['caption'] or 'null'}", []])[1].append("오탐: " + i["reason"])
        for s in p["suspicious"]:
            key = s["imagePath"] or f"{s['kind']}-{s['index']}"
            cards.setdefault(key, [f"{KIND_KO[s['kind']]} {s['caption'] or 'null'}", []])[1].extend(s["reasons"])
        for s in p.get("images", []):
            if (p["arxiv_id"], s["kind"], s["caption"]) in known:
                key = s["imagePath"] or f"{s['kind']}-{s['index']}"
                cards.setdefault(key, [f"{KIND_KO[s['kind']]} {s['caption']}", []])[1].append("사람 확인: 영역 오류")
        if not missed and not cards:
            continue

        parts = [f'<section><h2>{html.escape(p["name"])} <small>{p["arxiv_id"]}</small></h2>']
        if missed:
            parts.append("<h3>놓친 캡션 (정답 페이지)</h3><div class='grid'>")
            entries = {e["name"]: e for kind in KINDS for e in p["gt_entries"][kind]}
            pdf_file = pdf_dir_fn(p["arxiv_id"])
            pdf = pdfplumber.open(pdf_file) if pdf_file.exists() else None
            try:
                for kind, name in missed:
                    e = entries.get(name, {})
                    src = None
                    if pdf and e.get("page"):
                        page_img = pdf.pages[e["page"] - 1].to_image(resolution=hcfg["page_thumb_dpi"])
                        if e.get("bbox"):
                            page_img.draw_rect(e["bbox"], stroke=(220, 0, 0), fill=(255, 0, 0, 50), stroke_width=3)
                        src = _img_data_uri(page_img.annotated, 10_000)
                    parts.append(_card(src, name, f"p.{e.get('page', '?')}"))
            finally:
                if pdf:
                    pdf.close()
            parts.append("</div>")
        if cards:
            parts.append("<h3>오탐·의심 (추출 이미지)</h3><div class='grid'>")
            for key, (title, reasons) in cards.items():
                src = None
                img_path = storage_dir / key
                if "/" in key and img_path.exists():
                    with Image.open(img_path) as im:
                        src = _img_data_uri(im, hcfg["thumb_max_px"])
                parts.append(_card(src, title, " · ".join(reasons)))
            parts.append("</div>")
        parts.append("</section>")
        sections.append("".join(parts))

    body = "".join(sections) or "<p>볼 항목 없음</p>"
    doc = f"""<!DOCTYPE html>
<html lang="ko"><head><meta charset="utf-8"><title>review {html.escape(summary['tag'])}</title>
<style>
body{{font-family:system-ui,'Malgun Gothic',sans-serif;margin:24px;color:#222;background:#fafafa}}
h1{{font-size:20px}} h2{{font-size:17px;border-bottom:1px solid #ddd;padding-bottom:4px;margin-top:32px}}
h2 small{{color:#888;font-weight:normal}} h3{{font-size:14px;color:#555}}
.grid{{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:12px}}
figure{{margin:0;background:#fff;border:1px solid #e2e2e2;border-radius:6px;padding:8px}}
figure img{{width:100%;height:auto;display:block;border:1px solid #f0f0f0}}
figcaption{{font-size:12px;margin-top:6px}} figcaption span{{color:#b33}}
.noimg{{height:80px;display:flex;align-items:center;justify-content:center;color:#aaa;background:#f4f4f4}}
</style></head><body>
<h1>표·그림 추출 확인: {html.escape(summary['tag'])}</h1>
<p>놓친 캡션은 정답 페이지(빨간 상자 = 캡션 위치), 오탐·의심은 서버가 잘라낸 이미지.</p>
{body}
</body></html>
"""
    path.write_text(doc, encoding="utf-8", newline="\n")
