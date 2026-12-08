package com.f5.scholarship_backend.domain.student.enums;

public enum Campus {
	GLOBAL("글로벌캠퍼스"), MEDICAL("메디컬캠퍼스");

	private final String label;

	Campus(String label) {
		this.label = label;
	}

	public String label() {
		return label;
	}
}
