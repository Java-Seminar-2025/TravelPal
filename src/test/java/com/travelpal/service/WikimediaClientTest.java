package com.travelpal.service;

import com.travelpal.dto.PlacePhoto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Plain unit test: Wikimedia Commons is replaced by a fake server, so no internet is needed. */
class WikimediaClientTest {

    private MockRestServiceServer commons;
    private WikimediaClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://commons.test");
        commons = MockRestServiceServer.bindTo(builder).build();
        client = new WikimediaClient(builder.build(), 0);   // 0 = no pause before asking again
    }

    @Test
    void searchesPhotosWithTheNameInTheirTitle_keepsOnlyPhotosInSearchOrder_andCleansTheAuthor() {
        commons.expect(once(), requestTo(containsString("generator=search")))
                .andExpect(queryParam("gsrsearch", containsString("intitle")))
                .andExpect(queryParam("gsrsearch", containsString("Split")))
                .andRespond(withSuccess("""
                        {"query":{"pages":[
                          {"title":"File:Peristyle.jpg","index":2,"imageinfo":[{"thumburl":"https://img.test/peristyle-640.jpg",
                            "descriptionurl":"https://commons.test/wiki/File:Peristyle.jpg","mime":"image/jpeg",
                            "extmetadata":{"Artist":{"value":"<a href=\\"//commons.test/wiki/User:Ana\\">Ana</a>"},
                                           "LicenseShortName":{"value":"CC BY-SA 4.0"}}}]},
                          {"title":"File:Palace map.svg","index":1,"imageinfo":[{"thumburl":"https://img.test/map.png",
                            "descriptionurl":"https://commons.test/wiki/File:Palace_map.svg","mime":"image/svg+xml"}]},
                          {"title":"File:Palace.jpg","index":3,"imageinfo":[{"thumburl":"https://img.test/palace-640.jpg",
                            "descriptionurl":"https://commons.test/wiki/File:Palace.jpg","mime":"image/jpeg"}]}
                        ]}}""", MediaType.APPLICATION_JSON));

        List<PlacePhoto> photos = client.findPhotos("Diocletian's Palace", "Split", 43.5085, 16.4402);

        assertThat(photos).extracting(PlacePhoto::imageUrl)
                .containsExactly("https://img.test/peristyle-640.jpg", "https://img.test/palace-640.jpg");   // SVG map dropped
        assertThat(photos.get(0).author()).isEqualTo("Ana");
        assertThat(photos.get(0).license()).isEqualTo("CC BY-SA 4.0");
        assertThat(photos.get(1).author()).isNull();
        commons.verify();
    }

    @Test
    void withoutNameResultsItTakesPhotosNearTheCoordinates() {
        commons.expect(requestTo(containsString("generator=search")))   // name in the title: nothing
                .andRespond(withSuccess("{\"batchcomplete\":true}", MediaType.APPLICATION_JSON));
        commons.expect(requestTo(containsString("generator=search")))   // name + city in the description: nothing
                .andExpect(queryParam("gsrsearch", containsString("Split")))
                .andRespond(withSuccess("{\"batchcomplete\":true}", MediaType.APPLICATION_JSON));
        commons.expect(requestTo(containsString("generator=geosearch")))
                .andExpect(queryParam("ggscoord", containsString("43.508500")))
                .andRespond(withSuccess("""
                        {"query":{"pages":[{"title":"File:Square.jpg","imageinfo":[{"thumburl":"https://img.test/square.jpg",
                          "descriptionurl":"https://commons.test/wiki/File:Square.jpg","mime":"image/jpeg"}]}]}}""",
                        MediaType.APPLICATION_JSON));

        List<PlacePhoto> photos = client.findPhotos("Unknown little square", "Split", 43.5085, 16.4402);

        assertThat(photos).extracting(PlacePhoto::imageUrl).containsExactly("https://img.test/square.jpg");
        commons.verify();
    }

    @Test
    void secondLookupOfTheSamePlaceUsesTheCache() {
        commons.expect(once(), requestTo(containsString("generator=search")))
                .andRespond(withSuccess("""
                        {"query":{"pages":[{"title":"File:Palace.jpg","index":1,"imageinfo":[{"thumburl":"https://img.test/p.jpg",
                          "descriptionurl":"https://commons.test/wiki/File:Palace.jpg","mime":"image/jpeg"}]}]}}""",
                        MediaType.APPLICATION_JSON));

        client.findPhotos("Diocletian's Palace", "Split", 43.5085, 16.4402);
        List<PlacePhoto> again = client.findPhotos("Diocletian's Palace", "Split", 43.5085, 16.4402);

        assertThat(again).hasSize(1);   // the fake server would fail on a second request
        commons.verify();
    }

    @Test
    void aBusyAnswerIsAskedAgainOnce() {
        String busy = """
                {"error":{"code":"cirrussearch-too-busy-error","info":"Search is currently too busy."}}""";
        commons.expect(requestTo(containsString("generator=search"))).andRespond(withSuccess(busy, MediaType.APPLICATION_JSON));
        commons.expect(requestTo(containsString("generator=search")))
                .andRespond(withSuccess("""
                        {"query":{"pages":[{"title":"File:Palace.jpg","index":1,"imageinfo":[{"thumburl":"https://img.test/p.jpg",
                          "descriptionurl":"https://commons.test/wiki/File:Palace.jpg","mime":"image/jpeg"}]}]}}""",
                        MediaType.APPLICATION_JSON));

        assertThat(client.findPhotos("Diocletian's Palace", "Split", 43.5085, 16.4402)).hasSize(1);
        commons.verify();
    }

    @Test
    void whenCommonsStaysBusyOrDown_itSaysSo_andAsksAgainNextTime() {
        String busy = """
                {"error":{"code":"cirrussearch-too-busy-error","info":"Search is currently too busy."}}""";
        commons.expect(times(4), requestTo(containsString("generator=search")))   // 2 searches, each asked twice
                .andRespond(withSuccess(busy, MediaType.APPLICATION_JSON));
        commons.expect(requestTo(containsString("generator=geosearch"))).andRespond(withServerError());

        assertThatThrownBy(() -> client.findPhotos("Diocletian's Palace", "Split", 43.5085, 16.4402))
                .isInstanceOf(PhotosUnavailableException.class);
        commons.verify();
        commons.reset();   // next time: Commons answers again

        commons.expect(requestTo(containsString("generator=search")))
                .andRespond(withSuccess("""
                        {"query":{"pages":[{"title":"File:Palace.jpg","index":1,"imageinfo":[{"thumburl":"https://img.test/p.jpg",
                          "descriptionurl":"https://commons.test/wiki/File:Palace.jpg","mime":"image/jpeg"}]}]}}""",
                        MediaType.APPLICATION_JSON));
        assertThat(client.findPhotos("Diocletian's Palace", "Split", 43.5085, 16.4402)).hasSize(1);
        commons.verify();
    }

    @Test
    void whenNothingIsFoundAnywhereTheAnswerIsAnEmptyList() {
        String empty = "{\"batchcomplete\":true}";
        commons.expect(times(2), requestTo(containsString("generator=search"))).andRespond(withSuccess(empty, MediaType.APPLICATION_JSON));
        commons.expect(requestTo(containsString("generator=geosearch"))).andRespond(withSuccess(empty, MediaType.APPLICATION_JSON));

        assertThat(client.findPhotos("Nameless corner", "Split", 43.5, 16.4)).isEmpty();
        commons.verify();
    }
}
