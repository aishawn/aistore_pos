package com.orithos;

import org.apache.ibatis.annotations.Mapper;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude = {
        UserDetailsServiceAutoConfiguration.class,
        OpenAiChatAutoConfiguration.class
})
@EnableScheduling
@MapperScan(basePackages = "com.orithos", annotationClass = Mapper.class)
public class OrithosApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrithosApplication.class, args);
    }
}
