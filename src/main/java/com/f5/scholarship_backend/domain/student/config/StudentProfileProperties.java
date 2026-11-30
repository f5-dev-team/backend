package com.f5.scholarship_backend.domain.student.config;

import java.util.Map;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "student-profile")
@Validated
public record StudentProfileProperties(@NotEmpty Map<String, Integer> departmentMaxGrades) {
	public StudentProfileProperties {
		departmentMaxGrades = departmentMaxGrades == null ? Map.of() : Map.copyOf(departmentMaxGrades);
		if (departmentMaxGrades.values().stream().anyMatch(maxGrade -> maxGrade < 1 || maxGrade > 65535)) {
			throw new IllegalArgumentException("학과별 최대 학년은 1~65535 범위여야 합니다.");
		}
	}
}
