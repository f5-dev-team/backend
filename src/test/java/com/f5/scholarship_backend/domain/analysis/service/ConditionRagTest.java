package com.f5.scholarship_backend.domain.analysis.service;

import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.matching.enums.ConditionReason;
import com.f5.scholarship_backend.domain.matching.enums.ConditionStatus;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

class ConditionRagTest {
    @Test
    void preservesReviewAndUsesOnlyRelevantProfileData() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var captured = new AtomicReference<String>();
        var c = new ScholarshipCondition(1, 2, "grade", "TEXT", null, "check", true, "quote", null, null, null, null);
        var response = new AtomicReference<>("""
                {"scholarshipId":"1","scholarshipVersion":2,"results":[{"conditionId":"%s","status":"MET",
                "reason":"possible","evidence":[{"quote":"quote","sourceLocation":{"documentId":null,"page":null,"section":null}}]}]}
                """.formatted(c.getConditionId()));
        server.createContext("/api/ai/condition-analyses", exchange -> {
            captured.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
        });
        server.start();
        try {
            var json = JsonMapper.builder().build();
            var rag = new ConditionRag(true, URI.create("http://127.0.0.1:" + server.getAddress().getPort()), json, null);
            var profile = json.readTree("{\"grade\":2,\"userId\":99}");
            var unresolved = List.of(new ConditionResult(c.getConditionId(), "grade", true, null, "check", null, null,
                    ConditionReason.UNSUPPORTED_RULE, "review"));
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            var enriched = rag.enrich(1, 2, profile, List.of(c), unresolved, "quote", deadline).get(0);
            assertThat(enriched.aiOpinion().status()).isEqualTo(ConditionStatus.MET);
            assertThat(enriched.reasonCode()).isEqualTo(ConditionReason.UNSUPPORTED_RULE);
            assertThat(json.readTree(captured.get()).get("studentProfile")).isEqualTo(json.readTree("{\"grade\":2}"));
            assertThat(rag.enrich(1, 2, profile, List.of(c), unresolved, "different", deadline)).isEqualTo(unresolved);
            response.set("{}");
            assertThat(rag.enrich(1, 2, profile, List.of(c), unresolved, "quote", deadline)).isEqualTo(unresolved);
        } finally {
            server.stop(0);
        }
    }
}
