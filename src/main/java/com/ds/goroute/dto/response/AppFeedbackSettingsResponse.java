package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * GET /v1/api/app-feedback/settings: the effective answers for this person (flags with the beta
 * bypass already applied) and the prompt thresholds, so the app keeps no copy of either.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppFeedbackSettingsResponse {
    /** The in-app form; false means the Settings row keeps opening the external link. */
    private boolean formEnabled;
    /** The smart prompt after a good moment. */
    private boolean promptEnabled;
    private int promptMinInstallDays;
    private int promptCooldownDays;
    private int promptMaxDismissals;
    private int promptCheckinMilestone;
    /** The person's last RATING on any device; the cooldown counts from it too. */
    private LocalDateTime lastRatedAt;
}
