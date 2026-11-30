package com.f5.scholarship_backend.global;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.f5.scholarship_backend.global.logging.StructuredLogWriter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionLoggingTest {
	/** 애플리케이션 위치 우선 선택과 외부 위치 대체 및 빈 스택의 안전한 로그를 검증한다. */
	@ParameterizedTest
	@ValueSource(ints = {0, 1, 2})
	void logsSanitizedStackTraceWithoutThrowableMessages(int scenario) {
		Logger logger = (Logger) LoggerFactory.getLogger("JSONL");
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			StructuredLogWriter writer = new StructuredLogWriter(
					JsonMapper.builder().build(), "backend", "api", "test", "backend-01");
			var original = new IllegalStateException("secret-message", new RuntimeException("secret-cause"));
			original.addSuppressed(new RuntimeException("secret-suppressed"));
			var external = new StackTraceElement("example.Library", "run", "Library.java", 7);
			var application = new StackTraceElement(
					"com.f5.scholarship_backend.domain.analysis.service.AnalysisService", "create", "AnalysisService.java", 42);
			original.setStackTrace(switch (scenario) {
				case 0 -> new StackTraceElement[] {external, application};
				case 1 -> new StackTraceElement[] {external};
				default -> new StackTraceElement[0];
			});
			var request = new MockHttpServletRequest();
			writer.logHttpFailure(request, 500, "INTERNAL_SERVER_ERROR", "서버 요청 처리 실패",
					java.util.Map.of(), original);

			assertThat(appender.list).hasSize(1);
			String line = appender.list.get(0).getFormattedMessage();
			var event = JsonMapper.builder().build().readTree(line);
			String stackTrace = event.get("exception").get("stackTrace").asText();
			assertThat(line).contains(IllegalStateException.class.getName())
					.doesNotContain("secret-message", "secret-cause", "secret-suppressed");
			if (scenario == 0) {
				assertThat(stackTrace).contains(application.getClassName() + ".create");
			} else if (scenario == 1) {
				assertThat(stackTrace).contains("example.Library.run");
			} else {
				assertThat(stackTrace)
						.contains(IllegalStateException.class.getName(), "Caused by: java.lang.RuntimeException");
			}
			assertThat(original.getMessage()).isEqualTo("secret-message");
			assertThat(original.getCause().getMessage()).isEqualTo("secret-cause");
		} finally {
			logger.detachAppender(appender);
			appender.stop();
		}
	}
}