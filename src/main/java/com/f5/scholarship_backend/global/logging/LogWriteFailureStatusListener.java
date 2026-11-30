package com.f5.scholarship_backend.global.logging;

import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.status.StatusListener;

public class LogWriteFailureStatusListener implements StatusListener {
	private static final long REPORT_INTERVAL_NANOS = 60_000_000_000L;
	private long lastReportedAt;
	private boolean reported;

	@Override
	public synchronized void addStatusEvent(Status status) {
		if (status.getLevel() < Status.ERROR) {
			return;
		}
		long now = System.nanoTime();
		if (!reported || now - lastReportedAt >= REPORT_INTERVAL_NANOS) {
			lastReportedAt = now;
			reported = true;
			System.err.println("LOG_WRITE_FAILED");
		}
	}

}
