package com.ds.goroute.service.google;

import com.ds.goroute.dto.request.StartGoogleProfileImportRequest;
import com.ds.goroute.entity.GoogleProfileImport;
import com.ds.goroute.entity.GoogleProfileImportItem;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.GoogleProfileImportMapper;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.thirdparty.scrape.GoogleProfileReviewsResponse;
import com.ds.goroute.thirdparty.scrape.ScrapeServiceClient;
import com.ds.goroute.type.GoogleProfileImportStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoogleProfileImportServiceTest {

    private final GoogleProfileImportMapper mapper = mock(GoogleProfileImportMapper.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ScrapeServiceClient scraper = mock(ScrapeServiceClient.class);
    private final GoogleProfileImportService service =
            new GoogleProfileImportService(mapper, users, scraper, mock(GoogleReviewCheckinCreator.class));

    @Test
    void aPersonsOwnAccountNeedsTheirConsent() {
        User user = User.builder().id(UUID.randomUUID()).username("lan").accountStatus("ACTIVE").managedByAdmin(false).build();
        when(users.findByUsername("lan")).thenReturn(Optional.of(user));
        StartGoogleProfileImportRequest request = new StartGoogleProfileImportRequest();
        request.setUsername("lan");

        assertThatThrownBy(() -> service.start(UUID.randomUUID(), request)).isInstanceOf(BusinessException.class);
        verify(mapper, never()).insert(any());

        request.setOwnerConsent(true);
        when(mapper.findById(any())).thenReturn(GoogleProfileImport.builder().status(GoogleProfileImportStatus.READY).build());
        assertThat(service.start(UUID.randomUUID(), request).getStatus()).isEqualTo(GoogleProfileImportStatus.READY);
        verify(mapper).insert(any());
    }

    @Test
    void reviewsOfAnotherProfileAreRefused() {
        UUID importId = UUID.randomUUID();
        when(mapper.findById(importId)).thenReturn(GoogleProfileImport.builder().id(importId).contributorId("111").build());
        when(scraper.parseProfileReviews("x")).thenReturn(new GoogleProfileReviewsResponse(
                new GoogleProfileReviewsResponse.Profile("222", "Someone else", 5), List.of(item(OffsetDateTime.now(), null))));

        assertThatThrownBy(() -> service.addAnswer(importId, "x")).isInstanceOf(BusinessException.class);
        verify(mapper, never()).insertItem(any());
    }

    @Test
    void aVisitOverTenYearsAgoCannotBeImported() {
        LocalDateTime oldest = LocalDateTime.now().minusYears(10);
        GoogleProfileImportItem old = GoogleProfileImportService.toItem(UUID.randomUUID(),
                item(OffsetDateTime.now().minusYears(11), null), oldest);
        GoogleProfileImportItem recent = GoogleProfileImportService.toItem(UUID.randomUUID(),
                item(OffsetDateTime.now().minusYears(1), "FEW_PLACE_REVIEWS"), oldest);

        assertThat(old.getSkipReason()).isEqualTo("TOO_OLD");
        assertThat(recent.getSkipReason()).isEqualTo("FEW_PLACE_REVIEWS");
    }

    @Test
    void onlyGooglesPhotoHostIsFetched() {
        assertThat(GoogleReviewCheckinCreator.isGooglePhoto("https://lh3.googleusercontent.com/a=s2048")).isTrue();
        assertThat(GoogleReviewCheckinCreator.isGooglePhoto("http://lh3.googleusercontent.com/a")).isFalse();
        assertThat(GoogleReviewCheckinCreator.isGooglePhoto("https://googleusercontent.com.evil.test/a")).isFalse();
        assertThat(GoogleReviewCheckinCreator.isGooglePhoto("not a url")).isFalse();
    }

    @Test
    void aLongReviewIdStillGivesAShortStableKey() {
        String id = "x".repeat(200);
        assertThat(GoogleReviewCheckinCreator.idempotencyKey(id)).hasSizeLessThanOrEqualTo(120)
                .isEqualTo(GoogleReviewCheckinCreator.idempotencyKey(id));
        assertThat(GoogleReviewCheckinCreator.idempotencyKey("abc")).isEqualTo("gmaps:abc");
    }

    private static GoogleProfileReviewsResponse.Item item(OffsetDateTime visitedAt, String skipReason) {
        return new GoogleProfileReviewsResponse.Item("r1", "ChIJabc", "0x1:0x2", null, "Phở Thìn", null,
                BigDecimal.ONE, BigDecimal.ONE, 100, List.of("Restaurant"), "FOOD", 5, "Ngon", visitedAt,
                List.of("https://lh3.googleusercontent.com/a=s2048"), skipReason);
    }
}
