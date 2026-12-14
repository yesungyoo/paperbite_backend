"""측정 도구 설정

기본값은 여기에 두고, 바꿀 값만 bench/config.json 에 적는다 (git 제외 폴더라 개인 설정용).
예) {"pdf_dir": "D:/pdfs", "suspicious": {"min_height": 30}}
"""
import json
from pathlib import Path

# 저장소 루트 (tools/benchmark/ 의 두 단계 위)
REPO_ROOT = Path(__file__).resolve().parents[2]
BENCH_DIR = REPO_ROOT / "bench"

DEFAULTS = {
    # PDF 캐시 (기본: 저장소 옆 pdfs 폴더 → C:\dev_source\pdfs)
    "pdf_dir": str(REPO_ROOT.parent / "pdfs"),
    # 서버 저장소 폴더 (bootRun 작업 폴더 기준 local-storage/)
    "storage_dir": str(REPO_ROOT / "local-storage"),
    "server_url": "http://localhost:8080",
    "upload_path": "/api/arxiv/upload",
    # 요청 하나의 최대 대기 시간(초). AI 서버가 꺼져 있으면 파싱 시간만 걸림
    "request_timeout": 900,
    # 업로드 사이 간격(초). 서버가 arXiv에서 PDF를 받으므로 arXiv 요청 제한 준수
    "upload_interval": 3.0,

    "download": {
        "base_url": "https://arxiv.org/pdf/",
        "user_agent": "PaperBite-benchmark/1.0 (research tool; contact via GitHub yesungyoo)",
        "interval": 3.0,
        "timeout": 60,
    },

    "gt": {
        # 한 줄 안에서 이 간격(pt)보다 넓게 벌어지면 다른 단으로 보고 줄을 나눔
        "column_gap_pt": 12.0,
        # 같은 줄 판정 허용 오차(pt)
        "line_tolerance_pt": 2.5,
    },

    "suspicious": {
        "min_height": 20,          # px 미만이면 의심
        "min_width": 50,           # px 미만이면 의심
        "max_area_ratio": 0.60,    # 페이지 넓이 대비 이 비율 이상이면 의심
        "page_width": 1275,        # 150dpi 페이지 크기 (PDF가 있으면 실제 크기 사용)
        "page_height": 1650,
        "dpi": 150,
    },

    "review_html": {
        "thumb_max_px": 420,       # 보고서에 넣는 추출 이미지 최대 변 길이
        "page_thumb_dpi": 60,      # 놓친 캡션 페이지 썸네일 해상도
        "judge_max_px": 640,       # 영역 판정 화면의 추출 이미지 최대 변 길이
        "judge_page_dpi": 80,      # 영역 판정 화면의 페이지 썸네일 해상도
    },

    # 영역 판정 대상 (사람이 추출 이미지를 보고 판정). 표는 v7에서 "tables" 추가
    "region_kinds": ["figures"],
}


def _merge(base: dict, override: dict) -> dict:
    out = dict(base)
    for key, value in override.items():
        if isinstance(value, dict) and isinstance(out.get(key), dict):
            out[key] = _merge(out[key], value)
        else:
            out[key] = value
    return out


def load_config() -> dict:
    cfg = DEFAULTS
    local = BENCH_DIR / "config.json"
    if local.exists():
        cfg = _merge(cfg, json.loads(local.read_text(encoding="utf-8")))
    return cfg
