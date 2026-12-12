package com.f5.scholarship_backend.domain.analysis.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Stream;
import com.f5.scholarship_backend.domain.analysis.dto.ConditionResult;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;

record RecommendationRank(EligibilityStatus status, int met, int total, Instant applicationEndAt, long scholarshipId) {
	static final Comparator<RecommendationRank> ORDER = Comparator
			.comparingInt((RecommendationRank rank) -> rank.status() == EligibilityStatus.ELIGIBLE ? 0 : 1)
			.thenComparing(RecommendationRank::compareScores)
			.thenComparing(RecommendationRank::applicationEndAt, Comparator.nullsLast(Comparator.naturalOrder()))
			.thenComparing(RecommendationRank::scholarshipId, Comparator.reverseOrder());

	static RecommendationRank from(EligibilityStatus status, Instant endAt, long scholarshipId,
			Set<String> requiredIds, Stream<ConditionResult> unmetOrUnresolved) {
		int notMet = (int) unmetOrUnresolved.map(ConditionResult::conditionId)
				.filter(id -> id != null && requiredIds.contains(id))
				.distinct().count();
		return new RecommendationRank(status, requiredIds.size() - notMet, requiredIds.size(), endAt, scholarshipId);
	}

	private static int compareScores(RecommendationRank left, RecommendationRank right) {
		if (left.total() == 0 || right.total() == 0) {
			return Boolean.compare(left.total() == 0, right.total() == 0);
		}
		return Long.compare((long) right.met() * left.total(), (long) left.met() * right.total());
	}
}
