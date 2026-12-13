package dddan.paper_summary.arxiv.service;

import dddan.paper_summary.arxiv.config.ArxivProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PDF 다운로드의 주소 검사와 내용 검사(PDF 여부, 최대 크기)를 확인한다.
 * - 네트워크 연결 없이 확인할 수 있는 부분만 다룬다.
 */
class PdfDownloadServiceTest {

	private static final long MAX_BYTES = 100;

	private final PdfDownloadService service = new PdfDownloadService(new ArxivProperties(
		"https://export.arxiv.org/api/query",
		Duration.ofSeconds(1),
		Duration.ofSeconds(1),
		Duration.ofSeconds(1),
		DataSize.ofBytes(MAX_BYTES),
		"paperbite-test"
	));

	@TempDir
	Path dir;

	@ParameterizedTest
	@DisplayName("https + arxiv.org 호스트는 허용한다")
	@ValueSource(strings = {
		"https://arxiv.org/pdf/1706.03762.pdf",
		"https://export.arxiv.org/pdf/1706.03762.pdf",
		"HTTPS://ARXIV.ORG/pdf/1706.03762.pdf"
	})
	void allowsArxivHttps(String url) {
		assertDoesNotThrow(() -> PdfDownloadService.toAllowedUri(url));
	}

	@ParameterizedTest
	@DisplayName("http, 다른 호스트, 잘못된 URL은 IOException")
	@ValueSource(strings = {
		"http://arxiv.org/pdf/1706.03762.pdf",        // https가 아님 (리다이렉트로 내려가는 경우)
		"ftp://arxiv.org/pdf/1706.03762.pdf",
		"https://example.com/a.pdf",
		"https://arxiv.org.evil.com/a.pdf",           // arxiv.org로 시작하는 다른 호스트
		"https://evilarxiv.org/a.pdf",                // arxiv.org로 끝나는 다른 호스트
		"https:///a.pdf",                             // 호스트 없음
		"https://arxiv.org/pdf/a b.pdf"               // URI 형식 오류
	})
	void rejectsNotAllowedUri(String url) {
		assertThrows(IOException.class, () -> PdfDownloadService.toAllowedUri(url));
	}

	@Test
	@DisplayName("다른 호스트는 연결하지 않고 다운로드 실패")
	void downloadRejectsOtherHost() {
		Path target = dir.resolve("a.pdf");

		assertThrows(IOException.class, () -> service.download("https://example.com/a.pdf", target));
		assertFalse(Files.exists(target));
	}

	@Test
	@DisplayName("형식이 잘못된 URL은 500이 아닌 IOException으로 실패")
	void downloadWrapsInvalidUrl() {
		Path target = dir.resolve("a.pdf");

		assertThrows(IOException.class, () -> service.download("https://arxiv.org/pdf/a b", target));
	}

	@Test
	@DisplayName("PDF 시그니처로 시작하면 그대로 저장한다")
	void copiesPdf() throws IOException {
		byte[] body = "%PDF-1.4 body".getBytes(StandardCharsets.US_ASCII);
		Path target = dir.resolve("a.pdf");

		PdfDownloadService.copyPdf(new ByteArrayInputStream(body), target, MAX_BYTES);

		assertArrayEquals(body, Files.readAllBytes(target));
	}

	@ParameterizedTest
	@DisplayName("PDF가 아니면 IOException (크기 초과 예외가 아님)")
	@ValueSource(strings = {"<html>not pdf</html>", "%PD", ""})
	void rejectsNotPdf(String content) {
		Path target = dir.resolve("a.pdf");
		byte[] body = content.getBytes(StandardCharsets.US_ASCII);

		IOException e = assertThrows(IOException.class,
			() -> PdfDownloadService.copyPdf(new ByteArrayInputStream(body), target, MAX_BYTES));
		assertFalse(e instanceof PdfDownloadService.PdfTooLargeException);
	}

	@Test
	@DisplayName("최대 크기를 넘으면 PdfTooLargeException")
	void rejectsTooLarge() {
		byte[] body = ("%PDF-" + "x".repeat((int) MAX_BYTES)).getBytes(StandardCharsets.US_ASCII);
		Path target = dir.resolve("a.pdf");

		assertThrows(PdfDownloadService.PdfTooLargeException.class,
			() -> PdfDownloadService.copyPdf(new ByteArrayInputStream(body), target, MAX_BYTES));
	}
}