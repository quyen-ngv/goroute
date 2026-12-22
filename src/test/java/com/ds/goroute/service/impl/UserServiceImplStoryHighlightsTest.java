package com.ds.goroute.service.impl;

import com.ds.goroute.dto.ProfileStoryHighlight;
import com.ds.goroute.dto.request.UpdateProfileRequest;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.PlaceContributionMapper;
import com.ds.goroute.repository.RefreshTokenRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.repository.UserCheckinRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.repository.UserReviewRepository;
import com.ds.goroute.service.FileUploadService;
import com.ds.goroute.service.ImageStorageCleanupService;
import com.ds.goroute.service.StorageService;
import com.ds.goroute.service.TrackService;
import com.ds.goroute.service.UserDeviceService;
import com.ds.goroute.service.UserGuideService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Story highlight overrides: well-formed keys only, covers from the owner's own check-ins. */
@ExtendWith(MockitoExtension.class)
class UserServiceImplStoryHighlightsTest {

    @Mock private UserRepository users;
    @Mock private RefreshTokenRepository refreshTokens;
    @Mock private UserGuideService guides;
    @Mock private UserReviewRepository reviews;
    @Mock private TripRepository trips;
    @Mock private PlaceContributionMapper contributions;
    @Mock private StorageService storage;
    @Mock private FileUploadService uploads;
    @Mock private ImageStorageCleanupService imageCleanup;
    @Mock private UserDeviceService devices;
    @Mock private TrackService tracks;
    @Mock private UserCheckinRepository checkins;

    @InjectMocks private UserServiceImpl service;

    private final UUID owner = UUID.randomUUID();

    @Test
    void storesOwnCoverAndNameAndDropsBadKeys() {
        when(users.findById(owner)).thenReturn(Optional.of(User.builder().id(owner).build()));
        when(users.ownsCheckinPhoto(owner, "https://cdn/a.jpg")).thenReturn(true);
        Map<String, ProfileStoryHighlight> input = new LinkedHashMap<>();
        input.put("region:12", new ProfileStoryHighlight("  Đà Lạt  ", "https://cdn/a.jpg"));
        input.put("province:48", new ProfileStoryHighlight(" ", null));
        input.put("evil key", new ProfileStoryHighlight("x", null));

        service.updateProfile(owner, UpdateProfileRequest.builder().storyHighlights(input).build());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).updateById(saved.capture());
        assertThat(saved.getValue().getStoryHighlights())
                .isEqualTo("{\"region:12\":{\"name\":\"Đà Lạt\",\"coverUrl\":\"https://cdn/a.jpg\"}}");
        assertThat(service.getProfile(owner).getStoryHighlights().get("region:12").getName())
                .isEqualTo("Đà Lạt");
    }

    @Test
    void refusesACoverThatIsNotTheOwnersCheckinPhoto() {
        when(users.findById(owner)).thenReturn(Optional.of(User.builder().id(owner).build()));
        when(users.ownsCheckinPhoto(owner, "https://elsewhere/x.jpg")).thenReturn(false);

        assertThatThrownBy(() -> service.updateProfile(owner, UpdateProfileRequest.builder()
                .storyHighlights(Map.of("region:1", new ProfileStoryHighlight(null, "https://elsewhere/x.jpg")))
                .build()))
                .isInstanceOf(BusinessException.class);
        verify(users, never()).updateById(any());
    }
}
