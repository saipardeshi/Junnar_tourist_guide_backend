package com.junnar.tourist_guide.service;

import com.junnar.tourist_guide.model.GooglePlaceInfo;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** The Google Places client, against a mocked Google. No network, no Spring context. */
class GooglePlacesServiceTests {

    private static final String PLACE = "ChIJgrapecity0001";
    private static final String DETAILS = """
            {"id":"ChIJgrapecity0001","rating":4.5,"userRatingCount":543,
             "googleMapsUri":"https://maps.google.com/?cid=123",
             "nationalPhoneNumber":"075881 83707","websiteUri":"https://example.com/",
             "currentOpeningHours":{"openNow":true},
             "regularOpeningHours":{"weekdayDescriptions":["Monday: Open 24 hours","Tuesday: Open 24 hours"]},
             "businessStatus":"OPERATIONAL",
             "photos":[{"name":"places/ChIJgrapecity0001/photos/AXphoto0000001","widthPx":4000,"heightPx":3000,
                        "authorAttributions":[{"displayName":"Asha P","uri":"https://maps.google.com/contrib/1"}]}]}""";

    private record Fixture(GooglePlacesService service, MockRestServiceServer google) {}

    private Fixture fixture(String key) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer google = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        return new Fixture(new GooglePlacesService(builder.build(), key), google);
    }

    @Test
    void withoutAKeyNothingIsCalled() {
        Fixture f = fixture("");
        assertFalse(f.service().isConfigured());
        assertTrue(f.service().details(PLACE).isEmpty());
        assertTrue(f.service().detailsFor(List.of(PLACE)).isEmpty());
        assertTrue(f.service().photoUrl("places/ChIJgrapecity0001/photos/AXphoto0000001", 800).isEmpty());
        f.google().verify();   // no expectations => any outbound call would have failed
    }

    @Test
    void fetchesDetailsWithKeyHeaderAndFieldMask() {
        Fixture f = fixture("secret-key");
        f.google().expect(once(), requestTo("https://places.googleapis.com/v1/places/" + PLACE))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Goog-Api-Key", "secret-key"))
                .andExpect(header("X-Goog-FieldMask", GooglePlacesService.DETAILS_FIELDS))
                .andRespond(withSuccess(DETAILS, MediaType.APPLICATION_JSON));

        GooglePlaceInfo info = f.service().details(PLACE).orElseThrow();

        assertEquals(4.5, info.rating());
        assertEquals(543, info.reviewCount());
        assertEquals("https://maps.google.com/?cid=123", info.mapsUrl());
        assertEquals("075881 83707", info.phone());
        assertEquals("https://example.com/", info.website());
        assertTrue(info.openNow());
        assertEquals(List.of("Monday: Open 24 hours", "Tuesday: Open 24 hours"), info.openingHours());
        assertEquals("OPERATIONAL", info.businessStatus());
        assertEquals("places/ChIJgrapecity0001/photos/AXphoto0000001", info.photo().name());
        assertEquals("Asha P", info.photo().authorName());
        f.google().verify();
    }

    @Test
    void theKeyIsNeverPutInTheUrl() {
        Fixture f = fixture("secret-key");
        f.google().expect(once(), request -> assertFalse(request.getURI().toString().contains("secret-key")))
                .andRespond(withSuccess(DETAILS, MediaType.APPLICATION_JSON));
        f.service().details(PLACE);
        f.google().verify();
    }

    @Test
    void missingFieldsBecomeNulls() {
        Fixture f = fixture("k");
        f.google().expect(once(), method(HttpMethod.GET))
                .andRespond(withSuccess("{\"id\":\"ChIJgrapecity0001\"}", MediaType.APPLICATION_JSON));

        GooglePlaceInfo info = f.service().details(PLACE).orElseThrow();

        assertNull(info.rating());
        assertNull(info.reviewCount());
        assertNull(info.openNow());
        assertNull(info.photo());
        assertTrue(info.openingHours().isEmpty());
    }

    @Test
    void googleErrorsBecomeNoData() {
        Fixture f = fixture("k");
        f.google().expect(once(), method(HttpMethod.GET)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertEquals(Optional.empty(), f.service().details(PLACE));

        Fixture g = fixture("k");
        g.google().expect(once(), method(HttpMethod.GET)).andRespond(withServerError());
        assertEquals(Optional.empty(), g.service().details(PLACE));
    }

    @Test
    void invalidPlaceIdsAreNotSentToGoogle() {
        Fixture f = fixture("k");
        assertTrue(f.service().details("../../etc").isEmpty());
        assertTrue(f.service().details("short").isEmpty());
        assertTrue(f.service().details(null).isEmpty());
        f.google().verify();
    }

    @Test
    void batchReturnsWhatSucceededAndSkipsFailures() {
        Fixture f = fixture("k");
        f.google().expect(once(), requestTo("https://places.googleapis.com/v1/places/" + PLACE))
                .andRespond(withSuccess(DETAILS, MediaType.APPLICATION_JSON));
        f.google().expect(once(), requestTo("https://places.googleapis.com/v1/places/ChIJbrokenplace01"))
                .andRespond(withServerError());

        Map<String, GooglePlaceInfo> found = f.service().detailsFor(List.of(PLACE, "ChIJbrokenplace01", PLACE));

        assertEquals(1, found.size());
        assertEquals(543, found.get(PLACE).reviewCount());
        f.google().verify();   // the duplicate id was fetched only once
    }

    @Test
    void photoUrlComesFromGoogleWithoutTheKey() {
        Fixture f = fixture("secret-key");
        f.google().expect(once(), requestTo(
                        "https://places.googleapis.com/v1/places/ChIJgrapecity0001/photos/AXphoto0000001/media?maxWidthPx=800&skipHttpRedirect=true"))
                .andExpect(header("X-Goog-Api-Key", "secret-key"))
                .andRespond(withSuccess("{\"photoUri\":\"https://lh3.googleusercontent.com/abc\"}", MediaType.APPLICATION_JSON));

        assertEquals(Optional.of("https://lh3.googleusercontent.com/abc"),
                f.service().photoUrl("places/ChIJgrapecity0001/photos/AXphoto0000001", 800));
        f.google().verify();
    }

    @Test
    void badPhotoReferencesAreRejected() {
        Fixture f = fixture("k");
        assertTrue(f.service().photoUrl("https://evil.example/x", 800).isEmpty());
        assertTrue(f.service().photoUrl("places/ChIJgrapecity0001/photos/../../x", 800).isEmpty());
        f.google().verify();

        assertEquals(Optional.of("ChIJgrapecity0001"),
                GooglePlacesService.placeIdOfPhoto("places/ChIJgrapecity0001/photos/AXphoto0000001"));
        assertTrue(GooglePlacesService.placeIdOfPhoto("places/x/photos/y").isEmpty());
        assertTrue(GooglePlacesService.placeIdOfPhoto(null).isEmpty());
    }
}
