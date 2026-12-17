package com.f5.scholarship_backend.domain.document.enums;

import java.util.Locale;
import java.util.Optional;

public enum OriginalFileType {
    PDF("application/pdf"),
    HWP("application/x-hwp"),
    HWPX("application/hwp+zip"),
    JPEG("image/jpeg"),
    PNG("image/png"),
    DOC("application/msword"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    ZIP("application/zip");
    private final String contentType;
    OriginalFileType(String contentType) { this.contentType = contentType; }
    public String contentType() { return contentType; }
    /** 게시판이 표시한 실제 확장자만 해석하고 다른 형식은 지원 제외로 남긴다. */
    public static Optional<OriginalFileType> fromName(String name) {
        String value = name.strip().toLowerCase(Locale.ROOT);
        int separator = value.lastIndexOf('.');
        if (separator < 0) {
            return Optional.empty();
        }
        String extension = value.substring(separator + 1);
        if ("jpg".equals(extension)) {
            return Optional.of(JPEG);
        }
        for (OriginalFileType type : values()) {
            if (type.name().equalsIgnoreCase(extension)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    public boolean supportsDocumentAnalysis() {
        return this == PDF || this == HWP || this == HWPX;
    }
}
