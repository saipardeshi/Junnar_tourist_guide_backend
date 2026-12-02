package com.junnar.tourist_guide;

import com.junnar.tourist_guide.model.GooglePlaceInfo;
import com.junnar.tourist_guide.model.Hotel;
import com.junnar.tourist_guide.model.User;
import com.junnar.tourist_guide.repository.*;
import com.junnar.tourist_guide.security.JwtUtil;
import com.junnar.tourist_guide.service.GooglePlacesService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Hotel API: hidden hotels and partial admin updates. Repositories are mocked - no database. */
@SpringBootTest
@AutoConfigureMockMvc
class HotelControllerTests {

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired PasswordEncoder passwordEncoder;

    @MockBean UserRepository userRepository;
    @MockBean PlaceRepository placeRepository;
    @MockBean ReviewRepository reviewRepository;
    @MockBean ItineraryRepository itineraryRepository;
    @MockBean EventRepository eventRepository;
    @MockBean HotelRepository hotelRepository;
    @MockBean ContactMessageRepository contactMessageRepository;
    @MockBean GooglePlacesService googlePlaces;

    private static final String ADMIN = "admin@test.com";
    private static final String PLACE = "ChIJgrapecity0001";
    private static final String PHOTO = "places/ChIJgrapecity0001/photos/AXphoto0000001";

    @BeforeEach
    void setUp() {
        User admin = new User("Admin", ADMIN, passwordEncoder.encode("adminpw"), "ADMIN");
        admin.setId("a1");
        when(userRepository.findByEmail(ADMIN)).thenReturn(Optional.of(admin));
        when(hotelRepository.save(any(Hotel.class))).thenAnswer(i -> i.getArgument(0));
    }

    private String adminBearer() {
        return "Bearer " + jwtUtil.generateToken(ADMIN);
    }

    private static Hotel hotel(String id, String name) {
        Hotel h = new Hotel();
        h.setId(id);
        h.setName(name);
        h.setType("Lodge");
        h.setPhone("+91 75881 83707");
        h.setPriceRange("₹2,352");
        h.setAmenities(List.of("Parking", "Wi-Fi"));
        h.setAvailable(true);
        return h;
    }

    // ── hidden hotels ──

