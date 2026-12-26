package com.ds.goroute.service;

import com.ds.goroute.dto.request.AiTripDestinationRequest;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Puts the destinations of an AI trip request in the order they are travelled. The worker plans
 * one city a day and rejects a list that goes back in time; app builds that let the traveller
 * date the stops freely still send such lists.
 */
final class AiTripStays {
    private AiTripStays() {}

    /**
     * The destinations sorted by start date. When one lies inside another (Hanoi 1-3 with Ha Giang
     * on 2), the outer one is split around it: Hanoi 1, Ha Giang 2, Hanoi 3. Lists that only share
     * a handover day keep their dates; the worker gives that day to one of the two.
     * Every destination must have dates, the end not before the start.
     */
    static List<AiTripDestinationRequest> inTravelOrder(List<AiTripDestinationRequest> destinations) {
        List<AiTripDestinationRequest> sorted = new ArrayList<>(destinations);
        sorted.sort(Comparator.comparing(AiTripDestinationRequest::getStartDate));
        List<AiTripDestinationRequest> stays = hasNestedStay(sorted) ? splitByDay(sorted) : sorted;
        List<AiTripDestinationRequest> ordered = new ArrayList<>(stays.size());
        for (AiTripDestinationRequest stay : stays) {
            ordered.add(copy(stay, stay.getStartDate(), stay.getEndDate(), ordered.size()));
        }
        return ordered;
    }

    private static boolean hasNestedStay(List<AiTripDestinationRequest> sorted) {
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).getEndDate().isBefore(sorted.get(i - 1).getEndDate())) return true;
        }
        return false;
    }

    /** One stay per run of days with the same owner. */
    private static List<AiTripDestinationRequest> splitByDay(List<AiTripDestinationRequest> sorted) {
        LocalDate last = sorted.stream().map(AiTripDestinationRequest::getEndDate).max(Comparator.naturalOrder()).orElseThrow();
        List<AiTripDestinationRequest> stays = new ArrayList<>();
        AiTripDestinationRequest current = null;
        LocalDate currentStart = null;
        for (LocalDate day = sorted.get(0).getStartDate(); !day.isAfter(last.plusDays(1)); day = day.plusDays(1)) {
            AiTripDestinationRequest owner = ownerOf(day, sorted);
            if (owner == current) continue;
            if (current != null) stays.add(copy(current, currentStart, day.minusDays(1), null));
            current = owner;
            currentStart = day;
        }
        return stays;
    }

    /** The destination reached last by that day; of two reached together, the shorter visit. Null on a free day. */
    private static AiTripDestinationRequest ownerOf(LocalDate day, List<AiTripDestinationRequest> sorted) {
        AiTripDestinationRequest owner = null;
        for (AiTripDestinationRequest d : sorted) {
            if (day.isBefore(d.getStartDate()) || day.isAfter(d.getEndDate())) continue;
            if (owner == null || d.getStartDate().isAfter(owner.getStartDate())
                    || !d.getEndDate().isAfter(owner.getEndDate())) {
                owner = d;
            }
        }
        return owner;
    }

    private static AiTripDestinationRequest copy(AiTripDestinationRequest d, LocalDate start, LocalDate end, Integer orderIndex) {
        return AiTripDestinationRequest.builder().name(d.getName()).locationImageId(d.getLocationImageId())
                .latitude(d.getLatitude()).longitude(d.getLongitude())
                .startDate(start).endDate(end).orderIndex(orderIndex).build();
    }
}
