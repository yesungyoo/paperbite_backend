package dddan.paper_summary.parse.domain.layout;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 실제 논문 페이지에서 수집한 레이아웃으로 하위표 묶음 찾기를 확인한다.
 * 데이터: Mask R-CNN(arXiv 1703.06870) 6쪽, Table 2 (a)~(e)의 줄 좌표와 가로선
 */
class CompositePdfboxRegressionTest {

	private static final int PAGE = 6;

	private static TextLine line(float x0, float top, float x1, float bottom, String text) {
		return new TextLine(PAGE, text, new Box(x0, top, x1, bottom));
	}

	/** 두께 없는 가로선 (top == bottom) */
	private static Graphic rule(float x0, float y, float x1) {
		return new Graphic(PAGE, GraphicKind.LINE, new Box(x0, y, x1, y));
	}

	private static final List<TextLine> LINES = List.of(
		line(56.38701f, 219.57802f, 187.18782f, 225.487f, "net-depth-features AP AP50 AP75"),
		line(61.68f, 231.1123f, 101.967636f, 235.31403f, "ResNet-50-C4"),
		line(117.919f, 230.51204f, 185.66483f, 235.31403f, "30.3 51.2 31.5"),
		line(59.937f, 240.45003f, 185.66483f, 245.25201f, "ResNet-101-C4 32.7 54.2 34.3"),
		line(59.354f, 250.78603f, 185.66483f, 255.58801f, "ResNet-50-FPN 33.6 55.2 35.3"),
		line(57.611f, 260.72403f, 185.66483f, 265.526f, "ResNet-101-FPN 35.4 57.3 37.5"),
		line(55.093f, 270.27847f, 185.66483f, 275.463f, "ResNeXt-101-FPN 36.7 59.5 38.9"),
		line(50.112f, 283.87048f, 192.14108f, 289.05502f, "(a) Backbone Architecture: Better back-"),
		line(50.112f, 293.71704f, 192.13916f, 298.519f, "bones bring expected gains: deeper networks"),
		line(50.112f, 303.18204f, 192.13914f, 307.984f, "do better, FPN outperforms C4 features, and"),
		line(50.112f, 312.64703f, 148.16016f, 317.449f, "ResNeXt improves on ResNet."),
		line(251.095f, 219.57802f, 261.2808f, 224.38f, "AP"),
		line(278.67154f, 219.57802f, 327.64883f, 225.487f, "AP50 AP75"),
		line(210.129f, 230.51204f, 263.16168f, 235.31403f, "softmax 24.8"),
		line(280.6959f, 230.51204f, 294.64355f, 235.31403f, "44.1"),
		line(312.17776f, 230.51204f, 326.12543f, 235.31403f, "25.1"),
		line(209.81f, 240.06746f, 263.16168f, 245.25201f, "sigmoid 30.3"),
		line(280.6959f, 240.06746f, 294.64355f, 245.25201f, "51.2"),
		line(312.17776f, 240.06746f, 326.12543f, 245.25201f, "31.5"),
		line(248.517f, 250.82986f, 263.85944f, 255.58801f, "+5.5"),
		line(279.9989f, 250.82986f, 295.34134f, 255.58801f, "+7.1"),
		line(311.4808f, 250.82986f, 326.82324f, 255.58801f, "+6.4"),
		line(202.538f, 283.87048f, 334.89545f, 289.05502f, "(b) Multinomial vs. Independent Masks"),
		line(202.538f, 293.71704f, 334.88956f, 298.519f, "(ResNet-50-C4): Decoupling via per-"),
		line(202.538f, 303.18204f, 334.8896f, 307.984f, "class binary masks (sigmoid) gives large"),
		line(202.538f, 312.64703f, 333.09625f, 317.449f, "gains over multinomial masks (softmax)."),
		line(398.51f, 219.37904f, 541.25574f, 225.28802f, "align? bilinear? agg. AP AP50 AP75"),
		line(351.248f, 230.313f, 392.4532f, 235.11499f, "RoIPool [12]"),
		line(450.691f, 230.313f, 539.73236f, 235.11499f, "max 26.9 48.8 26.4"),
		line(349.972f, 245.52303f, 393.72818f, 250.32501f, "RoIWarp [10]"),
		line(430.387f, 240.649f, 539.73236f, 245.45099f, "X max 27.2 49.2 27.1"),
		line(430.387f, 251.00542f, 437.02847f, 255.38898f, "X"),
		line(452.161f, 250.58699f, 539.73236f, 255.38898f, "ave 27.1 48.9 27.1"),
		line(357.46f, 265.84085f, 386.24002f, 270.599f, "RoIAlign"),
		line(404.297f, 261.34143f, 410.93848f, 265.72498f, "X"),
		line(430.387f, 260.54044f, 539.73236f, 265.72498f, "X max 30.2 51.0 31.8"),
		line(404.297f, 271.27948f, 410.93848f, 275.66302f, "X"),
		line(430.387f, 271.27948f, 437.02847f, 275.66302f, "X"),
		line(452.161f, 270.4785f, 539.73236f, 275.66302f, "ave 30.3 51.2 31.5"),
		line(345.29f, 284.0695f, 545.9128f, 289.25403f, "(c) RoIAlign (ResNet-50-C4): Mask results with various RoI"),
		line(345.29f, 293.91705f, 545.90796f, 298.71902f, "layers. Our RoIAlign layer improves AP by ∼3 points and"),
		line(345.29004f, 303.38104f, 545.9125f, 309.29f, "AP75 by ∼5 points. Using proper alignment is the only fac-"),
		line(345.29007f, 312.84604f, 522.02716f, 317.648f, "tor that contributes to the large gap between RoI layers."),
		line(99.602f, 330.76602f, 109.78778f, 335.568f, "AP"),
		line(125.58452f, 329.1525f, 231.8136f, 336.675f, "AP50 AP75 APbb APbb"),
		line(225.836f, 329.15253f, 261.7016f, 338.109f, "50 APbb"),
		line(255.724f, 335.12024f, 263.02985f, 338.10904f, "75"),
		line(58.01f, 342.49704f, 111.66866f, 347.299f, "RoIPool 23.6"),
		line(127.608864f, 342.49704f, 141.55653f, 347.299f, "46.5"),
		line(157.49673f, 342.49704f, 171.4444f, 347.299f, "21.6"),
		line(187.783f, 342.49704f, 201.73067f, 347.299f, "28.2"),
		line(217.67087f, 342.49704f, 231.61853f, 347.299f, "52.7"),
		line(247.55873f, 342.49704f, 261.5064f, 347.299f, "26.9"),
		line(56.587997f, 352.05246f, 111.66866f, 357.237f, "RoIAlign 30.9"),
		line(127.608864f, 352.05246f, 141.55653f, 357.237f, "51.8"),
		line(157.49673f, 352.05246f, 171.4444f, 357.237f, "32.1"),
		line(187.783f, 352.05246f, 201.73067f, 357.237f, "34.0"),
		line(217.67087f, 352.05246f, 231.61853f, 357.237f, "55.3"),
		line(247.55873f, 352.05246f, 261.5064f, 357.237f, "36.4"),
		line(97.024f, 362.81485f, 262.2042f, 367.573f, "+7.3 + 5.3 +10.5 +5.8 +2.6 +9.5"),
		line(50.112f, 375.97946f, 269.47473f, 381.164f, "(d) RoIAlign (ResNet-50-C5, stride 32): Mask-level and box-level"),
		line(50.112015f, 385.82703f, 269.4765f, 390.629f, "AP using large-stride features. Misalignments are more severe than"),
		line(50.112015f, 395.29102f, 257.15125f, 400.093f, "with stride-16 features (Table 2c), resulting in big accuracy gaps."),
		line(362.094f, 331.16403f, 402.59805f, 335.966f, "mask branch"),
		line(461.556f, 331.16403f, 471.7418f, 335.966f, "AP"),
		line(487.5385f, 331.16403f, 534.9208f, 337.073f, "AP50 AP75"),
		line(292.617f, 342.09802f, 309.0035f, 346.9f, "MLP"),
		line(340.778f, 341.09918f, 423.4159f, 346.9f, "fc: 1024→1024→80·282"),
		line(459.675f, 342.09802f, 473.62265f, 346.9f, "31.5"),
		line(489.56284f, 342.09802f, 503.5105f, 346.9f, "53.7"),
		line(519.4507f, 342.09802f, 533.3984f, 346.9f, "32.8"),
		line(292.617f, 352.036f, 309.0035f, 356.83798f, "MLP"),
		line(328.574f, 351.03622f, 435.62088f, 356.838f, "fc: 1024→1024→1024→80·282"),
		line(459.675f, 352.03604f, 473.62265f, 356.838f, "31.5"),
		line(489.56284f, 352.03604f, 503.5105f, 356.838f, "54.0"),
		line(519.4507f, 352.03604f, 533.3984f, 356.838f, "32.6"),
		line(292.621f, 361.73044f, 473.62265f, 367.174f, "FCN conv: 256→256→256→256→256→80 33.6"),
		line(489.56284f, 361.98947f, 503.5105f, 367.174f, "55.2"),
		line(519.4507f, 361.98947f, 533.3984f, 367.174f, "35.3"),
		line(286.141f, 375.58148f, 541.3685f, 380.76602f, "(e) Mask Branch (ResNet-50-FPN): Fully convolutional networks (FCN) vs."),
		line(286.141f, 385.42804f, 541.3677f, 390.23f, "multi-layer perceptrons (MLP, fully-connected) for mask prediction. FCNs im-"),
		line(286.141f, 394.89304f, 518.91595f, 399.695f, "prove results as they take advantage of explicitly encoding spatial layout.")
	);

