package com.example.bulkheaddemo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class BulkheadDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(BulkheadDemoApplication.class, args);
    }
}
