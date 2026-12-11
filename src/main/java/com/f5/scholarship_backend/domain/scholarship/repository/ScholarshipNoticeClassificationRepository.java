package com.f5.scholarship_backend.domain.scholarship.repository;

import java.time.LocalDate;
import java.util.List;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeClassification;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType;
import com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipVersion;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ScholarshipNoticeClassificationRepository
		extends JpaRepository<ScholarshipNoticeClassification, ScholarshipVersion.Key> {

	// Both recommendation reads and analysis creation use the classification of the selected version v.
	String RECOMMENDATION_NOTICE_SCOPE = """
			and not exists (select 1 from ScholarshipNoticeClassification classification
			                where classification.scholarshipId = v.scholarshipId
			                  and classification.version = v.version
			                  and classification.noticeType in
			                    (com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType.RESULT,
			                     com.f5.scholarship_backend.domain.scholarship.entity.ScholarshipNoticeType.OTHER))
			""";

	String LATEST_NOTICE_LIST = """
			from ScholarshipNoticeClassification classification
			join ScholarshipVersion v on v.scholarshipId = classification.scholarshipId
			                           and v.version = classification.version
			where classification.noticeType = :noticeType
			  and v.version = (select max(latest.version) from ScholarshipVersion latest
			                   where latest.scholarshipId = v.scholarshipId)
			  and not exists (select 1 from UserScholarshipStateEntity hidden
			                  where hidden.userId = :userId and hidden.scholarshipId = v.scholarshipId
			                    and hidden.state = :hiddenState)
			""";

	@Query("""
			select v.scholarshipId as scholarshipId, v.version as scholarshipVersion, v.title as title,
			       v.publishedDate as publishedDate, v.sourceUrl as sourceUrl
			""" + LATEST_NOTICE_LIST + """
			order by case when v.publishedDate is null then 1 else 0 end,
			         v.publishedDate desc, v.scholarshipId desc
			""")
	List<NoticeRow> findLatestNotices(ScholarshipNoticeType noticeType, long userId,
			UserScholarshipState hiddenState, Pageable pageable);

	@Query("select count(classification) " + LATEST_NOTICE_LIST)
	long countLatestNotices(ScholarshipNoticeType noticeType, long userId, UserScholarshipState hiddenState);

	interface NoticeRow {
		long getScholarshipId();
		int getScholarshipVersion();
		String getTitle();
		LocalDate getPublishedDate();
		String getSourceUrl();
	}
}
