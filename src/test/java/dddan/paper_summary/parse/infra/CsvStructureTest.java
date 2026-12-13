package dddan.paper_summary.parse.infra;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class CsvStructureTest {
    @Test void removesOnlyCompletelyEmptyInternalColumns() {
        var rows = List.of(List.of("", "AP", "", "AP bb"), List.of("A", "1", "", "2"), List.of("B", "3", "", "4"));
        var q = CsvStructure.inspect(rows, true);
        assertEquals(List.of(2), q.removedColumns());
        assertEquals(List.of("A", "1", "2"), q.rows().get(1));
        assertEquals(CsvStructure.inspect(rows,false).nonBlankCells(), q.nonBlankCells());
        assertEquals(rows, CsvStructure.inspect(rows,false).rows());
    }
    @Test void preservesNonEmptyHeaderAndRaggedRows() {
        var rows = List.of(List.of("A","B","C"), List.of("x","","1"), List.of("y","","2"));
        assertEquals(rows, CsvStructure.inspect(rows,true).rows());
        var ragged = List.of(List.of("A","","C"), List.of("x","1"), List.of("y","","2"));
        assertTrue(CsvStructure.inspect(ragged,true).ragged());
        assertEquals(ragged, CsvStructure.inspect(ragged,true).rows());
    }
    @Test void flagsLabelOnlyRowWithoutGuessingOwnership() {
        var rows = List.of(List.of("Method","score"), List.of("","1"), List.of("Model",""), List.of("","2"));
        var q = CsvStructure.inspect(rows,true);
        // Rows with only one nonblank value are deliberately not enough evidence.
        assertEquals(rows,q.rows());
        var richer = List.of(List.of("Method","A","B"),List.of("","1","2"),List.of("Model","",""),List.of("","3","4"));
        assertEquals(1,CsvStructure.inspect(richer,true).labelOnlyRows());
    }
    @Test void escapesCsvWithoutChangingText() {
        assertEquals("\"a,b\",\"x\"\"y\",\"28²\"\n",CsvStructure.serialize(List.of(List.of("a,b","x\"y","28²"))));
    }
}
