package com.adib.fintrack.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Finds the client IP used as a rate-limit key.
 * Behind a proxy the socket address is the proxy, so a header set by the platform can be configured
 * (app.rate-limit.client-ip-header). Only a single-valued header the client cannot forge may be used
 * (for example True-Client-IP); never a plain X-Forwarded-For. Blank means: use the socket address.
 */
@Slf4j
@Component
public class ClientIpResolver {

    // Characters of an IPv4 or IPv6 literal; also keeps junk out of the limiter's keys
    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

    @Value("${app.rate-limit.client-ip-header:}")
    private String clientIpHeader;

    public String resolve(HttpServletRequest request) {
        String socketAddress = request.getRemoteAddr();
        String resolved = socketAddress;

        String header = clientIpHeader == null ? "" : clientIpHeader.trim();
        String headerValue = header.isEmpty() ? null : request.getHeader(header);
        if (headerValue != null) {
            String candidate = headerValue.split(",")[0].trim();
            if (IP_LITERAL.matcher(candidate).matches()) {
                resolved = candidate;
            }
        }

        // Enable with logging.level.com.adib.fintrack.security.ClientIpResolver=DEBUG to verify the proxy setup
        if (log.isDebugEnabled()) {
            log.debug("Client IP resolved={} socket={} configuredHeader[{}]={} X-Forwarded-For={} True-Client-IP={} CF-Connecting-IP={}",
                    resolved, socketAddress, header, headerValue, request.getHeader("X-Forwarded-For"),
                    request.getHeader("True-Client-IP"), request.getHeader("CF-Connecting-IP"));
        }
        return resolved;
    }
}