package com.ds.goroute.dto.request;

import com.ds.goroute.annotations.ModeratedText;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.ModerationVisibility;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The user's own note on a saved place; blank or null takes the note off. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SavedPlaceNoteRequest {

    /** saved_place_marks.note is VARCHAR(500). */
    public static final int MAX_NOTE_LENGTH = 500;

    @Size(max = MAX_NOTE_LENGTH)
    @ModeratedText(contentType = ModeratedContentType.USER_PLACE, visibility = ModerationVisibility.PRIVATE)
    private String note;
}
