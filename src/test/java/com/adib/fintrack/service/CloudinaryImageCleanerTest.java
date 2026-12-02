package com.adib.fintrack.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CloudinaryImageCleanerTest {

    private static final String PREFIX = "https://res.cloudinary.com/dzz52jay7/";

    @Test
    void cloudNameIsReadFromThePrefix() {
        assertEquals("dzz52jay7", CloudinaryImageCleaner.cloudNameOf(PREFIX));
        assertNull(CloudinaryImageCleaner.cloudNameOf("https://example.com/"));
        assertNull(CloudinaryImageCleaner.cloudNameOf(null));
    }

    @Test
    void publicIdIsTakenFromTheImageUrl() {
        assertEquals("abc123",
                CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/v1730000000/abc123.jpg", PREFIX));
        assertEquals("profiles/abc",
                CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/v1/profiles/abc.png", PREFIX));
        assertEquals("abc",
                CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/abc.webp", PREFIX));
        assertEquals("abc",
                CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/v5/abc.jpg?x=1", PREFIX));
    }

    @Test
    void transformationsBeforeTheVersionAreIgnored() {
        assertEquals("abc",
                CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/c_fill,w_200/v1/abc.jpg", PREFIX));
    }

    @Test
    void unexpectedUrlsGiveNoPublicId() {
        assertNull(CloudinaryImageCleaner.extractPublicId("https://evil.example/image/upload/v1/abc.jpg", PREFIX));
        assertNull(CloudinaryImageCleaner.extractPublicId(PREFIX + "video/upload/v1/abc.mp4", PREFIX));
        assertNull(CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/v1/a%20b.jpg", PREFIX));
        assertNull(CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/", PREFIX));
        assertNull(CloudinaryImageCleaner.extractPublicId(null, PREFIX));
        assertNull(CloudinaryImageCleaner.extractPublicId(PREFIX + "image/upload/v1/abc.jpg", null));
    }
}