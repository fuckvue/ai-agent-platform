package com.kawa.ai.agent;

import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 选会话存储：优先本机 Redis，连不上自动回落 JDBC（H2）。
 *
 * <p>这样既能跑「单机零依赖」，也能在接了 Redis 的环境里多实例共享会话。
 */
@Slf4j
@Configuration
public class SessionStoreConfig {

    @Bean
    public SessionStore sessionStore(AiProperties props, SessionRepository repository,
                                     ObjectProvider<org.springframework.data.redis.core.StringRedisTemplate> redisProvider) {
        String want = props.getAgent().getSessionStore();
        boolean wantRedis = want == null || want.trim().isEmpty() || "redis".equalsIgnoreCase(want.trim());
        org.springframework.data.redis.core.StringRedisTemplate tpl = redisProvider.getIfAvailable();
        if (wantRedis && tpl != null) {
            RedisSessionStore redis = new RedisSessionStore(tpl, props.getAgent().getSessionTtlDays());
            if (redis.ping()) {
                log.info("会话存储：Redis（本机，TTL {} 天），支持多实例共享", props.getAgent().getSessionTtlDays());
                return redis;
            }
        }
        log.warn("会话存储：Redis 不可用，回落到数据库表 ai_session_message");
        return new JdbcSessionStore(repository);
    }
}
