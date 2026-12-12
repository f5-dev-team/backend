package com.f5.scholarship_backend.domain.analysis.service;

import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.matching.enums.ConditionStatus;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class ConditionRagTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final JsonNode profile = json.readTree("{\"grade\":2,\"userId\":99}");
    private final LinkedBlockingQueue<JsonNode> requests = new LinkedBlockingQueue<>();
    private final AtomicReference<HttpExchange> stalled = new AtomicReference<>();
    private final ScholarshipCondition first = condition(1);
    private final ScholarshipCondition second = condition(2);
    private HttpServer server;
    private ConditionRag rag;
    private volatile int firstStatus = 200;
    private volatile String firstResponse = response(first, 1, 2, "quote");
    private volatile boolean stallFirst;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/ai/condition-analyses", exchange -> {
            var request = json.readTree(exchange.getRequestBody().readAllBytes());
            requests.add(request);
            boolean firstRequest = request.path("scholarshipId").asText().equals("1");
            if (firstRequest && stallFirst) {
                stalled.set(exchange);
                return;
            }
            byte[] body = (firstRequest ? firstResponse : response(second, 2, 2, "quote"))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(firstRequest ? firstStatus : 200, body.length);
            try (var stream = exchange.getResponseBody()) {
                stream.write(body);
            }
        });
        server.start();
        rag = new ConditionRag(true, URI.create("http://127.0.0.1:" + server.getAddress().getPort()), json, null);
    }

    @AfterEach
    void stopServer() {
        var exchange = stalled.get();
        if (exchange != null) {
            exchange.close();
        }
        server.stop(0);
    }

    @Test
    void preservesReviewAndUsesOnlyRelevantProfileData() {
        firstResponse = response(first, 1, 2, "first\\u00a0line");
        var enriched = enrich(first, "first line", Duration.ofSeconds(5)).get(0);
        assertThat(enriched.aiOpinion().status()).isEqualTo(ConditionStatus.MET);
        assertThat(enriched.reasonCode()).isEqualTo(ConditionReason.UNSUPPORTED_RULE);
        assertRequest(first);
    }

    @Test
    void rejectsUnmatchedQuoteEmptyResponseAndWhitespaceOnlyQuote() {
        assertRejected("different");
        firstResponse = "{}";
        assertRejected("quote");
        firstResponse = response(first, 1, 2, "\\u00a0");
        assertRejected("quote");
    }

    @Test
    void rejectsWrongScholarshipAndVersion() {
        firstResponse = response(first, 2, 2, "quote");
        assertRejected("quote");
        firstResponse = response(first, 1, 3, "quote");
        assertRejected("quote");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void continuesWithNextScholarshipAfterNotFoundOrTimeout(boolean timeout) {
        firstStatus = 404;
        stallFirst = timeout;
        assertThat(enrich(first, "quote", Duration.ofSeconds(timeout ? 2 : 5))).containsExactly(unresolved(first));
        assertRequest(first);
        assertThat(enrich(second, "quote", Duration.ofSeconds(5)).get(0).aiOpinion().status())
                .isEqualTo(ConditionStatus.MET);
        assertRequest(second);
    }

    @Test
    void skipsHttpCallWhenAnalysisBudgetHasExpired() {
        assertThat(enrich(first, "quote", Duration.ofSeconds(-1))).containsExactly(unresolved(first));
        assertThat(requests).isEmpty();
    }

    private void assertRejected(String body) {
        assertThat(enrich(first, body, Duration.ofSeconds(5))).containsExactly(unresolved(first));
        assertRequest(first);
    }

    private void assertRequest(ScholarshipCondition condition) {
        var request = requests.poll();
        assertThat(request).isNotNull();
        assertThat(request.path("scholarshipId").asText()).isEqualTo(condition.getScholarshipId().toString());
        assertThat(request.path("scholarshipVersion").asInt()).isEqualTo(condition.getVersion());
        assertThat(request.path("conditions").get(0).path("conditionId").asText()).isEqualTo(condition.getConditionId());
        assertThat(request.path("studentProfile")).isEqualTo(json.readTree("{\"grade\":2}"));
    }

    private List<ConditionResult> enrich(ScholarshipCondition condition, String body, Duration timeout) {
        return rag.enrich(condition.getScholarshipId(), condition.getVersion(), profile, List.of(condition),
                List.of(unresolved(condition)), body, System.nanoTime() + timeout.toNanos());
    }

    private static ConditionResult unresolved(ScholarshipCondition condition) {
        return new ConditionResult(condition.getConditionId(), "grade", true, null, "check", null, null,
                ConditionReason.UNSUPPORTED_RULE, "review");
    }

    private static ScholarshipCondition condition(long id) {
        return new ScholarshipCondition(id, 2, "grade", "TEXT", null, "check", true, "quote", null, null, null, null);
    }

    private static String response(ScholarshipCondition condition, long id, int version, String quote) {
        return """
                {"scholarshipId":"%d","scholarshipVersion":%d,"results":[{"conditionId":"%s","status":"MET",
                "reason":"possible","evidence":[{"quote":"%s","sourceLocation":{"documentId":null,"page":null,"section":null}}]}]}
                """.formatted(id, version, condition.getConditionId(), quote);
    }
}
