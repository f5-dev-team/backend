package com.f5.scholarship_backend.domain.scholarship.entity;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "scholarship_conditions")
@IdClass(ScholarshipCondition.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScholarshipCondition implements Persistable<ScholarshipCondition.Key> {
	@Id @Column(name = "scholarship_id") private Long scholarshipId;
	@Id @Column(name = "version") private int version;
	@Id @JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "condition_id", length = 36) private String conditionId;
	@Column(name = "field_name", nullable = false, length = 40) private String fieldName;
	@Column(nullable = false, length = 8) private String operator;
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "expected_value") private String expectedValue;
	@Column(nullable = false, columnDefinition = "TEXT") private String description;
	@JdbcTypeCode(SqlTypes.TINYINT)
	@Column(name = "is_required", nullable = false) private boolean required;
	@Column(name = "source_quote", columnDefinition = "TEXT") private String sourceQuote;

	@Column(name = "gpa_scale", precision = 4, scale = 2) private BigDecimal gpaScale;
	@Column(name = "source_document_id") private Long sourceDocumentId;
	@Column(name = "source_page") private Integer sourcePage;
	@Column(name = "source_section", length = 255) private String sourceSection;
	@Column(name = "priority") private Integer priority;
	@Transient private boolean newCondition = true;

	public ScholarshipCondition(long scholarshipId, int version, String fieldName, String operator,
			String expectedValue, String description, boolean required, String sourceQuote, BigDecimal gpaScale,
			Long sourceDocumentId, Integer sourcePage, String sourceSection) {
		this(scholarshipId, version, fieldName, operator, expectedValue, description, required, sourceQuote, gpaScale,
				sourceDocumentId, sourcePage, sourceSection, null);
	}

	public ScholarshipCondition(long scholarshipId, int version, String fieldName, String operator,
			String expectedValue, String description, boolean required, String sourceQuote, BigDecimal gpaScale,
			Long sourceDocumentId, Integer sourcePage, String sourceSection, Integer priority) {
		this.scholarshipId = scholarshipId;
		this.version = version;
		this.conditionId = UUID.randomUUID().toString();
		this.fieldName = fieldName;
		this.operator = operator;
		this.expectedValue = expectedValue;
		this.description = description;
		this.required = required;
		this.sourceQuote = sourceQuote;
		this.gpaScale = gpaScale;
		this.sourceDocumentId = sourceDocumentId;
		this.sourcePage = sourcePage;
		this.sourceSection = sourceSection;
		this.priority = priority;
	}

	public ScholarshipCondition copyTo(int nextVersion) {
		return revise(nextVersion, fieldName, operator, expectedValue, description, required, sourceQuote, gpaScale);
	}

	public ScholarshipCondition revise(int nextVersion, String field, String operator, String expected, String description,
			boolean required, String quote, BigDecimal scale) {
		boolean sameEvidence = Objects.equals(quote, sourceQuote);
		var revision = new ScholarshipCondition(scholarshipId, nextVersion, field, operator, expected, description,
				required, quote, scale, sameEvidence ? sourceDocumentId : null, sameEvidence ? sourcePage : null,
				sameEvidence ? sourceSection : null, priority);
		revision.conditionId = conditionId;
		return revision;
	}

	@Override
	public Key getId() {
		return new Key(scholarshipId, version, conditionId);
	}

	@Override
	public boolean isNew() {
		return newCondition;
	}

	@PostPersist
	@PostLoad
	private void markPersisted() {
		newCondition = false;
	}

	public record Key(Long scholarshipId, int version, String conditionId) implements Serializable { }
}
