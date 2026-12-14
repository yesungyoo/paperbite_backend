"""측정 실행: 서버 업로드 API 호출 → 정답과 비교 → 보고서

python tools/benchmark/run.py --split dev --tag baseline
python tools/benchmark/run.py --tag baseline --rescore   (저장된 응답으로 다시 채점만)
"""
import argparse
import sys
import time
from datetime import datetime
from pathlib import Path

import requests

from common import (RUNS_DIR, TOOL_DIR, add_select_args, load_config, pdf_path, read_json,
                    safe_id, select_papers, write_json)
from make_gt import ensure_gt, needs_review, sections_need_review
from report import KIND_KO, expected_check, write_html, write_markdown
from scoring import KINDS, SECTIONS, aggregate, score_kind, score_sections
from suspicious import check_images
from verdicts import region_items, summarize

SERVER_GUIDE = """서버에 연결할 수 없음: {url}
저장소 루트에서 서버를 먼저 띄울 것 (AI 서버는 꺼져 있어도 됨):
  .\\gradlew.bat bootRun --args="--spring.profiles.active=dev"
"""


def server_up(url: str) -> bool:
    try:
        requests.get(url, timeout=5)   # 404여도 떠 있는 것
        return True
    except requests.RequestException:
        return False


def upload(cfg: dict, arxiv_id: str) -> tuple[dict, dict]:
    """(응답 본문, 메타) 반환"""
    started = time.perf_counter()
    try:
        resp = requests.post(cfg["server_url"] + cfg["upload_path"],
                             json={"url": f"arXiv:{arxiv_id}"}, timeout=cfg["request_timeout"])
    except requests.RequestException as e:
        elapsed = round(time.perf_counter() - started, 2)
        return {}, {"status_code": None, "elapsed_sec": elapsed, "error": f"요청 실패: {e.__class__.__name__}"}
    elapsed = round(time.perf_counter() - started, 2)
    try:
        body = resp.json()
    except ValueError:
        body = {"_raw": resp.text[:2000]}
    meta = {"status_code": resp.status_code, "elapsed_sec": elapsed}
    if resp.status_code != 200:
        meta["error"] = f"HTTP {resp.status_code} {body.get('code', '') if isinstance(body, dict) else ''}".strip()
    return body, meta


def find_parse(body: dict) -> dict | None:
    """응답에서 파싱 결과 찾기 (arXiv 업로드: analysis.parse)"""
    if not isinstance(body, dict):
        return None
    for candidate in (body.get("analysis", {}).get("parse") if isinstance(body.get("analysis"), dict) else None,
                      body.get("parse"), body):
        if isinstance(candidate, dict) and ("tables" in candidate or "figures" in candidate):
            return candidate
    return None


def evaluate(cfg: dict, paper: dict, body: dict, meta: dict, gt: dict | None) -> dict:
    result = {"arxiv_id": paper["arxiv_id"], "name": paper["name"], "split": paper["split"],
              "elapsed_sec": meta.get("elapsed_sec"), "status_code": meta.get("status_code")}
    if meta.get("error"):
        return {**result, "status": "error", "error": meta["error"]}
    parse = find_parse(body)
    if parse is None:
        return {**result, "status": "error", "error": "응답에서 tables/figures를 찾지 못함"}

    titles = [s.get("title") or "" for s in parse.get("sections") or []]
    result[SECTIONS] = {"count": len(titles), "titles": titles}
    if gt is None:
        return {**result, "status": "no_gt", "error": "정답 없음 (PDF 없음)"}
    if "sections" in gt:
        result[SECTIONS] = score_sections(titles, gt["sections"])

    for kind in KINDS:
        result[kind] = score_kind(parse.get(kind) or [], gt.get(kind, []))
    images, flagged = check_images(parse, Path(cfg["storage_dir"]), cfg["suspicious"], gt.get("page_size_pt"))
    result["region"] = {}
    for kind in cfg["region_kinds"]:
        items = region_items(paper["arxiv_id"], kind, images, result[kind]["tp_names"])
        result["region"][kind] = {**summarize(items, result[kind]["gt"]), "items": items}
    result.update(
        status="ok", images=images, suspicious=flagged,
        gt_reviewed=not needs_review(gt), gt_review=gt.get("review", []),
        sections_reviewed=not sections_need_review(gt), section_review=gt.get("section_review", []),
        gt_entries={k: gt.get(k, []) for k in KINDS},
    )
    return result


