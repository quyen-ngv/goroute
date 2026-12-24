package com.ds.goroute.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** GET /v1/api/trips/{tripId}/documents: what the caller sees and how much more they may add. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripDocumentListResponse {
    /** TRIP_DOCUMENTS/ENABLED, or the caller is a beta user. Off: no adding; existing documents still listed. */
    private boolean enabled;
    /** Documents the caller may keep in this trip, and how many they keep now. */
    private int maxPerTrip;
    private int usedCount;
    private long maxFileBytes;
    /** The caller's own documents and the members' shared ones, by document date. */
    private List<TripDocumentResponse> documents;
}
