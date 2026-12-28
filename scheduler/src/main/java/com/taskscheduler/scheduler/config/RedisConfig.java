package com.taskscheduler.scheduler.config;

import com.taskscheduler.common.repository.RedisTaskRepository;
import com.taskscheduler.common.repository.TaskRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

/**
 * Configures the Jedis connection pool and task repository for the scheduler.
 */
@Configuration
public class RedisConfig {

    @Bean(destroyMethod = "close")
    public JedisPool jedisPool(
            @Value("${redis.host:127.0.0.1}") String host,
            @Value("${redis.port:6379}") int port,
            @Value("${redis.password:}") String password) {
        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(16);
        DefaultJedisClientConfig.Builder clientConfig = DefaultJedisClientConfig.builder();
        if (password != null && !password.isBlank()) {
            clientConfig.password(password);
        }
        return new JedisPool(poolConfig, new HostAndPort(host, port), clientConfig.build());
    }

    @Bean
    public TaskRepository taskRepository(JedisPool jedisPool) {
        return new RedisTaskRepository(jedisPool);
    }
}
