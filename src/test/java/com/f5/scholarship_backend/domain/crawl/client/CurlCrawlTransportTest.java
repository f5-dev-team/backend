package com.f5.scholarship_backend.domain.crawl.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import com.f5.scholarship_backend.domain.crawl.config.CrawlProperties;
import com.f5.scholarship_backend.domain.crawl.model.CrawledPost;
import com.f5.scholarship_backend.domain.document.config.FileProperties;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CurlCrawlTransportTest {
	private static final URI BASE = URI.create("https://www.gachon.ac.kr/bbs/kor/478/artclList.do");
	private static final Duration TIMEOUT = Duration.ofSeconds(2);
	private final CrawlProperties config = new CrawlProperties(false, BASE, "-", "Asia/Seoul", 180,
			2, 5, Duration.ZERO, TIMEOUT, TIMEOUT, 1000, Duration.ofMinutes(1), Duration.ofMinutes(1));

	@Test
	void parsesOnlyTheFinalResponseHeaders() {
		var headers = CurlCrawlTransport.parseHeaders(List.of("HTTP/1.1 200 Connection established",
				"Retry-After: 20", "", "HTTP/1.1 302 Found", "lOcAtIoN: /kor/1146/subview.do?enc=test",
				"Content-Type: text/html", "Set-Cookie: ignored"));
		assertThat(headers.firstValue("location")).contains("/kor/1146/subview.do?enc=test");
		assertThat(headers.firstValue("content-type")).contains("text/html");
		assertThat(headers.firstValue("retry-after")).isEmpty();
		assertThat(headers.firstValue("set-cookie")).isEmpty();
	}

	@Test
	void curlModeFollowsAllowedHtmlRedirectAndPreservesQuery() throws Exception {
		var curl = mock(CurlCrawlTransport.class);
		when(curl.enabled()).thenReturn(true);
		var client = new GachonHttpClient(config, new CrawlRequestThrottle(config), curl);
		var target = URI.create("https://www.gachon.ac.kr/kor/1146/subview.do?enc=test");
		when(curl.get(eq(BASE), eq("text/html"), eq(TIMEOUT), eq(TIMEOUT), eq(1000), any()))
				.thenReturn(response(302, "Location", target.toString(), ""));
		when(curl.get(eq(target), eq("text/html"), eq(TIMEOUT), eq(TIMEOUT), eq(1000), any()))
				.thenReturn(response(200, "Content-Type", "text/html; charset=UTF-8", "notice"));
		assertThat(client.get(BASE)).isEqualTo("notice");

		when(curl.get(eq(BASE), eq("text/html"), eq(TIMEOUT), eq(TIMEOUT), eq(1000), any()))
				.thenReturn(response(302, "Location", "https://other.example/file", ""));
		assertThatThrownBy(() -> client.get(BASE)).isInstanceOf(CrawlException.class);
		org.mockito.Mockito.verify(curl, org.mockito.Mockito.never()).get(
				eq(URI.create("https://other.example/file")), any(), any(), any(), eq(1000), any());
	}

	@Test
	void attachmentUsesCurlAndPassesBodyToExistingValidationFlow() throws Exception {
		var curl = mock(CurlCrawlTransport.class);
		when(curl.enabled()).thenReturn(true);
		var files = new FileProperties(false, "", "", "originals", 1000, 10, 10000, TIMEOUT);
		var downloader = new GachonAttachmentDownloader(config, files, new CrawlRequestThrottle(config), curl);
		var uri = BASE.resolve("/bbs/kor/478/127701/download.do");
		when(curl.get(eq(uri), eq("application/pdf, application/x-hwp, application/octet-stream"),
				eq(TIMEOUT), eq(TIMEOUT), eq(1000), any()))
				.thenReturn(response(200, "Content-Type", "application/x-msdownload", "attachment bytes"));
		assertThat(downloader.download(new CrawledPost.Attachment("example.hwp", uri)))
				.isEqualTo("attachment bytes".getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void keepsRetryStatusWhenCurlAbortsAnOversizedErrorBody(@TempDir Path directory) throws Exception {
		var status = Files.writeString(directory.resolve("status"), "503");
		var headers = Files.writeString(directory.resolve("headers"), "HTTP/1.1 503 Service Unavailable\r\nRetry-After: 5\r\n");
		var body = Files.writeString(directory.resolve("body"), "oversized error body");

		var response = CurlCrawlTransport.readResponse(63, status, headers, body, 4, DocumentException::limitExceeded);

		assertThat(response.statusCode()).isEqualTo(503);
		assertThat(response.headers().firstValue("Retry-After")).contains("5");
		assertThat(response.body()).isEmpty();
	}

	@Test
	void rejectsOversizedSuccessfulAttachment(@TempDir Path directory) throws Exception {
		var status = Files.writeString(directory.resolve("status"), "200");
		var headers = Files.writeString(directory.resolve("headers"), "HTTP/1.1 200 OK\r\n");
		var body = Files.writeString(directory.resolve("body"), "oversized attachment");

		for (int exitCode : List.of(0, 63)) {
			assertThatThrownBy(() -> CurlCrawlTransport.readResponse(
					exitCode, status, headers, body, 4, DocumentException::limitExceeded))
					.isInstanceOfSatisfying(DocumentException.class, failure -> assertThat(failure.isLimitExceeded()).isTrue());
		}
	}

	private static CurlCrawlTransport.Response response(int status, String header, String value, String body) {
		return new CurlCrawlTransport.Response(status, HttpHeaders.of(Map.of(header, List.of(value)), (key, content) -> true),
				body.getBytes(StandardCharsets.UTF_8));
	}
}
