package com.f5.scholarship_backend.domain.scholarship.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import com.f5.scholarship_backend.domain.scholarship.entity.UserScholarshipStateEntity;
import com.f5.scholarship_backend.domain.scholarship.enums.UserScholarshipState;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserScholarshipStateRepository extends JpaRepository<UserScholarshipStateEntity, Long> {
	Optional<UserScholarshipStateEntity> findByUserIdAndScholarshipId(long userId, long scholarshipId);

	@Query(value = """
			select us.scholarshipId as scholarshipId, v.title as title,
			       v.publishedDate as publishedDate, v.applicationStartAt as applicationStartAt,
			       v.applicationEndAt as applicationEndAt, v.applicationPeriodText as applicationPeriodText,
			       us.updatedAt as updatedAt
			from UserScholarshipStateEntity us
			join ScholarshipVersion v on v.scholarshipId = us.scholarshipId
			where us.userId = :userId and us.state = :state
			  and v.version = (select max(latest.version) from ScholarshipVersion latest
			                   where latest.scholarshipId = us.scholarshipId)
			order by us.updatedAt desc, us.scholarshipId desc
			""",
			countQuery = """
			select count(us)
			from UserScholarshipStateEntity us
			where us.userId = :userId and us.state = :state
			""")
	Page<UserScholarshipStateListRow> findByUserIdAndState(long userId, UserScholarshipState state, Pageable pageable);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			delete from UserScholarshipStateEntity us
			where us.userId = :userId and us.scholarshipId = :scholarshipId and us.state = :state
			""")
	int deleteByUserIdAndScholarshipIdAndState(long userId, long scholarshipId, UserScholarshipState state);

	interface UserScholarshipStateListRow {
		Long getScholarshipId();
		String getTitle();
		LocalDate getPublishedDate();
		Instant getApplicationStartAt();
		Instant getApplicationEndAt();
		String getApplicationPeriodText();
		Instant getUpdatedAt();
	}
}

