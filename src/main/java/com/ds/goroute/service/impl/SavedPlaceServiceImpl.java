package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.SavePlaceRequest;
import com.ds.goroute.dto.response.RecentSavedPlaceResponse;
import com.ds.goroute.dto.response.SavedPlaceCategoryResponse;
import com.ds.goroute.dto.response.SavedPlaceResponse;
import com.ds.goroute.dto.response.SavedItemsOverviewResponse;
import com.ds.goroute.entity.LocationImage;
import com.ds.goroute.entity.Place;
import com.ds.goroute.entity.SavedCategory;
import com.ds.goroute.entity.SavedPlace;
import com.ds.goroute.entity.SavedPlaceMark;
import com.ds.goroute.entity.SocialLocationJob;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.PlaceMapper;
import com.ds.goroute.mapper.SavedCategoryMapper;
import com.ds.goroute.mapper.SavedPlaceMapper;
import com.ds.goroute.repository.LocationImageRepository;
import com.ds.goroute.service.SavedPlaceService;
import com.ds.goroute.utils.PlaceDisplayRating;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SavedPlaceServiceImpl implements SavedPlaceService {

    private static final String DEFAULT_ITEM_TYPE = "PLACE";
    private static final Set<String> PLACE_ITEM_TYPES = Set.of("PLACE", "FOOD");
    /** A place picked from map search that is not in the catalogue; placeId is the map provider's id. */
    private static final String MAP_PLACE_ITEM_TYPE = "MAP_PLACE";
    private static final int CATALOG_BATCH_SIZE = 500;
    /** Saved items read for the recent list: the newest ones, far more than the screen shows. */
    static final int MAX_LISTED_SAVED_ITEMS = 500;

    private final SavedPlaceMapper savedPlaceMapper;
    private final SavedCategoryMapper savedCategoryMapper;
    private final PlaceMapper placeMapper;
    private final LocationImageRepository locationImageRepository;
    private final ObjectMapper objectMapper;
    private final com.ds.goroute.mapper.PlaceTranslationMapper placeTranslationMapper;

    @Override
    public List<SavedPlaceResponse> getSavedPlaces(UUID userId, String category, String itemType, Integer page, Integer size) {
        int offset = page * size;
        String normalizedItemType = itemType == null || itemType.trim().isEmpty()
                ? null
                : normalizeItemType(itemType);
        List<SavedPlace> places = savedPlaceMapper.findByUserId(userId, category, normalizedItemType, size, offset);
        
        return places.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public SavedPlaceResponse savePlace(UUID userId, SavePlaceRequest request) {
        String itemType = normalizeItemType(request.getItemType());
        // A map place has no catalogue record to read a position from later.
        if (MAP_PLACE_ITEM_TYPE.equals(itemType) && (request.getLat() == null || request.getLng() == null)) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                    "A place picked from the map needs coordinates", HttpStatus.BAD_REQUEST);
        }
        String category = resolveCategory(userId, request.getCategory());
        SavedPlace existing = savedPlaceMapper.findByUserIdAndPlaceId(
                userId,
                request.getPlaceId(),
                itemType,
                category);
        // The note is the user's and the place's, not the row's: saving the place again, or
        // into another category, with a note replaces it.
        String note = normalizeText(request.getNote());
        if (note != null) {
            savedPlaceMapper.setNote(userId, request.getPlaceId(), note);
        }
        if (existing != null) {
            return toResponse(existing);
        }

        SavedPlace savedPlace = SavedPlace.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .placeId(request.getPlaceId())
                .itemType(itemType)
                .name(request.getName())
                .address(request.getAddress())
                .lat(request.getLat())
                .lng(request.getLng())
                .category(category)
                .rating(request.getRating())
                .photoUrl(request.getPhotoUrl())
                .tags(request.getTags() != null ? request.getTags().toArray(new String[0]) : null)
                .createdAt(LocalDateTime.now())
                .build();

        savedPlaceMapper.insert(savedPlace);
        log.info("Saved item: userId={}, itemType={}, placeId={}", userId, itemType, request.getPlaceId());
        
        return toResponse(savedPlace);
    }

    /**
     * Files a save under the user's existing spelling of its category, ignoring case, and creates
     * the category record on its first save.
     */
    private String resolveCategory(UUID userId, String requested) {
        String name = normalizeText(requested);
        if (name == null) {
            return null;
        }
        SavedCategory existing = savedCategoryMapper.findByUserAndName(userId, name);
        if (existing != null) {
            return existing.getName();
        }
        savedCategoryMapper.insertIfAbsent(UUID.randomUUID(), userId, name, LocalDateTime.now());
        return name;
    }

    @Override
    @Transactional(readOnly = true)
    public SavedItemsOverviewResponse getSavedItemsOverview(UUID userId) {
        // Uncapped: the app derives the saved/heart state of every item from this list.
        List<SavedPlaceResponse> savedItems = savedPlaceMapper.findAllByUserId(userId, null)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return SavedItemsOverviewResponse.builder()
                .savedItems(savedItems)
                .tripItems(savedPlaceMapper.findTripItemsByUserId(userId))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecentSavedPlaceResponse> getRecentSavedPlaces(UUID userId) {
        Map<String, RecentSavedPlaceAccumulator> places = new LinkedHashMap<>();

        for (SavedPlace savedPlace : savedPlaceMapper.findAllByUserId(userId, MAX_LISTED_SAVED_ITEMS)) {
            if (!PLACE_ITEM_TYPES.contains(normalizeItemType(savedPlace.getItemType()))) {
                continue;
            }
            mergePlace(
                    places,
                    savedPlace.getPlaceId(),
                    savedPlace.getName(),
                    savedPlace.getAddress(),
                    savedPlace.getLat(),
                    savedPlace.getLng(),
                    savedPlace.getRating(),
                    savedPlace.getPhotoUrl(),
                    savedPlace.getCategory(),
                    null,
                    savedPlace.getCreatedAt());
        }

        Map<String, SavedPlaceMark> marks = savedPlaceMapper.findMarksByUserId(userId).stream()
                .collect(Collectors.toMap(SavedPlaceMark::getPlaceId, mark -> mark, (first, second) -> first));
        for (SocialLocationJob job : savedPlaceMapper.findSocialSavedPlacesByUserId(userId)) {
            mergeMappedSocialPlaces(places, job, marks);
        }
        applyCatalog(places);

        return places.values().stream()
                .map(saved -> saved.toResponse(marks.get(saved.placeId)))
                .sorted((first, second) -> compareDatesDescending(first.getSavedAt(), second.getSavedAt()))
                .toList();
    }

    @Override
    @Transactional
    public void unsavePlace(UUID userId, UUID savedPlaceId) {
        SavedPlace savedPlace = requireOwnedSavedPlace(userId, savedPlaceId);
        // No image cleanup: photo_url is a copy of the place's, trip's or quest's own photo, never
        // an upload of this save, so deleting its object would take it off that record too.
        savedPlaceMapper.deleteById(savedPlaceId);
        log.info("Unsaved item: userId={}, id={}, itemType={}", userId, savedPlaceId, savedPlace.getItemType());
    }

    @Override
    @Transactional
    public SavedPlaceResponse updateTags(UUID userId, UUID savedPlaceId, List<String> tags) {
        requireOwnedSavedPlace(userId, savedPlaceId);
        savedPlaceMapper.updateTags(savedPlaceId, tags.toArray(new String[0]));
        SavedPlace updated = savedPlaceMapper.findById(savedPlaceId);
        return toResponse(updated);
    }

    @Override
    @Transactional
    public void removeFromList(UUID userId, List<String> placeIds, String category) {
        List<String> ids = placeIds.stream()
                .map(this::normalizeText)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        String categoryKey = normalizeText(category);
        int deleted = savedPlaceMapper.deletePlaceSaves(userId, ids, categoryKey);
        // A place from one of the user's videos has no save to delete; the mark keeps it off.
        // Out of one category only, the place stays on the list, so its videos still count.
        if (categoryKey == null) {
            savedPlaceMapper.markRemoved(userId, ids, LocalDateTime.now());
        }
        log.info("Removed saved places: userId={}, places={}, category={}, rows={}",
                userId, ids.size(), categoryKey, deleted);
    }

    @Override
    @Transactional
    public void setVisited(UUID userId, String placeId, boolean visited) {
        String id = normalizeText(placeId);
        if (id == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, HttpStatus.BAD_REQUEST);
        }
        if (visited) {
            savedPlaceMapper.markVisited(userId, id, LocalDateTime.now());
        } else {
            savedPlaceMapper.clearVisited(userId, id);
        }
    }

    @Override
    @Transactional
    public void setNote(UUID userId, String placeId, String note) {
        String id = normalizeText(placeId);
        if (id == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, HttpStatus.BAD_REQUEST);
        }
        savedPlaceMapper.setNote(userId, id, normalizeText(note));
    }

    /** A video's place stays off the list when the user removed it after the video was read. */
    private static boolean isRemovedBefore(SavedPlaceMark mark, LocalDateTime savedAt) {
        if (mark == null || mark.getRemovedAt() == null) {
            return false;
        }
        return savedAt == null || !savedAt.isAfter(mark.getRemovedAt());
    }

    private SavedPlace requireOwnedSavedPlace(UUID userId, UUID savedPlaceId) {
        SavedPlace savedPlace = savedPlaceMapper.findById(savedPlaceId);
        if (savedPlace == null) {
            throw new BusinessException(ErrorConstant.NOT_FOUND, HttpStatus.NOT_FOUND);
        }
        if (!userId.equals(savedPlace.getUserId())) {
            throw new BusinessException(ErrorConstant.FORBIDDEN_ERROR, HttpStatus.FORBIDDEN);
        }
        return savedPlace;
    }

    private String normalizeItemType(String itemType) {
        if (itemType == null || itemType.trim().isEmpty()) {
            return DEFAULT_ITEM_TYPE;
        }
        return itemType.trim().toUpperCase();
    }

    private void mergeMappedSocialPlaces(
            Map<String, RecentSavedPlaceAccumulator> places,
            SocialLocationJob job,
            Map<String, SavedPlaceMark> marks) {
        JsonNode result = parseJson(job.getResultPayload());
        JsonNode candidates = result == null ? null : result.path("extraction").path("candidates");
        if (candidates == null || !candidates.isArray()) {
            return;
        }

        LocalDateTime savedAt = job.getCompletedAt() != null
                ? job.getCompletedAt()
                : job.getCreatedAt();
        for (JsonNode candidate : candidates) {
            JsonNode mappedCandidate = firstMappedCandidate(candidate.path("mapSearch").path("candidates"));
            if (mappedCandidate == null) {
                continue;
            }
            JsonNode mapping = mappedCandidate.path("placeMapping");
            String placeId = text(mapping, "placeId");
            if (placeId == null || isRemovedBefore(marks.get(placeId), savedAt)) {
                continue;
            }

            mergePlace(
                    places,
                    placeId,
                    firstText(text(mappedCandidate, "title"), text(candidate, "name"), text(candidate, "query")),
                    firstText(text(mappedCandidate, "address"), text(candidate, "address_hint")),
                    number(mappedCandidate, "latitude"),
                    number(mappedCandidate, "longitude"),
                    null,
                    firstText(
                            text(mappedCandidate, "thumbnail"),
                            text(mappedCandidate, "thumbnailUrl"),
                            text(mappedCandidate, "imageUrl"),
                            text(mappedCandidate, "photoUrl"),
                            text(mapping, "thumbnail")),
                    null,
                    firstText(text(mappedCandidate, "category"), text(candidate, "category")),
                    savedAt);
        }
    }

    /**
     * The place's own record wins over what was copied when it was saved: names, photos and
     * ratings change, and only the catalogue knows which tourist area a place lies in. The
     * copy is kept for places the catalogue no longer has.
     */
    private void applyCatalog(Map<String, RecentSavedPlaceAccumulator> places) {
        Map<UUID, RecentSavedPlaceAccumulator> byId = new LinkedHashMap<>();
        places.forEach((placeId, saved) -> {
            UUID id = parseUuid(placeId);
            if (id != null) {
                byId.put(id, saved);
            }
        });
        if (byId.isEmpty()) {
            return;
        }

        Set<UUID> areaIds = new HashSet<>();
        String language = com.ds.goroute.config.filter.AcceptLanguageFilter.currentCode();
        for (List<UUID> batch : Lists.partition(List.copyOf(byId.keySet()), CATALOG_BATCH_SIZE)) {
            // The places' names in the reader's language, one query for the batch.
            Map<UUID, List<com.ds.goroute.entity.PlaceTranslation>> translations = new java.util.HashMap<>();
            for (com.ds.goroute.entity.PlaceTranslation translation : placeTranslationMapper.findByPlaceIds(batch)) {
                translations.computeIfAbsent(translation.getPlaceId(), ignored -> new java.util.ArrayList<>())
                        .add(translation);
            }
            for (Place place : placeMapper.findSavedSummaryByIds(batch)) {
                RecentSavedPlaceAccumulator saved = byId.get(place.getId());
                if (saved == null) {
                    continue;
                }
                saved.applyCatalog(place);
                saved.applyLocalizedName(com.ds.goroute.service.PlaceTranslationService.localizedName(
                        translations.get(place.getId()), language));
                if (place.getLocationImageId() != null) {
                    areaIds.add(place.getLocationImageId());
                }
            }
        }
        if (areaIds.isEmpty()) {
            return;
        }

        Map<UUID, String> areaNames = locationImageRepository.findNamesByIds(areaIds).stream()
                .filter(area -> area.getFullAddress() != null && !area.getFullAddress().isBlank())
                .collect(Collectors.toMap(LocationImage::getId, LocationImage::getFullAddress, (first, second) -> first));
        byId.values().forEach(saved -> saved.applyAreaName(areaNames));
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private JsonNode firstMappedCandidate(JsonNode candidates) {
        if (candidates == null || !candidates.isArray()) {
            return null;
        }
        for (JsonNode candidate : candidates) {
            if (text(candidate.path("placeMapping"), "placeId") != null) {
                return candidate;
            }
        }
        return null;
    }

    private void mergePlace(
            Map<String, RecentSavedPlaceAccumulator> places,
            String placeId,
            String name,
            String address,
            Double lat,
            Double lng,
            Double rating,
            String photoUrl,
            String category,
            String placeType,
            LocalDateTime savedAt) {
        String normalizedPlaceId = normalizeText(placeId);
        if (normalizedPlaceId == null) {
            return;
        }
        places.computeIfAbsent(normalizedPlaceId, RecentSavedPlaceAccumulator::new)
                .merge(name, address, lat, lng, rating, photoUrl, category, placeType, savedAt);
    }

    private JsonNode parseJson(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(payload);
        } catch (Exception exception) {
            log.warn("Failed to read a social-location job result while building recent saves: {}",
                    exception.getMessage(), exception);
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        return normalizeText(node.path(field).asText(null));
    }

    private String firstText(String... values) {
        for (String value : values) {
            String normalized = normalizeText(value);
            if (normalized != null) {
                return normalized;
            }
        }
        return null;
    }

    private Double number(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode value = node.path(field);
        if (value.isNumber()) {
            return value.asDouble();
        }
        try {
            return value.isTextual() ? Double.parseDouble(value.asText()) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String normalizeText(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private static int compareDatesDescending(LocalDateTime first, LocalDateTime second) {
        if (first == null && second == null) {
            return 0;
        }
        if (first == null) {
            return 1;
        }
        if (second == null) {
            return -1;
        }
        return second.compareTo(first);
    }

    private static final class RecentSavedPlaceAccumulator {
        private final String placeId;
        private String name;
        private String address;
        private Double lat;
        private Double lng;
        private Double rating;
        private String photoUrl;
        private String placeCategory;
        private UUID locationImageId;
        private String locationImageName;
        private LocalDateTime savedAt;
        private final Map<String, SavedPlaceCategoryResponse> categories = new LinkedHashMap<>();

        private RecentSavedPlaceAccumulator(String placeId) {
            this.placeId = placeId;
        }

        private void merge(
                String name,
                String address,
                Double lat,
                Double lng,
                Double rating,
                String photoUrl,
                String category,
                String placeType,
                LocalDateTime savedAt) {
            if (this.name == null) this.name = name;
            if (this.address == null) this.address = address;
            if (this.lat == null) this.lat = lat;
            if (this.lng == null) this.lng = lng;
            if (this.rating == null) this.rating = rating;
            if (this.photoUrl == null) this.photoUrl = photoUrl;
            if (this.placeCategory == null) this.placeCategory = normalizeBlank(placeType);
            if (this.savedAt == null || (savedAt != null && savedAt.isAfter(this.savedAt))) {
                this.savedAt = savedAt;
            }

            String normalizedCategory = category == null ? null : category.trim();
            String categoryKey = normalizedCategory == null || normalizedCategory.isEmpty()
                    ? ""
                    : normalizedCategory.toLowerCase();
            SavedPlaceCategoryResponse existing = categories.get(categoryKey);
            if (existing == null) {
                categories.put(categoryKey, SavedPlaceCategoryResponse.builder()
                        .name(normalizedCategory == null || normalizedCategory.isEmpty() ? null : normalizedCategory)
                        .build());
            }
        }

        /** The catalogue name in the reader's language, when the place has one. */
        private void applyLocalizedName(String localizedName) {
            if (localizedName != null) {
                name = localizedName;
            }
        }

        private void applyCatalog(Place place) {
            name = preferCatalog(place.getTitle(), name);
            address = preferCatalog(place.getAddress(), address);
            if (place.getLatitude() != null && place.getLongitude() != null) {
                lat = place.getLatitude().doubleValue();
                lng = place.getLongitude().doubleValue();
            }
            BigDecimal catalogRating = PlaceDisplayRating.of(place);
            if (catalogRating != null) {
                rating = catalogRating.doubleValue();
            }
            photoUrl = preferCatalog(place.getThumbnail(), photoUrl);
            placeCategory = preferCatalog(place.getCategory(), placeCategory);
            locationImageId = place.getLocationImageId();
        }

        private void applyAreaName(Map<UUID, String> areaNames) {
            if (locationImageId != null) {
                locationImageName = areaNames.get(locationImageId);
            }
        }

        private static String normalizeBlank(String value) {
            return value == null || value.isBlank() ? null : value.trim();
        }

        private static String preferCatalog(String catalogValue, String savedValue) {
            return catalogValue == null || catalogValue.isBlank() ? savedValue : catalogValue.trim();
        }

        private RecentSavedPlaceResponse toResponse(SavedPlaceMark mark) {
            return RecentSavedPlaceResponse.builder()
                    .placeId(placeId)
                    .name(name == null ? placeId : name)
                    .address(address)
                    .lat(lat)
                    .lng(lng)
                    .rating(rating)
                    .photoUrl(photoUrl)
                    .placeCategory(placeCategory)
                    .locationImageId(locationImageId)
                    .locationImageName(locationImageName)
                    .categories(List.copyOf(categories.values()))
                    .savedAt(savedAt)
                    .visitedAt(mark == null ? null : mark.getVisitedAt())
                    .note(mark == null ? null : mark.getNote())
                    .build();
        }
    }

    private SavedPlaceResponse toResponse(SavedPlace place) {
        return SavedPlaceResponse.builder()
                .id(place.getId())
                .placeId(place.getPlaceId())
                .itemType(normalizeItemType(place.getItemType()))
                .name(place.getName())
                .address(place.getAddress())
                .lat(place.getLat())
                .lng(place.getLng())
                .category(place.getCategory())
                .rating(place.getRating())
                .photoUrl(place.getPhotoUrl())
                .tags(place.getTags() != null ? List.of(place.getTags()) : null)
                .createdAt(place.getCreatedAt())
                .build();
    }
}
