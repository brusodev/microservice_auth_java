package com.miraluh.authservice.config;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.data.redis.RedisConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class RedisConfig {

    /**
     * Dedicated Lettuce client for Bucket4j (distributed rate limiting).
     * Spring Data Redis manages its own connection factory for the token blacklist.
     * Built from RedisConnectionDetails so it follows spring.data.redis.* properties
     * and Testcontainers service connections alike.
     */
    @Bean(destroyMethod = "shutdown")
    public RedisClient bucket4jRedisClient(RedisConnectionDetails connectionDetails) {
        RedisConnectionDetails.Standalone standalone = connectionDetails.getStandalone();
        RedisURI.Builder uri = RedisURI.builder()
                .withHost(standalone.getHost())
                .withPort(standalone.getPort());
        if (connectionDetails.getPassword() != null) {
            uri.withPassword(connectionDetails.getPassword().toCharArray());
        }
        return RedisClient.create(uri.build());
    }

    @Bean
    public ProxyManager<byte[]> bucket4jProxyManager(
            RedisClient redisClient,
            @Value("${app.rate-limit.refill-period}") Duration refillPeriod
    ) {
        return Bucket4jLettuce.casBasedBuilder(redisClient)
                .expirationAfterWrite(
                        ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(refillPeriod.multipliedBy(2)))
                .build();
    }
}
