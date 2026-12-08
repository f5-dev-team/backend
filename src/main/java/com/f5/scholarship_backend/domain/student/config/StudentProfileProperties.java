package com.f5.scholarship_backend.domain.student.config;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import com.f5.scholarship_backend.domain.student.enums.Campus;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "student-profile")
@Validated
public record StudentProfileProperties(@NotEmpty Map<String, Integer> departmentMaxGrades,
		Map<String, List<String>> departmentAliases, Map<String, Campus> departmentCampuses) {
	public StudentProfileProperties(Map<String, Integer> departmentMaxGrades, Map<String, List<String>> departmentAliases) {
		this(departmentMaxGrades, departmentAliases, Map.of());
	}

	@ConstructorBinding
	public StudentProfileProperties {
		departmentCampuses = departmentCampuses == null ? Map.of() : Map.copyOf(departmentCampuses);
		departmentMaxGrades = departmentMaxGrades == null ? Map.of() : Map.copyOf(departmentMaxGrades);
		departmentAliases = departmentAliases == null ? Map.of() : departmentAliases.entrySet().stream()
				.collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
		if (!departmentMaxGrades.keySet().containsAll(departmentAliases.keySet())) {
			throw new IllegalArgumentException("학과 별칭은 등록된 학과 코드에만 지정할 수 있습니다.");
		}
		if (!departmentMaxGrades.keySet().containsAll(departmentCampuses.keySet())) {
			throw new IllegalArgumentException("캠퍼스는 등록된 학과 코드에만 지정할 수 있습니다.");
		}
		if (departmentMaxGrades.values().stream().anyMatch(maxGrade -> maxGrade < 1 || maxGrade > 65535)) {
			throw new IllegalArgumentException("학과별 최대 학년은 1~65535 범위여야 합니다.");
		}
	}

	/** A name is usable only when it identifies exactly one configured department. */
	public Optional<String> resolveDepartmentCode(String nameOrCode) {
		String value = nameOrCode.strip();
		if (value.isEmpty()) {
			return Optional.empty();
		}
		var matches = departmentMaxGrades.keySet().stream()
				.filter(code -> code.equals(value) || departmentAliases.getOrDefault(code, List.of()).contains(value))
				.limit(2)
				.toList();
		return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
	}
}
