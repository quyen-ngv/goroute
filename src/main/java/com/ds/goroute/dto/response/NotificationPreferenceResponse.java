package com.ds.goroute.dto.response;

import com.ds.goroute.type.NotificationGroup;

/** Whether one kind of notification is pushed to the person's devices. */
public record NotificationPreferenceResponse(NotificationGroup group, boolean pushEnabled) {
}
