package com.ds.goroute.service.google;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CreateUserCheckinRequest;
import com.ds.goroute.dto.request.CreateUserCheckinRequest.CheckinPhotoInput;
import com.ds.goroute.dto.request.ImportPlaceRequest;
import com.ds.goroute.dto.response.PlaceResponse;
import com.ds.goroute.entity.GoogleProfileImportItem;
import com.ds.goroute.entity.Place;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.PlaceRepository;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.FileUploadService;
import com.ds.goroute.service.ImageUploadOutcome;
import com.ds.goroute.service.ImageUploadRequest;
import com.ds.goroute.service.PlaceService;
import com.ds.goroute.service.TextModerationService;
import com.ds.goroute.service.UserCheckinService;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.CheckinLocationSource;
import com.ds.goroute.type.CheckinPhotoSource;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import com.ds.goroute.type.PlaceVisibilityStatus;
import com.ds.goroute.utils.JsonUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One Google Maps review as a check-in: its place is found in the catalogue or imported from
 * Google, its photos are copied to our storage, and the check-in is created as an imported visit.
 * Safe to repeat: the review id is the idempotency key.
 */
@Component
@RequiredArgsConstructor
public class GoogleReviewCheckinCreator {

    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };
    private static final int MAX_CAPTION_LENGTH = 5000;
    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 120;

    private final PlaceRepository placeRepository;
    private final PlaceService placeService;
    private final ScrapeServiceClient scrapeClient;
    private final FileUploadService fileUploadService;
    private final UserCheckinService checkinService;
    private final TextModerationService textModeration;
    private final BusinessConfigService config;

    public record Created(UUID placeId, UUID checkinId) {
    }

    /** @throws BusinessException saying why the review cannot be a check-in */
    public Created create(UUID userId, GoogleProfileImportItem item) {
        String caption = caption(item.getCaption());
        requireAllowedText(userId, caption);
        UUID placeId = placeId(item);
        CreateUserCheckinRequest request = new CreateUserCheckinRequest();
        request.setIdempotencyKey(idempotencyKey(item.getGoogleReviewId()));
        request.setPlaceId(placeId);
        request.setLocationName(item.getPlaceName());
        request.setLatitude(item.getLatitude());
        request.setLongitude(item.getLongitude());
        request.setLocationSource(CheckinLocationSource.CATALOGUE_PLACE);
        request.setCaption(caption);
        request.setOverallRating(item.getRating());
        request.setVisitedAt(item.getVisitedAt());
        request.setPhotos(photos(userId, item));
        return new Created(placeId, checkinService.createImported(userId, request).getId());
    }

    /** The controller's filter does not see a request built here. */
    private void requireAllowedText(UUID userId, String caption) {
        if (caption != null && textModeration.evaluate(ModeratedContentType.CHECKIN, "caption",
                ModerationVisibility.PUBLIC, caption, userId).action().blocks()) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Nội dung review bị bộ lọc từ ngữ chặn");
        }
    }

    private UUID placeId(GoogleProfileImportItem item) {
        if (item.getGooglePlaceId() == null) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Review không có mã địa điểm Google");
        }
        Place known = placeRepository.findByPlaceId(item.getGooglePlaceId());
        if (known != null) {
            if (known.getVisibilityStatus() == PlaceVisibilityStatus.INACTIVE) {
                throw new BusinessException(ErrorConstant.BAD_REQUEST, "Địa điểm đang bị ẩn trên hệ thống");
            }
            return known.getId();
        }
        ImportPlaceRequest body = scrapeClient.placeImportBody(item.getGooglePlaceId(), item.getGoogleDataId());
        if (body == null) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Chưa lấy được địa điểm từ Google Maps, thử lại sau");
        }
        body.setVisibilityStatus(PlaceVisibilityStatus.ACTIVE.name());
        PlaceResponse imported = placeService.importPlace(body);
        return UUID.fromString(imported.getId().toString());
    }

    private List<CheckinPhotoInput> photos(UUID userId, GoogleProfileImportItem item) {
        List<String> urls = JsonUtils.fromJson(item.getPhotos(), STRINGS);
        ImageUploadRequest upload = ImageUploadRequest.of(userId, ImageUploadRequest.ImageEntryPoint.CHECKIN_PHOTO,
                "expenses/" + userId);
        List<CheckinPhotoInput> photos = new ArrayList<>();
        for (String url : urls.stream().filter(GoogleReviewCheckinCreator::isGooglePhoto)
                .limit(config.getInt(BusinessConfigKey.CHECKIN_MAX_PHOTOS)).toList()) {
            ImageUploadOutcome outcome = fileUploadService.uploadImageFromPublicUrl(upload, url);
            if (!outcome.isAccepted()) {
                continue;
            }
            CheckinPhotoInput photo = new CheckinPhotoInput();
            photo.setUrl(outcome.url());
            photo.setSource(CheckinPhotoSource.GALLERY);
            photos.add(photo);
        }
        if (photos.isEmpty()) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, 
                    "Không tải được ảnh nào. Link ảnh của Google có thể đã hết hạn: đọc lại profile rồi thử lại");
        }
        return photos;
    }

    /** The URLs come from an uploaded file, so only Google's own photo host is fetched. */
    static boolean isGooglePhoto(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equals(uri.getScheme()) && uri.getHost() != null
                    && uri.getHost().endsWith(".googleusercontent.com");
        } catch (IllegalArgumentException notAUrl) {
            return false;
        }
    }

    static String idempotencyKey(String googleReviewId) {
        String key = "gmaps:" + googleReviewId;
        return key.length() <= MAX_IDEMPOTENCY_KEY_LENGTH ? key
                : "gmaps:" + UUID.nameUUIDFromBytes(googleReviewId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String caption(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.length() <= MAX_CAPTION_LENGTH ? trimmed : trimmed.substring(0, MAX_CAPTION_LENGTH);
    }
}
