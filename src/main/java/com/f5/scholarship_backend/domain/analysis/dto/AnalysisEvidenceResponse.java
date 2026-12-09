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
		@Schema(description = "분석 당시 필수조건의 미충족·미확인 결과. 우선순위가 지정된 TEXT 조건을 오름차순으로 배치하고 동률은 학적, 학년, 학점(전체·직전 학기 동일), 소득, 거주지, 학과, 나이, 봉사, 성별, 기타 순, 같은 그룹은 조건 ID 순. 정형 조건과 우선순위 없는 조건은 뒤에 조건 ID 순(ID 없음은 마지막)")
		List<ConditionResult> requiredConditions,
		@Schema(description = "분석 당시 우대조건의 미충족·미확인 결과. 우선순위가 지정된 TEXT 조건을 오름차순으로 배치하고 동률은 학적, 학년, 학점(전체·직전 학기 동일), 소득, 거주지, 학과, 나이, 봉사, 성별, 기타 순, 같은 그룹은 조건 ID 순. 정형 조건과 우선순위 없는 조건은 뒤에 조건 ID 순(ID 없음은 마지막)")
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
