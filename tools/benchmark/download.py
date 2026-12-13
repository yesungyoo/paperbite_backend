"""arXiv PDF 내려받기 (캐시에 없는 것만)

python tools/benchmark/download.py --split all
"""
import argparse
import sys
import time

import requests

from common import add_select_args, load_config, pdf_path, select_papers


def network_ok(cfg: dict) -> bool:
    """arXiv 연결 가능 여부 (막혀 있으면 내려받기 시도 안 함)"""
    try:
        requests.head(cfg["download"]["base_url"], timeout=10,
                      headers={"User-Agent": cfg["download"]["user_agent"]})
        return True
    except requests.RequestException as e:
        print(f"arXiv에 연결할 수 없음: {e.__class__.__name__}")
        return False


def download_one(cfg: dict, arxiv_id: str) -> tuple[bool, str]:
    dcfg = cfg["download"]
    target = pdf_path(cfg, arxiv_id)
    tmp = target.with_suffix(".part")
    try:
        resp = requests.get(dcfg["base_url"] + arxiv_id, timeout=dcfg["timeout"],
                            headers={"User-Agent": dcfg["user_agent"]})
    except requests.RequestException as e:
        return False, f"요청 실패: {e.__class__.__name__}"
    if resp.status_code != 200:
        return False, f"HTTP {resp.status_code}"
    if not resp.content.startswith(b"%PDF"):
        # arXiv가 캡차·안내 HTML을 주는 경우
        return False, "PDF 아님 (%PDF로 시작하지 않음)"
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp.write_bytes(resp.content)
    tmp.replace(target)
    return True, f"{len(resp.content) / 1024:.0f} KB"


def main():
    parser = argparse.ArgumentParser(description="arXiv PDF 캐시 채우기")
    add_select_args(parser)
    args = parser.parse_args()
    cfg = load_config()

    papers = select_papers(args.split, args.ids)
    missing = [p for p in papers if not pdf_path(cfg, p["arxiv_id"]).exists()]
    print(f"캐시: {cfg['pdf_dir']}  대상 {len(papers)}편, 없는 것 {len(missing)}편")
    if not missing:
        return
    if not network_ok(cfg):
        print("네트워크가 막혀 있어 내려받기를 하지 않음. PDF를 캐시 폴더에 직접 넣을 것")
        sys.exit(1)

    failed = []
    for i, p in enumerate(missing):
        if i > 0:
            time.sleep(cfg["download"]["interval"])   # arXiv 요청 간격
        ok, msg = download_one(cfg, p["arxiv_id"])
        print(f"  {'OK ' if ok else 'ERR'} {p['arxiv_id']} {p['name']}: {msg}")
        if not ok:
            failed.append(p["arxiv_id"])

    if failed:
        print(f"실패 {len(failed)}편: {' '.join(failed)}")
        sys.exit(1)


if __name__ == "__main__":
    main()