	private static final List<Graphic> RULES = List.of(
		rule(52.603f, 227.85999f, 192.14099f),
		rule(52.603f, 248.432f, 192.14099f),
		rule(205.028f, 227.85999f, 334.893f),
		rule(205.028f, 248.432f, 334.893f),
		rule(347.78f, 227.65997f, 545.909f),
		rule(347.78f, 238.29498f, 545.909f),
		rule(347.78f, 258.56897f, 545.909f),
		rule(52.603f, 339.844f, 269.477f),
		rule(52.603f, 360.417f, 269.477f),
		rule(288.632f, 339.446f, 541.369f),
		rule(288.632f, 360.019f, 541.369f)
	);

	@Test
	@DisplayName("Mask R-CNN Table 2처럼 (a)~(e) 하위표 다섯 개가 붙은 표를 하위표 단위로 나눈다")
	void recoversCompositeFromPdfboxDiagnosticLines() {
		Caption table2 = new Caption(PAGE, CaptionKind.TABLE, "2", new Box(94.78999f, 409.94336f, 500.43613f, 415.776f));
		Caption figure6 = new Caption(PAGE, CaptionKind.FIGURE, "6", new Box(50f, 195f, 550f, 201.86902f));
		PageLayout page = new PageLayout(PAGE, 612, 792, LINES, List.of(table2, figure6), RULES);

		var result = TableRegionFinder.findComposite(page, table2).orElseThrow();

		assertEquals(List.of("a", "b", "c", "d", "e"),
			result.subTables().stream().map(TableRegionFinder.SubTableRegion::label).toList());
	}

	@Test
	@DisplayName("숫자로 끝나지 않는 일반 문장 줄은 합쳐진 숫자 행으로 보지 않는다")
	void rejectsOrdinaryProseWithoutNumericTail() {
		Box first = new Box(20, 20, 120, 25);
		Box second = new Box(20, 30, 120, 35);
		PageLayout page = new PageLayout(1, 200, 200,
			List.of(new TextLine(1, "Results from the experiment", first), new TextLine(1, "Discussion of the outcome", second)),
			List.of(), List.of());

		boolean merged = TableRegionFinder.hasMergedNumericRows(page, List.of(List.of(first), List.of(second)), new Box(20, 15, 120, 40));

		assertFalse(merged);
	}
}
