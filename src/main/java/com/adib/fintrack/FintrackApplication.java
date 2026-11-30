package com.adib.fintrack;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@EnableAsync
@EnableScheduling
@SpringBootApplication
public class FintrackApplication {

	public static void main(String[] args) {
		// Month boundaries, "today" and the daily jobs follow the users' zone, not the server's (UTC on most hosts)
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Dhaka"));
		SpringApplication.run(FintrackApplication.class, args);
	}

}