package dddan.paper_summary.parse.infra;

import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.*;

/**
 * ColumnAwareTextStripper
 * PDFBox 기본 TextStripper는 2단(두 컬럼) 논문에서 왼쪽/오른쪽 컬럼을 섞어서 읽는 문제가 있음.
 * 이 클래스는:
 * 1) 텍스트 조각(단어)을 좌표와 함께 그대로 모은 뒤
 * 2) y좌표로 행(row)을 묶고, 페이지 가운데를 가로지르는 조각이 있는 행은 "전체 폭 행"으로 본다
 *    (제목, 전체 폭 표/캡션, 1단 본문 등)
 * 3) 2단 페이지면 전체 폭 행을 경계로 구간을 나누고,
 *    구간마다 왼쪽 컬럼 줄 → 오른쪽 컬럼 줄 순서로 출력한다
 *
 * ⚠ 줄을 먼저 합친 뒤 컬럼을 나누면 같은 높이의 좌/우 텍스트가 한 줄로 섞인다.
 *   반드시 "컬럼 분리 → 컬럼 안에서 줄 합치기" 순서를 지킨다.
 * ⚠ 목차처럼 오른쪽에 페이지 번호/점선만 있는 페이지는 2단으로 보지 않는다.
 */
public class ColumnAwareTextStripper extends PDFTextStripper {

	private static final float LINE_MERGE_TOLERANCE = 2.0f; // 같은 행으로 볼 Y 오차 범위
	private static final float CENTER_MARGIN = 2.0f;        // 가운데를 "가로지른다"고 볼 여유
	private static final int MIN_ROWS_FOR_COLUMN_CHECK = 8; // 행이 너무 적으면 1단 취급
	private static final int MIN_ROWS_PER_COLUMN = 3;       // 각 컬럼에 최소 이만큼 행이 있어야 2단
	private static final int MIN_LETTERS_PER_COLUMN_ROW = 5; // 컬럼 행으로 인정할 최소 글자 수

	// 텍스트 조각(보통 단어 단위)
	private record Chunk(float y, float xStart, float xEnd, String text) {}

	// 같은 y에 있는 조각들의 묶음
	private static class Row {
		final float y;
		final List<Chunk> chunks = new ArrayList<>();

		Row(float y) {
			this.y = y;
		}
	}

	private final List<Chunk> currentPageChunks = new ArrayList<>();

	public ColumnAwareTextStripper() throws IOException {
		// X/Y 좌표 기준으로 정렬해서 넘겨달라고 설정
		setSortByPosition(true);
	}

	@Override
	protected void startPage(PDPage page) throws IOException {
		super.startPage(page);
		currentPageChunks.clear();
	}

	@Override
	protected void writeString(String text, List<TextPosition> textPositions) throws IOException {
		String trimmed = text.trim();
		if (trimmed.isEmpty() || textPositions == null || textPositions.isEmpty()) {
			return;
		}

		TextPosition first = textPositions.get(0);
		TextPosition last = textPositions.get(textPositions.size() - 1);

		float sumY = 0f;
		for (TextPosition pos : textPositions) {
			sumY += pos.getYDirAdj();
		}
		float y = sumY / textPositions.size();
		float xStart = first.getXDirAdj();
		float xEnd = last.getXDirAdj() + last.getWidthDirAdj();

		// 여기서는 합치지 않고 좌표와 함께 저장만 한다
		currentPageChunks.add(new Chunk(y, xStart, xEnd, trimmed));
	}

	@Override
	protected void endPage(PDPage page) throws IOException {
		if (currentPageChunks.isEmpty()) {
			super.endPage(page);
			return;
		}

		float mid = page.getCropBox().getWidth() / 2f;
		List<Row> rows = groupRows(currentPageChunks);

		// 행마다 "전체 폭 행"인지 판단
		boolean[] fullWidth = new boolean[rows.size()];
		int fullCount = 0;
		int leftOnlyRows = 0;
		int rightOnlyRows = 0;

		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			boolean spans = row.chunks.stream().anyMatch(c -> crossesCenter(c, mid));
			fullWidth[i] = spans;

			if (spans) {
				fullCount++;
			} else {
				// 글자가 충분히 있는 쪽만 "컬럼 행"으로 센다
				// (목차의 페이지 번호·점선 리더처럼 숫자/기호만 있는 쪽은 컬럼으로 보지 않음)
				if (letterCount(row.chunks, true, mid) >= MIN_LETTERS_PER_COLUMN_ROW) leftOnlyRows++;
				if (letterCount(row.chunks, false, mid) >= MIN_LETTERS_PER_COLUMN_ROW) rightOnlyRows++;
			}
		}

