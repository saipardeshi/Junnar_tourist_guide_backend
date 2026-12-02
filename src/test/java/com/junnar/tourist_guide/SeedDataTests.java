package com.junnar.tourist_guide;

import com.fasterxml.jackson.core.type.TypeReference;
import com.junnar.tourist_guide.model.Hotel;
import com.junnar.tourist_guide.model.Place;
import com.junnar.tourist_guide.repository.HotelRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Guards the JSON seed files against typos and accidental edits. No Spring context, no database. */
class SeedDataTests {

    @Test
    void placesJsonLoadsAndIsWellFormed() {
        List<Place> places = SeedData.load("seed/places.json", new TypeReference<>() {});

        assertEquals(29, places.size());
        Set<String> names = places.stream().map(Place::getName).collect(Collectors.toSet());
        assertEquals(places.size(), names.size(), "place names must be unique (they are the seed key)");
        for (Place p : places) {
            assertFalse(p.getName() == null || p.getName().isBlank(), "name");
            assertFalse(p.getCategory() == null || p.getCategory().isBlank(), "category of " + p.getName());
            assertFalse(p.getDescription() == null || p.getDescription().isBlank(), "description of " + p.getName());
            assertTrue(p.getRating() >= 0 && p.getRating() <= 5, "rating of " + p.getName());
        }
        assertTrue(names.contains("Shivneri Fort"));
        assertTrue(names.contains("Ambe Hatvij"));
    }

    @Test
    void hotelsJsonLoadsAndIsWellFormed() {
        List<Hotel> hotels = SeedData.load("seed/hotels.json", new TypeReference<>() {});

        assertEquals(6, hotels.size());
        for (Hotel h : hotels) {
            assertFalse(h.getName() == null || h.getName().isBlank(), "name");
            assertTrue(Set.of("Hotel", "Lodge", "Resort", "Homestay", "Restaurant").contains(h.getType()),
                    "type of " + h.getName());
            assertTrue(h.getRating() >= 0 && h.getRating() <= 5, "rating is out of 5: " + h.getName());
            assertTrue(h.isAvailable(), "available: " + h.getName());
            assertNotNull(h.getRoomTypes(), "rooms of " + h.getName());
        }
    }

    private static Hotel hotel(String name, String phone) {
        Hotel h = new Hotel();
        h.setName(name);
        h.setPhone(phone);
        return h;
    }

    @SuppressWarnings("unchecked")
    private static List<Hotel> savedTo(HotelRepository repo) {
        ArgumentCaptor<List<Hotel>> saved = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(saved.capture());
        return saved.getValue();
    }

    @Test
    void emptyCollectionIsSeeded() {
        HotelRepository repo = mock(HotelRepository.class);
        when(repo.findAll()).thenReturn(List.of());

        new HotelInitializer(repo).run();

        assertEquals(6, savedTo(repo).size());
        verify(repo, never()).deleteAll(anyIterable());
    }

    @Test
    void realHotelsAreLeftAlone() {
        HotelRepository repo = mock(HotelRepository.class);
        // Same name as a placeholder but a corrected phone number: an admin fixed it, so keep it.
        when(repo.findAll()).thenReturn(List.of(
                hotel("Hotel Shivneri", "+91 90000 00000"),
                hotel("Added By Admin", "+91 91111 11111")));

        new HotelInitializer(repo).run();

        verify(repo, never()).saveAll(anyIterable());
        verify(repo, never()).deleteAll(anyIterable());
        verify(repo, never()).deleteAll();
    }

    @Test
    void onlyPlaceholdersAreReplaced() {
        HotelRepository repo = mock(HotelRepository.class);
        Hotel fake = hotel("Hotel Shivneri", "+91 98765 11001");
        Hotel real = hotel("Added By Admin", "+91 91111 11111");
        when(repo.findAll()).thenReturn(List.of(fake, real));

        new HotelInitializer(repo).run();

        assertEquals(6, savedTo(repo).size());
        verify(repo).deleteAll(List.of(fake));
        verify(repo, never()).deleteAll();
    }

    @Test
    void missingSeedFileFailsLoudly() {
        assertThrows(java.io.UncheckedIOException.class,
                () -> SeedData.load("seed/does-not-exist.json", new TypeReference<List<Place>>() {}));
    }
}
