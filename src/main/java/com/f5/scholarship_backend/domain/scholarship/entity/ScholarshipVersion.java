package com.f5.scholarship_backend.domain.scholarship.entity;

import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "scholarship_versions")
@IdClass(ScholarshipVersion.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScholarshipVersion {
	@Id @Column(name = "scholarship_id") private Long scholarshipId;
	@Id @Column(name = "version") private int version;
	@Column(nullable = false, length = 255) private String title;
	private String organization;
	@Column(columnDefinition = "TEXT") private String description;
	@Column(name = "published_date") private LocalDate publishedDate;
	@Column(name = "application_start_at") private Instant applicationStartAt;
	@Column(name = "application_end_at") private Instant applicationEndAt;
	@Column(name = "application_period_text", columnDefinition = "TEXT") private String applicationPeriodText;
	@Column(name = "source_url", nullable = false, length = 2048) private String sourceUrl;
	@Column(name = "source_text", columnDefinition = "LONGTEXT") private String sourceText;
	@Column(name = "source_attachments", columnDefinition = "LONGTEXT") private String sourceAttachments;
	@Column(name = "changed_by_user_id") private Long changedByUserId;
	@Column(name = "created_at", nullable = false) private Instant createdAt;
	@Column(nullable = false, length = 16) private String origin;
	@JdbcTypeCode(SqlTypes.TINYINT)
	@Column(name = "requirements_complete") private Boolean requirementsComplete;

	/** 확정 날짜를 추측하지 않고 새 크롤링 원문 버전을 추가한다. */
	public ScholarshipVersion(Long scholarshipId, int version, String title, String sourceUrl,
			String sourceText, String sourceAttachments, Instant now) {
		this(scholarshipId, version, title, sourceUrl, sourceText, sourceAttachments, null, now);
	}

	public ScholarshipVersion(Long scholarshipId, int version, String title, String sourceUrl,
			String sourceText, String sourceAttachments, LocalDate publishedDate, Instant now) {
		this.scholarshipId = scholarshipId;
		this.version = version;
		this.title = title;
		this.sourceUrl = sourceUrl;
		this.sourceText = sourceText;
		this.sourceAttachments = sourceAttachments;
		this.publishedDate = publishedDate;
		this.createdAt = now;
		this.origin = "CRAWLER";
	}

	public ScholarshipVersion revised(int nextVersion, long editor, Instant now, String title, String organization,
			String description, Instant start, Instant end, String periodText, Boolean requirementsComplete) {
		var revision = new ScholarshipVersion(scholarshipId, nextVersion, title, sourceUrl, sourceText, sourceAttachments, publishedDate, now);
		revision.organization = organization;
		revision.description = description;
		revision.applicationStartAt = start;
		revision.applicationEndAt = end;
		revision.applicationPeriodText = periodText;
		revision.changedByUserId = editor;
		revision.origin = "ADMIN";
		revision.requirementsComplete = requirementsComplete;
		return revision;
	}

	public void recordSourceAttachments(String attachments) {
		sourceAttachments = attachments;
	}

	public void recordConditionExtraction(boolean complete) {
		requirementsComplete = complete;
	}

	public void recordApplicationPeriod(Instant start, Instant end, String periodText) {
		applicationStartAt = start;
		applicationEndAt = end;
		applicationPeriodText = periodText;
	}

	/** 복합 기본키는 JPA 직렬화와 값 동등성을 지원한다. */
	public record Key(Long scholarshipId, int version) implements Serializable { }
}
