package com.adib.fintrack.service;

import lombok.extern.slf4j.Slf4j;
import okhttp3.Credentials;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes a profile photo from Cloudinary when an account is deleted.
 * Needs the Cloudinary API key and secret (cloudinary.api-key / cloudinary.api-secret); when they are empty
 * nothing happens. Runs in the background and never throws: a failure here must not block account deletion.
 */
@Slf4j
@Service
public class CloudinaryImageCleaner {

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(10))
            .readTimeout(Duration.ofSeconds(20))
            .callTimeout(Duration.ofSeconds(30))
            .build();

    private static final Pattern CLOUD_NAME = Pattern.compile("^https://res\\.cloudinary\\.com/([^/]+)/");
    private static final Pattern VERSION_SEGMENT = Pattern.compile("^v\\d+$");
    private static final String UPLOAD_PATH = "image/upload/";

    @Value("${cloudinary.api-key:}")
    private String apiKey;

    @Value("${cloudinary.api-secret:}")
    private String apiSecret;

    @Value("${app.profile-image-prefix:https://res.cloudinary.com/dzz52jay7/}")
    private String imagePrefix;

    @Async
    public void deleteProfileImage(String imageUrl) {
        if (imageUrl == null || imageUrl.isBlank()) return;

        if (apiKey.isBlank() || apiSecret.isBlank()) {
            log.info("Cloudinary credentials are not configured; the profile image was not deleted");
            return;
        }

        String cloudName = cloudNameOf(imagePrefix);
        String publicId = extractPublicId(imageUrl, imagePrefix);
        if (cloudName == null || publicId == null) {
            log.warn("The profile image URL has an unexpected format; the image was not deleted");
            return;
        }

        RequestBody form = new FormBody.Builder()
                .add("public_id", publicId)
                .add("invalidate", "true")
                .build();
        Request request = new Request.Builder()
                .url("https://api.cloudinary.com/v1_1/" + cloudName + "/image/destroy")
                .header("Authorization", Credentials.basic(apiKey, apiSecret))
                .post(form)
                .build();

        try (Response response = CLIENT.newCall(request).execute()) {
            if (response.isSuccessful()) {
                log.info("Cloudinary image delete finished");
            } else {
                log.warn("Cloudinary image delete failed with HTTP {}", response.code());
            }
        } catch (Exception e) {
            log.warn("Cloudinary image delete failed: {}", e.getClass().getSimpleName());
        }
    }

    // "https://res.cloudinary.com/demo/" -> "demo"
    static String cloudNameOf(String prefix) {
        if (prefix == null) return null;

        Matcher matcher = CLOUD_NAME.matcher(prefix);
        return matcher.find() ? matcher.group(1) : null;
    }

    // ".../image/upload/c_fill/v123/folder/name.jpg" -> "folder/name"; null for anything unexpected
    static String extractPublicId(String imageUrl, String prefix) {
        if (imageUrl == null || prefix == null || !imageUrl.startsWith(prefix)) return null;

        String rest = imageUrl.substring(prefix.length());
        if (!rest.startsWith(UPLOAD_PATH)) return null;
        rest = rest.substring(UPLOAD_PATH.length());

        int cut = firstIndexOfAny(rest, '?', '#');
        if (cut >= 0) rest = rest.substring(0, cut);

        // Encoded characters would need decoding; such ids are not created by the app, so skip them
        if (rest.isEmpty() || rest.contains("%")) return null;

        String[] segments = rest.split("/");

        // Anything before the version segment (v123...) is a transformation, not part of the id
        int start = 0;
        for (int i = 0; i < segments.length - 1; i++) {
            if (VERSION_SEGMENT.matcher(segments[i]).matches()) {
                start = i + 1;
                break;
            }
        }

        String publicId = String.join("/", Arrays.copyOfRange(segments, start, segments.length));
        int dot = publicId.lastIndexOf('.');
        if (dot > publicId.lastIndexOf('/')) {
            publicId = publicId.substring(0, dot);
        }
        return publicId.isEmpty() ? null : publicId;
    }

    private static int firstIndexOfAny(String text, char first, char second) {
        int a = text.indexOf(first);
        int b = text.indexOf(second);
        if (a < 0) return b;
        if (b < 0) return a;
        return Math.min(a, b);
    }
}