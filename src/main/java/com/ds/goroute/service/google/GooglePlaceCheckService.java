package com.ds.goroute.service.google;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.ApplyGooglePlaceChecksRequest;
import com.ds.goroute.dto.request.StartGooglePlaceScanRequest;
import com.ds.goroute.dto.response.GooglePlaceApplyResponse;
import com.ds.goroute.dto.response.GooglePlaceCheckResponse;
import com.ds.goroute.dto.response.GooglePlaceCheckResponse.Change;
import com.ds.goroute.dto.response.GooglePlaceScanResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.entity.GooglePlaceCheck;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.PlaceTranslation;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.GooglePlaceCheckMapper;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.PlaceService;
import com.ds.goroute.service.PlaceTranslationService;
import com.ds.goroute.service.place.PlaceEditApplier;
import com.ds.goroute.service.place.PlaceEditPlaceState;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse.GooglePlace;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.GooglePlaceCheckStatus;
import com.ds.goroute.type.PlaceEditField;
import com.ds.goroute.type.TranslationLocale;
import com.ds.goroute.type.TranslationSource;
import com.ds.goroute.utils.JsonUtils;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Compares catalogue places with what Google Maps shows now and writes the fields an operator
 * accepts (console page "Đồng bộ Google Maps"). Comparing never changes a place.
 *
 * <p>The background scan runs on one thread, one at a time, with progress in memory (the backend is
 * a single instance); a restart stops it and starting again goes on with the places compared
 * longest ago.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GooglePlaceCheckService {

    public static final int MAX_PAGE_SIZE = 50;
    /** Pause between places, so a scan does not get the server's address refused by Google. */
    private static final long SCAN_PAUSE_MS = 2_000;
    /** This many refusals in a row end a scan: asking on would only prolong the block. */
    static final int MAX_BLOCKED_IN_A_ROW = 5;
    private static final String LOCALE = TranslationLocale.DEFAULT.code();
    private static final String BLOCKED = "BLOCKED";

    private final GooglePlaceCheckMapper mapper;
    private final GooglePlaceDiff diff;
    private final PlaceEditApplier applier;
    private final PlaceRepository placeRepository;
    private final PlaceTranslationService translationService;
    private final PlaceService placeService;
    private final ScrapeServiceClient scrapeClient;
    private final PlatformTransactionManager transactionManager;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "google-place-scan");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Scan scan;

    /** Reads Google for one place (a few seconds) and stores the comparison. */
    public GooglePlaceCheckResponse check(UUID placeId) {
        PlaceEditPlaceState state = state(placeId);
        Place place = state.place();
        if (place.getPlaceId() == null || !place.getPlaceId().startsWith("ChIJ")) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Địa điểm này không có mã Google Maps");
        }
        GooglePlaceRecordResponse answer = scrapeClient.googleRecord(place.getPlaceId(), place.getDataId());
        if (answer == null || answer.status() == null || answer.status() == GooglePlaceRecordResponse.Status.BLOCKED) {
            return response(state, null, BLOCKED, List.of());
        }
        GooglePlace google = answer.status() == GooglePlaceRecordResponse.Status.OK ? answer.place() : null;
        List<Change> changes = google == null ? List.of() : changes(state, google);
        GooglePlaceCheckStatus status = google == null ? GooglePlaceCheckStatus.NOT_FOUND : statusOf(changes);
        GooglePlaceCheck before = mapper.findByPlaceId(placeId);
        if (before != null && before.getStatus() == GooglePlaceCheckStatus.IGNORED
                && sameFacts(readGoogle(before), google)) {
            status = GooglePlaceCheckStatus.IGNORED;
        }
        GooglePlaceCheck check = GooglePlaceCheck.builder()
                .placeId(placeId)
                .status(status)
                .google(google == null ? null : JsonUtils.toJson(google))
                .changedFields(names(changes))
                .checkedAt(LocalDateTime.now())
                .appliedAt(before == null ? null : before.getAppliedAt())
                .build();
        mapper.upsert(check);
        return response(state, check, status.name(), changes);
    }

    public PageResponse<GooglePlaceCheckResponse> list(GooglePlaceCheckStatus status, PlaceEditField field,
                                                       int page, int size) {
        String statusName = status == null ? null : status.name();
        String fieldName = field == null ? null : field.name();
        List<GooglePlaceCheckResponse> items = mapper.findPage(statusName, fieldName, size, page * size).stream()
                .map(this::stored)
                .filter(Objects::nonNull)
                .toList();
        return PageResponse.of(items, mapper.count(statusName, fieldName), page, size);
    }

    /** Writes the chosen fields of each place, one transaction per place: one failure leaves the others. */
    public GooglePlaceApplyResponse apply(UUID adminId, ApplyGooglePlaceChecksRequest request) {
        if (!GooglePlaceDiff.FIELDS.containsAll(request.getFields())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Google không có dữ liệu cho một trong các mục đã chọn");
        }
        List<GooglePlaceCheckResponse> places = new ArrayList<>();
        List<GooglePlaceApplyResponse.Failure> failures = new ArrayList<>();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        for (UUID placeId : request.getPlaceIds().stream().distinct().toList()) {
            try {
                boolean written = Boolean.TRUE.equals(
                        transaction.execute(status -> applyOne(adminId, placeId, request)));
                if (written) {
                    placeService.reindexPlace(placeId);
                }
                GooglePlaceCheckResponse stored = stored(mapper.findByPlaceId(placeId));
                if (stored != null) {
                    places.add(stored);
                }
            } catch (BusinessException exception) {
                failures.add(new GooglePlaceApplyResponse.Failure(placeId, exception.getMessage()));
            } catch (RuntimeException exception) {
                log.error("Google values of place {} were not applied", placeId, exception);
                failures.add(new GooglePlaceApplyResponse.Failure(placeId, "Không lưu được"));
            }
        }
        placeService.evictSearchCache();
        log.info("Admin {} applied Google's {} to {} places ({} failed)", adminId, request.getFields(),
                places.size(), failures.size());
        return new GooglePlaceApplyResponse(places, failures);
    }

    private boolean applyOne(UUID adminId, UUID placeId, ApplyGooglePlaceChecksRequest request) {
        GooglePlaceCheck check = mapper.lockByPlaceId(placeId);
        GooglePlace google = check == null ? null : readGoogle(check);
        if (google == null) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "So sánh địa điểm này với Google trước đã");
        }
        PlaceEditPlaceState state = state(placeId);
        boolean written = false;
        for (Change change : changes(state, google)) {
            if (!request.getFields().contains(change.getField())
                    || change.isLocked() && !request.isIncludeLocked()) {
                continue;
            }
            applier.write(change.getField(), (ObjectNode) change.getGoogle(), state, LOCALE);
            if (change.getField() == PlaceEditField.NAME && google.nameEn() != null && !google.nameEn().isBlank()) {
                placeRepository.updateTitle(placeId, google.nameEn().trim());
                translationService.writeName(placeId, TranslationLocale.EN, google.nameEn(), TranslationSource.GOOGLE);
            }
            written = true;
        }
        if (written) {
            List<Change> left = changes(state(placeId), google);
            mapper.markApplied(placeId, statusOf(left).name(), names(left), adminId);
        }
        return written;
    }

    /** Keeps the place as it is until Google's record changes again. */
    public void ignore(UUID placeId) {
        if (mapper.updateStatus(placeId, GooglePlaceCheckStatus.IGNORED.name()) == 0) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Địa điểm này chưa được so sánh");
        }
    }

    // --- background scan ---------------------------------------------------------------

    public synchronized GooglePlaceScanResponse startScan(UUID adminId, StartGooglePlaceScanRequest request) {
        if (scan != null && scan.finishedAt == null) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Đang có một lượt quét chạy");
        }
        List<UUID> placeIds = mapper.findScanCandidates(
                request.getPlaceGroup() == null ? null : request.getPlaceGroup().name(), request.getLimit());
        Scan started = new Scan(placeIds.size());
        scan = started;
        log.info("Admin {} started comparing {} places with Google", adminId, placeIds.size());
        worker.submit(() -> run(started, placeIds));
        return started.snapshot();
    }

    public GooglePlaceScanResponse scanStatus() {
        Scan current = scan;
        return current == null ? GooglePlaceScanResponse.builder().build() : current.snapshot();
    }

    public GooglePlaceScanResponse stopScan() {
        Scan current = scan;
        if (current != null) {
            current.stopRequested = true;
        }
        return scanStatus();
    }

    private void run(Scan current, List<UUID> placeIds) {
        int blockedInARow = 0;
        try {
            for (UUID placeId : placeIds) {
                if (current.stopRequested) {
                    current.stopReason = "STOPPED";
                    return;
                }
                try {
                    String status = check(placeId).getStatus();
                    blockedInARow = BLOCKED.equals(status) ? blockedInARow + 1 : 0;
                    current.count(status);
                } catch (RuntimeException exception) {
                    current.checked++;
                    log.warn("Place {} was not compared with Google: {}", placeId, exception.getMessage());
                }
                if (blockedInARow >= MAX_BLOCKED_IN_A_ROW) {
                    current.stopReason = BLOCKED;
                    return;
                }
                Thread.sleep(SCAN_PAUSE_MS);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            current.stopReason = "STOPPED";
        } finally {
            current.finishedAt = LocalDateTime.now();
        }
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    /** Written by the scan thread only. */
    private static final class Scan {
        final int total;
        final LocalDateTime startedAt = LocalDateTime.now();
        volatile int checked;
        volatile int changed;
        volatile int notFound;
        volatile int blocked;
        volatile boolean stopRequested;
        volatile String stopReason;
        volatile LocalDateTime finishedAt;

        Scan(int total) {
            this.total = total;
        }

        void count(String status) {
            checked++;
            switch (status) {
                case "CHANGED" -> changed++;
                case "NOT_FOUND" -> notFound++;
                case BLOCKED -> blocked++;
                default -> { }
            }
        }

        GooglePlaceScanResponse snapshot() {
            return GooglePlaceScanResponse.builder()
                    .running(finishedAt == null)
                    .total(total)
                    .checked(checked)
                    .changed(changed)
                    .notFound(notFound)
                    .blocked(blocked)
                    .startedAt(startedAt)
                    .finishedAt(finishedAt)
                    .stopReason(stopReason)
                    .build();
        }
    }

    // --- helpers -----------------------------------------------------------------------

    private PlaceEditPlaceState state(UUID placeId) {
        Place place = placeRepository.findById(placeId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.PLACE_NOT_FOUND, "Không tìm thấy địa điểm"));
        return state(place);
    }

    private PlaceEditPlaceState state(Place place) {
        List<PlaceTranslation> translations = translationService.findByPlaceIds(List.of(place.getId()))
                .getOrDefault(place.getId(), List.of());
        return new PlaceEditPlaceState(place, translations, LOCALE);
    }

    private List<Change> changes(PlaceEditPlaceState state, GooglePlace google) {
        return diff.changes(state, placeRepository.findLockedFields(state.place().getId()), google);
    }

    /** A stored comparison against the place as it is now; null when the place is gone. */
    private GooglePlaceCheckResponse stored(GooglePlaceCheck check) {
        Place place = check == null ? null : placeRepository.findById(check.getPlaceId()).orElse(null);
        if (place == null) {
            return null;
        }
        PlaceEditPlaceState state = state(place);
        GooglePlace google = readGoogle(check);
        return response(state, check, check.getStatus().name(), google == null ? List.of() : changes(state, google));
    }

    private static GooglePlace readGoogle(GooglePlaceCheck check) {
        return check.getGoogle() == null ? null : JsonUtils.fromJson(check.getGoogle(), GooglePlace.class);
    }

    private static GooglePlaceCheckStatus statusOf(List<Change> changes) {
        return changes.isEmpty() ? GooglePlaceCheckStatus.SAME : GooglePlaceCheckStatus.CHANGED;
    }

    private static String names(List<Change> changes) {
        return changes.stream().map(change -> change.getField().name()).collect(Collectors.joining(","));
    }

    /** Rating and review count move every day and are not compared; a holiday week is not news either. */
    static boolean sameFacts(GooglePlace before, GooglePlace now) {
        return before != null && now != null
                && Objects.equals(before.nameVi(), now.nameVi())
                && Objects.equals(before.nameEn(), now.nameEn())
                && Objects.equals(before.address(), now.address())
                && Objects.equals(before.phone(), now.phone())
                && Objects.equals(before.closed(), now.closed())
                && Objects.equals(before.openHours(), now.openHours())
                && before.latitude().compareTo(now.latitude()) == 0
                && before.longitude().compareTo(now.longitude()) == 0;
    }

    private static GooglePlaceCheckResponse response(PlaceEditPlaceState state, GooglePlaceCheck check,
                                                     String status, List<Change> changes) {
        Place place = state.place();
        return GooglePlaceCheckResponse.builder()
                .placeId(place.getId())
                .googlePlaceId(place.getPlaceId())
                .name(state.displayName())
                .address(place.getAddress())
                .thumbnail(place.getThumbnail())
                .googleMapsLink(place.getGoogleMapsLink())
                .visibilityStatus(place.getVisibilityStatus() == null ? null : place.getVisibilityStatus().name())
                .status(status)
                .changes(changes)
                .checkedAt(check == null ? null : check.getCheckedAt())
                .appliedAt(check == null ? null : check.getAppliedAt())
                .build();
    }
}
