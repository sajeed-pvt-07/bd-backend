package com.test.backend;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;


@SpringBootApplication
@EnableMongoRepositories
public class BackendApplication {

	public static final String APP_TIME_ZONE = "Asia/Kolkata";

	public static void main(String[] args) {
		// Dates (e.g. TimelineItem.eventDate) are converted to/from MongoDB using the JVM default zone,
		// so pin it to IST regardless of where the server runs (Docker images default to UTC).
		TimeZone.setDefault(TimeZone.getTimeZone(APP_TIME_ZONE));
		SpringApplication.run(BackendApplication.class, args);
	}

}
