package com.ds.goroute.service.tripdocument;

import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.type.BusinessConfigKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * How much one person may keep in a trip's document wallet. Every account gets the free limits
 * today. This is the one place a PRO limit goes once the owner decides the PRO perks
 * (.docs/PRO_PLAN_2026-12-14.md): read the person's plan here and return a larger number; no
 * caller changes. There is no paywall on purpose.
 */
@Component
@RequiredArgsConstructor
public class TripDocumentLimits {

    private final BusinessConfigService config;

    /** Documents {@code userId} may keep in one trip. */
    public int maxPerTrip(UUID userId) {
        return config.getInt(BusinessConfigKey.TRIP_DOCUMENTS_FREE_MAX_PER_TRIP);
    }

    /** Largest file {@code userId} may add, in bytes. */
    public long maxFileBytes(UUID userId) {
        return config.getInt(BusinessConfigKey.TRIP_DOCUMENTS_MAX_FILE_MB) * 1024L * 1024L;
    }
}
