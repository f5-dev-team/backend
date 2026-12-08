package com.f5.scholarship_backend.domain.document.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.dto.DocumentAnalysisResult;
import com.f5.scholarship_backend.domain.document.dto.DocumentAnalysisResult.Requirement;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipCondition;
import com.f5.scholarship_backend.domain.scholarship.service.ScholarshipConditionRules;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import static com.f5.scholarship_backend.domain.document.client.DocumentAnalysisClient.INVALID_RESPONSE;

@Component
class DocumentAnalysisRequirements {
	private final JsonMapper json;

	DocumentAnalysisRequirements(JsonMapper json) {
		this.json = json;
	}

	List<ScholarshipCondition> validate(DocumentAnalysisResult result, long id, int version, Set<String> documentIds) {
		if (result.requirementsComplete() == null || result.requirements() == null) {
			throw new DocumentException(INVALID_RESPONSE);
		}
		var conditions = new ArrayList<ScholarshipCondition>();
		for (var requirement : result.requirements()) {
			validateCondition(requirement);
			var location = requirement.sourceLocation();
			String documentId = location == null ? null : location.documentId();
			Integer page = location == null ? null : location.page();
			String section = location == null ? null : location.section();
			if ((documentId != null && !documentIds.contains(documentId))
					|| (page != null && (page < 1 || documentId == null))
					|| (section != null && section.length() > 255)) {
				throw new DocumentException(INVALID_RESPONSE);
			}
			var expected = requirement.expectedValue();
			conditions.add(new ScholarshipCondition(id, version, requirement.field(), requirement.operator(),
					expected == null || expected.isNull() ? null : json.writeValueAsString(expected),
					requirement.description(), requirement.required(), requirement.sourceQuote(), requirement.gpaScale(),
					documentId == null ? null : Long.valueOf(documentId), page, section, requirement.priority()));
		}
		return conditions;
	}

	private static void validateCondition(Requirement requirement) {
		if (requirement == null || requirement.required() == null
				|| requirement.description() == null || requirement.description().isBlank()
				|| !ScholarshipConditionRules.isValid(requirement.field(), requirement.operator(),
						requirement.expectedValue(), requirement.gpaScale())) {
			throw new DocumentException(INVALID_RESPONSE);
		}
	}
}
