package com.f5.scholarship_backend.domain.analysis.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import com.f5.scholarship_backend.domain.analysis.entity.AnalysisItem;
import com.f5.scholarship_backend.domain.analysis.enums.AnalysisExclusionReason;
import com.f5.scholarship_backend.domain.analysis.enums.ApplicationPeriodStatus;
import com.f5.scholarship_backend.domain.analysis.enums.EvidenceStatus;
import com.f5.scholarship_backend.domain.matching.enums.EligibilityStatus;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import static com.f5.scholarship_backend.domain.scholarship.repository.ScholarshipNoticeClassificationRepository.RECOMMENDATION_NOTICE_SCOPE;

public interface AnalysisItemRepository extends JpaRepository<AnalysisItem, AnalysisItem.Key> {
	@Query("""
			select i.exclusionReason as reason, count(i) as itemCount,
			       count(i.resultCompletedAt) as processedCount
			from AnalysisItem i
			where i.analysisId = :analysisId
			group by i.exclusionReason
			""")
	List<ItemCounts> countByExclusionReason(long analysisId);

	@Query("""
			select i as item, v.version as version, v.applicationStartAt as startAt, v.applicationEndAt as endAt,
			       v.requirementsComplete as requirementsComplete, v.sourceUrl as sourceUrl, v.sourceText as sourceText,
			       v.organization as organization, v.title as title
			from AnalysisItem i left join ScholarshipVersion v
			    on v.scholarshipId = i.scholarshipId and v.version = i.scholarshipVersion
			where i.analysisId = :analysisId and i.exclusionReason is null
			order by i.scholarshipId
			""")
	List<AnalysisTarget> findTargets(long analysisId);

	interface AnalysisTarget {
		AnalysisItem getItem();
		Integer getVersion();
		Instant getStartAt();
		Instant getEndAt();
		Boolean getRequirementsComplete();
		String getSourceUrl();
		String getSourceText();
		String getOrganization();
		String getTitle();
	}

	String COMPLETED_RESULTS = """
			from AnalysisItem i join ScholarshipVersion v
			    on v.scholarshipId = i.scholarshipId and v.version = i.scholarshipVersion
			where i.analysisId = :analysisId and i.exclusionReason is null and i.resultCompletedAt is not null
			""";
	String COMPLETED_RECOMMENDATIONS = COMPLETED_RESULTS
			+ "and (:eligibilityStatus is null or i.eligibilityStatus = :eligibilityStatus) ";

	@Query("select count(i) " + COMPLETED_RECOMMENDATIONS)
	long countRecommendations(long analysisId, EligibilityStatus eligibilityStatus);

	@Query("""
			select i.scholarshipId as scholarshipId, i.scholarshipVersion as scholarshipVersion,
			       v.title as title, v.applicationEndAt as applicationEndAt,
			       i.eligibilityStatus as eligibilityStatus, i.applicationPeriodStatus as applicationPeriodStatus,
			       i.applicationPeriodMessage as applicationPeriodMessage, i.reasons as reasons,
			       i.unmetConditions as unmetConditions, i.unresolvedConditions as unresolvedConditions
			""" + COMPLETED_RECOMMENDATIONS + "order by i.scholarshipId desc")
	List<RecommendationRow> findRecommendations(long analysisId, EligibilityStatus eligibilityStatus, Pageable page);

	String LATEST_RECOMMENDATION_SCOPE = """
			from AnalysisItem i
			join ScholarshipVersion v on v.scholarshipId = i.scholarshipId
			left join UserScholarshipStateEntity us
			    on us.userId = :userId and us.scholarshipId = i.scholarshipId
			where i.analysisId = :analysisId and i.exclusionReason is null
			  and v.version = (select max(latest.version) from ScholarshipVersion latest
			                   where latest.scholarshipId = i.scholarshipId)
			  and not exists (select 1 from UserScholarshipStateEntity hidden
			                  where hidden.userId = :userId and hidden.scholarshipId = i.scholarshipId
			                    and hidden.state = :hiddenState)
			""" + RECOMMENDATION_NOTICE_SCOPE;

