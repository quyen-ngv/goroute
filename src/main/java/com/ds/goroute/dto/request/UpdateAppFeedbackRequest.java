package com.ds.goroute.dto.request;

import com.ds.goroute.type.AppFeedbackStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** PATCH /v1/api/admin/app-feedback/{id}: the operator's status and note, both written as sent. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateAppFeedbackRequest {

    @NotNull
    private AppFeedbackStatus status;

    /** Blank clears the note. */
    @Size(max = 1000)
    private String adminNote;
}
