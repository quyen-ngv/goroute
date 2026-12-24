package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.TripDocumentDetailsRequest;
import com.ds.goroute.dto.response.TripDocumentListResponse;
import com.ds.goroute.dto.response.TripDocumentResponse;
import com.ds.goroute.dto.response.UserResponse;
import com.ds.goroute.entity.TripDocument;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.TripDocumentRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.StorageService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.TripDocumentService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.tripdocument.TripDocumentCipher;
import com.ds.goroute.service.tripdocument.TripDocumentLimits;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.TripDocumentType;
import com.ds.goroute.type.TripDocumentVisibility;
import com.ds.goroute.type.TripRealtimeEventType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The document wallet of a trip: tickets, bookings, visas, insurance, ID copies.
 *
 * <p>Who may do what: any accepted member of the trip (viewers included: tickets are personal)
 * adds documents and sees their own plus the ones other current members shared with the trip.
 * Only the person who added a document changes or removes it. A shared document of someone who
 * has left the trip is no longer shown or served.
 *
 * <p>Files never sit readable on storage: the bucket is public-read behind nginx, so each file is
 * encrypted ({@link TripDocumentCipher}) under {@code trip-documents/}, a prefix no image job
 * touches, and is only served decrypted through {@link #readFile}. Rows are deleted for real, and
 * their files after the commit.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TripDocumentServiceImpl implements TripDocumentService {

    /** Storage prefix of the encrypted files; not an ImageCompressionGroup, so never re-encoded. */
    static final String STORAGE_PREFIX = "trip-documents/";
    /** Rows read for one trip's list; far above what members may keep (FREE_MAX_PER_TRIP × members). */
    private static final int LIST_LIMIT = 2000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final TripDocumentRepository documents;
    private final TripAccessGuard tripAccessGuard;
    private final ActivityRepository activities;
    private final UserRepository users;
    private final StorageService storage;
    private final TripDocumentCipher cipher;
    private final TripDocumentLimits limits;
    private final BusinessConfigService config;
    private final BetaAccessService betaAccess;
    private final TripRealtimePublisher realtime;

    @Override
    @Transactional(readOnly = true)
    public TripDocumentListResponse list(UUID tripId, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        List<TripDocument> visible = visibleTo(tripId, userId);
        Map<UUID, User> people = people(visible);
        int used = (int) visible.stream().filter(document -> userId.equals(document.getOwnerId())).count();
        return TripDocumentListResponse.builder()
                .enabled(enabled(userId))
                .maxPerTrip(limits.maxPerTrip(userId))
                .usedCount(used)
                .maxFileBytes(limits.maxFileBytes(userId))
                .documents(visible.stream()
                        .map(document -> response(document, people.get(document.getOwnerId()), userId))
                        .toList())
                .build();
    }

    @Override
    @Transactional
    public TripDocumentResponse upload(UUID tripId, TripDocumentDetailsRequest details, MultipartFile file, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        if (!enabled(userId)) {
            throw new BusinessException(ErrorConstant.TRIP_DOCUMENTS_DISABLED, "Trip documents are not available yet");
        }
        if (!cipher.available()) {
            throw new BusinessException(ErrorConstant.TRIP_DOCUMENTS_STORAGE_UNAVAILABLE,
                    "Trip documents are not available on this server yet");
        }
        if (details == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "metadata is required");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "file is required");
        }
        long maxBytes = limits.maxFileBytes(userId);
        if (file.getSize() > maxBytes) {
            throw new BusinessException(ErrorConstant.FILE_TOO_LARGE,
                    "The file is larger than " + (maxBytes / (1024 * 1024)) + " MB");
        }
        int max = limits.maxPerTrip(userId);
        if (documents.countByTripAndOwner(tripId, userId) >= max) {
            throw new BusinessException(ErrorConstant.TRIP_DOCUMENT_LIMIT_REACHED,
                    "You already keep " + max + " documents in this trip");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "The file could not be read");
        }
        String contentType = sniffContentType(bytes);
        if (contentType == null) {
            throw new BusinessException(ErrorConstant.TRIP_DOCUMENT_FILE_NOT_SUPPORTED,
                    "Only JPEG, PNG, WebP images and PDF files can be added");
        }

        UUID id = UUID.randomUUID();
        TripDocument document = TripDocument.builder()
                .id(id)
                .tripId(tripId)
                .ownerId(userId)
                .objectKey(STORAGE_PREFIX + tripId + "/" + id + ".bin")
                .contentType(contentType)
                .fileName(fileName(file.getOriginalFilename()))
                .sizeBytes(bytes.length)
                .build();
        applyDetails(document, details, TripDocumentType.OTHER, TripDocumentVisibility.PRIVATE);

        storage.uploadBytes(cipher.encrypt(bytes, id.toString()), document.getObjectKey(), "application/octet-stream");
        // The file is already stored: a failed insert must not leave it behind.
        afterRollback(List.of(document.getObjectKey()));
        documents.insert(document);
        log.info("Trip document {} ({}, {} bytes, {}) added to trip {} by {}",
                id, document.getType(), bytes.length, document.getVisibility(), tripId, userId);
        if (isShared(document)) {
            realtime.publishAfterCommit(TripRealtimeEventType.DOCUMENT_UPDATED, tripId, id, userId);
        }
        return response(reload(tripId, id), author(userId), userId);
    }

    @Override
    @Transactional
    public TripDocumentResponse update(UUID tripId, UUID documentId, TripDocumentDetailsRequest details, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        TripDocument document = ownDocument(tripId, documentId, userId);
        boolean wasShared = isShared(document);
        TripDocumentType currentType = parseType(document.getType());
        TripDocumentVisibility currentVisibility = parseVisibility(document.getVisibility());
        applyDetails(document, details, currentType, currentVisibility);
        documents.updateDetails(document);
        if (wasShared || isShared(document)) {
            realtime.publishAfterCommit(TripRealtimeEventType.DOCUMENT_UPDATED, tripId, documentId, userId);
        }
        return response(reload(tripId, documentId), author(userId), userId);
    }

    @Override
    @Transactional
    public void delete(UUID tripId, UUID documentId, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        TripDocument document = ownDocument(tripId, documentId, userId);
        if (documents.delete(tripId, documentId) > 0) {
            afterCommit(List.of(document.getObjectKey()));
            log.info("Trip document {} removed from trip {} by {}", documentId, tripId, userId);
            if (isShared(document)) {
                realtime.publishAfterCommit(TripRealtimeEventType.DOCUMENT_UPDATED, tripId, documentId, userId);
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentFile readFile(UUID tripId, UUID documentId, UUID userId) {
        tripAccessGuard.requireAccess(tripId, userId);
        TripDocument document = documents.findById(tripId, documentId)
                .filter(found -> canSee(found, userId, new HashMap<>()))
                .orElseThrow(TripDocumentServiceImpl::notFound);
        byte[] stored = storage.readObject(document.getObjectKey());
        if (stored == null) {
            log.warn("Trip document {} of trip {}: file {} is missing on storage", documentId, tripId,
                    document.getObjectKey());
            throw notFound();
        }
        return new DocumentFile(cipher.decrypt(stored, documentId.toString()), document.getContentType(),
                document.getFileName());
    }

    @Override
    @Transactional
    public void onTripDeleted(UUID tripId) {
        List<String> keys = documents.findObjectKeysByTripId(tripId);
        if (keys.isEmpty()) return;
        documents.deleteByTripId(tripId);
        afterCommit(keys);
        log.info("Trip {} deleted: {} trip documents removed", tripId, keys.size());
    }

    @Override
    @Transactional
    public int eraseOwner(UUID userId) {
        List<String> keys = documents.findByOwnerId(userId).stream().map(TripDocument::getObjectKey).toList();
        if (keys.isEmpty()) return 0;
        documents.deleteByOwnerId(userId);
        afterCommit(keys);
        return keys.size();
    }

    // --- rules -----------------------------------------------------------------------------

    private boolean enabled(UUID userId) {
        return config.getBoolean(BusinessConfigKey.TRIP_DOCUMENTS_ENABLED) || betaAccess.isBetaUser(userId);
    }

    /** The caller's own documents and the shared documents of people still in the trip. */
    private List<TripDocument> visibleTo(UUID tripId, UUID userId) {
        Map<UUID, Boolean> stillMembers = new HashMap<>();
        List<TripDocument> visible = new ArrayList<>();
        for (TripDocument document : documents.findByTripId(tripId, LIST_LIMIT)) {
            if (canSee(document, userId, stillMembers)) visible.add(document);
        }
        return visible;
    }

    private boolean canSee(TripDocument document, UUID userId, Map<UUID, Boolean> stillMembers) {
        if (userId.equals(document.getOwnerId())) return true;
        if (!isShared(document)) return false;
        return stillMembers.computeIfAbsent(document.getOwnerId(),
                owner -> tripAccessGuard.canRead(document.getTripId(), owner));
    }

    private static boolean isShared(TripDocument document) {
        return TripDocumentVisibility.TRIP.name().equals(document.getVisibility());
    }

    /** Someone else's document reads as missing, never as forbidden: its existence is private too. */
    private TripDocument ownDocument(UUID tripId, UUID documentId, UUID userId) {
        return documents.findById(tripId, documentId)
                .filter(document -> userId.equals(document.getOwnerId()))
                .orElseThrow(TripDocumentServiceImpl::notFound);
    }

    private void applyDetails(TripDocument document, TripDocumentDetailsRequest details,
                              TripDocumentType defaultType, TripDocumentVisibility defaultVisibility) {
        String title = text(details.getTitle());
        if (title == null) throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "title is required");
        TripDocumentType type = details.getType() == null ? defaultType : parseType(details.getType());
        TripDocumentVisibility visibility = details.getVisibility() == null
                ? defaultVisibility : parseVisibility(details.getVisibility());
        // A passport or ID card copy is never shown to the group.
        if (type == TripDocumentType.ID_DOCUMENT) visibility = TripDocumentVisibility.PRIVATE;

        UUID activityId = details.getActivityId();
        if (activityId != null) {
            activities.findById(activityId)
                    .filter(activity -> document.getTripId().equals(activity.getTripId()))
                    .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Activity not found"));
        }
        document.setType(type.name());
        document.setTitle(cut(title, 200));
        document.setNote(cut(text(details.getNote()), 500));
        document.setDocumentDate(parseDate(details.getDocumentDate()));
        document.setDocumentTime(parseTime(details.getDocumentTime()));
        document.setActivityId(activityId);
        document.setDayNumber(activityId == null ? details.getDayNumber() : null);
        document.setVisibility(visibility.name());
        document.setCode(Boolean.TRUE.equals(details.getCode()));
    }

    /** The file's real type from its first bytes; the client's content type is not trusted. */
    static String sniffContentType(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return null;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        if (new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
            return "application/pdf";
        }
        return null;
    }

    private static TripDocumentType parseType(String value) {
        try {
            return value == null ? TripDocumentType.OTHER : TripDocumentType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Unknown document type: " + value);
        }
    }

    private static TripDocumentVisibility parseVisibility(String value) {
        try {
            return value == null ? TripDocumentVisibility.PRIVATE
                    : TripDocumentVisibility.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "Unknown visibility: " + value);
        }
    }

    private static LocalDate parseDate(String value) {
        String text = text(value);
        if (text == null) return null;
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "documentDate must be yyyy-MM-dd");
        }
    }

    private static LocalTime parseTime(String value) {
        String text = text(value);
        if (text == null) return null;
        try {
            return LocalTime.parse(text, TIME);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "documentTime must be HH:mm");
        }
    }

    /** The name shown in the app; any path the client sent is dropped. */
    static String fileName(String original) {
        String name = text(original);
        if (name == null) return null;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        return cut(text(name.substring(slash + 1)), 255);
    }

    // --- storage after the transaction ------------------------------------------------------

    private void afterCommit(List<String> keys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteFiles(keys);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteFiles(keys);
            }
        });
    }

    private void afterRollback(List<String> keys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) deleteFiles(keys);
            }
        });
    }

    private void deleteFiles(List<String> keys) {
        try {
            storage.deleteObjectKeys(keys);
        } catch (RuntimeException e) {
            // The rows are gone; a file left behind is unreadable without the key and is
            // collected by the orphan sweep once no row names it.
            log.warn("Trip documents: {} file(s) could not be deleted from storage: {}", keys.size(), e.getMessage());
        }
    }

    // --- responses ---------------------------------------------------------------------------

    private TripDocument reload(UUID tripId, UUID documentId) {
        return documents.findById(tripId, documentId).orElseThrow(TripDocumentServiceImpl::notFound);
    }

    private Map<UUID, User> people(List<TripDocument> list) {
        Map<UUID, User> people = new HashMap<>();
        List<UUID> ids = list.stream().map(TripDocument::getOwnerId).filter(Objects::nonNull).distinct().toList();
        if (!ids.isEmpty()) {
            for (User user : users.findByIds(ids)) people.put(user.getId(), user);
        }
        return people;
    }

    private User author(UUID userId) {
        return users.findByIds(List.of(userId)).stream().findFirst().orElse(null);
    }

    private static TripDocumentResponse response(TripDocument document, User owner, UUID viewerId) {
        return TripDocumentResponse.builder()
                .id(document.getId())
                .tripId(document.getTripId())
                .type(document.getType())
                .title(document.getTitle())
                .note(document.getNote())
                .documentDate(document.getDocumentDate() == null ? null : document.getDocumentDate().toString())
                .documentTime(document.getDocumentTime() == null ? null : document.getDocumentTime().format(TIME))
                .activityId(document.getActivityId())
                .dayNumber(document.getDayNumber())
                .visibility(document.getVisibility())
                .code(document.isCode())
                .contentType(document.getContentType())
                .fileName(document.getFileName())
                .sizeBytes(document.getSizeBytes())
                .owner(owner == null ? null : UserResponse.builder()
                        .id(owner.getId())
                        .fullName(owner.getFullName())
                        .avatarUrl(owner.getAvatarUrl())
                        .build())
                .mine(viewerId.equals(document.getOwnerId()))
                .createdAt(document.getCreatedAt())
                .updatedAt(document.getUpdatedAt())
                .build();
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorConstant.NOT_FOUND, "Document not found");
    }

    private static String text(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String cut(String value, int max) {
        if (value == null || value.length() <= max) return value;
        return value.substring(0, max);
    }
}
