package com.junnar.tourist_guide.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.junnar.tourist_guide.model.GooglePlaceInfo;
import com.junnar.tourist_guide.model.Hotel;
import com.junnar.tourist_guide.repository.HotelRepository;
import com.junnar.tourist_guide.service.GooglePlacesService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@RestController
@RequestMapping("/api/hotels")
public class HotelController {   // CORS is configured once, globally, in SecurityConfig

    private static final int PHOTO_WIDTH_PX = 800;

    private final HotelRepository hotelRepository;
    private final ObjectMapper objectMapper;
    private final GooglePlacesService googlePlaces;

    public HotelController(HotelRepository hotelRepository, ObjectMapper objectMapper,
                           GooglePlacesService googlePlaces) {
        this.hotelRepository = hotelRepository;
        this.objectMapper = objectMapper;
        this.googlePlaces = googlePlaces;
    }

    // GET all hotels visitors should see (hotels with available = false are hidden)
    @GetMapping
    public ResponseEntity<List<Hotel>> getAllHotels() {
        return ResponseEntity.ok(withGoogleDetails(hotelRepository.findByAvailableTrue()));
    }

    // GET hotel by ID
    @GetMapping("/{id}")
    public ResponseEntity<Hotel> getHotelById(@PathVariable String id) {
        return hotelRepository.findById(id)
                .map(h -> ResponseEntity.ok(withGoogleDetails(List.of(h)).get(0)))
                .orElse(ResponseEntity.notFound().build());
    }

    // GET visible hotels by type (Hotel, Lodge, Resort, Homestay, Restaurant)
    @GetMapping("/type/{type}")
    public ResponseEntity<List<Hotel>> getByType(@PathVariable String type) {
        return ResponseEntity.ok(withGoogleDetails(hotelRepository.findByTypeAndAvailableTrue(type)));
    }

    // GET /api/hotels/photo?name=places/{placeId}/photos/{ref} — redirects to the Google photo.
    // Only photos of places linked to one of our hotels are served, so this can't be used to
    // spend our API quota on arbitrary Google photos.
    @GetMapping("/photo")
    public ResponseEntity<?> photo(@RequestParam String name) {
        Optional<String> placeId = GooglePlacesService.placeIdOfPhoto(name);
        if (placeId.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid photo reference"));
        }
        if (!hotelRepository.existsByGooglePlaceId(placeId.get())) {
            return ResponseEntity.notFound().build();
        }
        return googlePlaces.photoUrl(name, PHOTO_WIDTH_PX)
                .<ResponseEntity<?>>map(url -> ResponseEntity.status(HttpStatus.FOUND)
                        .location(URI.create(url))
                        .cacheControl(CacheControl.noStore())   // Google's content isn't ours to cache
                        .build())
                .orElseGet(() -> ResponseEntity.status(HttpStatus.BAD_GATEWAY).build());
    }

    /** Adds live Google details to hotels linked to a Google place. Never fails: no data is fine. */
    private List<Hotel> withGoogleDetails(List<Hotel> hotels) {
        List<String> placeIds = hotels.stream().map(Hotel::getGooglePlaceId).filter(Objects::nonNull).toList();
        if (placeIds.isEmpty() || !googlePlaces.isConfigured()) return hotels;
        Map<String, GooglePlaceInfo> details = googlePlaces.detailsFor(placeIds);
        for (Hotel h : hotels) {
            if (h.getGooglePlaceId() != null) h.setGoogle(details.get(h.getGooglePlaceId()));
        }
        return hotels;
    }

    // POST — Admin only
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Hotel> createHotel(@RequestBody Hotel hotel) {
        hotel.setAvailable(true);
        return ResponseEntity.ok(hotelRepository.save(hotel));
    }

    // PUT — Admin only. Partial update: only the fields in the request change. Anything left
    // out keeps its current value (previously a missing field was wiped, and a missing
    // "available" silently became false). A nested object that is sent, such as "meals",
    // replaces the old one as a whole.
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> updateHotel(@PathVariable String id, @RequestBody JsonNode changes) {
        Optional<Hotel> existing = hotelRepository.findById(id);
        if (existing.isEmpty()) return ResponseEntity.notFound().build();
        if (!changes.isObject()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Send a JSON object with the fields to change"));
        }
        Hotel updated;
        try {
            updated = objectMapper.readerForUpdating(existing.get()).readValue(changes);
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid hotel data"));
        }
        updated.setId(id);   // the id in the URL always wins
        return ResponseEntity.ok(hotelRepository.save(updated));
    }

    // DELETE — Admin only
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteHotel(@PathVariable String id) {
        hotelRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }
}
