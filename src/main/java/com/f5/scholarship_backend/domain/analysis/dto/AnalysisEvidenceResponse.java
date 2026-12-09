package com.f5.scholarship_backend.domain.analysis.dto;

import java.util.List;
import java.util.Map;
import com.f5.scholarship_backend.domain.analysis.enums.EvidenceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

public record AnalysisEvidenceResponse(
		String analysisId,
		String scholarshipId,
		int scholarshipVersion,
		EvidenceStatus evidenceStatus,
		String sourceUrl,
		List<Document> documents,
		List<Evidence> items,
		Map<String, AiOpinion> aiOpinions,
		@Schema(description = "분석 시점 판정 사유. 제목 태그를 판정한 캠퍼스 사유를 포함할 수 있습니다.") List<String> reasons,
		@Schema(nullable = true) String message,
		@Schema(description = "분석 당시 필수조건의 미충족·미확인 결과. TEXT 우선순위 오름차순(값 없음은 뒤). 같은 우선순위는 학적, 학년, 학점, 소득, 거주지, 학과, 나이, 봉사, 성별, 기타 순. 이후 조건 ID 순(ID 없음은 마지막)")
		List<ConditionResult> requiredConditions,
		@Schema(description = "분석 당시 우대조건의 미충족·미확인 결과. TEXT 우선순위 오름차순(값 없음은 뒤). 같은 우선순위는 학적, 학년, 학점, 소득, 거주지, 학과, 나이, 봉사, 성별, 기타 순. 이후 조건 ID 순(ID 없음은 마지막)")
		List<ConditionResult> preferredConditions
) {
	public record Document(String documentId, String fileName, String fileType) { }

	public record Evidence(
			String conditionId,
			@Schema(nullable = true, description = "분석 당시 필수조건 여부. 조건을 찾을 수 없으면 null") Boolean required,
			@Schema(nullable = true) String documentId,
			String quote,
			String explanation,
			@Schema(nullable = true) Integer page,
			@Schema(nullable = true) String section,
			String sourceUrl
	) { }
}
