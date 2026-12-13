"""공통 유틸: 논문 목록, 경로, 캡션 이름 정규화, JSON 입출력"""
import csv
import json
import re
import sys
from pathlib import Path

from config import BENCH_DIR, load_config

TOOL_DIR = Path(__file__).resolve().parent
PAPERS_CSV = TOOL_DIR / "papers.csv"
GT_DIR = BENCH_DIR / "gt"
GT_AUTO_DIR = GT_DIR / "auto"
RUNS_DIR = BENCH_DIR / "runs"

# 콘솔 출력 인코딩 (PowerShell 리다이렉트 대비)
for _stream in (sys.stdout, sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8")
    except (AttributeError, ValueError):
        pass


# ---------- 논문 목록 ----------

def load_papers() -> list[dict]:
    with PAPERS_CSV.open(encoding="utf-8", newline="") as f:
        rows = [r for r in csv.DictReader(f) if r.get("arxiv_id", "").strip()]
    for r in rows:
        r["arxiv_id"] = r["arxiv_id"].strip()
        r["split"] = r.get("split", "").strip()
    return rows


def select_papers(split: str | None = "all", ids: list[str] | None = None) -> list[dict]:
    papers = load_papers()
    if ids:
        wanted = set(ids)
        unknown = wanted - {p["arxiv_id"] for p in papers}
        if unknown:
            sys.exit(f"papers.csv에 없는 id: {', '.join(sorted(unknown))}")
        return [p for p in papers if p["arxiv_id"] in wanted]
    if split and split != "all":
        return [p for p in papers if p["split"] == split]
    return papers


def add_select_args(parser):
    parser.add_argument("--split", choices=["dev", "test", "all"], default="dev")
    parser.add_argument("--ids", nargs="+", help="arXiv id 직접 지정 (split 무시)")


# ---------- 경로 ----------

def pdf_path(cfg: dict, arxiv_id: str) -> Path:
    return Path(cfg["pdf_dir"]) / f"{safe_id(arxiv_id)}.pdf"


def safe_id(arxiv_id: str) -> str:
    # 옛 형식 id(cs/0101001) 대비
    return arxiv_id.replace("/", "_")


# ---------- 캡션 이름 ----------

_NAME_RE = re.compile(
    r"^\s*(figure|fig\.?|table)\s*([A-Za-z])?\.?\s*(\d+(?:\.\d+)*)\s*$", re.IGNORECASE)


def canonical_name(name: str | None) -> str | None:
    """'Fig. 4' → 'Figure 4', 'TABLE A1' → 'Table A.1'. 해석 못 하면 원문 공백 정리"""
    if name is None:
        return None
    m = _NAME_RE.match(name)
    if not m:
        return " ".join(name.split())
    kind = "Table" if m.group(1).lower() == "table" else "Figure"
    letter = m.group(2)
    label = f"{letter.upper()}.{m.group(3)}" if letter else m.group(3)
    return f"{kind} {label}"


# ---------- JSON ----------

def read_json(path: Path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def write_json(path: Path, data) -> None:
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n",
                    encoding="utf-8", newline="\n")


def write_text(path: Path, text: str) -> None:
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8", newline="\n")


__all__ = [
    "BENCH_DIR", "GT_DIR", "GT_AUTO_DIR", "RUNS_DIR", "load_config",
    "load_papers", "select_papers", "add_select_args", "pdf_path", "safe_id",
    "canonical_name", "read_json", "write_json", "write_text",
]
