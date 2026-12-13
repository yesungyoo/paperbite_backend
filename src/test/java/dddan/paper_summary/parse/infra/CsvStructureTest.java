package dddan.paper_summary.parse.infra;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CSV 구조 점검: 셀 값을 추정하지 않고, 하위표의 완전히 빈 내부 열만 지운다.
 */
class CsvStructureTest {

	@Test
	@DisplayName("하위표에서는 완전히 빈 내부 열만 지우고, 일반 표는 그대로 둔다")
	void removesOnlyCompletelyEmptyInternalColumns() {
		List<List<String>> rows = List.of(
			List.of("", "AP", "", "AP bb"),
			List.of("A", "1", "", "2"),
			List.of("B", "3", "", "4"));

		CsvStructure.Result compact = CsvStructure.inspect(rows, true);
		CsvStructure.Result ordinary = CsvStructure.inspect(rows, false);

		assertEquals(List.of(2), compact.removedColumns());
		assertEquals(List.of("A", "1", "2"), compact.rows().get(1));
		assertEquals(ordinary.nonBlankCells(), compact.nonBlankCells());   // 값은 하나도 잃지 않음
		assertEquals(rows, ordinary.rows());
	}

	@Test
	@DisplayName("머리글이 있는 열과 칸 수가 들쭉날쭉한 표는 건드리지 않는다")
	void preservesNonEmptyHeaderAndRaggedRows() {
		List<List<String>> withHeader = List.of(
			List.of("A", "B", "C"),
			List.of("x", "", "1"),
			List.of("y", "", "2"));
		List<List<String>> ragged = List.of(
			List.of("A", "", "C"),
			List.of("x", "1"),
			List.of("y", "", "2"));

		assertEquals(withHeader, CsvStructure.inspect(withHeader, true).rows());
		assertTrue(CsvStructure.inspect(ragged, true).ragged());
		assertEquals(ragged, CsvStructure.inspect(ragged, true).rows());
	}

	@Test
	@DisplayName("라벨만 있는 행은 세기만 하고, 어느 행의 라벨인지 추정해 채우지 않는다")
	void flagsLabelOnlyRowWithoutGuessingOwnership() {
		List<List<String>> sparse = List.of(
			List.of("Method", "score"),
			List.of("", "1"),
			List.of("Model", ""),
			List.of("", "2"));
		List<List<String>> richer = List.of(
			List.of("Method", "A", "B"),
			List.of("", "1", "2"),
			List.of("Model", "", ""),
			List.of("", "3", "4"));

		// 값이 하나뿐인 이웃 행은 라벨 행으로 볼 근거가 부족
		assertEquals(sparse, CsvStructure.inspect(sparse, true).rows());
		assertEquals(1, CsvStructure.inspect(richer, true).labelOnlyRows());
	}

	@Test
	@DisplayName("CSV로 쓸 때 쉼표·따옴표를 이스케이프하고 글자는 바꾸지 않는다")
	void escapesCsvWithoutChangingText() {
		String csv = CsvStructure.serialize(List.of(List.of("a,b", "x\"y", "28²")));

		assertEquals("\"a,b\",\"x\"\"y\",\"28²\"\n", csv);
	}
}
