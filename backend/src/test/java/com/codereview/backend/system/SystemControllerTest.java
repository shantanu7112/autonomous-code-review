package com.codereview.backend.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class SystemControllerTest {

    @SuppressWarnings("unchecked")
    private RestClient createMockAgentClient(ResponseEntity<Void> response, Throwable exception) {
        RestClient mockClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec uriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

        when(mockClient.get()).thenReturn(uriSpec);
        when(uriSpec.uri("/health")).thenReturn(uriSpec);
        when(uriSpec.retrieve()).thenReturn(responseSpec);

        if (exception != null) {
            when(responseSpec.toBodilessEntity()).thenThrow(exception);
        } else {
            when(responseSpec.toBodilessEntity()).thenReturn(response);
        }
        return mockClient;
    }

    @Test
    void statusReturnsAllUpWhenAllHealthy() throws Exception {
        RestClient agentClient = createMockAgentClient(ResponseEntity.ok().build(), null);

        DataSource mockDs = mock(DataSource.class);
        Connection mockConn = mock(Connection.class);
        PreparedStatement mockStmt = mock(PreparedStatement.class);
        ResultSet mockRs = mock(ResultSet.class);
        when(mockDs.getConnection()).thenReturn(mockConn);
        when(mockConn.prepareStatement("SELECT 1")).thenReturn(mockStmt);
        when(mockStmt.executeQuery()).thenReturn(mockRs);
        when(mockRs.next()).thenReturn(true);

        RedisConnectionFactory mockRedis = mock(RedisConnectionFactory.class);
        RedisConnection mockRedisConn = mock(RedisConnection.class);
        when(mockRedis.getConnection()).thenReturn(mockRedisConn);
        when(mockRedisConn.ping()).thenReturn("PONG");

        SystemController controller = new SystemController(agentClient, "0.1.0-SNAPSHOT", mockDs, mockRedis);
        SystemStatusResponse res = controller.status();

        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        System.out.println("LIVE_STATUS_ENDPOINT_OUTPUT: " + mapper.writeValueAsString(res));

        assertEquals("UP", res.backend());
        assertEquals("UP", res.database());
        assertEquals("UP", res.redis());
        assertEquals("UP", res.aiAgent());
        assertEquals("0.1.0-SNAPSHOT", res.version());
        assertNotNull(res.timestamp());
    }

    @Test
    void statusReportsAgentDownWhenAgentRefusesConnection() {
        RestClient agentClient = createMockAgentClient(null, new ResourceAccessException("Connection refused"));
        SystemController controller = new SystemController(agentClient, "0.1.0-SNAPSHOT", null, null);
        SystemStatusResponse res = controller.status();

        assertEquals("UP", res.backend());
        assertEquals("DOWN", res.aiAgent());
    }

    @Test
    void statusReportsAgentDownWhenAgentTimesOut() {
        RestClient agentClient = createMockAgentClient(null, new ResourceAccessException("Read timed out"));
        SystemController controller = new SystemController(agentClient, "0.1.0-SNAPSHOT", null, null);
        SystemStatusResponse res = controller.status();

        assertEquals("UP", res.backend());
        assertEquals("DOWN", res.aiAgent());
    }

    @Test
    void statusReportsAgentDownWhenAgentReturns500() {
        RestClient agentClient = createMockAgentClient(null, new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));
        SystemController controller = new SystemController(agentClient, "0.1.0-SNAPSHOT", null, null);
        SystemStatusResponse res = controller.status();

        assertEquals("UP", res.backend());
        assertEquals("DOWN", res.aiAgent());
    }

    @Test
    void statusReportsDatabaseDownWhenDbFailsWithout500() throws Exception {
        RestClient agentClient = createMockAgentClient(ResponseEntity.ok().build(), null);

        DataSource mockDs = mock(DataSource.class);
        when(mockDs.getConnection()).thenThrow(new SQLException("Connection refused"));

        SystemController controller = new SystemController(agentClient, "0.1.0-SNAPSHOT", mockDs, null);
        SystemStatusResponse res = controller.status();

        assertEquals("UP", res.backend());
        assertEquals("DOWN", res.database());
    }

    @Test
    void statusReportsRedisDownWhenRedisFailsWithout500() {
        RestClient agentClient = createMockAgentClient(ResponseEntity.ok().build(), null);

        RedisConnectionFactory mockRedis = mock(RedisConnectionFactory.class);
        when(mockRedis.getConnection()).thenThrow(new RestClientException("Redis unreachable"));

        SystemController controller = new SystemController(agentClient, "0.1.0-SNAPSHOT", null, mockRedis);
        SystemStatusResponse res = controller.status();

        assertEquals("UP", res.backend());
        assertEquals("DOWN", res.redis());
    }
}
