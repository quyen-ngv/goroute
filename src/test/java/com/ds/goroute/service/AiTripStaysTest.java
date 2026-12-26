package com.ds.goroute.service;

import com.ds.goroute.dto.request.AiTripDestinationRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AiTripStaysTest {

    @Test
    @DisplayName("Destinations picked out of order are planned by date")
    void sortsByStartDate() {
        assertThat(ordered(stop("Ha Giang", 5, 7), stop("Ha Noi", 1, 4)))
                .containsExactly("0 Ha Noi 1-4", "1 Ha Giang 5-7");
    }

    @Test
    @DisplayName("A visit inside another stay splits it into two visits")
    void splitsAStayAroundTheVisitInsideIt() {
        assertThat(ordered(stop("Ha Noi", 1, 3), stop("Ha Giang", 2, 2)))
                .containsExactly("0 Ha Noi 1-1", "1 Ha Giang 2-2", "2 Ha Noi 3-3");
    }

    @Test
    @DisplayName("A one-day visit starting with a longer stay keeps its day")
    void shorterVisitWinsASharedFirstDay() {
        assertThat(ordered(stop("Ha Noi", 1, 3), stop("Ninh Binh", 1, 1)))
                .containsExactly("0 Ninh Binh 1-1", "1 Ha Noi 2-3");
    }

    @Test
    @DisplayName("Return visits, handover days and free days are left as sent")
    void keepsAnOrderedRoute() {
        assertThat(ordered(stop("Ha Noi", 1, 2), stop("Ha Giang", 2, 4), stop("Ha Noi", 7, 7)))
                .containsExactly("0 Ha Noi 1-2", "1 Ha Giang 2-4", "2 Ha Noi 7-7");
    }

    private static List<String> ordered(AiTripDestinationRequest... stops) {
        return AiTripStays.inTravelOrder(List.of(stops)).stream()
                .map(d -> "%d %s %d-%d".formatted(d.getOrderIndex(), d.getName(),
                        d.getStartDate().getDayOfMonth(), d.getEndDate().getDayOfMonth()))
                .toList();
    }

    private static AiTripDestinationRequest stop(String name, int from, int to) {
        return AiTripDestinationRequest.builder().name(name)
                .startDate(LocalDate.of(2027, 1, from)).endDate(LocalDate.of(2027, 1, to)).build();
    }
}
