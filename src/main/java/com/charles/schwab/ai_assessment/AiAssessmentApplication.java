package com.charles.schwab.ai_assessment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AiAssessmentApplication {

	public static void main(String[] args) {
		SpringApplication.run(AiAssessmentApplication.class, args);
	}

}
