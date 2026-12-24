package com.ds.goroute.service.moderation;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.CreateModerationAppealRequest;
import com.ds.goroute.dto.request.DecideModerationAppealRequest;
import com.ds.goroute.dto.response.ModerationTakedownResponse;
import com.ds.goroute.entity.ContentTakedown;
import com.ds.goroute.entity.ModerationAppeal;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ModerationAppealRepository;
import com.ds.goroute.repository.ModerationFlagRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.HiddenImageService;
import com.ds.goroute.service.impl.ModerationAppealServiceImpl;
import com.ds.goroute.service.trip.PublicTripRankingCache;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationAppealStatus;
import com.ds.goroute.type.ModerationCategory;
import com.ds.goroute.type.TakedownReason;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModerationAppealServiceImplTest {

    private final ModerationFlagRepository flags = mock(ModerationFlagRepository.class);
    private final ModerationAppealRepository appeals = mock(ModerationAppealRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final BusinessConfigService config = mock(BusinessConfigService.class);
    private final BetaAccessService beta = mock(BetaAccessService.class);
    private final ModerationNotifier notifier = mock(ModerationNotifier.class);
    private final HiddenImageService hiddenImages = mock(HiddenImageService.class);
    private final PublicTripRankingCache tripCache = mock(PublicTripRankingCache.class);

    private final ModerationAppealServiceImpl service = new ModerationAppealServiceImpl(
            flags, appeals, users, config, beta, notifier, hiddenImages, tripCache);

    private final UUID owner = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();
    private ContentTakedown takedown;

    @BeforeEach
    void setUp() {
        takedown = ContentTakedown.builder()
                .id(UUID.randomUUID())
                .contentType(ModeratedContentType.CHECKIN)
                .contentId(UUID.randomUUID())
                .ownerId(owner)
                .category(ModerationCategory.SPAM)
                .reasonCode(TakedownReason.SPAM)
                .authorNote("Link quảng cáo")
                .contentSnapshot("{\"text\":\"Mua ngay\"}")
                .contentDeleted(false)
                .removedBy(admin)
                .removedAt(LocalDateTime.now())
                .build();
        when(flags.findTakedownById(takedown.getId())).thenReturn(Optional.of(takedown));
        when(appeals.findByTakedownId(takedown.getId())).thenReturn(Optional.empty());
        when(users.findById(any())).thenReturn(Optional.empty());
    }

    @Test
    void theAuthorSeesWhatWasHiddenAndWhy() {
        ModerationTakedownResponse response = service.takedownForAuthor(owner, takedown.getId());

        assertThat(response.getReasonCode()).isEqualTo(TakedownReason.SPAM);
        assertThat(response.getNote()).isEqualTo("Link quảng cáo");
        assertThat(response.getContent()).containsEntry("text", "Mua ngay");
        assertThat(response.isAutomatic()).isFalse();
    }

    @Test
    void someoneElsesTakedownIsNotFound() {
        assertCode(() -> service.takedownForAuthor(UUID.randomUUID(), takedown.getId()), ErrorConstant.NOT_FOUND);
    }

    @Test
    void theReasonIsShownEvenWhileAppealsAreOff() {
        ModerationTakedownResponse response = service.takedownForAuthor(owner, takedown.getId());

        assertThat(response.isAppealsEnabled()).isFalse();
        assertThat(response.isCanAppeal()).isFalse();
    }

    @Test
    void appealingIsRefusedWhileTheFlagIsOff() {
        assertCode(() -> service.appeal(owner, takedown.getId(), appealRequest()), ErrorConstant.MODERATION_APPEALS_DISABLED);
        verify(appeals, never()).insert(any());
    }

    @Test
    void aBetaUserCanAppealWithTheFlagOff() {
        when(beta.isBetaUser(owner)).thenReturn(true);
        when(appeals.insert(any())).thenReturn(1);

        ModerationTakedownResponse response = service.appeal(owner, takedown.getId(), appealRequest());

        assertThat(response.getAppeal().getStatus()).isEqualTo(ModerationAppealStatus.PENDING);
        assertThat(response.getAppeal().getMessage()).isEqualTo("Đây là review thật");
        assertThat(response.isCanAppeal()).isFalse();
    }

    @Test
    void aSecondAppealIsRefused() {
        enableAppeals();
        when(appeals.insert(any())).thenReturn(0);

        assertCode(() -> service.appeal(owner, takedown.getId(), appealRequest()),
                ErrorConstant.MODERATION_APPEAL_ALREADY_SUBMITTED);
    }

    @Test
    void deletedOrRestoredContentCannotBeAppealed() {
        enableAppeals();
        takedown.setContentDeleted(true);
        assertCode(() -> service.appeal(owner, takedown.getId(), appealRequest()), ErrorConstant.MODERATION_APPEAL_NOT_ALLOWED);

        takedown.setContentDeleted(false);
        takedown.setRestoredAt(LocalDateTime.now());
        assertCode(() -> service.appeal(owner, takedown.getId(), appealRequest()), ErrorConstant.MODERATION_APPEAL_NOT_ALLOWED);
    }

    @Test
    void keepingContentHiddenNeedsAFinalNote() {
        ModerationAppeal appeal = pendingAppeal();

        assertCode(() -> service.decide(admin, appeal.getId(), decision(ModerationAppealStatus.UPHELD, "  ")),
                ErrorConstant.INVALID_PARAMETERS);
        verify(appeals, never()).decide(any(), anyString(), any(), any());
    }

    @Test
    void restoringLiftsTheTakedownAndTellsTheAuthor() {
        ModerationAppeal appeal = pendingAppeal();
        when(appeals.decide(appeal.getId(), "RESTORED", null, admin)).thenReturn(1);

        service.decide(admin, appeal.getId(), decision(ModerationAppealStatus.RESTORED, null));

        verify(flags).restoreTakedown("CHECKIN", takedown.getContentId(), admin);
        verify(notifier).appealDecided(eq(appeal), eq(takedown), eq(true), eq(null), eq(admin));
    }

    @Test
    void upholdingKeepsItHiddenAndSendsTheNote() {
        ModerationAppeal appeal = pendingAppeal();
        when(appeals.decide(appeal.getId(), "UPHELD", "Ảnh chụp lại từ trang khác", admin)).thenReturn(1);

        service.decide(admin, appeal.getId(), decision(ModerationAppealStatus.UPHELD, "Ảnh chụp lại từ trang khác"));

        verify(flags, never()).restoreTakedown(anyString(), any(), any());
        verify(notifier).appealDecided(eq(appeal), eq(takedown), eq(false), eq("Ảnh chụp lại từ trang khác"), eq(admin));
    }

    @Test
    void deletedContentCannotBeRestored() {
        ModerationAppeal appeal = pendingAppeal();
        takedown.setContentDeleted(true);

        assertCode(() -> service.decide(admin, appeal.getId(), decision(ModerationAppealStatus.RESTORED, null)),
                ErrorConstant.INVALID_PARAMETERS);
    }

    @Test
    void anAppealIsDecidedOnlyOnce() {
        ModerationAppeal appeal = pendingAppeal();
        when(appeals.decide(any(), anyString(), any(), any())).thenReturn(0);

        assertCode(() -> service.decide(admin, appeal.getId(), decision(ModerationAppealStatus.RESTORED, null)),
                ErrorConstant.ALREADY_PROCESSED);
        verify(notifier, never()).appealDecided(any(), any(), eq(true), any(), any());
    }

    private void enableAppeals() {
        when(config.getBoolean(BusinessConfigKey.MODERATION_APPEALS_ENABLED)).thenReturn(true);
    }

    private ModerationAppeal pendingAppeal() {
        ModerationAppeal appeal = ModerationAppeal.builder()
                .id(UUID.randomUUID())
                .takedownId(takedown.getId())
                .contentType(takedown.getContentType())
                .contentId(takedown.getContentId())
                .userId(owner)
                .message("Đây là review thật")
                .status(ModerationAppealStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .build();
        when(appeals.findById(appeal.getId())).thenReturn(Optional.of(appeal));
        return appeal;
    }

    private static CreateModerationAppealRequest appealRequest() {
        CreateModerationAppealRequest request = new CreateModerationAppealRequest();
        request.setMessage("  Đây là review thật ");
        return request;
    }

    private static DecideModerationAppealRequest decision(ModerationAppealStatus status, String note) {
        DecideModerationAppealRequest request = new DecideModerationAppealRequest();
        request.setStatus(status);
        request.setNote(note);
        return request;
    }

    private static void assertCode(ThrowingCallable call, int code) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getError().getCode())
                .isEqualTo(code);
    }
}
