package com.adib.fintrack.controller;

import com.adib.fintrack.security.AuthRateLimits;
import com.adib.fintrack.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

/**
 * Public endpoint the website calls when a page opens. On a free plan the server and the database go to sleep
 * when idle; this request wakes both while the visitor is still reading, so the first real action is faster.
 * It changes no data. Calls above the per-IP limit are answered without touching the database.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class WarmupController {

    private final DataSource dataSource;
    private final AuthRateLimits rateLimits;
    private final ClientIpResolver clientIpResolver;

    @GetMapping("/warmup")
    public ResponseEntity<Map<String, String>> warmup(HttpServletRequest request) {
        if (!rateLimits.allowWarmup(clientIpResolver.resolve(request))) {
            return reply(HttpStatus.OK, "ok");
        }

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("select 1");
        } catch (SQLException e) {
            log.warn("Warm-up could not reach the database: {}", e.getMessage());
            return reply(HttpStatus.SERVICE_UNAVAILABLE, "unavailable");
        }
        return reply(HttpStatus.OK, "ok");
    }

    private static ResponseEntity<Map<String, String>> reply(HttpStatus status, String value) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of("status", value));
    }
}