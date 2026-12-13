package dddan.paper_summary.parse.infra;

import java.util.*;

/** Conservative structural inspection; never guesses cell values or merged-cell ownership. */
final class CsvStructure {
    private CsvStructure() {}
    record Result(List<List<String>> rows, int originalColumns, List<Integer> removedColumns,
                  int labelOnlyRows, int emptyHeaderCells, boolean ragged, int nonBlankCells) {}

    static Result inspect(List<List<String>> input, boolean compactSubTable) {
        int width = input.stream().mapToInt(List::size).max().orElse(0);
        boolean ragged = input.stream().anyMatch(r -> r.size() != width);
        List<Integer> remove = new ArrayList<>();
        // Only remove internal, completely empty columns in rectangular subtables.
        // Preserve edge columns, non-empty headings, and all ordinary tables.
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
            for (int c = 0; c < row.size(); c++) if (!remove.contains(c)) out.add(row.get(c));
            rows.add(List.copyOf(out));
        }
        int labels = 0;
        for (int r = 1; r + 1 < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.size() >= 2 && !row.get(0).isBlank()
                    && row.subList(1, row.size()).stream().allMatch(String::isBlank)
                    && rows.get(r-1).stream().filter(s -> !s.isBlank()).count() >= 2
                    && rows.get(r+1).stream().filter(s -> !s.isBlank()).count() >= 2) labels++;
        }
        int emptyHeader = rows.isEmpty() ? 0 : (int) rows.get(0).stream().filter(String::isBlank).count();
        int cells = (int) rows.stream().flatMap(List::stream).filter(s -> !s.isBlank()).count();
        return new Result(List.copyOf(rows), width, List.copyOf(remove), labels, emptyHeader, ragged, cells);
    }

    static String serialize(List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        for (List<String> row : rows) {
            for (int i=0; i<row.size(); i++) {
                if (i>0) sb.append(',');
                sb.append('"').append(row.get(i).replace("\"", "\"\"")).append('"');
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
