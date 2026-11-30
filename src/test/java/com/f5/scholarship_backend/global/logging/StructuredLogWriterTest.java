package com.f5.scholarship_backend.global.logging;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class StructuredLogWriterTest {
	@Test
	void logbackDefinerUsesSpringContextSourceAndSharedInstanceIdRules() {
		LoggerContext context = new LoggerContext();
		context.putProperty("INSTANCE_ID_SOURCE", "../../node 1");
		SafeInstanceIdPropertyDefiner definer = new SafeInstanceIdPropertyDefiner();
		definer.setContext(context);

		assertThat(definer.getPropertyValue()).isEqualTo("....node1");
		assertThat(SafeInstanceIdPropertyDefiner.sanitize(" ")).isEqualTo("backend-01");
		assertThat(SafeInstanceIdPropertyDefiner.sanitize(".")).isEqualTo("backend-01");
		assertThat(SafeInstanceIdPropertyDefiner.sanitize("..")).isEqualTo("backend-01");
		assertThat(SafeInstanceIdPropertyDefiner.sanitize("a".repeat(129))).hasSize(128);
	}

	@Test
	void serializesAllFieldsAndTruncatesLargeDiagnosticDataAsValidJson() {
		Logger logger = (Logger) LoggerFactory.getLogger("JSONL");
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			StructuredLogWriter writer = new StructuredLogWriter(
					JsonMapper.builder().build(), "backend", "api", "test", "../../node 1");
			MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ignored?token=never-log");
			request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
					"/api/v1/analyses/{analysisId}");
			request.setAttribute(com.f5.scholarship_backend.global.config.RequestIdFilter.START_TIME_ATTRIBUTE,
					System.nanoTime() - 3_000_000);

			StackTraceElement[] frames = new StackTraceElement[100];
			String longName = "Frame".repeat(80);
			for (int index = 0; index < frames.length; index++) {
				frames[index] = new StackTraceElement(
						"com.example." + longName, "method" + longName, longName + ".java", index);
			}
			Exception failure = new IllegalStateException("Bearer eyJsecret-token");
			failure.setStackTrace(frames);
			List<String> fields = new ArrayList<>();
			for (int index = 0; index < 30; index++) {
				fields.add("field" + index);
			}
			Map<String, Object> context = new LinkedHashMap<>();
			context.put("validationFields", fields);
			context.put("unapprovedKey", "sensitive-value");

			writer.logHttpFailure(request, 500, "INTERNAL_SERVER_ERROR",
					"message".repeat(2_000), context, failure);

			assertThat(appender.list).hasSize(1);
			String line = appender.list.get(0).getFormattedMessage();
			assertThat(line.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(32 * 1024);
			assertThat(line).doesNotContain("never-log", "eyJsecret-token", "sensitive-value", "unapprovedKey");
			var event = JsonMapper.builder().build().readTree(line);
			assertThat(event.size()).isEqualTo(14);
			for (String key : List.of("timestamp", "level", "service", "component", "environment",
					"instanceId", "eventId", "event", "requestId", "code", "message", "http",
					"context", "exception")) {
				assertThat(event.has(key)).isTrue();
			}
			assertThat(event.get("instanceId").asText()).matches("[a-zA-Z0-9._-]+");
			assertThat(event.get("instanceId").asText()).isEqualTo("....node1");
			assertThat(event.get("level").asText()).isEqualTo("ERROR");
			assertThat(event.get("http").get("route").asText()).isEqualTo("/api/v1/analyses/{analysisId}");
			assertThat(event.get("message").asText().length()).isLessThanOrEqualTo(1_000);
			assertThat(event.get("context").get("validationFields").size()).isEqualTo(20);
			assertThat(event.get("context").get("logTruncated").asBoolean()).isTrue();
			assertThat(event.get("exception").get("stackTrace").asText().length()).isLessThanOrEqualTo(8_000);
			assertThat(event.get("exception").get("truncated").asBoolean()).isTrue();
		} finally {
			logger.detachAppender(appender);
			appender.stop();
		}
	}

	@Test
	void doesNotRecordRequestTargetWhenNoMatchedRouteExists() {
		Logger logger = (Logger) LoggerFactory.getLogger("JSONL");
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			StructuredLogWriter writer = new StructuredLogWriter(
					JsonMapper.builder().build(), "backend", "api", "test", "backend-01");
			HttpServletRequest request = new MockHttpServletRequest("GET", "/private/path?email=student@example.com");
			writer.logHttpFailure(request, 401, "TOKEN_INVALID", "인증 실패", Map.of(), null);

			String line = appender.list.get(0).getFormattedMessage();
			assertThat(line).doesNotContain("/private/path", "student@example.com");
			assertThat(JsonMapper.builder().build().readTree(line).get("http").get("route").isNull()).isTrue();
		} finally {
			logger.detachAppender(appender);
			appender.stop();
		}
	}

}
