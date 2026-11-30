package com.sellerdesk.invoice.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import com.sellerdesk.common.storage.CloudinaryProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Fetches a small PNG version of the shop logo from Cloudinary (docs/modules/INVOICE.md §7).
 *
 * <ul>
 *   <li><b>Derived URL</b>: the stored original may be a 2000 px WebP, which OpenPDF cannot
 *       embed. Cloudinary makes a version on the fly when the URL asks for it:
 *       {@code …/image/upload/c_limit,w_400,h_160/v1/…/logo.png}.</li>
 *   <li><b>Only our Cloudinary account</b>: the URL must start with
 *       {@code https://res.cloudinary.com/<our cloud>/image/upload/}; anything else is never
 *       fetched (no request to an address that someone might have slipped into the database).</li>
 *   <li><b>Limits</b>: connect 2 s, whole request 3 s, at most 512 KB, no redirects, must be a PNG.</li>
 *   <li><b>Cache</b>: a logo for 1 hour (a new upload has a new URL, so it is never stale); a
 *       failure for 5 minutes, so a bulk print of 50 slips tries at most once.</li>
 * </ul>
 */
@Slf4j
@Component
public class CloudinaryLogoFetcher implements LogoFetcher {

    static final int MAX_BYTES = 512 * 1024;
    static final Duration HIT_TTL = Duration.ofHours(1);
    static final Duration MISS_TTL = Duration.ofMinutes(5);
    private static final String HOST_PREFIX = "https://res.cloudinary.com/";
    private static final String UPLOAD = "/image/upload/";
    private static final String TRANSFORMATION = "c_limit,w_400,h_160/";
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G'};

    /** Empty array = "no logo" (a cached failure). */
    private final Cache<String, byte[]> cache = Caffeine.newBuilder()
            .maximumSize(200)
            .expireAfter(new Expiry<String, byte[]>() {
                @Override
                public long expireAfterCreate(String key, byte[] value, long currentTime) {
                    return (value.length == 0 ? MISS_TTL : HIT_TTL).toNanos();
                }

                @Override
                public long expireAfterUpdate(String key, byte[] value, long currentTime, long currentDuration) {
                    return expireAfterCreate(key, value, currentTime);
                }

                @Override
                public long expireAfterRead(String key, byte[] value, long currentTime, long currentDuration) {
                    return currentDuration;
                }
            })
            .build();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** {@code https://res.cloudinary.com/<cloud>/image/upload/}, or null without Cloudinary. */
    private final String allowedPrefix;

    @Autowired
    public CloudinaryLogoFetcher(CloudinaryProperties properties) {
        this(prefixOf(properties.url()));
    }

    /** Tests: fetch from a local server instead of Cloudinary. */
    CloudinaryLogoFetcher(String allowedPrefix) {
        this.allowedPrefix = allowedPrefix;
    }

    @Override
    public Optional<byte[]> fetch(String logoUrl) {
        String url = derivedUrl(logoUrl, allowedPrefix);
        if (url == null) {
            return Optional.empty();
        }
        byte[] bytes = cache.get(url, this::download);
        return bytes.length == 0 ? Optional.empty() : Optional.of(bytes);
    }

    private byte[] download(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(3)).GET().build();
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    log.warn("Shop logo not printed: HTTP {}", response.statusCode());
                    return new byte[0];
                }
                byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    log.warn("Shop logo not printed: larger than {} bytes", MAX_BYTES);
                    return new byte[0];
                }
                if (bytes.length < PNG_MAGIC.length || !Arrays.equals(Arrays.copyOf(bytes, PNG_MAGIC.length), PNG_MAGIC)) {
                    log.warn("Shop logo not printed: not a PNG");
                    return new byte[0];
                }
                return bytes;
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Shop logo not printed: {}", e.getClass().getSimpleName());
            return new byte[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new byte[0];
        }
    }

    /**
     * The small PNG version of a stored logo URL, or {@code null} when the URL is not from our
     * Cloudinary account. Package-visible for tests.
     */
    static String derivedUrl(String logoUrl, String allowedPrefix) {
        if (logoUrl == null || allowedPrefix == null || !logoUrl.startsWith(allowedPrefix)) {
            return null;
        }
        String rest = logoUrl.substring(allowedPrefix.length());
        if (rest.isEmpty() || rest.contains("..") || rest.contains("?") || rest.contains("#")) {
            return null;
        }
        int slash = rest.lastIndexOf('/');
        int dot = rest.lastIndexOf('.');
        String withoutExtension = dot > slash ? rest.substring(0, dot) : rest;
        return allowedPrefix + TRANSFORMATION + withoutExtension + ".png";
    }

    /** {@code cloudinary://key:secret@cloud} → {@code https://res.cloudinary.com/cloud/image/upload/}. */
    static String prefixOf(String cloudinaryUrl) {
        if (cloudinaryUrl == null || cloudinaryUrl.isBlank()) {
            return null;
        }
        int at = cloudinaryUrl.lastIndexOf('@');
        if (at < 0 || at == cloudinaryUrl.length() - 1) {
            return null;
        }
        String cloud = cloudinaryUrl.substring(at + 1).trim();
        if (!cloud.matches("[A-Za-z0-9_-]+")) {
            return null;
        }
        return HOST_PREFIX + cloud + UPLOAD;
    }
}
