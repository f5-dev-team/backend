package com.f5.scholarship_backend.domain.scholarship.dto;

import java.time.OffsetDateTime;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;

public record UserScholarshipStateUpsertResponse(String scholarshipId, UserScholarshipState state,
		OffsetDateTime updatedAt) {
}

