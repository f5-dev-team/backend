package com.f5.scholarship_backend.domain.crawl.client;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class CurlCrawlTransport {
	private static final int MAX_HEADER_BYTES = 131_072;
	private final boolean enabled;

	CurlCrawlTransport(@Value("${crawler.curl-enabled:false}") boolean enabled) {
		this.enabled = enabled;
	}

	boolean enabled() {
		return enabled;
	}

	Response get(URI uri, String accept, Duration connectTimeout, Duration timeout,
			int maxBytes, Supplier<? extends Exception> tooLarge) throws IOException, InterruptedException {
		Path work = Files.createTempDirectory("scholarship-crawl-");
		Path body = work.resolve("body");
		Path headers = work.resolve("headers");
		Path status = work.resolve("status");
		Process process = null;
		try {
			// curl does not follow redirects. The caller validates each target before sending another request.
			process = new ProcessBuilder("curl", "--disable", "--silent", "--globoff",
					"--http1.1", "--proto", "=https", "--tlsv1.2", "--tls-max", "1.2",
					"--connect-timeout", seconds(connectTimeout), "--max-time", seconds(timeout),
					"--max-filesize", Integer.toString(maxBytes),
					"--user-agent", "F5-ScholarshipCrawler/1.0", "--header", "Accept: " + accept,
					"--dump-header", headers.toString(), "--output", body.toString(),
					"--write-out", "%{http_code}", "--", uri.toASCIIString())
					.redirectOutput(status.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
			if (!process.waitFor(timeout.toMillis() + 1000, TimeUnit.MILLISECONDS)) {
				throw new TransferFailure("TIMEOUT");
			}
			return readResponse(process.exitValue(), status, headers, body, maxBytes, tooLarge);
		} finally {
			if (process != null && process.isAlive()) {
				process.destroyForcibly();
			}
			delete(body);
			delete(headers);
			delete(status);
			delete(work);
		}
	}

	static Response readResponse(int exitCode, Path status, Path headers, Path body, int maxBytes,
			Supplier<? extends Exception> tooLarge) throws IOException {
		if (exitCode != 0 && exitCode != 63) {
			throw new TransferFailure(switch (exitCode) {
				case 28 -> "TIMEOUT";
				case 35 -> "TLS_HANDSHAKE";
				case 60 -> "TLS_CERTIFICATE";
				default -> "CURL_EXIT_" + exitCode;
			});
		}
		var rawStatus = Files.readString(status, StandardCharsets.US_ASCII);
		if (!rawStatus.matches("[1-5][0-9]{2}") || Files.size(headers) > MAX_HEADER_BYTES) {
			throw new TransferFailure("INVALID_RESPONSE");
		}
		int statusCode = Integer.parseInt(rawStatus);
		var responseHeaders = parseHeaders(Files.readAllLines(headers, StandardCharsets.ISO_8859_1));
		// curl's transfer cap also applies to error bodies. Keep the HTTP result for redirects and retries.
		if (statusCode != 200) {
			return new Response(statusCode, responseHeaders, new byte[0]);
		}
		if (exitCode == 63 || (Files.exists(body) && Files.size(body) > maxBytes)) {
			var failure = tooLarge.get();
			if (failure instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new TransferFailure("SIZE_LIMIT");
		}
		return new Response(statusCode, responseHeaders, Files.exists(body) ? Files.readAllBytes(body) : new byte[0]);
	}

	static HttpHeaders parseHeaders(List<String> lines) {
		Map<String, List<String>> fields = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (var line : lines) {
			if (line.startsWith("HTTP/")) {
				fields.clear();
			} else {
				int colon = line.indexOf(':');
				if (colon > 0 && List.of("content-type", "location", "retry-after")
						.contains(line.substring(0, colon).toLowerCase(java.util.Locale.ROOT))) {
					fields.computeIfAbsent(line.substring(0, colon), key -> new ArrayList<>())
							.add(line.substring(colon + 1).strip());
				}
			}
		}
		return HttpHeaders.of(fields, (name, value) -> true);
	}

	private static String seconds(Duration duration) {
		return java.math.BigDecimal.valueOf(duration.toMillis(), 3).toPlainString();
	}

	private static void delete(Path path) {
		try {
			Files.deleteIfExists(path);
		} catch (IOException failure) {
			org.slf4j.LoggerFactory.getLogger(CurlCrawlTransport.class)
					.warn("Crawler temporary file cleanup failed: {}", failure.getClass().getSimpleName());
		}
	}

	record Response(int statusCode, HttpHeaders headers, byte[] body) {
		static Response from(HttpResponse<byte[]> response) {
			return new Response(response.statusCode(), response.headers(), response.body());
		}
	}

	static String failureReason(IOException failure) {
		if (failure instanceof TransferFailure) return failure.getMessage();
		if (failure instanceof javax.net.ssl.SSLHandshakeException) return "TLS_HANDSHAKE";
		if (failure instanceof java.net.http.HttpTimeoutException) return "TIMEOUT";
		return failure.getClass().getSimpleName();
	}

	static final class TransferFailure extends IOException {
		TransferFailure(String reason) {
			super(reason);
		}
	}
}
