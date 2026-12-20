package com.ds.goroute.service.placelookup;

import com.ds.goroute.dto.request.CreateManualPlaceImportJobRequest;
import com.ds.goroute.entity.Activity;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.Trip;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.service.PlaceImportJobService;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Gives the stops an AI plan or Pengoo saved without a catalogue place their real place, in the
 * background, after the save has committed.
 *
 * <p>Each such activity is looked up by name on Google Maps ({@link GoogleMapsPlaceSearch}), near
 * its own point when it has one (within {@link #NEAR_KM}), else near another stop of its day or
 * the trip's destination (within {@link #AREA_KM}). Only a hit that is the same venue by name
 * ({@link GoogleMapsPlaceSearch#sameVenue}) counts, so "Ăn trưa" or "Thời gian tự do" match
 * nothing. Then:
 * <ul>
 *   <li>the catalogue already has that Google place id and the place is active: the activity is
 *       linked to it;</li>
 *   <li>the catalogue does not have it: the activity gets Google's address and point where it had
 *       none, and a place with at least {@link #MIN_REVIEWS_TO_IMPORT} reviews is imported
 *       through the manual place import job, which links the activity when it finishes.</li>
 * </ul>
 *
 * <p>Nothing here can fail the caller: it runs on another thread and every step is caught.
 * Transport legs, local-event stops, stops with a custom place and stops already tried in the
 * last {@link #REMEMBER_HOURS} hours are left alone; one run handles at most {@link #MAX_PER_RUN}
 * activities, newest first.
 */
@Slf4j
@Service
public class ActivityPlaceLinker {

    static final int MAX_PER_RUN = 25;
    static final int REMEMBER_HOURS = 6;
    static final int HITS = 5;
    static final int NEAR_RADIUS_METERS = 2_000;
    static final double NEAR_KM = 1.0;
    static final int AREA_RADIUS_METERS = 50_000;
    static final double AREA_KM = 50;
    static final int MIN_REVIEWS_TO_IMPORT = 10;

    private final ActivityRepository activities;
    private final TripRepository trips;
    private final PlaceRepository places;
    private final GoogleMapsPlaceSearch googleMaps;
    private final ObjectProvider<PlaceImportJobService> importJobs;
    private final Executor executor;
    /** Activities already tried, so applying several cards to one trip does not ask Google again. */
    private final Cache<UUID, Boolean> tried = Caffeine.newBuilder()
            .maximumSize(50_000).expireAfterWrite(REMEMBER_HOURS, TimeUnit.HOURS).build();

    public ActivityPlaceLinker(ActivityRepository activities, TripRepository trips, PlaceRepository places,
                               GoogleMapsPlaceSearch googleMaps, ObjectProvider<PlaceImportJobService> importJobs,
                               @Qualifier("applicationTaskExecutor") Executor executor) {
        this.activities = activities;
        this.trips = trips;
        this.places = places;
        this.googleMaps = googleMaps;
        this.importJobs = importJobs;
        this.executor = executor;
    }

    /** Looks the trip's unlinked stops up once the surrounding transaction (if any) has committed. */
    public void linkTripLater(UUID tripId) {
        if (tripId == null) return;
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            submit(tripId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                submit(tripId);
            }
        });
    }

    private void submit(UUID tripId) {
        try {
            executor.execute(() -> {
                try {
                    linkTrip(tripId);
                } catch (RuntimeException e) {
                    log.warn("Activity place linking failed for trip {}: {}", tripId, e.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException e) {
            log.warn("Activity place linking not started for trip {}: {}", tripId, e.getClass().getSimpleName());
        }
    }

    void linkTrip(UUID tripId) {
        Trip trip = trips.findById(tripId).orElse(null);
        if (trip == null) return;
        List<Activity> all = activities.findByTripId(tripId);
        List<Activity> wanted = all.stream()
                .filter(ActivityPlaceLinker::wantsPlace)
                .sorted(Comparator.comparing(Activity::getCreatedAt, Comparator.nullsFirst(Comparator.reverseOrder())))
                .toList();
        int handled = 0;
        int linked = 0;
        for (Activity activity : wanted) {
            if (handled >= MAX_PER_RUN) break;
            if (tried.asMap().putIfAbsent(activity.getId(), Boolean.TRUE) != null) continue;
            handled++;
            try {
                if (link(activity, all, trip)) linked++;
            } catch (RuntimeException e) {
                log.warn("Activity place linking: activity {} skipped: {}", activity.getId(), e.getClass().getSimpleName());
            }
        }
        if (handled > 0) log.info("Activity place linking: trip {} looked up {} stops, placed {}", tripId, handled, linked);
    }

    private static boolean wantsPlace(Activity activity) {
        return activity.getPlaceRefId() == null && activity.getCustomPlaceId() == null
                && activity.getLocalEventId() == null && activity.getTransportMode() == null
                && !"transport".equalsIgnoreCase(activity.getCategory())
                && activity.getName() != null && !activity.getName().isBlank();
    }

    /** True when the activity was linked to a catalogue place or given a location. */
    private boolean link(Activity activity, List<Activity> all, Trip trip) {
        boolean located = activity.getLat() != null && activity.getLng() != null;
        BigDecimal lat = located ? activity.getLat() : null;
        BigDecimal lng = located ? activity.getLng() : null;
        if (!located) {
            Activity neighbour = all.stream()
                    .filter(other -> Objects.equals(other.getDayNumber(), activity.getDayNumber())
                            && other.getLat() != null && other.getLng() != null && other.getTransportMode() == null)
                    .findFirst().orElse(null);
            lat = neighbour != null ? neighbour.getLat() : trip.getDestinationLat();
            lng = neighbour != null ? neighbour.getLng() : trip.getDestinationLng();
        }
        if (lat == null || lng == null) return false;
        double maxKm = located ? NEAR_KM : AREA_KM;
        GoogleMapsPlace hit = null;
        for (GoogleMapsPlace candidate : googleMaps.search(activity.getName(), lat, lng,
                located ? NEAR_RADIUS_METERS : AREA_RADIUS_METERS, HITS)) {
            if (GoogleMapsPlaceSearch.sameVenue(activity.getName(), candidate.name())
                    && GoogleMapsPlaceSearch.distanceKm(lat, lng, candidate.latitude(), candidate.longitude()) <= maxKm) {
                hit = candidate;
                break;
            }
        }
        if (hit == null) return false;
        Place place = places.findByPlaceId(hit.placeId());
        if (place != null) {
            if (place.getVisibilityStatus() != null && place.getVisibilityStatus() != PlaceVisibilityStatus.ACTIVE) {
                return false;
            }
            String address = place.getAddress() == null || place.getAddress().isBlank() ? hit.address() : place.getAddress();
            activities.fillMissingLocation(activity.getId(), cut(address), null, null);
            return activities.assignPlace(activity.getId(), place.getId(), place.getLatitude(), place.getLongitude()) > 0;
        }
        boolean filled = activities.fillMissingLocation(activity.getId(), cut(hit.address()), hit.latitude(), hit.longitude()) > 0;
        if (hit.googleMapsUrl() != null && hit.reviewCount() != null && hit.reviewCount() >= MIN_REVIEWS_TO_IMPORT) {
            PlaceImportJobService jobs = importJobs.getIfAvailable();
            if (jobs != null) {
                jobs.adminRunManualPlaceImport(CreateManualPlaceImportJobRequest.builder()
                        .activityId(activity.getId()).googleMapsUrl(hit.googleMapsUrl()).build());
            }
        }
        return filled;
    }

    /** activities.address is VARCHAR(500). */
    private static String cut(String address) {
        if (address == null || address.isBlank()) return null;
        String value = address.trim();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
