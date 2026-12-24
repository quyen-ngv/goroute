package com.ds.goroute.service.google;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.StartGoogleProfileImportRequest;
import com.ds.goroute.dto.response.GoogleProfileImportItemResponse;
import com.ds.goroute.dto.response.GoogleProfileImportResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.entity.GoogleProfileImport;
import com.ds.goroute.entity.GoogleProfileImportItem;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.GoogleProfileImportMapper;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.thirdparty.scrape.GoogleProfileReviewsResponse;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.GoogleProfileImportStatus;
import com.ds.goroute.type.GoogleProfileItemKind;
import com.ds.goroute.type.GoogleProfileItemStatus;
import com.ds.goroute.utils.JsonUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Turns the reviews of a Google Maps profile into check-ins of one account (console page "Nhập từ
 * Google Maps"): the reviews are read and sorted by kind, an operator ticks the ones to keep, and a
 * single background thread creates them one by one through {@link GoogleReviewCheckinCreator}.
 *
 * <p>An account has one profile. Reading it again adds the reviews it did not have and renews the photo
 * links, which expire, of those not imported yet.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GoogleProfileImportService {

    public static final int MAX_PAGE_SIZE = 200;
    static final String TOO_OLD = "TOO_OLD";
    private static final String NO_LOCATION = "NO_LOCATION";
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };
    /** Pause between reviews, so new places do not hit Google in a burst. */
    private static final long PAUSE_MS = 1_000;

    private final GoogleProfileImportMapper mapper;
    private final UserRepository userRepository;
    private final ScrapeServiceClient scrapeClient;
    private final GoogleReviewCheckinCreator checkinCreator;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "google-profile-import");
        thread.setDaemon(true);
        return thread;
    });

    /** The queue lives in memory: what a restart cut off is offered to the operator again. */
    @EventListener(ApplicationReadyEvent.class)
    public void releaseInterruptedWork() {
        mapper.unqueue(null);
        mapper.failInterruptedReads("Máy chủ khởi động lại giữa chừng, hãy đọc lại");
    }

    /** Opens the account's import, and reads the profile when a link is given. */
    public GoogleProfileImportResponse start(UUID adminId, StartGoogleProfileImportRequest request) {
        User user = userRepository.findByUsername(request.getUsername().trim())
                .orElseThrow(() -> new BusinessException(ErrorConstant.USER_NOT_FOUND, "Không có tài khoản nào mang username này"));
        if (!"ACTIVE".equals(user.getAccountStatus())) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Tài khoản này không còn hoạt động");
        }
        if (!Boolean.TRUE.equals(user.getManagedByAdmin()) && !request.isOwnerConsent()) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST,
                    "Đây là tài khoản của người thật: cần xác nhận họ đã đồng ý");
        }
        String url = request.getProfileUrl() == null || request.getProfileUrl().isBlank()
                ? null : request.getProfileUrl().trim();
        GoogleProfileImport existing = mapper.findByUserId(user.getId());
        if (existing != null && existing.getStatus() == GoogleProfileImportStatus.READING) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Profile này đang được đọc");
        }
        GoogleProfileImportStatus status = url == null
                ? GoogleProfileImportStatus.READY : GoogleProfileImportStatus.READING;
        UUID id;
        if (existing == null) {
            LocalDateTime now = LocalDateTime.now();
            id = UUID.randomUUID();
            mapper.insert(GoogleProfileImport.builder()
                    .id(id)
                    .userId(user.getId())
                    .profileUrl(url)
                    .status(status)
                    .ownerConsent(request.isOwnerConsent())
                    .createdBy(adminId)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        } else {
            id = existing.getId();
            existing.setProfileUrl(url == null ? existing.getProfileUrl() : url);
            existing.setStatus(status);
            existing.setError(null);
            existing.setOwnerConsent(request.isOwnerConsent() || Boolean.TRUE.equals(existing.getOwnerConsent()));
            mapper.update(existing);
        }
        if (url != null) {
            worker.submit(() -> read(id, url));
        }
        log.info("Admin {} opened the Google profile import of account {}", adminId, user.getId());
        return detail(id);
    }

    /** Adds the reviews of one answer the operator saved from their own browser; a repeat only renews photo links. */
    public GoogleProfileImportResponse addAnswer(UUID importId, String answer) {
        GoogleProfileImport profileImport = require(importId);
        GoogleProfileReviewsResponse reviews;
        try {
            reviews = scrapeClient.parseProfileReviews(answer);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().is4xxClientError()) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Đây không phải danh sách review của Google");
            }
            throw unavailable(exception);
        } catch (RestClientException exception) {
            throw unavailable(exception);
        }
        store(profileImport, reviews);
        return detail(importId);
    }

    @Transactional(readOnly = true)
    public PageResponse<GoogleProfileImportResponse> list(int page, int size) {
        return PageResponse.of(mapper.findPage(size, page * size).stream()
                .map(GoogleProfileImportService::response).toList(), mapper.count(), page, size);
    }

    @Transactional(readOnly = true)
    public GoogleProfileImportResponse detail(UUID importId) {
        return response(require(importId));
    }

    @Transactional(readOnly = true)
    public PageResponse<GoogleProfileImportItemResponse> items(UUID importId, GoogleProfileItemKind kind,
                                                               GoogleProfileItemStatus status, Boolean usable,
                                                               int page, int size) {
        require(importId);
        String kindName = kind == null ? null : kind.name();
        String statusName = status == null ? null : status.name();
        return PageResponse.of(mapper.findItems(importId, kindName, statusName, usable, size, page * size).stream()
                        .map(GoogleProfileImportService::response).toList(),
                mapper.countItems(importId, kindName, statusName, usable), page, size);
    }

    /** Queues the ticked reviews; what is already a check-in or cannot be one is passed over. */
    public GoogleProfileImportResponse run(UUID adminId, UUID importId, List<UUID> itemIds) {
        require(importId);
        int queued = mapper.queueItems(importId, itemIds);
        if (queued == 0) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Không review nào trong số này nhập được");
        }
        log.info("Admin {} queued {} Google reviews of import {}", adminId, queued, importId);
        worker.submit(() -> createCheckins(importId));
        return detail(importId);
    }

    /** The review being created finishes; the rest go back to NEW. */
    public GoogleProfileImportResponse stop(UUID importId) {
        require(importId);
        mapper.unqueue(importId);
        return detail(importId);
    }

    /** Forgets the profile and its reviews. Check-ins already created stay. */
    @Transactional
    public void delete(UUID importId) {
        GoogleProfileImport profileImport = require(importId);
        if (profileImport.getStatus() == GoogleProfileImportStatus.READING || profileImport.getQueuedCount() > 0) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Chờ chạy xong, hoặc bấm dừng trước");
        }
        mapper.deleteItems(importId);
        mapper.delete(importId);
    }

    // --- background --------------------------------------------------------------------

    private void read(UUID importId, String url) {
        GoogleProfileImport profileImport = mapper.findById(importId);
        if (profileImport == null) {
            return;
        }
        try {
            store(profileImport, scrapeClient.readProfileReviews(url));
            return;
        } catch (BusinessException exception) {
            profileImport.setError(exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("Google profile of import {} was not read: {}", importId, exception.getMessage());
            profileImport.setError("Google không trả danh sách review. Thử lại sau hoặc tải lên file HAR.");
        }
        profileImport.setStatus(GoogleProfileImportStatus.READ_FAILED);
        mapper.update(profileImport);
    }

    private void createCheckins(UUID importId) {
        GoogleProfileImport profileImport = mapper.findById(importId);
        try {
            while (profileImport != null) {
                GoogleProfileImportItem item = mapper.findNextQueued(importId);
                if (item == null) {
                    return;
                }
                createCheckin(profileImport.getUserId(), item);
                Thread.sleep(PAUSE_MS);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void createCheckin(UUID userId, GoogleProfileImportItem item) {
        String error;
        try {
            GoogleReviewCheckinCreator.Created created = checkinCreator.create(userId, item);
            mapper.finishItem(item.getId(), GoogleProfileItemStatus.DONE.name(), null,
                    created.placeId(), created.checkinId());
            return;
        } catch (BusinessException exception) {
            error = exception.getMessage();
        } catch (RuntimeException exception) {
            log.error("Google review {} did not become a check-in", item.getId(), exception);
            error = "Lỗi hệ thống khi tạo check-in";
        }
        mapper.finishItem(item.getId(), GoogleProfileItemStatus.FAILED.name(), cut(error, 500), null, null);
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    // --- helpers -----------------------------------------------------------------------

    private void store(GoogleProfileImport profileImport, GoogleProfileReviewsResponse reviews) {
        if (reviews == null || reviews.items() == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Đây không phải danh sách review của Google");
        }
        GoogleProfileReviewsResponse.Profile profile = reviews.profile();
        if (profile != null && profile.contributorId() != null) {
            if (profileImport.getContributorId() != null
                    && !profileImport.getContributorId().equals(profile.contributorId())) {
                throw new BusinessException(ErrorConstant.BAD_REQUEST,
                        "Các review này thuộc profile Google khác (" + profile.name() + ")");
            }
            profileImport.setContributorId(profile.contributorId());
            profileImport.setProfileName(cut(profile.name(), 200));
            profileImport.setProfileReviewCount(profile.reviewCount());
        }
        LocalDateTime oldest = LocalDateTime.now().minusYears(10);
        for (GoogleProfileReviewsResponse.Item item : reviews.items()) {
            mapper.insertItem(toItem(profileImport.getId(), item, oldest));
        }
        profileImport.setStatus(GoogleProfileImportStatus.READY);
        profileImport.setError(null);
        mapper.update(profileImport);
    }

    static GoogleProfileImportItem toItem(UUID importId, GoogleProfileReviewsResponse.Item item, LocalDateTime oldest) {
        LocalDateTime visitedAt = item.visitedAt() == null ? null
                : item.visitedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        return GoogleProfileImportItem.builder()
                .id(UUID.randomUUID())
                .importId(importId)
                .googleReviewId(item.reviewId())
                .googlePlaceId(blankToNull(item.googlePlaceId()))
                .googleDataId(blankToNull(item.googleFeatureId()))
                .googleMapsUrl(cut(blankToNull(item.googleMapsUrl()), 1000))
                .placeName(cut(item.placeName() == null ? "" : item.placeName(), 300))
                .address(cut(item.address(), 500))
                .latitude(item.latitude())
                .longitude(item.longitude())
                .kind(GoogleProfileItemKind.valueOf(item.kind()))
                .categories(JsonUtils.toJson(item.categories() == null ? List.of() : item.categories()))
                .placeReviewCount(item.placeReviewCount())
                .rating(item.rating())
                .caption(blankToNull(item.caption()))
                .photos(JsonUtils.toJson(item.photos() == null ? List.of() : item.photos()))
                .visitedAt(visitedAt)
                .skipReason(visitedAt == null || visitedAt.isBefore(oldest) ? TOO_OLD : cut(item.skipReason(), 100))
                .status(GoogleProfileItemStatus.NEW)
                .build();
    }

    /** The other reasons are the rules' taste, which an operator may overrule. */
    private static boolean importable(GoogleProfileImportItem item, List<String> photos) {
        return !photos.isEmpty() && !TOO_OLD.equals(item.getSkipReason())
                && !NO_LOCATION.equals(item.getSkipReason());
    }

    private GoogleProfileImport require(UUID importId) {
        GoogleProfileImport found = mapper.findById(importId);
        if (found == null) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, "Không tìm thấy lượt nhập này");
        }
        return found;
    }

    private static BusinessException unavailable(Exception cause) {
        log.warn("The scraper did not parse a review list: {}", cause.getMessage());
        return new BusinessException(ErrorConstant.BAD_REQUEST, "Dịch vụ lấy dữ liệu Google đang không phản hồi, thử lại sau");
    }

    private static GoogleProfileImportResponse response(GoogleProfileImport row) {
        return GoogleProfileImportResponse.builder()
                .id(row.getId())
                .userId(row.getUserId())
                .username(row.getUsername())
                .userFullName(row.getUserFullName())
                .userAvatarUrl(row.getUserAvatarUrl())
                .profileUrl(row.getProfileUrl())
                .profileName(row.getProfileName())
                .profileReviewCount(row.getProfileReviewCount())
                .status(row.getStatus())
                .error(row.getError())
                .itemCount(row.getItemCount())
                .usableCount(row.getUsableCount())
                .queuedCount(row.getQueuedCount())
                .doneCount(row.getDoneCount())
                .failedCount(row.getFailedCount())
                .createdAt(row.getCreatedAt())
                .build();
    }

    private static GoogleProfileImportItemResponse response(GoogleProfileImportItem item) {
        List<String> photos = JsonUtils.fromJson(item.getPhotos(), STRINGS);
        return GoogleProfileImportItemResponse.builder()
                .id(item.getId())
                .placeName(item.getPlaceName())
                .address(item.getAddress())
                .googleMapsUrl(item.getGoogleMapsUrl())
                .kind(item.getKind())
                .categories(JsonUtils.fromJson(item.getCategories(), STRINGS))
                .placeReviewCount(item.getPlaceReviewCount())
                .rating(item.getRating())
                .caption(item.getCaption())
                .photos(photos)
                .visitedAt(item.getVisitedAt())
                .skipReason(item.getSkipReason())
                .importable(importable(item, photos))
                .status(item.getStatus())
                .error(item.getError())
                .placeId(item.getPlaceId())
                .checkinId(item.getCheckinId())
                .build();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    private static String cut(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
