package com.f5.scholarship_backend.domain.analysis.dto;

import java.util.List;
import com.f5.scholarship_backend.domain.analysis.dto.AnalysisRecommendationsResponse.Recommendation;

public record AnalysisTopRecommendationsResponse(
		String analysisId,
		long profileVersion,
		List<Recommendation> items
) { }