		// 2단 판단:
		// - 행이 충분히 많고
		// - 가운데를 가로지르는 행이 절반 미만이며
		// - 왼쪽/오른쪽 컬럼 모두 글자가 있는 행이 일정 개수 이상일 때
		boolean twoColumn = rows.size() >= MIN_ROWS_FOR_COLUMN_CHECK
			&& fullCount < rows.size() * 0.5f
			&& leftOnlyRows >= MIN_ROWS_PER_COLUMN
			&& rightOnlyRows >= MIN_ROWS_PER_COLUMN;

		if (twoColumn) {
			flushTwoColumns(rows, fullWidth, mid);
		} else {
			flushOneColumn(rows);
		}

		currentPageChunks.clear();
		super.endPage(page);
	}

	/**
	 * y가 비슷한 조각끼리 행으로 묶고, 위 → 아래 순으로 정렬한다.
	 */
	private List<Row> groupRows(List<Chunk> chunks) {
		List<Chunk> sorted = new ArrayList<>(chunks);
		sorted.sort(Comparator.comparing(Chunk::y).thenComparing(Chunk::xStart));

		List<Row> rows = new ArrayList<>();
		for (Chunk c : sorted) {
			Row target = null;
			for (Row r : rows) {
				if (Math.abs(r.y - c.y()) <= LINE_MERGE_TOLERANCE) {
					target = r;
					break;
				}
			}
			if (target == null) {
				target = new Row(c.y());
				rows.add(target);
			}
			target.chunks.add(c);
		}

		rows.sort(Comparator.comparing(r -> r.y));
		return rows;
	}

	private boolean crossesCenter(Chunk c, float mid) {
		return c.xStart() < mid - CENTER_MARGIN && c.xEnd() > mid + CENTER_MARGIN;
	}

	private boolean isLeft(Chunk c, float mid) {
		return (c.xStart() + c.xEnd()) / 2f < mid;
	}

	/**
	 * 행에서 왼쪽(left=true) 또는 오른쪽(left=false) 조각들의 영문자 개수를 센다.
	 */
	private int letterCount(List<Chunk> chunks, boolean left, float mid) {
		int count = 0;
		for (Chunk c : chunks) {
			if (isLeft(c, mid) != left) continue;
			for (char ch : c.text().toCharArray()) {
				if (Character.isLetter(ch)) count++;
			}
		}
		return count;
	}

	private void flushOneColumn(List<Row> rows) throws IOException {
		for (Row row : rows) {
			writeLine(row.chunks);
		}
	}

	/**
	 * 전체 폭 행을 경계로 구간을 나누고, 구간마다 왼쪽 컬럼 → 오른쪽 컬럼 순서로 출력한다.
	 */
	private void flushTwoColumns(List<Row> rows, boolean[] fullWidth, float mid) throws IOException {
		List<List<Chunk>> leftLines = new ArrayList<>();
		List<List<Chunk>> rightLines = new ArrayList<>();

		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);

			if (fullWidth[i]) {
				// 지금까지 모은 구간을 먼저 출력하고, 전체 폭 행은 그대로 출력
				flushSegment(leftLines, rightLines);
				writeLine(row.chunks);
				continue;
			}

			List<Chunk> left = new ArrayList<>();
			List<Chunk> right = new ArrayList<>();
			for (Chunk c : row.chunks) {
				if (isLeft(c, mid)) left.add(c);
				else right.add(c);
			}
			if (!left.isEmpty()) leftLines.add(left);
			if (!right.isEmpty()) rightLines.add(right);
		}

		flushSegment(leftLines, rightLines);
	}

	private void flushSegment(List<List<Chunk>> leftLines, List<List<Chunk>> rightLines) throws IOException {
		for (List<Chunk> line : leftLines) {
			writeLine(line);
		}
		for (List<Chunk> line : rightLines) {
			writeLine(line);
		}
		leftLines.clear();
		rightLines.clear();
	}

	/**
	 * 조각들을 x 순서로 이어 붙여 한 줄로 출력한다.
	 */
	private void writeLine(List<Chunk> chunks) throws IOException {
		if (chunks.isEmpty()) return;

		List<Chunk> sorted = new ArrayList<>(chunks);
		sorted.sort(Comparator.comparing(Chunk::xStart));

		StringBuilder sb = new StringBuilder();
		for (Chunk c : sorted) {
			if (!sb.isEmpty()) sb.append(' ');
			sb.append(c.text());
		}

		String line = sb.toString().trim();
		if (line.isEmpty()) return;

		super.writeString(line);
		super.writeLineSeparator();
	}
}