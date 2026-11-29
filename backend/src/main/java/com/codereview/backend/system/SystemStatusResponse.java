package com.codereview.backend.system;

import java.time.Instant;

public record SystemStatusResponse(
    String backend,
    String database,
    String redis,
    String aiAgent,
    String version,
    String timestamp
) {
    public static SystemStatusResponse of(String database, String redis, String aiAgent, String version) {
        return new SystemStatusResponse(
            "UP",
            database,
            redis,
            aiAgent,
            version,
            Instant.now().toString()
        );
    }
}
