package dddan.paper_summary.parse.infra;

import dddan.paper_summary.parse.domain.FormulaPageDetector;
import dddan.paper_summary.parse.domain.error.DomainException;
import dddan.paper_summary.parse.domain.model.PaperRef;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * PDFBox로 수식이 있는 페이지를 찾는 인프라 구현체
 * - 페이지별로 수식 전용 폰트로 그려진 글자 수를 세어 기준 이상이면 수식 페이지로 판단한다.
 * - LaTeX 기반 논문을 전제로 한 휴리스틱이다.
 */
@Component
public class PdfboxFormulaPageDetector implements FormulaPageDetector {

	// 수식 전용 폰트 이름에 포함되는 표식
	// (LaTeX Computer Modern 수식 폰트, AMS 기호 폰트, 수학 전용 폰트)
	private static final List<String> MATH_FONT_MARKERS =
		List.of("CMMI", "CMSY", "CMEX", "MSAM", "MSBM", "MATH");

	// 한 페이지에서 수식 폰트 글자가 이 수 이상이면 수식 페이지로 판단
	// (본문 속 변수 한두 개, 각주 기호 정도는 제외하기 위한 기준)
	private static final int MIN_MATH_CHARS = 20;

	@Override
	public Set<Integer> detect(PaperRef ref) throws DomainException {
		File pdf = PdfboxCommon.requireExistingPdf(ref);

		try (PDDocument doc = PdfboxCommon.open(pdf)) {
			Map<Integer, Integer> counts = new HashMap<>();

			PDFTextStripper stripper = new PDFTextStripper() {
				@Override
				protected void processTextPosition(TextPosition text) {
					PDFont font = text.getFont();
					if (font != null && isMathFont(font.getName())) {
						counts.merge(getCurrentPageNo(), 1, Integer::sum);
					}
					super.processTextPosition(text);
				}
			};

			// 반환 텍스트는 쓰지 않고, 글자별 폰트만 센다
			stripper.getText(doc);

			Set<Integer> formulaPages = new TreeSet<>();
			counts.forEach((page, count) -> {
				if (count >= MIN_MATH_CHARS) formulaPages.add(page);
			});
			return formulaPages;

		} catch (IOException e) {
			throw new DomainException("수식 페이지 탐지 실패: " + e.getMessage(), e);
		}
	}

	private static boolean isMathFont(String fontName) {
		if (fontName == null) return false;
		String upper = fontName.toUpperCase(Locale.ROOT);
		return MATH_FONT_MARKERS.stream().anyMatch(upper::contains);
	}
}