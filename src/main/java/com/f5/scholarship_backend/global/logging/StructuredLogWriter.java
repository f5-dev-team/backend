package com.f5.scholarship_backend.global.logging;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.f5.scholarship_backend.global.config.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.pattern.PathPattern;
import tools.jackson.databind.json.JsonMapper;

@Component
public class StructuredLogWriter {
	private static final Logger JSONL = LoggerFactory.getLogger("JSONL");
	private static final int MAX_LINE_BYTES = 32 * 1024;
	private static final int MAX_MESSAGE_CHARS = 1_000;
	private static final int MAX_STACK_CHARS = 8_000;
	private static final DateTimeFormatter TIMESTAMP_FORMAT =
			DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC);
	private static final Set<String> CONTEXT_KEYS = Set.of(
			"analysisId", "scholarshipId", "documentId", "crawlRunId",
			"scholarshipVersion", "profileVersion", "stage", "dependency", "causeCode",
			"attempt", "durationMs", "problemInstance", "validationFields", "logTruncated");
	private static final String SECRET_PATTERN =
			"(?i)(Bearer\\s+)[A-Za-z0-9._~+/-]+=*|"
					+ "(password|passwd|authorization|cookie|api[_-]?key|secret|token)"
					+ "(\\s*[=:]\\s*)([^\\s,;]+)";

	private final JsonMapper jsonMapper;
	private final String service;
	private final String component;
	private final String environment;
	private final String instanceId;

	public StructuredLogWriter(JsonMapper jsonMapper,
			@Value("${app.logging.service:backend}") String service,
			@Value("${app.logging.component:api}") String component,
			@Value("${app.logging.environment:local}") String environment,
			@Value("${app.logging.instance-id:backend-01}") String instanceId) {
		this.jsonMapper = jsonMapper;
		this.service = safeConfigurationValue(service, "backend");
		this.component = safeConfigurationValue(component, "api");
		this.environment = safeEnvironment(environment);
		this.instanceId = sanitizeInstanceId(instanceId);
	}

	public void logHttpCompleted(HttpServletRequest request, int status) {
		write("INFO", "HTTP_REQUEST_COMPLETED", request, status, null,
				"HTTP 요청 처리 완료", Map.of(), null);
	}

	public void logHttpFailure(HttpServletRequest request, int status, String code, String message,
			Map<String, ?> context, Exception exception) {
		logHttpFailure(request, status, code, message, context, exception, false);
	}

	public void logHttpFailure(HttpServletRequest request, int status, String code, String message,
			Map<String, ?> context, Exception exception, boolean expectedNormalFlow) {
		write(expectedNormalFlow ? "INFO" : status >= 500 ? "ERROR" : "WARN",
				"HTTP_REQUEST_FAILED", request, status,
				code, message, context, status >= 500 ? exception : null);
	}

	private void write(String level, String event, HttpServletRequest request, Integer status,
			String code, String message, Map<String, ?> suppliedContext, Exception exception) {
		try {
			Map<String, Object> context = sanitizeContext(suppliedContext);
			ExceptionInfo exceptionInfo = exception == null ? null : exceptionInfo(exception);
			boolean[] truncated = {exceptionInfo != null && exceptionInfo.truncated()};
			String sanitizedMessage = sanitize(message);
			String safeMessage = limit(sanitizedMessage, MAX_MESSAGE_CHARS);
			if (!safeMessage.equals(sanitizedMessage)) {
				truncated[0] = true;
			}
			String json = serialize(level, event, request, status, code, safeMessage,
					context, exceptionInfo, truncated[0]);
			if (json.getBytes(StandardCharsets.UTF_8).length > MAX_LINE_BYTES) {
				json = fitLine(level, event, request, status, code, safeMessage,
						context, exceptionInfo, truncated);
			}
			if (json.getBytes(StandardCharsets.UTF_8).length > MAX_LINE_BYTES) {
				throw new IllegalStateException("Structured log exceeded its maximum size");
			}
			switch (level) {
				case "WARN" -> JSONL.warn("{}", json);
				case "ERROR" -> JSONL.error("{}", json);
				default -> JSONL.info("{}", json);
			}
		} catch (RuntimeException loggingFailure) {
			System.err.println("LOG_WRITE_FAILED");
		}
	}

	private String fitLine(String level, String event, HttpServletRequest request, Integer status,
			String code, String message, Map<String, Object> context, ExceptionInfo exception,
			boolean[] truncated) {
		if (exception != null && !exception.stackTrace().isEmpty()) {
			exception = new ExceptionInfo(exception.type(), "", true);
			truncated[0] = true;
			String json = serialize(level, event, request, status, code, message, context, exception, true);
			if (json.getBytes(StandardCharsets.UTF_8).length <= MAX_LINE_BYTES) {
				return json;
			}
		}
		if (message.length() > 128) {
			message = limit(message, 128);
			truncated[0] = true;
			String json = serialize(level, event, request, status, code, message, context, exception, true);
			if (json.getBytes(StandardCharsets.UTF_8).length <= MAX_LINE_BYTES) {
				return json;
			}
		}
		context.keySet().removeIf(key -> !key.equals("problemInstance") && !key.equals("logTruncated"));
		truncated[0] = true;
		context.put("logTruncated", true);
		return serialize(level, event, request, status, code, message, context, exception, true);
	}

	private String serialize(String level, String event, HttpServletRequest request, Integer status,
			String code, String message, Map<String, Object> context, ExceptionInfo exception, boolean truncated) {
		Map<String, Object> record = new LinkedHashMap<>();
		record.put("timestamp", TIMESTAMP_FORMAT.format(Instant.now()));
		record.put("level", level);
		record.put("service", service);
		record.put("component", component);
		record.put("environment", environment);
		record.put("instanceId", instanceId);
		record.put("eventId", UUID.randomUUID().toString());
		record.put("event", event);
		record.put("requestId", requestId(request));
		record.put("code", code);
		record.put("message", message);
		record.put("http", http(request, status));
		Map<String, Object> finalContext = new LinkedHashMap<>(context);
		if (truncated) {
			finalContext.put("logTruncated", true);
		}
		record.put("context", finalContext);
		record.put("exception", exception == null ? null : exception.asMap());
		return jsonMapper.writeValueAsString(record);
	}

	private Map<String, Object> http(HttpServletRequest request, Integer status) {
		if (request == null) {
			return null;
		}
		Map<String, Object> http = new LinkedHashMap<>();
		String method = request.getMethod();
		http.put("method", method != null && method.matches("[A-Z]{1,16}") ? method : "OTHER");
		http.put("route", route(request));
		http.put("status", status);
		http.put("durationMs", durationMs(request));
		return http;
	}

	public static String route(HttpServletRequest request) {
		Object match = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		if (match instanceof PathPattern pathPattern) {
			String pattern = pathPattern.getPatternString();
			return pattern.length() <= 512 ? pattern : null;
		}
		if (match instanceof String pattern && pattern.length() <= 512
				&& pattern.startsWith("/") && !pattern.contains("?") && !pattern.contains("#")) {
			return pattern;
		}
		return null;
	}

	private String requestId(HttpServletRequest request) {
		String requestId = request == null ? MDC.get("requestId") : RequestIdFilter.getRequestId(request);
		return requestId != null && requestId.matches("[a-zA-Z0-9._-]{1,64}")
				? requestId : "req-" + UUID.randomUUID();
	}

	private long durationMs(HttpServletRequest request) {
		Object started = request.getAttribute(RequestIdFilter.START_TIME_ATTRIBUTE);
		return started instanceof Long startNanos
				? Math.max(0, (System.nanoTime() - startNanos) / 1_000_000) : 0;
	}

	private Map<String, Object> sanitizeContext(Map<String, ?> supplied) {
		Map<String, Object> result = new LinkedHashMap<>();
		if (supplied == null) {
			return result;
		}
		for (Map.Entry<String, ?> entry : supplied.entrySet()) {
			String key = entry.getKey();
			if (!CONTEXT_KEYS.contains(key)) {
				continue;
			}
			Object value = entry.getValue();
			if (key.equals("validationFields") && value instanceof Iterable<?> fields) {
				List<String> safeFields = new ArrayList<>();
				for (Object field : fields) {
					if (safeFields.size() == 20) {
						break;
					}
					safeFields.add(sanitizeValidationField(field));
				}
				result.put(key, safeFields);
			} else if (key.equals("logTruncated") && value instanceof Boolean) {
				result.put(key, value);
			} else if (Set.of("scholarshipVersion", "profileVersion", "attempt", "durationMs")
					.contains(key) && value instanceof Number number
					&& number.longValue() >= 0 && number.doubleValue() == number.longValue()) {
				result.put(key, number.longValue());
			} else if (value instanceof String text && isSafeContextString(key, text)) {
				result.put(key, text);
			}
		}
		return result;
	}

	private String sanitizeValidationField(Object field) {
		if (!(field instanceof String text) || text.length() > 128
				|| !text.matches("[A-Za-z][A-Za-z0-9_.\\[\\]]*")) {
			return "requestBody";
		}
		return text;
	}

	private boolean isSafeContextString(String key, String value) {
		if (key.equals("problemInstance")) {
			return value.matches("urn:uuid:[0-9a-fA-F-]{36}");
		}
		if (Set.of("analysisId", "scholarshipId", "documentId", "crawlRunId").contains(key)) {
			return value.matches("[a-zA-Z0-9._-]{1,64}");
		}
		return value.matches("[a-zA-Z][a-zA-Z0-9._-]{0,63}");
	}

	private ExceptionInfo exceptionInfo(Exception exception) {
		StringBuilder stack = new StringBuilder(exception.getClass().getName());
		Throwable current = exception.getCause();
		int causes = 0;
		while (current != null && causes++ < 4) {
			stack.append("\nCaused by: ").append(current.getClass().getName());
			current = current.getCause();
		}
		int frameCount = 0;
		boolean omittedFrames = false;
		for (StackTraceElement frame : exception.getStackTrace()) {
			if (frameCount++ == 60) {
				stack.append("\n... additional frames omitted");
				omittedFrames = true;
				break;
			}
			stack.append("\n at ").append(frame.getClassName()).append('.').append(frame.getMethodName())
					.append('(').append(frame.getFileName() == null ? "Unknown Source" : frame.getFileName())
					.append(':').append(frame.getLineNumber()).append(')');
		}
		String complete = stack.toString();
		String limited = limit(complete, MAX_STACK_CHARS);
		return new ExceptionInfo(exception.getClass().getName(), limited,
				omittedFrames || !complete.equals(limited));
	}

	private String sanitize(String value) {
		if (value == null) {
			return "";
		}
		return value.replaceAll(SECRET_PATTERN, "$1$2$3[REDACTED]")
				.replaceAll("[\\r\\n\\t\\p{Cntrl}]", " ");
	}

	private String limit(String value, int maxChars) {
		if (value.length() <= maxChars) {
			return value;
		}
		int end = maxChars;
		if (Character.isHighSurrogate(value.charAt(end - 1))) {
			end--;
		}
		return value.substring(0, end);
	}

	private static String sanitizeInstanceId(String value) {
		String sanitized = value == null ? "" : value.replaceAll("[^a-zA-Z0-9._-]", "");
		if (sanitized.length() > 128) {
			sanitized = sanitized.substring(0, 128);
		}
		return sanitized.isBlank() || sanitized.equals(".") || sanitized.equals("..")
				? "backend-01" : sanitized;
	}

	private static String safeConfigurationValue(String value, String fallback) {
		if (value == null || value.isBlank()) {
			return fallback;
		}
		String safeValue = value.replaceAll("[^a-zA-Z0-9._-]", "");
		return safeValue.isBlank() ? fallback : limitStatic(safeValue, 64);
	}

	private static String limitStatic(String value, int maxLength) {
		return value.length() <= maxLength ? value : value.substring(0, maxLength);
	}

	private static String safeEnvironment(String value) {
		return value != null && Set.of("local", "test", "staging", "production").contains(value)
				? value : "local";
	}

	private record ExceptionInfo(String type, String stackTrace, boolean truncated) {
		private Map<String, Object> asMap() {
			Map<String, Object> value = new LinkedHashMap<>();
			value.put("type", type);
			value.put("stackTrace", stackTrace);
			value.put("truncated", truncated);
			return value;
		}
	}
}
