package com.junnar.tourist_guide;

import com.fasterxml.jackson.core.type.TypeReference;
import com.junnar.tourist_guide.model.Hotel;
import com.junnar.tourist_guide.repository.HotelRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Order(2)   // runs after DataInitializer (Order 1)
public class HotelInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(HotelInitializer.class);
    private static final String HOTELS_RESOURCE = "seed/hotels.json";

    /**
     * The invented hotels this project originally shipped with (name -> made-up phone). A record is
     * removed only when BOTH match, so nothing an admin added or corrected is ever touched.
     */
    private static final Map<String, String> PLACEHOLDER_HOTELS = Map.of(
            "Hotel Shivneri",            "+91 98765 11001",
            "Hotel Sahyadri",            "+91 98765 22002",
            "Shivneri Lodge",            "+91 94234 33003",
            "Malshej Heights Resort",    "+91 98201 44004",
            "Bhimashankar Eco Lodge",    "+91 94056 55005",
            "Dimbhe Riverside Homestay", "+91 93456 66006",
            "Hotel Naneghat View",       "+91 98600 77007");

    private final HotelRepository hotelRepository;

    public HotelInitializer(HotelRepository hotelRepository) {
        this.hotelRepository = hotelRepository;
    }

    /**
     * Seeds src/main/resources/seed/hotels.json into an empty collection, or in place of the old
     * placeholder records. Otherwise the collection is left exactly as it is.
     */
    @Override
    public void run(String... args) {
        List<Hotel> existing = hotelRepository.findAll();
        List<Hotel> placeholders = existing.stream().filter(HotelInitializer::isPlaceholder).toList();
        if (!existing.isEmpty() && placeholders.isEmpty()) {
            log.info("Hotels already seeded, skipping.");
            return;
        }

        Set<String> keptNames = existing.stream()
                .filter(h -> !isPlaceholder(h))
                .map(Hotel::getName)
                .collect(Collectors.toSet());
        List<Hotel> seed = SeedData.load(HOTELS_RESOURCE, new TypeReference<>() {});
        List<Hotel> missing = seed.stream().filter(h -> !keptNames.contains(h.getName())).toList();

        // Add first, delete second: a failure in between never leaves the site with no hotels.
        hotelRepository.saveAll(missing);
        log.info("{} hotels seeded successfully.", missing.size());
        if (!placeholders.isEmpty()) {
            hotelRepository.deleteAll(placeholders);
            log.info("Removed {} placeholder hotel(s).", placeholders.size());
        }
    }

    private static boolean isPlaceholder(Hotel h) {
        String fakePhone = h.getName() == null ? null : PLACEHOLDER_HOTELS.get(h.getName());
        return fakePhone != null && fakePhone.equals(h.getPhone());
    }
}
