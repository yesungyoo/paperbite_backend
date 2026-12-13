package dddan.paper_summary.parse.domain.model;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CompositeAssetPathTest {
    @Test void childPathsKeepParentAndLabel() {
        int i = AssetType.subTableIndex(2, "a");
        assertEquals("papers/key/tables/table-002/subtable-a/table.csv", AssetType.SUBTABLE_CSV.objectPath("key", i));
        assertEquals("papers/key/tables/table-002/subtable-a/table.png", AssetType.SUBTABLE_PNG.objectPath("key", i));
        assertEquals("papers/key/tables/table-002/subtable-a/description.txt", AssetType.SUBTABLE_DESCRIPTION.objectPath("key", i));
        assertEquals("papers/key/tables/table-002.csv", AssetType.TABLE_CSV.objectPath("key", 2));
        assertNotEquals(i, AssetType.subTableIndex(2, "b"));
        assertThrows(IllegalArgumentException.class, () -> AssetType.subTableIndex(2, "../a"));
    }
}
