package com.f5.scholarship_backend.domain.analysis.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.regex.Pattern;
import com.f5.scholarship_backend.domain.analysis.dto.AiOpinion;
import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.document.repository.VersionDocumentRepository;
import com.f5.scholarship_backend.domain.matching.enums.ConditionStatus;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class ConditionRag {
    private static final Pattern WHITESPACE = Pattern.compile("[\\p{Z}\\s]+");
    private final boolean enabled;
    private final URI endpoint;
    private final JsonMapper json;
    private final VersionDocumentRepository documents;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    ConditionRag(@Value("${condition-rag.enabled:false}") boolean enabled,
            @Value("${condition-rag.base-url:${document-analysis.base-url:http://localhost:8000}}") URI base,
            JsonMapper json, VersionDocumentRepository documents) {
        this.enabled = enabled;
        this.endpoint = base.resolve("/api/ai/condition-analyses");
        this.json = json;
        this.documents = documents;
    }

    boolean isEnabled() {
        return enabled;
    }

    static boolean hasUnresolvedText(List<ScholarshipCondition> requirements, List<ConditionResult> unresolved) {
        return unresolvedText(requirements, unresolved).findAny().isPresent();
    }

    private static Stream<ScholarshipCondition> unresolvedText(
            List<ScholarshipCondition> requirements, List<ConditionResult> unresolved) {
        var ids = unresolved.stream().map(ConditionResult::conditionId).collect(Collectors.toSet());
        return requirements.stream().filter(c -> ids.contains(c.getConditionId()) && "TEXT".equals(c.getOperator()));
    }

    List<ConditionResult> enrich(long id, int version, JsonNode profile, List<ScholarshipCondition> requirements,
            List<ConditionResult> unresolved, String body, long deadline) {
        if (!enabled || unresolved.isEmpty() || deadline - System.nanoTime() <= 0) return unresolved;
        var selected = unresolvedText(requirements, unresolved)
                .map(c -> new Input(c.getConditionId(), c.getFieldName(), c.getDescription(), c.getSourceQuote())).toList();
        if (selected.isEmpty()) return unresolved;
        var request = Map.of("scholarshipId", Long.toString(id), "scholarshipVersion", version,
                "conditions", selected, "studentProfile", selectProfile(profile, selected));
        try {
            var payload = json.writeValueAsString(request);
            long remaining = Math.min(Duration.ofSeconds(30).toNanos(), deadline - System.nanoTime());
            if (remaining <= 0) return unresolved;
            var call = HttpRequest.newBuilder(endpoint).timeout(Duration.ofNanos(remaining))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var future = http.sendAsync(call, HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> response;
            try {
                response = future.get(remaining, TimeUnit.NANOSECONDS);
            } finally {
                future.cancel(true);
            }
            if (response.statusCode() != 200) return unresolved;
            var reply = json.readValue(response.body(), Reply.class);
            if (!Long.toString(id).equals(reply.scholarshipId()) || reply.scholarshipVersion() != version
                    || reply.results() == null || reply.results().size() != selected.size()) return unresolved;
            var expected = selected.stream().map(Input::conditionId).collect(Collectors.toSet());
            var opinions = new HashMap<String, AiOpinion>();
            Set<String> linked = null;
            for (var r : reply.results()) {
                if (!expected.remove(r.conditionId()) || r.status() == null || r.reason() == null || r.reason().isBlank()
                        || r.evidence() == null || (r.evidence().isEmpty() && r.status() != ConditionStatus.NEEDS_REVIEW)) return unresolved;
                for (var citation : r.evidence()) {
                    var location = citation.sourceLocation();
                    if (location == null || citation.quote() == null
                            || (location.page() != null && location.page() < 1)) return unresolved;
                    String quote = WHITESPACE.matcher(citation.quote()).replaceAll(" ").strip();
                    if (quote.isEmpty()) return unresolved;
                    if (location.documentId() == null) {
                        if (!body.contains(quote)) return unresolved;
                    } else {
                        // FastAPI verifies the extracted attachment text. Check ownership of its citation here.
                        if (linked == null) linked = documents.findDocumentMetadata(id, version).stream()
                                .map(d -> d.getDocumentId().toString()).collect(Collectors.toSet());
                        if (!linked.contains(location.documentId())) return unresolved;
                    }
                }
                opinions.put(r.conditionId(), new AiOpinion(r.status(), r.reason(), r.evidence()));
            }
            return unresolved.stream().map(c -> c.withOpinion(opinions.get(c.conditionId()))).toList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return unresolved;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException | RuntimeException e) {
            return unresolved;
        }
    }

    private static Map<String, JsonNode> selectProfile(JsonNode profile, List<Input> conditions) {
        var fields = new HashSet<String>();
        for (var c : conditions) {
            switch (c.field()) {
                case "department" -> fields.add("departmentCode");
                case "age" -> fields.add("birthDate");
                case "volunteerHours" -> fields.add("volunteerMinutes");
                case "residenceAddress" -> fields.add("residence");
                case "incomeBracket" -> fields.addAll(List.of("incomeAssessment", "specialEligibility"));
                case "grade", "gender", "enrollmentStatus", "previousSemesterGpa", "cumulativeGpa" -> fields.add(c.field());
                default -> { }
            }
            String text = Objects.toString(c.sourceQuote(), "");
            if (text.contains("소득") || text.contains("구간")) fields.add("incomeAssessment");
            if (text.contains("차상위") || text.contains("수급")) fields.add("specialEligibility");
        }
        var result = new HashMap<String, JsonNode>();
        for (var field : fields) if (profile.has(field)) result.put(field, profile.get(field));
        return result;
    }

    private record Input(String conditionId, String field, String description, String sourceQuote) { }
    private record Reply(String scholarshipId, int scholarshipVersion, List<Result> results) { }
    private record Result(String conditionId, ConditionStatus status, String reason, List<AiOpinion.Citation> evidence) { }
}
