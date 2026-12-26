package com.ds.goroute.service.assistant;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.dto.response.UserReviewResponse;
import com.ds.goroute.dto.response.PlaceResponse;
import com.ds.goroute.dto.response.PublicTripResponse;
import com.ds.goroute.dto.response.UserCheckinResponse;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.AssistantTurn;
import com.ds.goroute.entity.LocationImage;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceTranslation;
import com.ds.goroute.entity.PlaceTrendingRow;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.localevent.service.LocalEventPublicService;
import com.ds.goroute.meetup.service.MeetupService;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.LocationImageRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.CityWeatherService;
import com.ds.goroute.service.ExpenseService;
import com.ds.goroute.service.FoodService;
import com.ds.goroute.service.PlaceService;
import com.ds.goroute.service.ReviewService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.TripService;
import com.ds.goroute.service.UserCheckinService;
import com.ds.goroute.service.placelookup.PlaceLookupProviderType;
import com.ds.goroute.type.PlaceGroup;
import com.ds.goroute.type.PlaceSearchSort;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.ds.goroute.type.TranslationLocale;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AssistantToolServiceTest {

    private static final UUID TURN = UUID.randomUUID();
    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID ASKER = UUID.randomUUID();

    @Mock private AssistantTurnService turns;
    @Mock private TripRepository trips;
    @Mock private ActivityRepository activities;
    @Mock private PlaceRepository places;
    @Mock private PlaceService placeService;
    @Mock private LocationImageRepository areas;
    @Mock private CityWeatherService weatherService;
    @Mock private LocalEventPublicService eventService;
    @Mock private MeetupService meetupService;
    @Mock private FoodService foodService;
    @Mock private ExpenseService expenseService;
    @Mock private TripAccessGuard tripAccessGuard;
    @Mock private TripService tripService;
    @Mock private UserCheckinService checkinService;
    @Mock private ReviewService reviewService;
    @Mock private AssistantTripSnapshots tripSnapshots;
    @Mock private AssistantMapSearch mapSearch;

    private AssistantToolService service;
    private AssistantAskerLocations askerLocations;

    @BeforeEach
    void setUp() {
        askerLocations = new AssistantAskerLocations();
        service = new AssistantToolService(turns, trips, activities, places, placeService, areas, weatherService,
                eventService, meetupService, foodService, expenseService, tripAccessGuard, tripService,
                checkinService, reviewService, tripSnapshots, mapSearch, askerLocations, new ObjectMapper());
        when(turns.requireRunning(TURN)).thenReturn(AssistantTurn.builder().id(TURN).tripId(TRIP).userId(ASKER).build());
        when(trips.findById(TRIP)).thenReturn(Optional.of(Trip.builder().id(TRIP).name("Đà Lạt")
                .destination("Đà Lạt").destinationLat(new BigDecimal("11.94")).destinationLng(new BigDecimal("108.44"))
                .build()));
        when(tripSnapshots.destinationsOf(any())).thenReturn(List.of());
    }

    private static Place place(UUID id, String name, int trips, int checkins) {
        return Place.builder().id(id).title(name).placeGroup(PlaceGroup.ATTRACTIONS)
                .visibilityStatus(PlaceVisibilityStatus.ACTIVE)
                .latitude(new BigDecimal("11.94")).longitude(new BigDecimal("108.44"))
                .tripUseCount(trips).checkinCount(checkins).build();
    }

    @Test
    void popularRanksByAppUsageAndShowsTheCounts() {
        UUID lake = UUID.randomUUID();
        when(placeService.searchPlaces(isNull(), any(), any(), any(), isNull(), any(), any(), isNull(),
                eq(PlaceSearchSort.POPULARITY), isNull(), isNull(), isNull(), eq(false), isNull(), eq(0), anyInt()))
                .thenReturn(List.of(PlaceResponse.builder().id(lake).build()));
        when(places.findByIds(anyList())).thenReturn(List.of(place(lake, "Hồ Xuân Hương", 120, 45)));
        when(places.findTravellerUse(any(), anyInt())).thenReturn(List.of(new PlaceTrendingRow(lake, 31, 12, false)));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("kind", "sight", "sort", "popular"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("travellers", Map.of("planned", 31, "checkedIn", 12))
                .doesNotContainKeys("trips", "checkins"));
        verify(places, never()).findActiveForAiInArea(any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    void placeRowsAreNamedInTheAskersLanguageNotByTheEnglishTitle() {
        UUID hill = UUID.randomUUID();
        when(turns.requireRunning(TURN)).thenReturn(AssistantTurn.builder().id(TURN).tripId(TRIP).userId(ASKER)
                .locale("vi").build());
        when(placeService.searchPlaces(isNull(), any(), any(), any(), isNull(), any(), any(), isNull(),
                eq(PlaceSearchSort.POPULARITY), isNull(), isNull(), isNull(), eq(false), isNull(), eq(0), anyInt()))
                .thenReturn(List.of(PlaceResponse.builder().id(hill).build()));
        when(places.findByIds(anyList())).thenReturn(List.of(place(hill, "Ngo Quyen Hill", 3, 1)));
        when(places.findTranslationsByPlaceIds(any())).thenReturn(Map.of(hill, List.of(
                PlaceTranslation.builder().placeId(hill).locale(TranslationLocale.EN).name("Ngo Quyen Hill").build(),
                PlaceTranslation.builder().placeId(hill).locale(TranslationLocale.VI).name("Đồi Ngô Quyền").build())));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("kind", "sight", "sort", "popular"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).singleElement().satisfies(row -> assertThat(row).containsEntry("name", "Đồi Ngô Quyền"));
    }

    @Test
    void aNameTheCatalogueLacksIsLookedUpOnTheMapAndTheSearchIsNotWidened() {
        AssistantMapPlace venue = new AssistantMapPlace("GOONG", "g-1", "Bún Chả Cá 109", "109 Nguyễn Chí Thanh",
                new BigDecimal("11.945000"), new BigDecimal("108.442000"));
        when(mapSearch.search(eq(ASKER), eq("bún chả cá 109"), any(), any(), anyDouble(), anyDouble(), anyCollection(), any()))
                .thenReturn(new AssistantMapSearch.Result(PlaceLookupProviderType.GOONG, List.of(venue)));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("query", "bún chả cá 109"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("id", "map:GOONG:g-1").containsEntry("source", "map")
                .containsEntry("name", "Bún Chả Cá 109").containsEntry("address", "109 Nguyễn Chí Thanh")
                .containsEntry("lat", new BigDecimal("11.945000")).containsKey("distanceKm"));
        assertThat(out).containsEntry("map", Map.of("provider", "GOONG", "found", 1)).doesNotContainKey("relaxed");
        // One catalogue search by name; the 30 km retry is for names the map could not find either.
        verify(placeService, times(1)).searchPlaces(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), anyBoolean(), any(), anyInt(), anyInt());
    }

    @Test
    void threeCataloguePlacesByTheNameNeedNoMap() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        when(placeService.searchPlaces(eq("bún chả cá"), any(), any(), any(), isNull(), any(), any(), isNull(),
                eq(PlaceSearchSort.RELEVANCE), isNull(), isNull(), isNull(), eq(false), isNull(), eq(0), anyInt()))
                .thenReturn(List.of(PlaceResponse.builder().id(first).build(), PlaceResponse.builder().id(second).build(),
                        PlaceResponse.builder().id(third).build()));
        when(places.findByIds(anyList())).thenReturn(List.of(place(first, "Bún chả cá A", 1, 0),
                place(second, "Bún chả cá B", 1, 0), place(third, "Bún chả cá C", 1, 0)));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("query", "bún chả cá"));

        assertThat(out).doesNotContainKey("map");
        verify(mapSearch, never()).search(any(), any(), any(), any(), anyDouble(), anyDouble(), anyCollection(), any());
    }

    @Test
    void theTripsStopsAreRankedByHowManyTravellersUseThem() {
        UUID quiet = UUID.randomUUID();
        UUID famous = UUID.randomUUID();
        when(activities.findByTripId(TRIP)).thenReturn(List.of(
                Activity.builder().tripId(TRIP).dayNumber(1).placeRefId(quiet).build(),
                Activity.builder().tripId(TRIP).dayNumber(2).placeRefId(famous).build(),
                Activity.builder().tripId(TRIP).dayNumber(3).placeRefId(famous).build(),
                Activity.builder().tripId(TRIP).dayNumber(3).build()));
        when(places.findByIds(anyList())).thenReturn(List.of(place(quiet, "Quán nhỏ", 1, 0), place(famous, "Chợ Đà Lạt", 80, 30)));

        Map<String, Object> out = service.execute(TURN, "rank_trip_places", Map.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("Chợ Đà Lạt", "Quán nhỏ");
        assertThat(rows.get(0)).containsEntry("days", List.of(2, 3));
    }

    @Test
    void theTripsCheckinsAreGroupedByPlaceMostFirst() {
        UUID market = UUID.randomUUID();
        when(checkinService.byTrip(ASKER, TRIP)).thenReturn(List.of(
                checkin(null, "Đồi chè", "An", 1),
                checkin(market, "Chợ đêm", "An", 2),
                checkin(market, "Chợ đêm", "Bình", 3)));

        Map<String, Object> out = service.execute(TURN, "get_trip_checkins", Map.of());

        assertThat(out).containsEntry("total", 3);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> byPlace = (List<Map<String, Object>>) out.get("byPlace");
        assertThat(byPlace.get(0)).containsEntry("name", "Chợ đêm").containsEntry("checkins", 2)
                .containsEntry("people", List.of("An", "Bình"));
        assertThat(byPlace.get(1)).containsEntry("name", "Đồi chè").containsEntry("checkins", 1);
    }

    @Test
    void publicTripsLeaveOutThisTripAndTheAskersOwn() {
        UUID other = UUID.randomUUID();
        when(tripService.searchPublicTrips(any(), any(), any(), isNull(), isNull(), eq(false), isNull(), eq(false),
                eq(true), isNull(), eq(0), anyInt(), eq(ASKER), eq(ASKER))).thenReturn(List.of(
                PublicTripResponse.builder().id(TRIP).name("Chuyến này").build(),
                PublicTripResponse.builder().id(UUID.randomUUID()).name("Của mình").isOwnTrip(true).build(),
                PublicTripResponse.builder().id(other).name("Đà Lạt 3 ngày").ownerName("Chi")
                        .startDate(LocalDate.of(2026, 9, 1)).endDate(LocalDate.of(2026, 9, 3)).totalActivities(12).build()));

        Map<String, Object> out = service.execute(TURN, "search_public_trips", Map.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("trips");
        assertThat(rows).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("id", other).containsEntry("kind", "trip").containsEntry("days", 3L)
                .containsEntry("stops", 12));
        verify(tripService, never()).getPublicTripsWithPlace(any(), anyInt(), anyInt(), any());
    }

    @Test
    void everyDestinationComesWithTheGuidesOwnWordsInPriorityOrder() {
        String guide = "[{\"type\":\"SEASON\",\"content\":{\"title\":\"Nên đi mùa nào\","
                + "\"content\":\"Đẹp nhất mùa hoa tam giác mạch (tháng 10-11), tránh mưa lũ tháng 7-8\"}},"
                + "{\"type\":\"VIBE\",\"content\":{\"title\":\"Vibe\",\"content\":\"Hùng vĩ\"}},"
                + "{\"type\":\"NOTES\",\"content\":{\"title\":\"Lưu ý\",\"content\":null}}]";
        LocationImage haGiang = area("Hà Giang", 5, guide);
        LocationImage daNang = area("Đà Nẵng", 10, null);
        LocationImage tokyo = area("Tokyo", 1, null);
        when(areas.findAll()).thenReturn(List.of(haGiang, tokyo, daNang));

        Map<String, Object> out = service.execute(TURN, "explore_destinations", Map.of());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("destinations");
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("Đà Nẵng", "Hà Giang", "Tokyo");
        assertThat(rows.get(1)).containsEntry("kind", "destination").containsEntry("vibe", "Hùng vĩ")
                .containsEntry("season", "Đẹp nhất mùa hoa tam giác mạch (tháng 10-11), tránh mưa lũ tháng 7-8");

        when(areas.findById(haGiang.getId())).thenReturn(Optional.of(haGiang));
        Map<String, Object> full = service.execute(TURN, "get_destination_guide",
                Map.of("destination_id", haGiang.getId().toString()));
        assertThat(full).containsKeys("season", "vibe").doesNotContainKey("notes");
    }

    private static LocationImage area(String name, int priority, String guide) {
        return LocationImage.builder().id(UUID.randomUUID()).fullAddress(name).priority(priority)
                .description(guide).build();
    }

    private static UserCheckinResponse checkin(UUID placeId, String name, String by, int day) {
        return UserCheckinResponse.builder().id(UUID.randomUUID()).placeId(placeId).placeName(name)
                .userDisplayName(by).visitedAt(LocalDateTime.of(2026, 10, day, 10, 0)).build();
    }

    // ---------------------------------------------------------------- near_me

    private static final AssistantAskerLocation HERE =
            new AssistantAskerLocation(new BigDecimal("11.8000"), new BigDecimal("108.3000"));

    private static AssistantTurn runningTurn() {
        return AssistantTurn.builder().id(TURN).tripId(TRIP).userId(ASKER).build();
    }

    private Trip trip() {
        return trips.findById(TRIP).orElseThrow();
    }

    @Test
    void nearMeAnchorsOnTheAskersDeviceWithTheShortRadius() {
        askerLocations.remember(TURN, HERE);
        UUID areaId = UUID.randomUUID();
        LocationImage area = LocationImage.builder().id(areaId).fullAddress("Đức Trọng").build();
        when(areas.findAreaIdForPoint(HERE.lat(), HERE.lng())).thenReturn(Optional.of(areaId));
        when(areas.findById(areaId)).thenReturn(Optional.of(area));

        AssistantToolService.Anchor anchor = service.anchor(runningTurn(), trip(), Map.of("near_me", true));

        assertThat(anchor.lat()).isEqualByComparingTo("11.8");
        assertThat(anchor.lng()).isEqualByComparingTo("108.3");
        assertThat(anchor.nearActivity()).isTrue();
        assertThat(anchor.area()).isSameAs(area);
        assertThat(anchor.label()).isEqualTo("your location (Đức Trọng)");
        assertThat(anchor.date()).isNull();
    }

    @Test
    void nearMeOutsideEveryTouristAreaHasNoAreaFilter() {
        askerLocations.remember(TURN, HERE);
        when(areas.findAreaIdForPoint(any(), any())).thenReturn(Optional.empty());

        AssistantToolService.Anchor anchor = service.anchor(runningTurn(), null, Map.of("near_me", "true"));

        assertThat(anchor.area()).isNull();
        assertThat(anchor.label()).isEqualTo("your location");
    }

    @Test
    void nearMeWinsOverCityAndActivity() {
        askerLocations.remember(TURN, HERE);
        when(areas.findAreaIdForPoint(any(), any())).thenReturn(Optional.empty());

        AssistantToolService.Anchor anchor = service.anchor(runningTurn(), trip(),
                Map.of("near_me", true, "city", "Đà Lạt", "activity_id", UUID.randomUUID().toString()));

        assertThat(anchor.lat()).isEqualByComparingTo("11.8");
        verify(areas, never()).findBestMatch(any());
        verify(activities, never()).findById(any());
    }

    @Test
    void nearMeWithoutAPositionIsAnErrorTheModelCanActOnNotTheCity() {
        Map<String, Object> out = service.execute(TURN, "search_places",
                Map.of("near_me", true, "city", "Đà Lạt", "kind", "food"));

        assertThat(out).containsOnlyKeys("error");
        assertThat((String) out.get("error")).startsWith("Device location unknown").contains("city or activity_id");
        verify(places, never()).findActiveForAiInArea(any(), any(), any(), any(), any(), anyInt());
        verify(areas, never()).findBestMatch(any());
    }

    @Test
    void aPositionKeptForAnotherTurnIsNotUsed() {
        askerLocations.remember(UUID.randomUUID(), HERE);

        assertThat(service.execute(TURN, "get_weather", Map.of("near_me", true))).containsOnlyKeys("error");
    }

    @Test
    void withoutNearMeAKnownPositionChangesNothing() {
        askerLocations.remember(TURN, HERE);

        AssistantToolService.Anchor unset = service.anchor(runningTurn(), trip(), Map.of());
        AssistantToolService.Anchor off = service.anchor(runningTurn(), trip(), Map.of("near_me", false));

        assertThat(unset.lat()).isEqualByComparingTo("11.94");
        assertThat(unset.label()).isEqualTo("Đà Lạt");
        assertThat(unset.nearActivity()).isFalse();
        assertThat(off.lat()).isEqualByComparingTo("11.94");
    }

    @Test
    void anchorOrderWithoutNearMeIsActivityThenCityThenDayThenTrip() {
        UUID activityId = UUID.randomUUID();
        when(activities.findById(activityId)).thenReturn(Optional.of(Activity.builder().id(activityId).tripId(TRIP)
                .name("Chợ Đêm").lat(new BigDecimal("11.95")).lng(new BigDecimal("108.45")).build()));
        UUID cityId = UUID.randomUUID();
        LocationImage hoiAn = LocationImage.builder().id(cityId).fullAddress("Hội An")
                .latitude(new BigDecimal("15.88")).longitude(new BigDecimal("108.33")).build();
        when(areas.findBestMatch("hoi an")).thenReturn(Optional.of(hoiAn));
        when(areas.findById(cityId)).thenReturn(Optional.of(hoiAn));
        when(activities.findByTripIdAndDayNumber(TRIP, 2)).thenReturn(List.of(Activity.builder().tripId(TRIP)
                .lat(new BigDecimal("11.90")).lng(new BigDecimal("108.40")).build()));

        AssistantToolService.Anchor byActivity = service.anchor(runningTurn(), trip(),
                Map.of("activity_id", activityId.toString(), "city", "Hội An", "day", 2));
        AssistantToolService.Anchor byCity = service.anchor(runningTurn(), trip(), Map.of("city", "Hội An", "day", 2));
        AssistantToolService.Anchor byDay = service.anchor(runningTurn(), trip(), Map.of("day", 2));
        AssistantToolService.Anchor byTrip = service.anchor(runningTurn(), trip(), Map.of());

        assertThat(byActivity.label()).isEqualTo("Chợ Đêm");
        assertThat(byActivity.nearActivity()).isTrue();
        assertThat(byCity.label()).isEqualTo("Hội An");
        assertThat(byDay.label()).isEqualTo("day 2");
        assertThat(byTrip.label()).isEqualTo("Đà Lạt");
    }

    @Test
    void aNearMeSearchLooksThreeKilometresAroundTheAskerAndNamesNoCoordinates() {
        askerLocations.remember(TURN, HERE);
        when(areas.findAreaIdForPoint(any(), any())).thenReturn(Optional.empty());
        UUID diner = UUID.randomUUID();
        Place near = place(diner, "Cơm Nhà", 3, 1);
        near.setLatitude(new BigDecimal("11.8010"));
        near.setLongitude(new BigDecimal("108.3010"));
        when(places.findActiveForAiInArea(eq(HERE.lat()), eq(HERE.lng()), eq(BigDecimal.valueOf(3.0)), isNull(), any(),
                anyInt())).thenReturn(List.of(near));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("near_me", true, "kind", "food"));

        assertThat(out).containsEntry("near", "your location").containsEntry("radiusKm", 3.0);
        assertThat(out.toString()).doesNotContain("11.8").doesNotContain("108.3");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).singleElement().satisfies(row -> assertThat(row).containsEntry("name", "Cơm Nhà"));
    }

    @Test
    void aMapRowCarriesItsScoreCategoryAndHowFarTheScoreCanBeTrusted() {
        AssistantMapPlace venue = new AssistantMapPlace("GOOGLE", "ChIJ1", "Bún Chả Cá 109", "109 Nguyễn Chí Thanh",
                new BigDecimal("11.945000"), new BigDecimal("108.442000"), new BigDecimal("5.0"), 102, "Noodle shop");
        when(mapSearch.search(eq(ASKER), eq("bún chả cá 109"), any(), any(), anyDouble(), anyDouble(), anyCollection(), any()))
                .thenReturn(new AssistantMapSearch.Result(PlaceLookupProviderType.GOOGLE, List.of(venue)));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("query", "bún chả cá 109"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("rating", new BigDecimal("5.0")).containsEntry("reviews", 102)
                .containsEntry("category", "Noodle shop").containsEntry("conf", "low")
                .containsEntry("why", List.of("nearly_all_5_star", "high_score_small_sample")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDishManyPlacesCarryIsAnsweredWithTheBestKnownOnes() {
        Place small = rated("Phở Treo", "4.6", 117);
        Place smaller = rated("Phở Mão", "4.4", 120);
        Place known = rated("Phở Thìn Bờ Hồ", "4.2", 3537);
        Place other = rated("Ngọc Sơn", "4.4", 13131);
        Map<UUID, Place> all = Stream.of(small, smaller, known, other).collect(Collectors.toMap(Place::getId, p -> p));
        when(places.findByIds(anyList())).thenAnswer(call -> ((List<UUID>) call.getArgument(0)).stream().map(all::get).toList());
        whenSearched("phở", PlaceSearchSort.RELEVANCE, small, smaller);
        whenSearched("phở", PlaceSearchSort.POPULARITY, other, known);
        whenSearched("phở", PlaceSearchSort.RATING, small);

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("query", "phở", "limit", 2));

        assertThat((List<Map<String, Object>>) out.get("places")).extracting(row -> row.get("name"))
                .containsExactly("Phở Thìn Bờ Hồ", "Phở Treo");
    }

    @Test
    void thirtyPerfectVotesDoNotBeatAKnownPlaceAndTravellersCount() {
        Place perfect = rated("Quán Mới", "5.0", 30);
        Place known = rated("Quán Quen", "4.4", 2500);
        PlaceTrendingRow twenty = new PlaceTrendingRow(perfect.getId(), 12, 8, false);

        assertThat(AssistantToolService.standing(known, null)).isGreaterThan(AssistantToolService.standing(perfect, twenty));
        assertThat(AssistantToolService.standing(perfect, twenty) - AssistantToolService.standing(perfect, null))
                .isCloseTo(0.1, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    @SuppressWarnings("unchecked")
    void travellerFavouritesKeepTheMostUsedOrderAndMatchADishOnTheMenu() {
        Place noodle = rated("Bà Tuyết", "4.3", 900);
        noodle.setMenu("[\"Bún chả\", \"Nem cua bể\"]");
        Place byName = rated("Bún Chả Hương Liên", "4.1", 9000);
        Place other = rated("Phở Thìn", "4.2", 3000);
        when(places.findTrendingByTravellers(any(), any(), any(), any(), eq(365), anyInt())).thenReturn(List.of(
                new PlaceTrendingRow(other.getId(), 40, 9, false), new PlaceTrendingRow(byName.getId(), 20, 5, false),
                new PlaceTrendingRow(noodle.getId(), 3, 0, false)));
        when(places.findByIds(anyList())).thenReturn(List.of(noodle, byName, other));

        Map<String, Object> out = service.execute(TURN, "get_traveller_favourites", Map.of("query", "bún chả"));

        assertThat((List<Map<String, Object>>) out.get("places")).extracting(row -> row.get("name"))
                .startsWith("Bún Chả Hương Liên").doesNotContain("Phở Thìn");
        assertThat(((List<Map<String, Object>>) out.get("places")).get(0))
                .containsEntry("travellers", Map.of("planned", 20, "checkedIn", 5));
    }

    private void whenSearched(String words, PlaceSearchSort sort, Place... found) {
        when(placeService.searchPlaces(eq(words), any(), any(), any(), isNull(), any(), any(), isNull(), eq(sort),
                isNull(), isNull(), isNull(), eq(false), isNull(), eq(0), anyInt()))
                .thenReturn(Stream.of(found).map(place -> PlaceResponse.builder().id(place.getId()).build()).toList());
    }

    private static Place rated(String name, String rating, int reviews) {
        Place place = place(UUID.randomUUID(), name, 0, 0);
        place.setReviewRating(new BigDecimal(rating));
        place.setReviewCount(reviews);
        return place;
    }

    @Test
    void readsTheDistrictOfAnAddress() {
        assertThat(AssistantToolService.areaOf("2 P. Nhà Chung, Hoàn Kiếm, Hà Nội 111000, Vietnam")).isEqualTo("Hoàn Kiếm");
        assertThat(AssistantToolService.areaOf("Hà Nội, Vietnam")).isNull();
        assertThat(AssistantToolService.areaOf(null)).isNull();
    }

    @Test
    void aNameWithNoWholeMatchInTheCatalogueIsAnsweredFromTheMapAlone() {
        UUID other = UUID.randomUUID();
        when(placeService.searchPlaces(eq("đại nội"), any(), any(), any(), isNull(), any(), any(), isNull(),
                eq(PlaceSearchSort.RELEVANCE), isNull(), isNull(), isNull(), eq(false), isNull(), eq(0), anyInt()))
                .thenReturn(List.of(PlaceResponse.builder().id(other).build()));
        when(places.findByIds(anyList())).thenReturn(List.of(place(other, "Đại Lải Quán", 2, 0)));
        AssistantMapPlace citadel = new AssistantMapPlace("GOOGLE", "ChIJ2", "Đại Nội Huế", "Phú Hậu",
                new BigDecimal("11.946000"), new BigDecimal("108.441000"));
        when(mapSearch.search(eq(ASKER), eq("Đại Nội"), any(), any(), anyDouble(), anyDouble(), anyCollection(), any()))
                .thenReturn(new AssistantMapSearch.Result(PlaceLookupProviderType.GOOGLE, List.of(citadel)));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("query", "Đại Nội"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("Đại Nội Huế");
    }

    @Test
    void aStayAskedWithoutANameGoesToTheMapAndKeepsOnlyStays() {
        AssistantMapPlace hotel = new AssistantMapPlace("GOOGLE", "ChIJ3", "Dalat Palace", "2 Trần Phú",
                new BigDecimal("11.940000"), new BigDecimal("108.440000"), new BigDecimal("4.5"), 2100, "Hotel");
        AssistantMapPlace diner = new AssistantMapPlace("GOOGLE", "ChIJ4", "Ốc Bà Tư", "5 Hai Bà Trưng",
                new BigDecimal("11.941000"), new BigDecimal("108.441000"), new BigDecimal("4.4"), 900, "Seafood restaurant");
        when(mapSearch.search(eq(ASKER), eq("hotel"), any(), any(), anyDouble(), anyDouble(), anyCollection(), any()))
                .thenReturn(new AssistantMapSearch.Result(PlaceLookupProviderType.GOOGLE, List.of(hotel, diner)));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("kind", "stay"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("Dalat Palace");
        assertThat(rows.get(0)).doesNotContainKey("conf");
    }

    @Test
    void aKindAloneNeverAsksTheMap() {
        service.execute(TURN, "search_places", Map.of("query", "quán cà phê yên tĩnh"));

        verify(mapSearch, never()).search(any(), any(), any(), any(), anyDouble(), anyDouble(), anyCollection(), any());
    }

    @Test
    void sortByRatingPutsASteadyScoreAboveAPerfectOneFromFewReviews() {
        UUID fresh = UUID.randomUUID();
        UUID proven = UUID.randomUUID();
        when(placeService.searchPlaces(isNull(), any(), any(), any(), isNull(), any(), any(), isNull(),
                eq(PlaceSearchSort.RATING), isNull(), isNull(), isNull(), eq(false), isNull(), eq(0),
                eq(6 * 4 * AssistantToolService.RATING_FETCH_FACTOR)))
                .thenReturn(List.of(PlaceResponse.builder().id(fresh).build(), PlaceResponse.builder().id(proven).build()));
        Place perfect = place(fresh, "Quán Mới", 0, 0);
        perfect.setReviewRating(new BigDecimal("5.0"));
        perfect.setReviewCount(102);
        Place steady = place(proven, "Quán Lâu Năm", 40, 9);
        steady.setReviewRating(new BigDecimal("4.8"));
        steady.setReviewCount(3000);
        when(places.findByIds(anyList())).thenReturn(List.of(perfect, steady));

        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("kind", "sight", "sort", "rating"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("places");
        assertThat(rows).extracting(row -> row.get("name")).containsExactly("Quán Lâu Năm", "Quán Mới");
        assertThat(rows.get(1)).containsEntry("conf", "low")
                .containsEntry("why", List.of("nearly_all_5_star", "high_score_small_sample", "no_app_travellers_yet"));
        assertThat(rows.get(0)).doesNotContainKey("conf");
    }

    @Test
    void placeDetailsGiveTheStarSharesAndAppReviewsWithoutNames() {
        UUID id = UUID.randomUUID();
        Place diner = place(id, "Quán Ốc", 4, 1);
        diner.setReviewRating(new BigDecimal("4.0"));
        diner.setReviewCount(899);
        diner.setReviewsPerRating("{\"1\": 163, \"2\": 27, \"3\": 39, \"4\": 96, \"5\": 574}");
        when(places.findById(id)).thenReturn(Optional.of(diner));
        when(reviewService.getPlaceReviews(id, ASKER, 0, 20)).thenReturn(List.of(
                UserReviewResponse.builder().overallRating(2).text("Chờ lâu").userName("An")
                        .createdAt(LocalDateTime.of(2026, 12, 20, 9, 0)).build(),
                UserReviewResponse.builder().overallRating(5).text("Ốc tươi").build(),
                UserReviewResponse.builder().overallRating(4).build()));

        Map<String, Object> out = service.execute(TURN, "get_place_details", Map.of("place_id", id.toString()));

        assertThat(out).containsEntry("conf", "medium").containsEntry("why", List.of("many_low_star"))
                .containsEntry("stars", Map.of("five", 0.64, "low", 0.21));
        @SuppressWarnings("unchecked")
        Map<String, Object> reviews = (Map<String, Object>) out.get("appReviews");
        assertThat(reviews).containsEntry("count", 3);
        assertThat(reviews.get("latest")).isEqualTo(List.of(
                Map.of("rating", 2, "text", "Chờ lâu", "at", LocalDate.of(2026, 12, 20)),
                Map.of("rating", 5, "text", "Ốc tươi")));
    }

    @Test
    void aWeatherFailureIsRetriedOnceThenReportedAsUnavailable() {
        when(weatherService.getCurrentWeather(any(BigDecimal.class), any(BigDecimal.class)))
                .thenThrow(new BusinessException(ErrorConstant.INTERNAL_SERVER_ERROR, "weather down"));

        Map<String, Object> out = service.execute(TURN, "get_weather", Map.of());

        assertThat(out).containsEntry("unavailable", true).containsKey("note").doesNotContainKeys("now", "forecast", "error");
        verify(weatherService, times(2)).getCurrentWeather(any(BigDecimal.class), any(BigDecimal.class));
    }

    @Test
    void aCityTheCatalogueLacksIsAnchoredOnTheMapAndSaysSo() {
        LocationImage caoBang = LocationImage.builder().id(UUID.randomUUID()).fullAddress("Cao Bằng")
                .latitude(new BigDecimal("22.66")).longitude(new BigDecimal("106.26")).build();
        when(areas.findBestMatch("bang coc")).thenReturn(Optional.of(caoBang));
        when(areas.findById(caoBang.getId())).thenReturn(Optional.of(caoBang));
        when(areas.findAreaIdForPoint(any(), any())).thenReturn(Optional.empty());
        when(mapSearch.geocode("Băng Cốc")).thenReturn(new AssistantMapPlace("MAPBOX", "m-1", "Bangkok", "Thailand",
                new BigDecimal("13.7563"), new BigDecimal("100.5018")));

        AssistantToolService.Anchor anchor = service.anchor(runningTurn(), trip(), Map.of("city", "Băng Cốc"));
        Map<String, Object> out = service.execute(TURN, "search_places", Map.of("city", "Băng Cốc", "kind", "food"));

        assertThat(anchor.lat()).isEqualByComparingTo("13.7563");
        assertThat(anchor.label()).isEqualTo("Bangkok");
        assertThat(anchor.fromMap()).isTrue();
        assertThat(out).containsEntry("near", "Bangkok").containsEntry("nearSource", "map");
    }

    @Test
    void aCityNeitherTheCatalogueNorTheMapKnowsIsAnError() {
        when(areas.findBestMatch(any())).thenReturn(Optional.empty());

        assertThat(service.execute(TURN, "search_places", Map.of("city", "Xyzzy", "kind", "food")))
                .containsOnlyKeys("error");
    }
}