	String LATEST_RECOMMENDATIONS = LATEST_RECOMMENDATION_SCOPE + """
			and i.resultCompletedAt is not null
			and (:eligibilityStatus is null or i.eligibilityStatus = :eligibilityStatus)
			""";

	@Query("select i.scholarshipId as scholarshipId, v.applicationEndAt as applicationEndAt "
			+ LATEST_RECOMMENDATION_SCOPE)
	List<RecommendationMetadata> findRecommendationMetadata(long analysisId, long userId,
			UserScholarshipState hiddenState);

	interface RecommendationMetadata {
		long getScholarshipId();
		Instant getApplicationEndAt();
	}

	@Query("select count(i) " + LATEST_RECOMMENDATIONS)
	long countRecommendations(long analysisId, long userId, EligibilityStatus eligibilityStatus,
			UserScholarshipState hiddenState);

	String RECOMMENDATION_PROJECTION = """
			select i.scholarshipId as scholarshipId, v.version as scholarshipVersion,
			       v.title as title, v.publishedDate as publishedDate,
			       v.applicationStartAt as applicationStartAt, v.applicationEndAt as applicationEndAt,
			       v.applicationPeriodText as applicationPeriodText, us.state as userState,
			       i.eligibilityStatus as eligibilityStatus, i.applicationPeriodStatus as applicationPeriodStatus,
			       i.applicationPeriodMessage as applicationPeriodMessage, i.reasons as reasons,
			       i.unmetConditions as unmetConditions, i.unresolvedConditions as unresolvedConditions
			""" + LATEST_RECOMMENDATIONS;

	@Query(RECOMMENDATION_PROJECTION + """
			order by case when v.publishedDate is null then 1 else 0 end,
			         v.publishedDate desc, i.scholarshipId desc
			""")
	List<RecommendationRow> findRecommendationsLatest(long analysisId, long userId,
			EligibilityStatus eligibilityStatus, UserScholarshipState hiddenState, Pageable page);

	@Query(RECOMMENDATION_PROJECTION + """
			order by case when v.applicationEndAt is null then 1 else 0 end,
			         v.applicationEndAt asc, i.scholarshipId desc
			""")
	List<RecommendationRow> findRecommendationsDeadline(long analysisId, long userId,
			EligibilityStatus eligibilityStatus, UserScholarshipState hiddenState, Pageable page);

	@Query(RECOMMENDATION_PROJECTION + "and i.eligibilityStatus in :eligibleStatuses")
	List<RecommendationRow> findTopRecommendationCandidates(long analysisId, long userId,
			EligibilityStatus eligibilityStatus, UserScholarshipState hiddenState,
			List<EligibilityStatus> eligibleStatuses);

	@Query("""
			select i.scholarshipVersion as scholarshipVersion, i.evidenceStatus as evidenceStatus,
			       i.evidenceMessage as evidenceMessage, v.sourceUrl as sourceUrl,
			       i.unmetConditions as unmetConditions, i.unresolvedConditions as unresolvedConditions, i.reasons as reasons
			""" + COMPLETED_RESULTS + "and i.scholarshipId = :scholarshipId")
	Optional<EvidenceTarget> findEvidenceTarget(long analysisId, long scholarshipId);

	interface EvidenceTarget {
		String getReasons();
		int getScholarshipVersion();
		EvidenceStatus getEvidenceStatus();
		String getUnmetConditions();
		String getUnresolvedConditions();
		String getEvidenceMessage();
		String getSourceUrl();
	}

	interface RecommendationRow {
		Long getScholarshipId();
		int getScholarshipVersion();
		String getTitle();
		LocalDate getPublishedDate();
		Instant getApplicationStartAt();
		Instant getApplicationEndAt();
		String getApplicationPeriodText();
		UserScholarshipState getUserState();
		EligibilityStatus getEligibilityStatus();
		ApplicationPeriodStatus getApplicationPeriodStatus();
		String getApplicationPeriodMessage();
		String getReasons();
		String getUnmetConditions();
		String getUnresolvedConditions();
	}

	interface ItemCounts {
		AnalysisExclusionReason getReason();
		long getItemCount();
		long getProcessedCount();
	}
}
