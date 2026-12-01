
package com.neha.StreamHub.redis;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class RedisHealthCheck {

    private final RedisConnectionFactory connectionFactory;

    public RedisHealthCheck(RedisConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    //Checks Redis connectivity after the application is fully started.
    @EventListener(ApplicationReadyEvent.class)
    public void checkRedis() {
        try {
            String response = connectionFactory.getConnection().ping();

            if ("PONG".equalsIgnoreCase(response)) {
                log.info(
                        "[REDIS-HEALTH] Redis connection established successfully. " +
                                "Caching, OTP services, rate limiting, and JWT blacklist are available."
                );
            } else {
                log.warn(
                        "[REDIS-HEALTH] Redis is reachable, but received an unexpected response: {}",
                        response
                );
            }

        } catch (Exception e) {
            log.error("""
                    
                    ==============================================================
                    REDIS CONNECTION FAILURE - DEGRADED MODE
                    ==============================================================
                    
                    Redis is currently unavailable. The following features
                    may be affected:
                    
                    1. Email OTP generation and verification may fail.
                    2. Login rate limiting may become unavailable.
                    3. Redis caching will be unavailable.
                    4. JWT blacklist validation may fail.
                    
                    Recommended Actions:
                    
                    Windows : Start the Redis service using services.msc.
                    Docker  : Execute 'docker compose up -d redis'.
                    
                    Error Details: {}
                    ==============================================================
                    """,
                    e.getMessage()
            );
        }
    }
}
