package com.f5.scholarship_backend.domain.scholarship.service;

import java.util.List;
import org.junit.jupiter.api.Test;

import static com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType.RESULT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScholarshipNoticeBackfillTest {
	@Test
	void readsAnExplicitDecisionFileButRejectsCandidateReportsAndDuplicateRows() {
		var header = "scholarshipId,version,noticeType";
		assertThat(ScholarshipNoticeBackfill.readDecisions(List.of("\uFEFF" + header, "94,2,RESULT")))
				.containsExactly(new ScholarshipNoticeBackfill.ReviewedDecision(94, 2, RESULT));
		assertThatThrownBy(() -> ScholarshipNoticeBackfill.readDecisions(List.of(header, "94,2,RESULT", "94,3,OTHER")))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("row 3");
		assertThatThrownBy(() -> ScholarshipNoticeBackfill.readDecisions(
				List.of("scholarshipId,version,currentNoticeType,proposedNoticeType,classificationReason,title,sourceUrl,evidenceText")))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("header");
	}
}
