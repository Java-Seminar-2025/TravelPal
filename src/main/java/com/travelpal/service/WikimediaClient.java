package com.travelpal.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.travelpal.dto.PlacePhoto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Finds photos of a place on Wikimedia Commons (free, open licenses, no API key).
 *
 * It tries, until something is found: photos with the place's name in their title (and the city somewhere),
 * photos whose description mentions the name and the city, and photos taken within 150 m of the place.
 * Results are kept in memory, so each place is only looked up once while the app runs.
 * If Commons can't be reached or stays busy, {@link PhotosUnavailableException} is thrown (and nothing is kept).
 */
@Slf4j
@Service
public class WikimediaClient {

    static final int MAX_PHOTOS = 6;
    static final int THUMB_WIDTH = 640;
    static final int NEARBY_RADIUS_METERS = 150;

    private final RestClient http;
    private final long retryPauseMillis;
    private final Map<String, List<PlacePhoto>> cache = new ConcurrentHashMap<>();

    public WikimediaClient(@Qualifier("wikimediaRestClient") RestClient http,
                           @Value("${travelpal.wikimedia.retry-pause-ms:800}") long retryPauseMillis) {
        this.http = http;
        this.retryPauseMillis = retryPauseMillis;
    }

    /**
     * @param latitude/longitude may be null (then the nearby search is skipped)
     * @return up to 6 photos, or an empty list when Commons has none
     * @throws PhotosUnavailableException if a search failed and nothing was found
     */
    public List<PlacePhoto> findPhotos(String placeName, String city, Double latitude, Double longitude) {
        String cacheKey = (placeName + "|" + city + "|" + latitude + "|" + longitude).toLowerCase(Locale.ROOT);
        List<PlacePhoto> cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        String name = "\"" + placeName.replace("\"", "") + "\"";
        String inCity = (city == null ? "" : " " + city) + " filetype:bitmap";
        List<Supplier<List<PlacePhoto>>> searches = new ArrayList<>();
        searches.add(() -> search("intitle:" + name + inCity));    // the name is in the photo's title ("Peristil, Split ...")
        searches.add(() -> search(name + inCity));                 // or anywhere in its description
        if (latitude != null && longitude != null) {
            searches.add(() -> searchNearby(latitude, longitude));                          // or it was taken close by
        }

        RestClientException lastError = null;
        for (Supplier<List<PlacePhoto>> search : searches) {
            try {
                List<PlacePhoto> photos = search.get();
                if (!photos.isEmpty()) {
                    cache.put(cacheKey, photos);
                    return photos;
                }
            } catch (RestClientException e) {
                log.warn("Wikimedia Commons photo search for '{}' failed: {}", placeName, e.getMessage());
                lastError = e;
            }
        }
        if (lastError != null) {
            // "nothing found" may just mean Commons was busy: say so, and don't remember it
            throw new PhotosUnavailableException("Wikimedia Commons is not available right now", lastError);
        }
        cache.put(cacheKey, List.of());
        return List.of();
    }

    /** Photos only (filetype:bitmap = no drawings, maps or PDFs). */
    private List<PlacePhoto> search(String search) {
        return query(uri -> uri.path("/w/api.php")
                .queryParam("generator", "search")
                .queryParam("gsrsearch", "{search}")
                .queryParam("gsrnamespace", 6)          // 6 = files
                .queryParam("gsrlimit", MAX_PHOTOS)
                .queryParams(commonParams())
                .build(Map.of("search", search)));
    }

    private List<PlacePhoto> searchNearby(double latitude, double longitude) {
        String coordinates = String.format(Locale.ROOT, "%.6f|%.6f", latitude, longitude);
        return query(uri -> uri.path("/w/api.php")
                .queryParam("generator", "geosearch")
                .queryParam("ggscoord", "{coord}")
                .queryParam("ggsradius", NEARBY_RADIUS_METERS)
                .queryParam("ggsnamespace", 6)
                .queryParam("ggslimit", MAX_PHOTOS)
                .queryParams(commonParams())
                .build(Map.of("coord", coordinates)));
    }

    /** Ask for a resized image URL, the file page, the MIME type and author/license info of every result. */
    private static MultiValueMap<String, String> commonParams() {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("action", "query");
        params.add("format", "json");
        params.add("formatversion", "2");
        params.add("prop", "imageinfo");
        params.add("iiprop", "url|mime|extmetadata");
        params.add("iiurlwidth", String.valueOf(THUMB_WIDTH));
        params.add("iiextmetadatafilter", "Artist|LicenseShortName");
        return params;
    }

    /** One request; asked a second time after a short pause when Commons says it is busy (that passes quickly). */
    private List<PlacePhoto> query(Function<UriBuilder, URI> uri) {
        QueryResponse response = http.get().uri(uri).retrieve().body(QueryResponse.class);
        if (response != null && response.error() != null) {
            pause();
            response = http.get().uri(uri).retrieve().body(QueryResponse.class);
        }
        if (response != null && response.error() != null) {
            // Commons reports problems like "search is too busy" with HTTP 200 and an "error" field
            throw new RestClientException("Commons API error: " + response.error().code());
        }
        if (response == null || response.query() == null || response.query().pages() == null) {
            return List.of();
        }
        return response.query().pages().stream()
                .sorted(Comparator.comparing(Page::index, Comparator.nullsLast(Comparator.naturalOrder())))   // pages come unordered; index = search rank
                .map(Page::toPhoto)
                .filter(Objects::nonNull)
                .limit(MAX_PHOTOS)
                .toList();
    }

    private void pause() {
        try {
            Thread.sleep(retryPauseMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Commons returns the author as HTML (often a link to the user page): keep only the text. */
    static String plainText(String html) {
        if (html == null) {
            return null;
        }
        String text = html.replaceAll("<[^>]*>", "").replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : text;
    }

    // ---- the parts of the Commons API answer we use (formatversion=2) ----

    @JsonIgnoreProperties(ignoreUnknown = true)
    record QueryResponse(Query query, ApiError error) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ApiError(String code, String info) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Query(List<Page> pages) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Page(String title, Integer index, List<ImageInfo> imageinfo) {

        /** null for files that aren't photos (SVG maps, PDFs, videos) */
        PlacePhoto toPhoto() {
            if (imageinfo == null || imageinfo.isEmpty()) {
                return null;
            }
            ImageInfo info = imageinfo.get(0);
            boolean photo = info.mime() != null && (info.mime().equals("image/jpeg") || info.mime().equals("image/png")
                    || info.mime().equals("image/webp"));
            String image = info.thumburl() != null ? info.thumburl() : info.url();
            if (!photo || image == null || info.descriptionurl() == null) {
                return null;
            }
            Map<String, MetadataValue> meta = info.extmetadata() == null ? Map.of() : info.extmetadata();
            return new PlacePhoto(image, info.descriptionurl(),
                    plainText(value(meta.get("Artist"))), plainText(value(meta.get("LicenseShortName"))));
        }

        private static String value(MetadataValue v) {
            return v == null ? null : v.value();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ImageInfo(String url, String thumburl, String descriptionurl, String mime, Map<String, MetadataValue> extmetadata) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MetadataValue(String value) {
    }
}
