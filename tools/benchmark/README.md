# 표·그림 추출 측정 도구

논문 PDF에서 표·그림을 얼마나 정확히 추출하는지 여러 논문에 대해 명령 하나로 측정한다.
규칙을 고친 뒤 같은 논문 묶음으로 다시 재서 수정 전후를 비교하는 용도다.

## 측정 방식

1. **정답**: 백엔드(PDFBox)와 다른 추출기(pdfplumber)로 캡션 줄을 찾아 정답을 만든다.
   백엔드의 캡션 인식 규칙은 쓰지 않는다. 같은 규칙으로 만든 정답은 같은 실수를 하기 때문이다.
   - 줄 시작이 `Figure|Fig.|FIGURE|Table|TABLE` + (부록 글자) + 번호(.번호) + 구분자(`:` `.` `|`)인 줄
   - 2단 논문은 단어 간격이 크게 벌어진 곳에서 줄을 나눔
   - 본문 범위: 참고문헌 제목(`References`, `R EFERENCES`, `Bibliography`) 전까지. 그 앞의 부록은 포함
   - 같은 이름 중복, 본문 문장 같은 후보("Table 6. In this table..."), 번호 빈칸은 검토 목록에 표시
   - 자동 결과(`bench/gt/auto/`)를 사람이 한 번 확인해 `bench/gt/{id}.json`에 확정 (`"reviewed": true`)
2. **짝짓기**: 서버 응답의 `caption` 이름으로 정답과 맞춘다 (`Fig. 4` = `Figure 4`, `Table A1` = `Table A.1`).
   - TP: 정답에도 추출에도 있음 / FN: 정답에만 있음
   - FP: 정답에 없는 caption, caption이 null인 항목, 같은 caption의 두 번째부터
3. **지표** (표·그림 각각, 논문별·split별·전체)
   - 정밀도 TP/(TP+FP), 재현율 TP/정답
   - 개수 오차율 |추출−정답|/정답 (합계는 논문별 차이의 합 ÷ 정답 합, 서로 상쇄되지 않게)
   - 처리 시간 (요청~응답)
4. **의심 이미지**: 영역이 틀렸는지는 이름으로 알 수 없어서, 아래 경우를 표시해 눈으로 볼 대상을 줄인다.
   - 높이 20px 미만 또는 너비 50px 미만
   - 페이지(150dpi) 넓이의 60% 이상
   - caption이 다른데 크기·내용 해시가 같은 이미지 (나란히 놓인 그림이 같은 영역으로 잘린 경우)

### 논문 묶음 (`papers.csv`)

- `dev`: 규칙을 고칠 때 보는 논문
- `test`: 마일스톤 때만 측정. 여기서 나온 실패를 보고 규칙을 맞추지 않는다 (과적합 확인용)

## 사용법 (PowerShell, 저장소 루트에서)

```powershell
# 1. 설치
python -m pip install -r tools/benchmark/requirements.txt

# 2. PDF 내려받기 (캐시에 없는 것만, 3초 간격)
python tools/benchmark/download.py --split all

# 3. 정답 생성 → bench/gt/{id}.json 확인 후 "reviewed": true
python tools/benchmark/make_gt.py --split dev

# 4. 서버 실행 (다른 터미널, AI 서버는 꺼져 있어도 됨)
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"

# 5. 측정
python tools/benchmark/run.py --split dev --tag baseline
python tools/benchmark/run.py --ids 1706.03762 1512.03385 --tag quick

# 정답만 고쳤을 때: 서버 호출 없이 저장된 응답으로 다시 채점
python tools/benchmark/run.py --split dev --tag baseline --rescore

# 6. 비교 (새로 놓친 캡션이 있으면 종료 코드 2)
python tools/benchmark/compare.py baseline after-fix
```

## 결과 (`bench/runs/{tag}/`)

| 파일 | 내용 |
|---|---|
| `report.md` | split별 합계, 사람 측정값과 비교, 논문별 표, 놓친 캡션·오탐, 의심 목록, 정답 검토 필요 목록, 섹션 목록(참고) |
| `review.html` | 놓친 캡션은 정답 페이지 썸네일(캡션 위치 표시), 오탐·의심은 추출 이미지 격자. 브라우저로 여는 단일 파일 |
| `summary.json` | 기계가 읽는 전체 결과 (compare.py 입력) |
| `{id}.response.json` | 서버 응답 원본 |

`expected.json`에는 사람이 센 기존 값이 있고, 보고서에서 자동 측정과 비교해 차이가 정답 파일 쪽인지
짝짓기·추출 쪽인지 표시한다.

## 설정

기본값은 `config.py`. 바꿀 값만 `bench/config.json`에 적는다.

```json
{
  "pdf_dir": "C:/dev_source/pdfs",
  "storage_dir": "C:/dev_source/paperbite_backend/local-storage",
  "suspicious": {"min_height": 20, "min_width": 50, "max_area_ratio": 0.6}
}
```

## 한계

- **caption 이름 기준 짝짓기**다. caption은 맞지만 엉뚱한 영역을 잘라낸 경우는 정탐으로 센다.
  이런 경우는 의심 표시와 review.html 눈 확인에 의존한다. 의심 규칙에 걸리지 않는 영역 오류(크기도 그럴듯하고 내용도 다른 잘못된 영역)는 자동으로 잡지 못한다.
- 정답도 규칙 기반이라 틀릴 수 있다. 그래서 사람이 한 번 확인한 `bench/gt/{id}.json`만 확정 정답으로 쓰고, 확인 전인 논문은 보고서에 표시한다.
- 캡션 없는 표·그림은 정답에 없으므로 추출되면 오탐으로 센다.
- 섹션 분리·연결 정확도는 사람 판단이 필요해 채점하지 않는다 (보고서에 목록만 출력).
