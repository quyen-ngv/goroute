package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.CheckinLocationSource;
import com.ds.goroute.type.CheckinMediaType;
import com.ds.goroute.type.CheckinPhotoSource;
import com.ds.goroute.type.CheckinFrameStyle;
import com.ds.goroute.type.CheckinPlaceKind;
import com.ds.goroute.type.ContentVisibility;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * One submission of the check-in flow: place, photos, thoughts, and optionally a rating.
 *
 * <p>Notably absent: any verification flag and any reward figure. Both are computed on the
 * server from what it can actually check, because a badge or a score the client can set is
 * one the client can invent.
 */
@Data
public class CreateUserCheckinRequest {

    /**
     * Client-generated key for this composition. Sending it twice -- a double tap, a
     * retry, a flaky connection -- returns the check-in that already exists rather than
     * creating a second one. It does not stop the same person checking in at the same
     * place again later: that is a new moment and carries a new key.
     */
    @NotBlank(message = "An idempotency key is required")
    @Size(max = 120)
    private String idempotencyKey;

    /** Set when the spot is already in the catalogue. */
    private UUID placeId;

    /** Set when checking in against an item of the trip in progress. */
    private UUID tripId;
    private UUID activityId;

    @NotBlank(message = "A location name is required")
    @Size(max = 300)
    @ModeratedText(contentType = ModeratedContentType.CHECKIN, visibility = ModerationVisibility.PUBLIC)
    private String locationName;

    /** The author's own name for the spot; sits beside the administrative name, never replaces it. */
    @Size(max = 300)
    @ModeratedText(contentType = ModeratedContentType.CHECKIN, visibility = ModerationVisibility.PUBLIC)
    private String customName;

    @NotNull(message = "Latitude is required")
    @DecimalMin(value = "-90.0")
    @DecimalMax(value = "90.0")
    private BigDecimal latitude;

    @NotNull(message = "Longitude is required")
    @DecimalMin(value = "-180.0")
    @DecimalMax(value = "180.0")
    private BigDecimal longitude;

    @DecimalMin(value = "0.0")
    private BigDecimal accuracyMeters;

    @Size(max = 150)
    private String ward;

    @Size(max = 150)
    private String district;

    @Size(max = 150)
    private String province;

    @Size(max = 10)
    private String provinceCode;

    @NotNull(message = "How the location was resolved is required")
    private CheckinLocationSource locationSource;

    /** Set when this check-in is fulfilling a quest checkpoint's required check-in (D13). */
    private UUID questRunId;
    private UUID questCheckpointId;

    /**
     * Set when the check-in is made at a published local event (epic 17). The location fields
     * carry the venue; an event that is gone by the time this arrives is simply not linked.
     */
    private UUID localEventId;

    @Size(max = 5000)
    @ModeratedText(contentType = ModeratedContentType.CHECKIN, visibility = ModerationVisibility.PUBLIC)
    private String caption;

    /** Optional. The frame the photos are shown in; absent shows them plainly. */
    private CheckinFrameStyle frameStyle;

    /**
     * Optional. What kind of spot it is, for a spot not in the catalogue, so the Feed's
     * place-kind chips can find the post. Ignored when the check-in resolves to a catalogue
     * place, whose own kind applies.
     */
    private CheckinPlaceKind placeKind;

    /** Optional. An active track of the music catalogue played with the post (V282). */
    private UUID musicTrackId;

    /** Optional, for a video with music: true plays only the music; absent or false mixes in the clip's sound. */
    private Boolean muteVideoSound;

    /**
     * The day of the visit, for someone posting after they got home. Absent means now.
     *
     * <p>It never stands in for GPS: a check-in composed days later is still measured
     * against where the phone is now, so it lands UNVERIFIED like any other distant one.
     */
    private LocalDateTime visitedAt;

    /**
     * The people who were there with the author ("Đi cùng", V315): trip members or people the
     * author follows / is followed by. Null or empty tags nobody.
     */
    @Size(max = 20)
    private List<UUID> companionUserIds;

    /** Optional. A check-in without a rating is a perfectly ordinary check-in. */
    @Min(1)
    @Max(5)
    private Integer overallRating;

    @Min(1) @Max(5) private Integer foodRating;
    @Min(1) @Max(5) private Integer priceRating;
    @Min(1) @Max(5) private Integer ambianceRating;
    @Min(1) @Max(5) private Integer serviceRating;

    /**
     * Check-ins are public in the current product. The field remains in the contract so
     * an "only me" mode can be introduced later without another payload migration.
     */
    private ContentVisibility visibility = ContentVisibility.PUBLIC;

    @NotEmpty(message = "A check-in needs at least one photo")
    @Valid
    private List<CheckinPhotoInput> photos;

    /** One photo, already uploaded through the shared upload door. */
    @Data
    public static class CheckinPhotoInput {

        @NotBlank(message = "A photo URL is required")
        @Size(max = 1000)
        private String url;

        /**
         * Which flow produced the photo. The app sets it from the path the file took, not
         * from anything the author chose, and the server independently refuses a gallery
         * photo when the plan does not allow one.
         */
        @NotNull(message = "The photo source is required")
        private CheckinPhotoSource source;

        /**
         * Absent means IMAGE, which is what every app before video sends. A VIDEO must be
         * the only item of its check-in, uploaded through {@code POST /checkins/videos}.
         */
        private CheckinMediaType mediaType;

        /** The still frame of a video, uploaded as an ordinary image. Required for a VIDEO. */
        @Size(max = 1000)
        private String thumbnailUrl;

        /** Length of a video as the app measured it; display only. */
        @Min(0)
        @Max(3600)
        private Integer durationSeconds;

        /**
         * When the device says the photo was taken. Reference information only: device
         * clocks and embedded metadata are editable, so this never decides verification.
         */
        private LocalDateTime capturedAt;

        /**
         * Words about this one photo, shown as the reader swipes to it.
         *
         * <p>Moderated exactly like the check-in caption: text that reaches other
         * people goes through the same filter wherever it was typed, or the shorter
         * field becomes the obvious way around it.
         */
        @Size(max = 200)
        @ModeratedText(contentType = ModeratedContentType.CHECKIN, visibility = ModerationVisibility.PUBLIC)
        private String title;

        @Size(max = 2000)
        @ModeratedText(contentType = ModeratedContentType.CHECKIN, visibility = ModerationVisibility.PUBLIC)
        private String description;

        private BigDecimal latitude;
        private BigDecimal longitude;
        private BigDecimal accuracyMeters;

        /**
         * Optional. The camera filter and frame the photo was taken with. Only the format is
         * checked: the app's bundled looks have no row on the server. On an edit, absent keeps
         * the keys of a photo whose URL is unchanged, so an older app cannot wipe them.
         */
        @Size(max = CameraLookKeys.MAX_LENGTH)
        @Pattern(regexp = CameraLookKeys.PATTERN, message = "filterKey must be lowercase snake_case")
        private String filterKey;

        @Size(max = CameraLookKeys.MAX_LENGTH)
        @Pattern(regexp = CameraLookKeys.PATTERN, message = "frameKey must be lowercase snake_case")
        private String frameKey;

        /**
         * Optional. The photo's pixel size as shown (EXIF orientation applied), or a video's frame
         * size, measured by the app so cards can reserve the shape before the photo loads. Display
         * only. On an edit, absent keeps the size of a photo whose URL is unchanged.
         */
        @Min(1)
        @Max(100000)
        private Integer width;

        @Min(1)
        @Max(100000)
        private Integer height;
    }
}
