package edu.virginia.arms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableJpaRepositories(basePackages = "edu.virginia.arms.repository")
@EntityScan(basePackages = "edu.virginia.arms.entity")
public class ArmsApplication {

    public static void main(String[] args) {
        SpringApplication.run(ArmsApplication.class, args);
    }
}
