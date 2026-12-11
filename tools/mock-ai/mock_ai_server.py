"""
AI 서버 목(mock)
- POST /analyze 의 요청/응답 형식을 실제 AI 서버와 동일하게 맞춘다.
- LLM 호출 대신 고정 문자열을 돌려준다. (백엔드 연동 개발·테스트용)

실행:
    pip install flask
    python tools/mock-ai/mock_ai_server.py

환경 변수:
    MOCK_AI_PORT   포트 (기본 5000)
    MOCK_AI_DELAY  이미지 1장당 지연 초 (기본 0, LLM 처리 시간 흉내)
"""
import os
import time

from flask import Flask, jsonify, request

app = Flask(__name__)

DELAY = float(os.getenv("MOCK_AI_DELAY", "0"))


def fake_analysis(kind: str, target: str) -> str:
    if DELAY > 0:
        time.sleep(DELAY)
    return f"[MOCK] {kind} 분석 결과 - {target}"


@app.post("/analyze")
def analyze():
    data = request.get_json(silent=True) or {}

    paper_id = data.get("paper_id")
    paper_title = data.get("paper_title")
    toc = data.get("table_of_contents")
    formula_pages = data.get("formula_pages") or []
    sections = data.get("sections") or []

    if not paper_id or not paper_title:
        return jsonify({"error": "missing paper_id or paper_title"}), 400

    # 1) 수식 페이지
    formula_results = [
        {"page": idx + 1, "result": fake_analysis("formula", path)}
        for idx, path in enumerate(formula_pages)
    ]

    # 2) 섹션별 그림
    section_results = []
    for sec in sections:
        figures = sec.get("figures") or []
        section_results.append({
            "section_id": sec.get("section_id"),
            "section_title": sec.get("section_title"),
            "figures": [
                {
                    "figure_index": idx + 1,
                    "figure_path": path,
                    "result": fake_analysis("figure", path),
                }
                for idx, path in enumerate(figures)
            ],
        })

    app.logger.info(
        "analyze paper_id=%s sections=%d formula_pages=%d",
        paper_id, len(sections), len(formula_pages),
    )

    return jsonify({
        "paper_id": paper_id,
        "title": paper_title,
        "table_of_contents": toc,
        "formula_results": formula_results,
        "section_image_results": section_results,
    })


if __name__ == "__main__":
    port = int(os.getenv("MOCK_AI_PORT", "5000"))
    app.run(host="127.0.0.1", port=port)