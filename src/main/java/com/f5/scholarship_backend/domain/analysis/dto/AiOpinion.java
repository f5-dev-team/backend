package com.f5.scholarship_backend.domain.analysis.dto;

import java.util.List;
import com.f5.scholarship_backend.domain.matching.enums.ConditionStatus;

public record AiOpinion(ConditionStatus status, String reason, List<Citation> evidence) {
    public record Citation(String quote, Location sourceLocation) { }
    public record Location(String documentId, Integer page, String section) { }
}
