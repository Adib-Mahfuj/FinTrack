package com.adib.fintrack.service;

import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class EmailService {

    private static final String BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";
    private static final MediaType JSON = MediaType.get("application/json");

    // One shared client: it pools connections, and the timeouts stop a slow mail API from hanging requests
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(10))
            .readTimeout(Duration.ofSeconds(20))
            .callTimeout(Duration.ofSeconds(30))
            .build();

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${brevo.api.key}")
    private String brevoApiKey;

    @Value("${brevo.sender.email}")
    private String fromEmail;

    @Value("${brevo.sender.name:FinTrack}")
    private String fromName;

    public void sendEmail(String to, String subject, String body) {
        send(buildPayload(to, subject, body), to);
        log.info("Email sent successfully to: {}", maskEmail(to));
    }

    // Sends in the background and never throws. For flows where the caller must not wait for the mail API
    // or learn whether the send worked (password reset); failures are logged by send().
    @Async
    public void sendEmailAsync(String to, String subject, String body) {
        try {
            sendEmail(to, subject, body);
        } catch (RuntimeException e) {
            log.warn("Background email to {} was not delivered", maskEmail(to));
        }
    }

    public void sendEmailWithAttachment(String to, String subject, String body,
                                        byte[] fileBytes, String fileName) {
        Map<String, Object> payload = buildPayload(to, subject, body);
        // Brevo expects attachment content as a base64 string
        payload.put("attachment", List.of(Map.of(
                "name", fileName,
                "content", Base64.getEncoder().encodeToString(fileBytes)
        )));

        send(payload, to);
        log.info("Email with attachment sent successfully to: {}", maskEmail(to));
    }

    private Map<String, Object> buildPayload(String to, String subject, String body) {
        Map<String, Object> emailData = new HashMap<>();
        emailData.put("sender", Map.of(
                "email", fromEmail,
                "name", fromName
        ));
        emailData.put("to", List.of(Map.of("email", to)));
        emailData.put("subject", subject);
        emailData.put("htmlContent", body);
        return emailData;
    }

    private void send(Map<String, Object> payload, String to) {
        try {
            RequestBody requestBody = RequestBody.create(MAPPER.writeValueAsString(payload), JSON);

            Request request = new Request.Builder()
                    .url(BREVO_API_URL)
                    .addHeader("api-key", brevoApiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody)
                    .build();

            // The response must always be closed, or its connection is never returned to the pool
            try (Response response = CLIENT.newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String errorBody = response.body() != null ? response.body().string() : "Unknown error";
                    log.error("Brevo API error: {}", errorBody);
                    throw new RuntimeException("Email sending failed: " + errorBody);
                }
            }
        } catch (Exception e) {
            log.error("Email sending to {} failed: {}", maskEmail(to), e.getMessage(), e);
            throw new RuntimeException("Mail server connection failed", e);
        }
    }

    // Keeps logs useful without storing full addresses: j***@example.com
    private static String maskEmail(String email) {
        int at = email == null ? -1 : email.indexOf('@');
        return at <= 0 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}