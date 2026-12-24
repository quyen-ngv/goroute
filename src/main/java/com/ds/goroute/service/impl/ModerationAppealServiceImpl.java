package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CreateModerationAppealRequest;
import com.ds.goroute.dto.request.DecideModerationAppealRequest;
import com.ds.goroute.dto.response.AdminModerationAppealResponse;
import com.ds.goroute.dto.response.ModerationAppealResponse;
import com.ds.goroute.dto.response.ModerationTakedownResponse;
import com.ds.goroute.entity.ContentTakedown;
import com.ds.goroute.entity.ModerationAppeal;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ModerationAppealRepository;
import com.ds.goroute.repository.ModerationFlagRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.HiddenImageService;
import com.ds.goroute.service.ModerationAppealService;
import com.ds.goroute.service.moderation.ModerationNotifier;
import com.ds.goroute.service.trip.PublicTripRankingCache;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationAppealStatus;
import com.ds.goroute.type.TakedownReason;
import com.ds.goroute.utils.JsonUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ModerationAppealServiceImpl implements ModerationAppealService {

    private static final int MAX_PAGE_SIZE = 100;

    private final ModerationFlagRepository flagRepository;
    private final ModerationAppealRepository appealRepository;
    private final UserRepository userRepository;
    private final BusinessConfigService config;
    private final BetaAccessService betaAccess;
    private final ModerationNotifier notifier;
    private final HiddenImageService hiddenImageService;
    private final PublicTripRankingCache publicTripRankingCache;

    @Override
    @Transactional(readOnly = true)
    public ModerationTakedownResponse takedownForAuthor(UUID userId, UUID takedownId) {
        ContentTakedown takedown = requireOwnTakedown(userId, takedownId);
        ModerationAppeal appeal = appealRepository.findByTakedownId(takedownId).orElse(null);
        return toAuthorResponse(takedown, appeal, appealsEnabled(userId));
    }

    @Override
    @Transactional
    public ModerationTakedownResponse appeal(UUID userId, UUID takedownId, CreateModerationAppealRequest request) {
        ContentTakedown takedown = requireOwnTakedown(userId, takedownId);
        if (!appealsEnabled(userId)) {
            throw new BusinessException(ErrorConstant.MODERATION_APPEALS_DISABLED, "Appeals are not available yet");
        }
        if (takedown.getRestoredAt() != null || Boolean.TRUE.equals(takedown.getContentDeleted())) {
            throw new BusinessException(ErrorConstant.MODERATION_APPEAL_NOT_ALLOWED,
                    "This content can no longer be appealed");
        }
        LocalDateTime now = LocalDateTime.now();
        ModerationAppeal appeal = ModerationAppeal.builder()
                .id(UUID.randomUUID())
                .takedownId(takedownId)
                .contentType(takedown.getContentType())
                .contentId(takedown.getContentId())
                .userId(userId)
                .message(request.getMessage().trim())
                .status(ModerationAppealStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build();
        if (appealRepository.insert(appeal) != 1) {
            throw new BusinessException(ErrorConstant.MODERATION_APPEAL_ALREADY_SUBMITTED,
                    "This content has already been appealed");
        }
        log.info("Appeal {} submitted against takedown {} by {}", appeal.getId(), takedownId, userId);
        return toAuthorResponse(takedown, appeal, true);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminModerationAppealResponse> queue(String status, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        List<ModerationAppeal> appeals = appealRepository.findQueue(status, safeSize, Math.max(0, page) * safeSize);
        if (appeals.isEmpty()) {
            return List.of();
        }
        Map<UUID, ContentTakedown> takedowns = flagRepository.findTakedownsByIds(
                        appeals.stream().map(ModerationAppeal::getTakedownId).distinct().toList()).stream()
                .collect(Collectors.toMap(ContentTakedown::getId, Function.identity(), (first, second) -> first));
        Map<UUID, User> users = userRepository.findByIds(
                        appeals.stream().map(ModerationAppeal::getUserId).distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (first, second) -> first));
        return appeals.stream()
                .map(appeal -> toAdminResponse(appeal, takedowns.get(appeal.getTakedownId()), users.get(appeal.getUserId())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countQueue(String status) {
        return appealRepository.countQueue(status);
    }

    @Override
    @Transactional
    public AdminModerationAppealResponse decide(UUID actorId, UUID appealId, DecideModerationAppealRequest request) {
        ModerationAppeal appeal = appealRepository.findById(appealId)
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Appeal not found"));
        ModerationAppealStatus decision = request.getStatus();
        String note = request.getNote() == null || request.getNote().isBlank() ? null : request.getNote().trim();
        if (decision == ModerationAppealStatus.PENDING) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "A decision must be RESTORED or UPHELD");
        }
        if (decision == ModerationAppealStatus.UPHELD && note == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                    "Keeping the content hidden needs a final note for the author");
        }
        ContentTakedown takedown = flagRepository.findTakedownById(appeal.getTakedownId())
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Takedown not found"));
        boolean restoring = decision == ModerationAppealStatus.RESTORED;
        if (restoring && Boolean.TRUE.equals(takedown.getContentDeleted())) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                    "The content was deleted and cannot be restored");
        }
        if (appealRepository.decide(appealId, decision.name(), note, actorId) != 1) {
            throw new BusinessException(ErrorConstant.ALREADY_PROCESSED, "This appeal was already decided");
        }
        if (restoring && takedown.getRestoredAt() == null) {
            restore(takedown, actorId);
        }
        notifier.appealDecided(appeal, takedown, restoring, note, actorId);
        log.info("Appeal {} decided {} by {}", appealId, decision, actorId);

        ModerationAppeal decided = appealRepository.findById(appealId).orElse(appeal);
        ContentTakedown current = flagRepository.findTakedownById(takedown.getId()).orElse(takedown);
        return toAdminResponse(decided, current, userRepository.findById(appeal.getUserId()).orElse(null));
    }

    /** The same side effects as the console's own "show again" for each kind of content. */
    private void restore(ContentTakedown takedown, UUID actorId) {
        flagRepository.restoreTakedown(takedown.getContentType().name(), takedown.getContentId(), actorId);
        if (takedown.getContentType() == ModeratedContentType.IMAGE) {
            hiddenImageService.reload();
        } else if (takedown.getContentType() == ModeratedContentType.TRIP) {
            publicTripRankingCache.invalidateAllAfterCommit();
        }
    }

    private ContentTakedown requireOwnTakedown(UUID userId, UUID takedownId) {
        // Somebody else's takedown is "not found": its existence is not theirs to learn.
        return flagRepository.findTakedownById(takedownId)
                .filter(takedown -> userId != null && userId.equals(takedown.getOwnerId()))
                .orElseThrow(() -> new BusinessException(ErrorConstant.NOT_FOUND, "Not found"));
    }

    private boolean appealsEnabled(UUID userId) {
        return config.getBoolean(BusinessConfigKey.MODERATION_APPEALS_ENABLED) || betaAccess.isBetaUser(userId);
    }

    static ModerationTakedownResponse toAuthorResponse(ContentTakedown takedown, ModerationAppeal appeal,
                                                      boolean appealsEnabled) {
        boolean restored = takedown.getRestoredAt() != null;
        boolean deleted = Boolean.TRUE.equals(takedown.getContentDeleted());
        return ModerationTakedownResponse.builder()
                .id(takedown.getId())
                .contentType(takedown.getContentType())
                .contentId(takedown.getContentId())
                .reasonCode(TakedownReason.resolve(takedown.getReasonCode(), takedown.getCategory()))
                .note(takedown.getAuthorNote())
                .automatic(takedown.getRemovedBy() == null)
                .removedAt(takedown.getRemovedAt())
                .restored(restored)
                .restoredAt(takedown.getRestoredAt())
                .contentDeleted(deleted)
                .content(content(takedown))
                .appeal(appeal == null ? null : ModerationAppealResponse.builder()
                        .id(appeal.getId())
                        .message(appeal.getMessage())
                        .status(appeal.getStatus())
                        .decisionNote(appeal.getDecisionNote())
                        .createdAt(appeal.getCreatedAt())
                        .reviewedAt(appeal.getReviewedAt())
                        .build())
                .appealsEnabled(appealsEnabled)
                .canAppeal(appealsEnabled && appeal == null && !restored && !deleted)
                .build();
    }

    private static AdminModerationAppealResponse toAdminResponse(ModerationAppeal appeal, ContentTakedown takedown,
                                                                User user) {
        AdminModerationAppealResponse.AdminModerationAppealResponseBuilder builder = AdminModerationAppealResponse.builder()
                .id(appeal.getId())
                .takedownId(appeal.getTakedownId())
                .contentType(appeal.getContentType())
                .contentId(appeal.getContentId())
                .userId(appeal.getUserId())
                .userName(user == null ? null : user.getFullName())
                .userEmail(user == null ? null : user.getEmail())
                .message(appeal.getMessage())
                .status(appeal.getStatus())
                .decisionNote(appeal.getDecisionNote())
                .reviewedBy(appeal.getReviewedBy())
                .reviewedAt(appeal.getReviewedAt())
                .createdAt(appeal.getCreatedAt());
        if (takedown != null) {
            builder.reasonCode(TakedownReason.resolve(takedown.getReasonCode(), takedown.getCategory()))
                    .category(takedown.getCategory())
                    .authorNote(takedown.getAuthorNote())
                    .internalReason(takedown.getReason())
                    .removedBy(takedown.getRemovedBy())
                    .removedAt(takedown.getRemovedAt())
                    .restoredAt(takedown.getRestoredAt())
                    .contentDeleted(Boolean.TRUE.equals(takedown.getContentDeleted()))
                    .content(content(takedown));
        }
        return builder.build();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> content(ContentTakedown takedown) {
        if (takedown.getContentSnapshot() == null || takedown.getContentSnapshot().isBlank()) {
            return Map.of();
        }
        Map<String, Object> content = JsonUtils.fromJson(takedown.getContentSnapshot(), Map.class);
        return content == null ? Map.of() : content;
    }
}
