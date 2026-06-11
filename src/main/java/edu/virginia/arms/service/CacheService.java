package edu.virginia.arms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.lang.reflect.ParameterizedType;

/**
 * Redis-backed caching service for the Intercept Check API.
 * Meets SARM spec §6.4 performance requirements (p99 < 500ms).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CacheService {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private static final String KEY_PREFIX = "arms:";

    /**
     * Get a cached value deserialized as the specified type.
     */
    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> type) {
        String value = redisTemplate.opsForValue().get(KEY_PREFIX + key);
        if (value == null) return null;
        try {
            return objectMapper.readValue(value, type);
        } catch (Exception e) {
            log.warn("Failed to deserialize cached value for key {}: {}", key, e.getMessage());
            return null;
        }
    }

    /**
     * Get a cached value deserialized as a parameterized type.
     */
    @SuppressWarnings("unchecked")
    public <T> T get(String key, ParameterizedType type) {
        String value = redisTemplate.opsForValue().get(KEY_PREFIX + key);
        if (value == null) return null;
        try {
            return objectMapper.readValue(value, objectMapper.getTypeFactory().constructType(type));
        } catch (Exception e) {
            log.warn("Failed to deserialize cached value for key {}: {}", key, e.getMessage());
            return null;
        }
    }

    /**
     * Put a value into the cache with a TTL.
     */
    public void put(String key, Object value, int ttlSeconds) {
        try {
            String json = objectMapper.writeValueAsString(value);
            redisTemplate.opsForValue().set(KEY_PREFIX + key, json, Duration.ofSeconds(ttlSeconds));
        } catch (Exception e) {
            log.warn("Failed to cache value for key {}: {}", key, e.getMessage());
        }
    }

    /**
     * Remove a value from the cache.
     */
    public void invalidate(String key) {
        redisTemplate.delete(KEY_PREFIX + key);
    }
}
