package com.ds.goroute.service.impl;

import com.ds.goroute.enums.ConsentPurpose;
import com.ds.goroute.service.consent.ConsentService;
import com.ds.goroute.dto.response.PublicPage;
import com.ds.goroute.dto.response.PublicUserProfileResponse;
import com.ds.goroute.dto.response.TripInvitePreviewResponse;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.ContentModerationService;
import com.ds.goroute.service.HiddenImageService;
import com.ds.goroute.service.LocationImageService;
import com.ds.goroute.service.PublicPageService;
import com.ds.goroute.service.PublicProfileService;
import com.ds.goroute.service.TripInviteLinkService;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.TripVisibility;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class PublicPageServiceImpl implements PublicPageService {

    static final String PROFILE_TEMPLATE = "public-pages/profile.html";
    static final String INVITE_TEMPLATE = "public-pages/trip-invite.html";
    static final String TRIP_TEMPLATE = "static/ondetour.html";

    /** The line in ondetour.html the trip's preview tags replace. */
    static final String TRIP_TITLE_TAG = "<title>Shared Trip - OnDetour</title>";

    /**
     * The OnDetour app icon ({@code static/pengoo-logo.png}), for previews of a profile without an
     * avatar and of a trip without a cover. Served next to these pages, under the public base URL.
     */
    static final String BRAND_IMAGE_PATH = "/pengoo-logo.png";

    static final String SITE_NAME = "OnDetour";

    static final String PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=app.ondetour";
    static final String APP_STORE_URL = "https://apps.apple.com/us/app/ondetour/id6775022752";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Z_]+)}}");

    /** Long enough for every preview surface; Google cuts around here too. */
    static final int DESCRIPTION_MAX_LENGTH = 200;

    private final PublicProfileService publicProfileService;
    private final TripRepository tripRepository;
    private final ContentModerationService contentModerationService;
    private final LocationImageService locationImageService;
    private final HiddenImageService hiddenImageService;
    private final ConsentService consentService;
    private final TripInviteLinkService tripInviteLinkService;
    private final ObjectMapper objectMapper;
    private final String publicBaseUrl;

    private volatile String profileTemplate;
    private volatile String tripTemplate;
    private volatile String inviteTemplate;

    public PublicPageServiceImpl(PublicProfileService publicProfileService,
                                 TripRepository tripRepository,
                                 ContentModerationService contentModerationService,
                                 LocationImageService locationImageService,
                                 HiddenImageService hiddenImageService,
                                 ConsentService consentService,
                                 TripInviteLinkService tripInviteLinkService,
                                 ObjectMapper objectMapper,
                                 @Value("${goroute.public-base-url:http://localhost:8080}") String publicBaseUrl) {
        this.publicProfileService = publicProfileService;
        this.tripRepository = tripRepository;
        this.contentModerationService = contentModerationService;
        this.locationImageService = locationImageService;
        this.hiddenImageService = hiddenImageService;
        this.consentService = consentService;
        this.tripInviteLinkService = tripInviteLinkService;
        this.objectMapper = objectMapper;
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.replaceAll("/+$", "");
    }

    @Override
    public PublicPage profilePage(String username, boolean vietnamese) {
        String handle = username == null ? "" : username.trim();
        PublicUserProfileResponse profile = publicProfileService.findGuestProfile(handle).orElse(null);
        // The stored username, so /u/An.Food and /u/@an.food are one page to a search engine.
        String canonicalUrl = publicBaseUrl + "/u/" + UriUtils.encodePathSegment(
                profile == null ? handle : profile.getUsername(), StandardCharsets.UTF_8);
        Copy copy = vietnamese ? Copy.VI : Copy.EN;

        Map<String, String> values = new LinkedHashMap<>();
        values.put("LANG", vietnamese ? "vi" : "en");
        values.put("BRAND_IMAGE", html(brandImageUrl()));
        values.put("USERNAME", html(profile == null ? handle : profile.getUsername()));
        values.put("FOUND", String.valueOf(profile != null));
        if (profile == null) {
            values.put("TITLE", html(copy.notFoundTitle()));
            values.put("META", metaTags(copy.notFoundTitle(), copy.notFoundDescription(), brandImageUrl(),
                    canonicalUrl, "website", false));
            values.put("JSON_LD", "");
            values.put("HEADER", "");
            return new PublicPage(false, fill(profileTemplate(), values));
        }

        String name = displayName(profile);
        String title = copy.profileTitle(name, profile.getUsername());
        String description = truncate(profile.getBio() != null && !profile.getBio().isBlank()
                ? profile.getBio().trim()
                : copy.profileDescription(name, profile.getCheckinCount(), profile.getTripCount()));
        String image = visibleImage(profile.getAvatarUrl());

        values.put("TITLE", html(title));
        // Search engines index the page only when its owner turned that on (PROFILE_SEARCH_INDEXING,
        // off by default); a shared link still opens and previews either way.
        boolean indexable = consentService.isGranted(profile.getId(), ConsentPurpose.PROFILE_SEARCH_INDEXING);
        values.put("META", metaTags(title, description, image, canonicalUrl, "profile", indexable));
        values.put("JSON_LD", jsonLd(profile, name, canonicalUrl, image));
        values.put("HEADER", header(profile, name, image, copy));
        return new PublicPage(true, fill(profileTemplate(), values));
    }

    @Override
    public PublicPage tripPage(UUID tripId) {
        String page = tripTemplate();
        Trip trip = tripId == null ? null : publicTrip(tripId);
        if (trip == null) {
            return new PublicPage(true, page);
        }
        if (!page.contains(TRIP_TITLE_TAG)) {
            log.warn("ondetour.html no longer has the title the trip preview tags replace; serving it unchanged");
            return new PublicPage(true, page);
        }
        String canonicalUrl = publicBaseUrl + "/ondetour/" + trip.getId();
        String cover = trip.getCoverImageUrl() == null || trip.getCoverImageUrl().isBlank()
                ? locationImageService.getImageForDestination(trip.getDestination())
                : trip.getCoverImageUrl();
        String title = trip.getName() == null || trip.getName().isBlank()
                ? SITE_NAME
                : trip.getName().trim() + " · " + SITE_NAME;
        String description = truncate(trip.getDescription() != null && !trip.getDescription().isBlank()
                ? trip.getDescription().trim()
                : tripSummary(trip));
        String tags = "<title>" + html(title) + "</title>\n"
                // A link-only trip previews in chat apps like a public one, but stays out of search.
                + metaTags(title, description, visibleImage(cover), canonicalUrl, "article",
                        trip.getVisibility() == TripVisibility.PUBLIC);
        return new PublicPage(true, page.replace(TRIP_TITLE_TAG, tags));
    }

    @Override
    public PublicPage tripInvitePage(String token, boolean vietnamese) {
        Copy copy = vietnamese ? Copy.VI : Copy.EN;
        TripInvitePreviewResponse invite = tripInviteLinkService.preview(token, null).orElse(null);
        String canonicalUrl = publicBaseUrl + TripInviteLinkServiceImpl.INVITE_PATH
                + UriUtils.encodePathSegment(token == null ? "" : token.trim(), StandardCharsets.UTF_8);

        Map<String, String> values = new LinkedHashMap<>();
        values.put("LANG", vietnamese ? "vi" : "en");
        values.put("BRAND_IMAGE", html(brandImageUrl()));
        if (invite == null) {
            values.put("TITLE", html(copy.inviteGoneTitle()));
            values.put("META", metaTags(copy.inviteGoneTitle(), copy.inviteGoneDescription(), brandImageUrl(),
                    canonicalUrl, "website", false));
            values.put("CONTENT", "<h1>" + html(copy.inviteGoneTitle()) + "</h1>\n<p class=\"hint\">"
                    + html(copy.inviteGoneDescription()) + "</p>");
            values.put("ACTIONS", "");
            return new PublicPage(false, fill(inviteTemplate(), values));
        }

        String tripName = invite.tripName() == null || invite.tripName().isBlank() ? SITE_NAME : invite.tripName().trim();
        String title = copy.inviteTitle(invite.ownerName(), tripName);
        String summary = inviteSummary(invite, copy);
        String image = visibleImage(invite.coverImageUrl());
        values.put("TITLE", html(title));
        values.put("META", metaTags(title, summary.isEmpty() ? copy.inviteHint() : summary, image,
                canonicalUrl, "website", false));
        values.put("CONTENT", inviteContent(invite, tripName, summary, image, copy));
        values.put("ACTIONS", inviteActions(copy));
        return new PublicPage(true, fill(inviteTemplate(), values));
    }

    private static String inviteContent(TripInvitePreviewResponse invite, String tripName, String summary,
                                        String image, Copy copy) {
        StringBuilder content = new StringBuilder();
        content.append("<img class=\"cover\" src=\"").append(html(image)).append("\" alt=\"\">\n");
        content.append("<p class=\"from\">").append(html(copy.inviteFrom(invite.ownerName()))).append("</p>\n");
        content.append("<h1>").append(html(tripName)).append("</h1>\n");
        if (!summary.isEmpty()) {
            content.append("<p class=\"summary\">").append(html(summary)).append("</p>\n");
        }
        content.append("<p class=\"counts\">").append(html(copy.inviteCounts(invite.stopsCount(), invite.membersCount())))
                .append("</p>\n");
        content.append("<p class=\"hint\">").append(html(copy.inviteHint())).append("</p>");
        return content.toString();
    }

    /** The page's script keeps the buttons that fit the reader's phone. */
    private static String inviteActions(Copy copy) {
        return "<a class=\"btn btn-primary\" id=\"open-app\" href=\"#\">" + html(copy.openInApp()) + "</a>\n"
                + "<a class=\"btn\" id=\"play-store\" href=\"" + PLAY_STORE_URL + "\">Google Play</a>\n"
                + "<a class=\"btn\" id=\"app-store\" href=\"" + APP_STORE_URL + "\">App Store</a>\n"
                + "<p class=\"hint\">" + html(copy.installHint()) + "</p>";
    }

    /** "Đà Lạt · 24/12/2026 – 27/12/2026 · 4 ngày", without what the trip does not have. */
    private static String inviteSummary(TripInvitePreviewResponse invite, Copy copy) {
        StringBuilder summary = new StringBuilder();
        if (invite.destination() != null && !invite.destination().isBlank()) {
            summary.append(invite.destination().trim());
        }
        LocalDate start = invite.startDate();
        LocalDate end = invite.endDate();
        if (start != null && end != null && !end.isBefore(start)) {
            if (!summary.isEmpty()) {
                summary.append(" · ");
            }
            summary.append(copy.date(start));
            if (!end.equals(start)) {
                summary.append(" – ").append(copy.date(end));
            }
            summary.append(" · ").append(copy.days(ChronoUnit.DAYS.between(start, end) + 1));
        }
        return summary.toString();
    }

    /**
     * Only a trip anyone holding its link may read -- PUBLIC, or SHARED ("Link only") -- that is
     * live and not taken down is described; PRIVATE gets the generic tags.
     */
    private Trip publicTrip(UUID tripId) {
        return tripRepository.findById(tripId)
                .filter(trip -> trip.getVisibility() == TripVisibility.PUBLIC
                        || trip.getVisibility() == TripVisibility.SHARED)
                .filter(trip -> !Boolean.TRUE.equals(trip.getIsDeleted()))
                .filter(trip -> !contentModerationService.isTakenDown(ModeratedContentType.TRIP, trip.getId()))
                .orElse(null);
    }

    /** Moderation may have hidden the picture; the API swaps it, so the preview must too. */
    private String visibleImage(String url) {
        if (url == null || url.isBlank() || hiddenImageService.isHidden(url)) {
            return brandImageUrl();
        }
        return url;
    }

    private String brandImageUrl() {
        return publicBaseUrl + BRAND_IMAGE_PATH;
    }

    private static String metaTags(String title, String description, String image, String canonicalUrl,
                                   String type, boolean indexable) {
        StringBuilder tags = new StringBuilder();
        tags.append("<meta name=\"description\" content=\"").append(html(description)).append("\">\n");
        tags.append("<meta name=\"robots\" content=\"").append(indexable ? "index, follow" : "noindex").append("\">\n");
        tags.append("<link rel=\"canonical\" href=\"").append(html(canonicalUrl)).append("\">\n");
        tags.append("<meta property=\"og:site_name\" content=\"").append(SITE_NAME).append("\">\n");
        tags.append("<meta property=\"og:type\" content=\"").append(type).append("\">\n");
        tags.append("<meta property=\"og:title\" content=\"").append(html(title)).append("\">\n");
        tags.append("<meta property=\"og:description\" content=\"").append(html(description)).append("\">\n");
        tags.append("<meta property=\"og:url\" content=\"").append(html(canonicalUrl)).append("\">\n");
        tags.append("<meta property=\"og:image\" content=\"").append(html(image)).append("\">\n");
        tags.append("<meta name=\"twitter:card\" content=\"summary\">\n");
        tags.append("<meta name=\"twitter:title\" content=\"").append(html(title)).append("\">\n");
        tags.append("<meta name=\"twitter:description\" content=\"").append(html(description)).append("\">\n");
        tags.append("<meta name=\"twitter:image\" content=\"").append(html(image)).append("\">");
        return tags.toString();
    }

    /** schema.org ProfilePage, so a search result can show the person rather than a page. */
    private String jsonLd(PublicUserProfileResponse profile, String name, String canonicalUrl, String image) {
        Map<String, Object> person = new LinkedHashMap<>();
        person.put("@type", "Person");
        person.put("name", name);
        person.put("alternateName", "@" + profile.getUsername());
        person.put("identifier", profile.getUsername());
        person.put("image", image);
        if (profile.getBio() != null && !profile.getBio().isBlank()) {
            person.put("description", profile.getBio().trim());
        }
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("@context", "https://schema.org");
        page.put("@type", "ProfilePage");
        page.put("url", canonicalUrl);
        page.put("mainEntity", person);
        try {
            // Inside <script>: "</script>" in a bio must not end the element.
            String json = objectMapper.writeValueAsString(page)
                    .replace("<", "\\u003c")
                    .replace(">", "\\u003e")
                    .replace("&", "\\u0026");
            return "<script type=\"application/ld+json\">" + json + "</script>";
        } catch (JsonProcessingException e) {
            log.warn("Could not write the profile's structured data: {}", e.getOriginalMessage());
            return "";
        }
    }

    /**
     * The profile header, rendered here rather than by the script: it is what a search engine
     * indexes and what a reader sees before the posts load.
     */
    private static String header(PublicUserProfileResponse profile, String name, String image, Copy copy) {
        StringBuilder header = new StringBuilder();
        header.append("<img class=\"avatar\" src=\"").append(html(image)).append("\" alt=\"")
                .append(html(name)).append("\" width=\"96\" height=\"96\">\n");
        header.append("<h1 class=\"name\">").append(html(name)).append("</h1>\n");
        header.append("<p class=\"handle\">@").append(html(profile.getUsername())).append("</p>\n");
        if (profile.getBio() != null && !profile.getBio().isBlank()) {
            header.append("<p class=\"bio\">").append(html(profile.getBio().trim())).append("</p>\n");
        }
        header.append("<ul class=\"stats\">")
                .append(stat(profile.getCheckinCount(), copy.checkins()))
                .append(stat(profile.getTripCount(), copy.trips()))
                .append(stat(profile.getFollowersCount(), copy.followers()))
                .append("</ul>");
        return header.toString();
    }

    private static String stat(long value, String label) {
        return "<li><strong>" + value + "</strong><span>" + html(label) + "</span></li>";
    }

    private static String tripSummary(Trip trip) {
        StringBuilder summary = new StringBuilder();
        if (trip.getDestination() != null && !trip.getDestination().isBlank()) {
            summary.append(trip.getDestination().trim());
        }
        if (trip.getStartDate() != null && trip.getEndDate() != null && !trip.getEndDate().isBefore(trip.getStartDate())) {
            long days = ChronoUnit.DAYS.between(trip.getStartDate(), trip.getEndDate()) + 1;
            if (!summary.isEmpty()) {
                summary.append(" · ");
            }
            summary.append(days).append("-day itinerary");
        }
        if (summary.isEmpty()) {
            summary.append("A trip itinerary shared on ").append(SITE_NAME);
        }
        return summary.toString();
    }

    private static String displayName(PublicUserProfileResponse profile) {
        String fullName = profile.getFullName();
        return fullName == null || fullName.isBlank() ? profile.getUsername() : fullName.trim();
    }

    private static String truncate(String text) {
        String flat = text.replaceAll("\\s+", " ").trim();
        if (flat.length() <= DESCRIPTION_MAX_LENGTH) {
            return flat;
        }
        return flat.substring(0, DESCRIPTION_MAX_LENGTH - 1).trim() + "…";
    }

    private static String html(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value, StandardCharsets.UTF_8.name());
    }

    /**
     * Replaces each {{KEY}} of the template in one pass, so a bio that happens to contain
     * "{{HEADER}}" is printed as text and never expanded. Values arrive escaped for where
     * they land; an unknown key is left as it is.
     */
    static String fill(String template, Map<String, String> values) {
        Matcher placeholder = PLACEHOLDER.matcher(template);
        StringBuilder page = new StringBuilder(template.length() + 2048);
        while (placeholder.find()) {
            String value = values.getOrDefault(placeholder.group(1), placeholder.group());
            placeholder.appendReplacement(page, Matcher.quoteReplacement(value));
        }
        placeholder.appendTail(page);
        return page.toString();
    }

    private String profileTemplate() {
        String template = profileTemplate;
        if (template == null) {
            template = read(PROFILE_TEMPLATE);
            profileTemplate = template;
        }
        return template;
    }

    private String tripTemplate() {
        String template = tripTemplate;
        if (template == null) {
            template = read(TRIP_TEMPLATE);
            tripTemplate = template;
        }
        return template;
    }

    private String inviteTemplate() {
        String template = inviteTemplate;
        if (template == null) {
            template = read(INVITE_TEMPLATE);
            inviteTemplate = template;
        }
        return template;
    }

    private static String read(String path) {
        try {
            return StreamUtils.copyToString(new ClassPathResource(path).getInputStream(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing public page template " + path, e);
        }
    }

    /** The few words the server writes itself; the page's script carries the rest. */
    private record Copy(String locale) {
        static final Copy VI = new Copy("vi");
        static final Copy EN = new Copy("en");

        boolean vi() {
            return "vi".equals(locale);
        }

        String profileTitle(String name, String username) {
            return name + " (@" + username + ") · " + SITE_NAME;
        }

        String profileDescription(String name, long checkins, int trips) {
            return vi()
                    ? name + " trên " + SITE_NAME + ": " + checkins + " check-in, " + trips + " lịch trình đã chia sẻ."
                    : name + " on " + SITE_NAME + ": " + checkins + " check-ins, " + trips + " shared trips.";
        }

        String notFoundTitle() {
            return vi() ? "Không tìm thấy người dùng · " + SITE_NAME : "User not found · " + SITE_NAME;
        }

        String notFoundDescription() {
            return vi()
                    ? "Tài khoản này không tồn tại hoặc đã bị xoá."
                    : "This account does not exist or has been deleted.";
        }

        String inviteTitle(String owner, String tripName) {
            if (owner == null || owner.isBlank()) {
                return (vi() ? "Lời mời tham gia: " : "Join the trip: ") + tripName;
            }
            return vi() ? owner + " mời bạn tham gia: " + tripName : owner + " invites you to join: " + tripName;
        }

        String inviteFrom(String owner) {
            if (owner == null || owner.isBlank()) {
                return vi() ? "Bạn được mời tham gia chuyến đi" : "You are invited to a trip";
            }
            return vi() ? owner + " mời bạn tham gia chuyến đi" : owner + " invites you to a trip";
        }

        String inviteCounts(int stops, int members) {
            return vi()
                    ? stops + " điểm dừng · " + members + " người tham gia"
                    : stops + (stops == 1 ? " stop · " : " stops · ") + members + (members == 1 ? " traveller" : " travellers");
        }

        String inviteHint() {
            return vi()
                    ? "Mở trong ứng dụng OnDetour để xem lịch trình và cùng lên kế hoạch."
                    : "Open it in the OnDetour app to see the itinerary and plan together.";
        }

        String openInApp() {
            return vi() ? "Tham gia trong ứng dụng" : "Join in the app";
        }

        String installHint() {
            return vi()
                    ? "Chưa có ứng dụng? Cài xong, bấm lại đường link này để vào chuyến đi."
                    : "No app yet? Install it, then tap this link again to join the trip.";
        }

        String inviteGoneTitle() {
            return vi() ? "Link mời không còn hiệu lực" : "This invite link no longer works";
        }

        String inviteGoneDescription() {
            return vi()
                    ? "Chủ chuyến đi đã đổi link hoặc chuyến đi không còn. Hãy xin link mới."
                    : "The trip's owner changed the link or the trip is gone. Ask for a new one.";
        }

        String days(long days) {
            return vi() ? days + " ngày" : days + (days == 1 ? " day" : " days");
        }

        String date(LocalDate date) {
            return date.format(vi()
                    ? DateTimeFormatter.ofPattern("dd/MM/yyyy")
                    : DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
        }

        String checkins() {
            return vi() ? "Check-in" : "Check-ins";
        }

        String trips() {
            return vi() ? "Lịch trình" : "Trips";
        }

        String followers() {
            return vi() ? "Người theo dõi" : "Followers";
        }
    }
}
