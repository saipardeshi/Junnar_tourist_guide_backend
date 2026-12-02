package com.junnar.tourist_guide.model;

import java.util.List;

/**
 * Live details for one place from the Google Places API. Fetched per request and returned to
 * the browser, never stored (Google's terms only allow storing the place ID). Any field may be
 * null when Google has no value for it.
 */
public record GooglePlaceInfo(
        Double rating,
        Integer reviewCount,
        String mapsUrl,
        String phone,
        String website,
        Boolean openNow,
        List<String> openingHours,
        String businessStatus,     // OPERATIONAL, CLOSED_TEMPORARILY or CLOSED_PERMANENTLY
        Photo photo
) {
    /** A photo reference, plus who took it (Google requires showing that credit). */
    public record Photo(String name, String authorName, String authorUrl) {}
}
