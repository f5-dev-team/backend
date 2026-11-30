package com.f5.scholarship_backend.global.logging;

import ch.qos.logback.core.PropertyDefinerBase;

public class SafeInstanceIdPropertyDefiner extends PropertyDefinerBase {
	@Override
	public String getPropertyValue() {
		String value = System.getProperty("app.logging.instance-id");
		if (value == null || value.isBlank()) {
			value = System.getenv("LOG_INSTANCE_ID");
		}
		if (value == null) {
			return "backend-01";
		}
		String safeValue = value.replaceAll("[^a-zA-Z0-9._-]", "");
		return safeValue.isBlank() || safeValue.equals(".") || safeValue.equals("..")
				? "backend-01" : safeValue.length() > 128 ? safeValue.substring(0, 128) : safeValue;
	}
}
