package com.f5.scholarship_backend.domain.scholarship.entity;

import java.time.Instant;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "scholarship_notice_classifications")
@IdClass(ScholarshipVersion.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScholarshipNoticeClassification {
	@Id @Column(name = "scholarship_id") private Long scholarshipId;
	@Id @Column(name = "version") private int version;
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "notice_type", nullable = false, length = 24)
	private ScholarshipNoticeType noticeType;
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "classification_source", nullable = false, length = 16)
	private Source source;
	@Column(name = "classification_reason", nullable = false, length = 64)
	private String reason;
	@Column(name = "classified_at", nullable = false) private Instant classifiedAt;

	public ScholarshipNoticeClassification(ScholarshipVersion version, ScholarshipNoticeType noticeType,
			Source source, String reason, Instant classifiedAt) {
		this.scholarshipId = version.getScholarshipId();
		this.version = version.getVersion();
		this.noticeType = noticeType;
		this.source = source;
		this.reason = reason;
		this.classifiedAt = classifiedAt;
	}

	public enum Source {
		RULE, REVIEWED
	}
}
