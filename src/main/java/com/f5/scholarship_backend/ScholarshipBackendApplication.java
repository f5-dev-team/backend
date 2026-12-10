package com.f5.scholarship_backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Profiles;

@SpringBootApplication
public class ScholarshipBackendApplication {

	public static void main(String[] args) {
		var context = SpringApplication.run(ScholarshipBackendApplication.class, args);
		if (context.getEnvironment().acceptsProfiles(Profiles.of("notice-classification-backfill"))) {
			context.close();
		}
	}

}
