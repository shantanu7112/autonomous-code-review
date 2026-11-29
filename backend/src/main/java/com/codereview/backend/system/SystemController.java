package com.codereview.backend.system;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** Verifies system status across all dependencies (backend, database, redis, aiAgent). */
@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    private static final Logger log = LoggerFactory.getLogger(SystemController.class);

    private final RestClient agentClient;
    private final DataSource dataSource;
    private final RedisConnectionFactory redisConnectionFactory;
    private final String version;

    @Autowired
    public SystemController(
            @Value("${app.agent.base-url:http://localhost:8001}") String agentBaseUrl,
            @Value("${app.version:0.1.0-SNAPSHOT}") String version,
            ObjectProvider<DataSource> dataSourceProvider,
            ObjectProvider<RedisConnectionFactory> redisProvider) {
        this.version = version;
        this.dataSource = dataSourceProvider.getIfAvailable();
        this.redisConnectionFactory = redisProvider.getIfAvailable();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(2));
        this.agentClient = RestClient.builder()
            .baseUrl(agentBaseUrl)
            .requestFactory(requestFactory)
            .build();
    }

    SystemController(
            RestClient agentClient,
            String version,
            DataSource dataSource,
            RedisConnectionFactory redisConnectionFactory) {
        this.agentClient = agentClient;
        this.version = version;
        this.dataSource = dataSource;
        this.redisConnectionFactory = redisConnectionFactory;
    }

    @GetMapping("/status")
    public SystemStatusResponse status() {
        CompletableFuture<String> dbFuture = CompletableFuture.supplyAsync(this::probeDatabase);
        CompletableFuture<String> redisFuture = CompletableFuture.supplyAsync(this::probeRedis);
        CompletableFuture<String> agentFuture = CompletableFuture.supplyAsync(this::probeAgent);

        String dbStatus = awaitSafe(dbFuture, "DOWN", 2500);
        String redisStatus = awaitSafe(redisFuture, "DOWN", 2500);
        String agentStatus = awaitSafe(agentFuture, "DOWN", 2500);

        return SystemStatusResponse.of(dbStatus, redisStatus, agentStatus, version);
    }

    private <T> T awaitSafe(CompletableFuture<T> future, T fallback, long timeoutMs) {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return fallback;
        }
    }

    private String probeDatabase() {
        if (dataSource == null) {
            return "DOWN";
        }
        try (Connection conn = dataSource.getConnection()) {
            try (PreparedStatement stmt = conn.prepareStatement("SELECT 1")) {
                stmt.setQueryTimeout(1);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return "UP";
                    }
                }
            }
        } catch (Throwable e) {
            log.warn("Database status probe failed: {}", e.getMessage());
        }
        return "DOWN";
    }

    private String probeRedis() {
        if (redisConnectionFactory == null) {
            return "DOWN";
        }
        try (RedisConnection conn = redisConnectionFactory.getConnection()) {
            String ping = conn.ping();
            if ("PONG".equalsIgnoreCase(ping)) {
                return "UP";
            }
        } catch (Throwable e) {
            log.warn("Redis status probe failed: {}", e.getMessage());
        }
        return "DOWN";
    }

    private String probeAgent() {
        try {
            ResponseEntity<Void> response = agentClient.get()
                .uri("/health")
                .retrieve()
                .toBodilessEntity();
            if (response.getStatusCode().is2xxSuccessful()) {
                return "UP";
            }
        } catch (Throwable e) {
            log.warn("AI Agent status probe failed: {}", e.getMessage());
        }
        return "DOWN";
    }
}
