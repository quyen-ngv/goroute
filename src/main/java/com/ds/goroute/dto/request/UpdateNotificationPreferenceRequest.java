package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotNull;

public record UpdateNotificationPreferenceRequest(
        @NotNull(message = "pushEnabled is required") Boolean pushEnabled) {
}
