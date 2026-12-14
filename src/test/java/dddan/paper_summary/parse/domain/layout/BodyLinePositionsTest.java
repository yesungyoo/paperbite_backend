package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 문서 본문 줄 위치 찾기
 */
class BodyLinePositionsTest {

	private final List<TextLine> lines = new ArrayList<>();

	private void lines(float x0, float x1, int count) {
		for (int i = 0; i < count; i++) lines.add(new TextLine(1, "text", new Box(x0, 60 + i * 10, x1, 66 + i * 10)));
	}

	private BodyLinePositions positions() {
		PageLayout page = new PageLayout(1, 612, 792, lines, List.of(), List.of());
		return BodyLinePositions.of(new DocumentLayout(List.of(page), Optional.empty()));
	}

	private static Box box(float x0, float x1) {
		return new Box(x0, 100, x1, 106);
	}

	@Test
	@DisplayName("1단: 본문 위치 하나만 찾고, 들여쓴 첫 줄과 짧은 마지막 줄은 본문 위치로 보지 않는다")
	void singleColumn() {
		lines(108, 504, 40);
		lines(123, 504, 5);    // 들여쓴 첫 줄
		lines(108, 380, 5);    // 문단 마지막 줄
		BodyLinePositions positions = positions();

		assertEquals(1, positions.positions().size());
		assertTrue(positions.matches(box(109, 503)));
		assertFalse(positions.matches(box(123, 504)));
		assertFalse(positions.matches(box(120, 474)));   // 표 머리글처럼 합쳐진 줄
	}

	@Test
	@DisplayName("2단: 왼쪽·오른쪽 단과 두 단 전체 폭을 본문 위치로 본다")
	void twoColumns() {
		lines(72, 300, 30);
		lines(312, 540, 30);
		BodyLinePositions positions = positions();

		assertEquals(3, positions.positions().size());
		assertTrue(positions.matches(box(72, 300)));
		assertTrue(positions.matches(box(312, 540)));
		assertTrue(positions.matches(box(72, 540)));     // 두 단에 걸친 각주
		assertFalse(positions.matches(box(120, 474)));
	}

	@Test
	@DisplayName("자주 나오는 위치가 없으면 본문 위치를 모른다")
	void unknownWithoutFrequentPosition() {
		lines(108, 504, 10);
		assertFalse(positions().known());
	}
}
