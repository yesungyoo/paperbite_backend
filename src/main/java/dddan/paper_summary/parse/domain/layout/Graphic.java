package dddan.paper_summary.parse.domain.layout;

import java.util.List;

/** Original graphic plus actual stroked rectangular subpaths (table fallback only). */
public record Graphic(int pageNumber, GraphicKind kind, Box box, List<Box> strokedRectangles) {
    public Graphic {
        strokedRectangles = List.copyOf(strokedRectangles);
    }
    public Graphic(int pageNumber, GraphicKind kind, Box box) {
        this(pageNumber, kind, box, List.of());
    }
}