    @Test
    void publicListsOnlyShowAvailableHotels() throws Exception {
        when(hotelRepository.findByAvailableTrue()).thenReturn(List.of(hotel("h1", "Open Hotel")));
        when(hotelRepository.findByTypeAndAvailableTrue("Lodge")).thenReturn(List.of(hotel("h1", "Open Hotel")));

        mvc.perform(get("/api/hotels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Open Hotel"));
        mvc.perform(get("/api/hotels/type/Lodge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        verify(hotelRepository, never()).findAll();
        verify(hotelRepository, never()).findByType(any());
    }

    // ── partial updates ──

    @Test
    void updateChangesOnlyTheFieldsSent() throws Exception {
        when(hotelRepository.findById("h1")).thenReturn(Optional.of(hotel("h1", "Hotel The Grapecity")));

        mvc.perform(put("/api/hotels/h1").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"priceRange\":\"₹2,500\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priceRange").value("₹2,500"))
                .andExpect(jsonPath("$.name").value("Hotel The Grapecity"))
                .andExpect(jsonPath("$.phone").value("+91 75881 83707"))
                .andExpect(jsonPath("$.amenities.length()").value(2))
                .andExpect(jsonPath("$.available").value(true));   // used to flip to false
    }

    @Test
    void adminCanHideAHotel() throws Exception {
        when(hotelRepository.findById("h1")).thenReturn(Optional.of(hotel("h1", "Closed For Season")));

        mvc.perform(put("/api/hotels/h1").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.name").value("Closed For Season"));
    }

    @Test
    void updateCannotChangeTheId() throws Exception {
        when(hotelRepository.findById("h1")).thenReturn(Optional.of(hotel("h1", "Original")));

        mvc.perform(put("/api/hotels/h1").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"id\":\"someone-else\",\"name\":\"Renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("h1"))
                .andExpect(jsonPath("$.name").value("Renamed"));
    }

    @Test
    void badUpdatesAreRejectedWithoutSaving() throws Exception {
        when(hotelRepository.findById("h1")).thenReturn(Optional.of(hotel("h1", "Original")));

        mvc.perform(put("/api/hotels/h1").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"not a number\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid hotel data"));
        mvc.perform(put("/api/hotels/h1").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON).content("[1,2]"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/hotels/missing").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
                .andExpect(status().isNotFound());

        verify(hotelRepository, never()).save(any(Hotel.class));
    }

    // ── live Google details ──

    private static GooglePlaceInfo google() {
        return new GooglePlaceInfo(4.5, 543, "https://maps.google.com/?cid=1", "075881 83707", null,
                true, List.of("Monday: Open 24 hours"), "OPERATIONAL",
                new GooglePlaceInfo.Photo(PHOTO, "Asha P", "https://maps.google.com/contrib/1"));
    }

    @Test
    void linkedHotelsGetLiveGoogleDetails() throws Exception {
        Hotel linked = hotel("h1", "Hotel The Grapecity");
        linked.setGooglePlaceId(PLACE);
        Hotel unlinked = hotel("h2", "Hotel Five Star");
        when(hotelRepository.findByAvailableTrue()).thenReturn(List.of(linked, unlinked));
        when(googlePlaces.isConfigured()).thenReturn(true);
        when(googlePlaces.detailsFor(List.of(PLACE))).thenReturn(Map.of(PLACE, google()));

        mvc.perform(get("/api/hotels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].google.rating").value(4.5))
                .andExpect(jsonPath("$[0].google.reviewCount").value(543))
                .andExpect(jsonPath("$[0].google.openNow").value(true))
                .andExpect(jsonPath("$[0].google.photo.name").value(PHOTO))
                .andExpect(jsonPath("$[0].google.photo.authorName").value("Asha P"))
                .andExpect(jsonPath("$[1].name").value("Hotel Five Star"))
                .andExpect(jsonPath("$[1].google").doesNotExist());
    }

    @Test
    void hotelsStillLoadWhenGoogleHasNothing() throws Exception {
        Hotel linked = hotel("h1", "Hotel The Grapecity");
        linked.setGooglePlaceId(PLACE);
        when(hotelRepository.findByTypeAndAvailableTrue("Lodge")).thenReturn(List.of(linked));
        when(googlePlaces.isConfigured()).thenReturn(true);
        when(googlePlaces.detailsFor(any())).thenReturn(Map.of());   // quota used up, Google down, ...

        mvc.perform(get("/api/hotels/type/Lodge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Hotel The Grapecity"))
                .andExpect(jsonPath("$[0].phone").value("+91 75881 83707"))
                .andExpect(jsonPath("$[0].google").doesNotExist());
    }

    @Test
    void googleIsNotCalledWithoutAKeyOrWithoutLinkedHotels() throws Exception {
        Hotel linked = hotel("h1", "Linked");
        linked.setGooglePlaceId(PLACE);
        when(hotelRepository.findByAvailableTrue()).thenReturn(List.of(linked));
        when(googlePlaces.isConfigured()).thenReturn(false);
        mvc.perform(get("/api/hotels")).andExpect(status().isOk());

        when(hotelRepository.findByAvailableTrue()).thenReturn(List.of(hotel("h2", "Not linked")));
        when(googlePlaces.isConfigured()).thenReturn(true);
        mvc.perform(get("/api/hotels")).andExpect(status().isOk());

        verify(googlePlaces, never()).detailsFor(any());
    }

    @Test
    void photoRedirectsToGoogleForOurOwnHotels() throws Exception {
        when(hotelRepository.existsByGooglePlaceId(PLACE)).thenReturn(true);
        when(googlePlaces.photoUrl(PHOTO, 800)).thenReturn(Optional.of("https://lh3.googleusercontent.com/abc"));

        mvc.perform(get("/api/hotels/photo").param("name", PHOTO))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://lh3.googleusercontent.com/abc"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void photoEndpointCannotBeUsedForOtherPlacesOrBadInput() throws Exception {
        when(hotelRepository.existsByGooglePlaceId(PLACE)).thenReturn(false);
        mvc.perform(get("/api/hotels/photo").param("name", PHOTO)).andExpect(status().isNotFound());
        mvc.perform(get("/api/hotels/photo").param("name", "https://evil.example/x")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/hotels/photo")).andExpect(status().isBadRequest());
        verify(googlePlaces, never()).photoUrl(any(), anyInt());
    }

    @Test
    void photoFailureIsABadGateway() throws Exception {
        when(hotelRepository.existsByGooglePlaceId(PLACE)).thenReturn(true);
        when(googlePlaces.photoUrl(PHOTO, 800)).thenReturn(Optional.empty());
        mvc.perform(get("/api/hotels/photo").param("name", PHOTO)).andExpect(status().isBadGateway());
    }

    @Test
    void googleDetailsAreNeverSaved() throws Exception {
        Hotel existing = hotel("h1", "Original");
        when(hotelRepository.findById("h1")).thenReturn(Optional.of(existing));

        mvc.perform(put("/api/hotels/h1").header("Authorization", adminBearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"googlePlaceId\":\"ChIJgrapecity0001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.googlePlaceId").value(PLACE));
        // "google" is @Transient in the model, so it can't reach the database even if sent.
        assertTrue(Hotel.class.getDeclaredField("google")
                .isAnnotationPresent(org.springframework.data.annotation.Transient.class));
    }

    @Test
    void updateIsStillAdminOnly() throws Exception {
        mvc.perform(put("/api/hotels/h1").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
                .andExpect(status().isForbidden());
        verify(hotelRepository, never()).save(any(Hotel.class));
    }
}
