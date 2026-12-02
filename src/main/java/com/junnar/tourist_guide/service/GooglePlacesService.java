package com.junnar.tourist_guide.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.junnar.tourist_guide.model.GooglePlaceInfo;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/**
 * Talks to the Google Places API (New). The API key stays on the server. Nothing returned by
 * Google is cached or stored: Google's terms allow keeping only place IDs. Every failure (no key,
 * quota used up, network error, odd response) becomes "no Google data", so the site falls back
 * to its own hotel details instead of breaking.
 */
@Service
public class GooglePlacesService {

    private static final Logger log = LoggerFactory.getLogger(GooglePlacesService.class);
    private static final String BASE = "https://places.googleapis.com/v1/";
    /** Only the fields the Hotels page shows: Google bills by the fields requested. */
    static final String DETAILS_FIELDS = String.join(",",
            "id", "rating", "userRatingCount", "googleMapsUri", "nationalPhoneNumber", "websiteUri",
            "currentOpeningHours.openNow", "regularOpeningHours.weekdayDescriptions",
            "businessStatus", "photos");
    private static final Pattern PLACE_ID = Pattern.compile("[A-Za-z0-9_-]{10,300}");
    private static final Pattern PHOTO_NAME =
            Pattern.compile("places/([A-Za-z0-9_-]{10,300})/photos/[A-Za-z0-9_-]{10,1000}");
    private static final long BATCH_TIMEOUT_SECONDS = 8;

    private final RestClient restClient;
    private final String apiKey;
    private final ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "google-places");
        t.setDaemon(true);
        return t;
    });

    @Autowired
    public GooglePlacesService(RestClient.Builder builder, @Value("${google.places.api-key:}") String apiKey) {
        this(builder.requestFactory(timeouts()).build(), apiKey);
    }

    /** For tests: use a ready-made client (e.g. one bound to a mock server). */
    GooglePlacesService(RestClient restClient, String apiKey) {
        this.restClient = restClient;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(3000);
        f.setReadTimeout(5000);
        return f;
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    /** The place ID a photo name belongs to, or empty if the name isn't a valid photo reference. */
    public static Optional<String> placeIdOfPhoto(String photoName) {
        if (photoName == null) return Optional.empty();
        var m = PHOTO_NAME.matcher(photoName);
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** Live details for one place. */
    public Optional<GooglePlaceInfo> details(String placeId) {
        if (!isConfigured() || placeId == null || !PLACE_ID.matcher(placeId).matches()) return Optional.empty();
        try {
            JsonNode body = restClient.get().uri(BASE + "places/{id}", placeId)
                    .header("X-Goog-Api-Key", apiKey)
                    .header("X-Goog-FieldMask", DETAILS_FIELDS)
                    .retrieve().body(JsonNode.class);
            return Optional.ofNullable(parse(body));
        } catch (RestClientException e) {
            // Never log the request itself: the key travels with it.
            log.warn("Google place details failed: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Details for several places at once, fetched in parallel. Missing or failed ones are left out. */
    public Map<String, GooglePlaceInfo> detailsFor(Collection<String> placeIds) {
        Map<String, GooglePlaceInfo> found = new HashMap<>();
        if (!isConfigured()) return found;
        Map<String, Future<Optional<GooglePlaceInfo>>> calls = new LinkedHashMap<>();
        for (String id : new LinkedHashSet<>(placeIds)) {
            if (id != null && !id.isBlank()) calls.put(id, pool.submit(() -> details(id)));
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BATCH_TIMEOUT_SECONDS);
        for (var call : calls.entrySet()) {
            try {
                long left = Math.max(0, deadline - System.nanoTime());
                call.getValue().get(left, TimeUnit.NANOSECONDS).ifPresent(info -> found.put(call.getKey(), info));
            } catch (TimeoutException e) {
                call.getValue().cancel(true);
                log.warn("Google place details timed out");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException e) {
                log.warn("Google place details failed: {}", e.getCause().getClass().getSimpleName());
            }
        }
        return found;
    }

    /**
     * A short-lived public URL for a photo (it does not contain our key), so the browser can load
     * the image straight from Google.
     */
    public Optional<String> photoUrl(String photoName, int maxWidthPx) {
        if (!isConfigured() || placeIdOfPhoto(photoName).isEmpty()) return Optional.empty();
        try {
            JsonNode body = restClient.get()
                    .uri(BASE + photoName + "/media?maxWidthPx={w}&skipHttpRedirect=true", maxWidthPx)
                    .header("X-Goog-Api-Key", apiKey)
                    .retrieve().body(JsonNode.class);
            String url = body == null ? "" : body.path("photoUri").asText("");
            return url.startsWith("https://") ? Optional.of(url) : Optional.empty();
        } catch (RestClientException e) {
            log.warn("Google place photo failed: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    static GooglePlaceInfo parse(JsonNode p) {
        if (p == null || !p.isObject()) return null;
        List<String> hours = new ArrayList<>();
        p.path("regularOpeningHours").path("weekdayDescriptions").forEach(d -> hours.add(d.asText()));
        JsonNode open = p.path("currentOpeningHours").path("openNow");
        JsonNode firstPhoto = p.path("photos").path(0);
        GooglePlaceInfo.Photo photo = null;
        if (firstPhoto.hasNonNull("name")) {
            JsonNode author = firstPhoto.path("authorAttributions").path(0);
            photo = new GooglePlaceInfo.Photo(firstPhoto.get("name").asText(),
                    text(author, "displayName"), text(author, "uri"));
        }
        return new GooglePlaceInfo(
                p.hasNonNull("rating") ? p.get("rating").asDouble() : null,
                p.hasNonNull("userRatingCount") ? p.get("userRatingCount").asInt() : null,
                text(p, "googleMapsUri"),
                text(p, "nationalPhoneNumber"),
                text(p, "websiteUri"),
                open.isBoolean() ? open.asBoolean() : null,
                hours,
                text(p, "businessStatus"),
                photo);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }
}
