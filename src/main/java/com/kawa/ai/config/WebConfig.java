package com.kawa.ai.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 跨域与首页跳转。
 *
 * <p>页面（80/82）和 AI 服务（8060）不同端口，浏览器直连时需要放开跨域。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${trip.ai.cors.allowed-origins:*}")
    private String allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/ai/**")
                .allowedOrigins(allowedOrigins.split(","))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
        registry.addMapping("/ui/**").allowedOrigins(allowedOrigins.split(",")).allowedMethods("GET", "OPTIONS");
        registry.addMapping("/mcp")
                .allowedOrigins(allowedOrigins.split(","))
                .allowedMethods("GET", "POST", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        String homePage = new ClassPathResource("static/ui/index.html").exists()
                ? "forward:/ui/index.html"
                : "forward:/ai/index.html";
        registry.addViewController("/").setViewName(homePage);
        registry.addViewController("/ui").setViewName(homePage);
        registry.addViewController("/ui/").setViewName(homePage);
        registry.addViewController("/ai").setViewName("forward:/ai/index.html");
        registry.addViewController("/ai/").setViewName("forward:/ai/index.html");
    }
}
