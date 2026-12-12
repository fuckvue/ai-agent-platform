package com.kawa.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * AI 智能体平台启动类。
 *
 * <pre>
 *   java -jar ai-agent-platform.jar                        # 默认 OTA 运维演示
 *   java -jar ai-agent-platform.jar --spring.profiles.active=doc   # 文档知识库
 * </pre>
 */
@SpringBootApplication
@EnableConfigurationProperties(com.kawa.ai.config.AiProperties.class)
public class AiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiApplication.class, args);
    }
}
