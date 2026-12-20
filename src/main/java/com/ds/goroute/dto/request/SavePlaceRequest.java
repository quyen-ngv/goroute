package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SavePlaceRequest {
    
    @NotBlank(message = "Place ID is required")
    private String placeId;

    private String itemType;
    
    @NotBlank(message = "Name is required")
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PUBLIC)
    private String name;
    
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PUBLIC)
    private String address;
    private Double lat;
    private Double lng;
    /** saved_places.category is VARCHAR(50). */
    @Size(max = 50)
    private String category;
    private Double rating;
    private String photoUrl;
    private List<String> tags;
    /** The user's own note on the place (saved_place_marks.note); blank leaves the note as it is. */
    @Size(max = SavedPlaceNoteRequest.MAX_NOTE_LENGTH)
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PRIVATE)
    private String note;
}
