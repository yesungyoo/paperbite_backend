"""섹션 정답 확인 표시: bench/gt/{id}.json 의 sections_reviewed 를 true 로 (섹션이 있는 파일만)

python tools/benchmark/approve_sections.py              (전체)
python tools/benchmark/approve_sections.py 1706.03762   (지정한 논문만)
"""
import sys

from common import GT_DIR, read_json, write_json

ids = set(sys.argv[1:])
for path in sorted(GT_DIR.glob("*.json")):
    if ids and path.stem not in ids:
        continue
    gt = read_json(path)                  # 먼저 다 읽고
    if not gt.get("sections"):
        print(f"  {path.stem}: 섹션 없음, 건너뜀 (make_gt.py 먼저)")
        continue
    gt["sections_reviewed"] = True
    write_json(path, gt)                  # 그다음 씀
    print(f"  {path.stem}: 섹션 {len(gt['sections'])}개 확인 표시")
