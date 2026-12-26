package com.bugmemory;

import com.bugmemory.config.BugMemoryProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
@EnableConfigurationProperties(BugMemoryProperties.class)
public class BugMemoryApplication {

    public static void main(String[] args) {
        SpringApplication.run(BugMemoryApplication.class, args);
    }
}