def main():
    parser = argparse.ArgumentParser(description="표·그림·섹션 추출 측정")
    add_select_args(parser)
    parser.add_argument("--tag", default=datetime.now().strftime("%Y%m%d-%H%M%S"), help="실행 이름 (결과 폴더)")
    parser.add_argument("--rescore", action="store_true", help="서버 호출 없이 저장된 응답으로 다시 채점")
    parser.add_argument("--server", help="서버 주소 (기본: 설정값)")
    args = parser.parse_args()
    cfg = load_config()
    if args.server:
        cfg["server_url"] = args.server.rstrip("/")

    papers = select_papers(args.split, args.ids)
    run_dir = RUNS_DIR / args.tag
    run_dir.mkdir(parents=True, exist_ok=True)

    if not args.rescore and not server_up(cfg["server_url"]):
        print(SERVER_GUIDE.format(url=cfg["server_url"]))
        sys.exit(1)

    results = []
    for n, paper in enumerate(papers, 1):
        aid = paper["arxiv_id"]
        resp_file = run_dir / f"{safe_id(aid)}.response.json"
        meta_file = run_dir / f"{safe_id(aid)}.meta.json"
        gt, gt_status = ensure_gt(cfg, aid, quiet=True)
        if gt_status == "created":
            print(f"  정답 새로 만듦, 검토 필요: bench/gt/{safe_id(aid)}.json")

        if args.rescore:
            if not resp_file.exists():
                print(f"[{n}/{len(papers)}] {aid} {paper['name']}: 저장된 응답 없음, 건너뜀")
                continue
            body, meta = read_json(resp_file), read_json(meta_file) if meta_file.exists() else {}
        else:
            if n > 1:
                time.sleep(cfg["upload_interval"])   # 서버가 arXiv 호출
            print(f"[{n}/{len(papers)}] {aid} {paper['name']} 요청 중...", flush=True)
            body, meta = upload(cfg, aid)
            write_json(resp_file, body)
            write_json(meta_file, meta)

        r = evaluate(cfg, paper, body, meta, gt)
        results.append(r)
        if r["status"] == "ok":
            t, f, s = r["tables"], r["figures"], r[SECTIONS]
            sec = f"  섹션 {s['tp']}/{s['gt']} (오탐 {s['fp']})" if "tp" in s else ""
            region = "".join(f"  {KIND_KO[k]} 영역 정상 {g['CORRECT']}/{g['gt']}"
                             + (f" (판정 필요 {g['pending']})" if g["pending"] else "")
                             for k, g in r["region"].items())
            print(f"    {r['elapsed_sec']}s  표 {t['tp']}/{t['gt']} (오탐 {t['fp']})  "
                  f"그림 {f['tp']}/{f['gt']} (오탐 {f['fp']}){sec}  의심 {len(r['suspicious'])}{region}")
        else:
            print(f"    {r['status']}: {r.get('error')}")

    scored = [r for r in results if r["status"] == "ok"]
    splits = {}
    for split in ("dev", "test"):
        group = [r for r in scored if r["split"] == split]
        if group:
            splits[split] = aggregate(group)
    if scored:
        splits["all"] = aggregate(scored)

    expected_file = TOOL_DIR / "expected.json"
    summary = {
        "tag": args.tag,
        "created_at": datetime.now().isoformat(timespec="seconds"),
        "server_url": cfg["server_url"],
        "suspicious_config": cfg["suspicious"],
        "splits": splits,
        "papers": results,
    }
    summary["expected_check"] = expected_check(results, read_json(expected_file) if expected_file.exists() else None)

    write_json(run_dir / "summary.json", summary)
    write_markdown(summary, run_dir / "report.md")
    write_html(summary, run_dir / "review.html", Path(cfg["storage_dir"]),
               lambda aid: pdf_path(cfg, aid), cfg["review_html"])

    print()
    for split, agg in splits.items():
        t, f = agg["tables"], agg["figures"]
        s = agg.get(SECTIONS)
        sec = f"  섹션 {s['tp']}/{s['gt']} 오탐 {s['fp']}" if s else ""
        sec += "".join(f"  {KIND_KO[k]} 영역 정상 {g['CORRECT']}/{g['gt']}"
                       + (f" (판정 필요 {g['pending']})" if g["pending"] else "")
                       for k, g in agg.get("region", {}).items())
        print(f"  {split:<4} 표 {t['tp']}/{t['gt']} 오탐 {t['fp']}  그림 {f['tp']}/{f['gt']} 오탐 {f['fp']}{sec}  "
              f"({agg['papers']}편, {agg['elapsed_sec']}s)")
    print(f"\n보고서: {run_dir / 'report.md'}\n확인용: {run_dir / 'review.html'}")


if __name__ == "__main__":
    main()
