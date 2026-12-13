package dddan.paper_summary.parse.infra;

import java.util.ArrayList;
import java.util.List;

/**
 * 표 CSV의 구조 점검
 * - 칸 값을 추측하거나 고치지 않는다. (병합 칸이 어느 행 것인지도 추측하지 않음)
 * - 바꾸는 것은 하나뿐: 하위표에서 안쪽의 완전히 빈 열을 뺀다.
 * - 나머지는 사람이 확인할 수 있도록 수치만 센다.
 */
final class CsvStructure {

	private CsvStructure() {
	}

	/**
	 * @param rows            점검 후 행 (빈 열을 뺀 경우 뺀 결과)
	 * @param originalColumns 점검 전 열 수 (가장 긴 행 기준)
	 * @param removedColumns  뺀 열 번호
	 * @param labelOnlyRows   첫 칸만 있는 행 수 (위아래 행에는 값이 둘 이상) — 그룹 제목이거나 행이 쪼개진 것
	 * @param emptyHeaderCells 첫 행의 빈 칸 수
	 * @param ragged          행마다 칸 수가 다른지
	 * @param nonBlankCells   비어 있지 않은 칸 수
	 */
	record Result(List<List<String>> rows, int originalColumns, List<Integer> removedColumns,
		int labelOnlyRows, int emptyHeaderCells, boolean ragged, int nonBlankCells) {
	}

	/**
	 * @param compactSubTable 하위표면 안쪽의 완전히 빈 열을 뺀다.
	 *                        (칸 수가 고른 3행 3열 이상 표만, 양 끝 열은 두고, 2열 미만이 되면 빼지 않음)
	 */
	static Result inspect(List<List<String>> input, boolean compactSubTable) {
		int width = input.stream().mapToInt(List::size).max().orElse(0);
		boolean ragged = input.stream().anyMatch(r -> r.size() != width);

		List<Integer> remove = new ArrayList<>();
		if (compactSubTable && !ragged && input.size() >= 3 && width >= 3) {
			for (int c = 1; c < width - 1; c++) {
				final int col = c;
				if (input.stream().allMatch(r -> r.get(col).isBlank())) remove.add(c);
			}
			if (width - remove.size() < 2) remove.clear();
		}

		List<List<String>> rows = new ArrayList<>();
		for (List<String> row : input) {
			List<String> out = new ArrayList<>();
			for (int c = 0; c < row.size(); c++) {
				if (!remove.contains(c)) out.add(row.get(c));
			}
			rows.add(List.copyOf(out));
		}

		int labels = 0;
		for (int r = 1; r + 1 < rows.size(); r++) {
			List<String> row = rows.get(r);
			if (row.size() >= 2 && !row.get(0).isBlank()
				&& row.subList(1, row.size()).stream().allMatch(String::isBlank)
				&& nonBlank(rows.get(r - 1)) >= 2
				&& nonBlank(rows.get(r + 1)) >= 2) labels++;
		}
		int emptyHeader = rows.isEmpty() ? 0 : (int) rows.get(0).stream().filter(String::isBlank).count();
		int cells = (int) rows.stream().flatMap(List::stream).filter(s -> !s.isBlank()).count();
		return new Result(List.copyOf(rows), width, List.copyOf(remove), labels, emptyHeader, ragged, cells);
	}

	/** 모든 칸을 따옴표로 감싼 CSV (TabulaMapper.toCSV와 같은 형식) */
	static String serialize(List<List<String>> rows) {
		StringBuilder sb = new StringBuilder();
		for (List<String> row : rows) {
			for (int i = 0; i < row.size(); i++) {
				if (i > 0) sb.append(',');
				sb.append('"').append(row.get(i).replace("\"", "\"\"")).append('"');
			}
			sb.append('\n');
		}
		return sb.toString();
	}

	private static long nonBlank(List<String> row) {
		return row.stream().filter(s -> !s.isBlank()).count();
	}
}
