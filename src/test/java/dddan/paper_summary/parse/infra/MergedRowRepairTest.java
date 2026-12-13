package dddan.paper_summary.parse.infra;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class MergedRowRepairTest {
    private static final List<List<String>> ROWS=List.of(
        List.of("","align?","bilinear?","agg.","AP","AP50","AP75"),
        List.of("RoIPool [12]","","","max","26.9","48.8","26.4"),
        List.of("","","X","max","27.2","49.2","27.1"),
        List.of("RoIWarp [10]","","","","","",""),
        List.of("","","X","ave","27.1","48.9","27.1"),
        List.of("","X","X","max","30.2","51.0","31.8"),
        List.of("RoIAlign","","","","","",""),
        List.of("","X","X","ave","30.3","51.2","31.5"));
    // PDFBox diagnostic line centers, not actual Tabula cell centers.
    private static final List<Double> Y=List.of(222.0,232.714,243.050,247.924,252.988,263.133,268.220,273.071);
    @Test void restoresCenteredLabelsWithoutChangingData() {
        var result=MergedRowRepair.repair(ROWS,Y);
        assertEquals(2,result.repairedLabels());
        assertEquals(6,result.rows().size());
        assertEquals(List.of("RoIWarp [10]","","X","max","27.2","49.2","27.1"),result.rows().get(2));
        assertEquals(List.of("RoIWarp [10]","","X","ave","27.1","48.9","27.1"),result.rows().get(3));
        assertEquals(List.of("RoIAlign","X","X","max","30.2","51.0","31.8"),result.rows().get(4));
        assertEquals(List.of("RoIAlign","X","X","ave","30.3","51.2","31.5"),result.rows().get(5));
    }
    @Test void leavesUncenteredLabelUntouched() {
        var rows=ROWS.subList(0,5);
        assertEquals(rows,MergedRowRepair.repair(rows,List.of(222.,232.,240.,241.,253.)).rows());
    }
    @Test void leavesAlreadyLabeledDataUntouched() {
        var rows=List.of(List.of("M","A","B"),List.of("A","1","2"),List.of("Group","",""),List.of("B","3","4"));
        assertEquals(rows,MergedRowRepair.repair(rows,List.of(10.,20.,25.,30.)).rows());
    }
    @Test void leavesNonNumericDataUntouched() {
        var rows=List.of(List.of("M","A","B"),List.of("","x","y"),List.of("Group","",""),List.of("","z","w"));
        assertEquals(rows,MergedRowRepair.repair(rows,List.of(10.,20.,25.,30.)).rows());
    }
}
