package com.ds.goroute.dto.request;

import com.ds.goroute.type.PlaceEditField;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Which of Google's values replace the catalogue's, for one place or a selection. */
@Data
public class ApplyGooglePlaceChecksRequest {

    @NotEmpty
    @Size(max = 100)
    private List<@NotNull UUID> placeIds;

    @NotEmpty
    private Set<@NotNull PlaceEditField> fields;

    /** Also replaces fields locked by an approved edit suggestion. Off unless asked for. */
    private boolean includeLocked;
}
