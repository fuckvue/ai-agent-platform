package com.kawa.ai.demo;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Spring AI 最小示例：ChatClient + @Tool 自动工具调用。
 *
 * <p>和原平台的关系：
 * <ul>
 *   <li>原平台手写 ReAct 循环（AiAgent）→ 这里换成 Spring AI 的内建 tool calling；</li>
 *   <li>原平台手写 ToolRegistry + JSON Schema → 这里用 @Tool 注解，schema 由框架生成；</li>
 *   <li>原平台的 ToolGovernor（权限/审批/超时/幂等）→ 框架没有，仍需自研，这是不能替换的部分。</li>
 * </ul>
 */
@SpringBootApplication
public class SpringAiDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpringAiDemoApplication.class, args);
    }

    @Bean
    CommandLineRunner run(ChatClient.Builder builder, OtaTools tools) {
        return args -> {
            ChatClient chat = builder.build();
            String question = args.length > 0 ? String.join(" ", args)
                    : "E1041 怎么处理？顺便看下 VIN LSG12345678901234 现在什么版本";

            String answer = chat.prompt()
                    .user(question)
                    .tools(tools)          // 框架负责把工具 schema 交给模型，并执行工具调用循环
                    .call()
                    .content();

            System.out.println("=== 问题 ===\n" + question);
            System.out.println("=== 回答 ===\n" + answer);
        };
    }
}
