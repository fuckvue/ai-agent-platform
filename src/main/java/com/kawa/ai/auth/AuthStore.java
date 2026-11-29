package com.kawa.ai.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 登录会话存储：token → 用户信息。
 *
 * <p>优先 Redis（多实例共享、重启不丢），Redis 不可用时退回内存。
 * 单条会话 7 天过期，和前端 Cookie 保持一致。
 */
@Slf4j
@Component
public class AuthStore {

    private static final long TTL_DAYS = 7;

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Map<String, AuthUser> memory = new ConcurrentHashMap<>();

    public AuthStore(ObjectProvider<StringRedisTemplate> redisProvider, ObjectMapper mapper) {
        this.redis = redisProvider.getIfAvailable();
        this.mapper = mapper;
    }

    public AuthUser create(Long userId, String nickname, String phone, String tripToken,
                            Integer level, String role) {
        String token = UUID.randomUUID().toString().replace("-", "");
        AuthUser user = AuthUser.builder()
                .token(token).userId(userId).nickname(nickname).phone(phone)
                .tripToken(tripToken).level(level).role(role)
                .loginAt(System.currentTimeMillis()).build();
        memory.put(token, user);
        if (redis != null) {
            try {
                redis.opsForValue().set(key(token), mapper.writeValueAsString(user), TTL_DAYS, TimeUnit.DAYS);
            } catch (Exception e) {
                log.warn("登录会话写入 Redis 失败（仅内存可用）: {}", e.getMessage());
            }
        }
        return user;
    }

    public AuthUser get(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        if (redis != null) {
            try {
                String json = redis.opsForValue().get(key(token));
                if (json != null) {
                    return mapper.readValue(json, AuthUser.class);
                }
            } catch (Exception e) {
                log.debug("读取登录会话失败: {}", e.getMessage());
            }
        }
        return memory.get(token);
    }

    public void remove(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        memory.remove(token);
        if (redis != null) {
            try {
                redis.delete(key(token));
            } catch (Exception ignored) {
                // 删不掉就算了，反正有 TTL
            }
        }
    }

    private static String key(String token) {
        return "ai:auth:" + token;
    }
}
