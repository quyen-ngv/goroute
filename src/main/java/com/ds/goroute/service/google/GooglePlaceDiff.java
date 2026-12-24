package com.ds.goroute.service.google;

import com.ds.goroute.dto.PlaceHoursDay;
import com.ds.goroute.dto.response.GooglePlaceCheckResponse.Change;
import com.ds.goroute.entity.Place;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.service.place.PlaceEditApplier;
import com.ds.goroute.service.place.PlaceEditPlaceState;
import com.ds.goroute.service.place.PlaceOpenHoursFormatter;
import com.ds.goroute.thirdparty.scrape.GooglePlaceRecordResponse.GooglePlace;
import com.ds.goroute.type.PlaceBusinessStatus;
import com.ds.goroute.type.PlaceEditField;
import com.ds.goroute.type.PlaceStatusReportReason;
import com.ds.goroute.utils.GeoDistance;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a catalogue place and Google's record of it disagree on, field by field, in the value shapes
 * of {@link PlaceEditApplier} so an accepted field is written the same way as an approved edit.
 *
 * <p>Something Google does not show is never a difference: a phone or opening hours we hold and
 * Google lacks stay ours. Hours of a holiday this week are not the usual hours, so such a day keeps
 * what the place has.
 */
@Component
@RequiredArgsConstructor
public class GooglePlaceDiff {

    /** The fields Google's record carries. */
    public static final List<PlaceEditField> FIELDS = List.of(PlaceEditField.BUSINESS_STATUS, PlaceEditField.NAME,
            PlaceEditField.OPEN_HOURS, PlaceEditField.ADDRESS, PlaceEditField.LOCATION, PlaceEditField.PHONE);

    private static final Pattern COUNTRY_ENDING = Pattern.compile(" (vietnam|việt nam)$");

    private final PlaceEditApplier applier;
    private final ObjectMapper objectMapper;

    /** @param state the place with its Vietnamese name */
    public List<Change> changes(PlaceEditPlaceState state, Collection<String> lockedFields, GooglePlace google) {
        List<Change> changes = new ArrayList<>();
        for (PlaceEditField field : FIELDS) {
            ObjectNode value;
            try {
                value = googleValue(field, state, google);
            } catch (BusinessException unusable) {
                // Google's text does not fit the field (a phone with letters, a name too long).
                continue;
            }
            if (value == null) {
                continue;
            }
            changes.add(Change.builder()
                    .field(field)
                    .current(applier.currentValue(field, state, null))
                    .google(value)
                    .locked(lockedFields.contains(field.name()))
                    .distanceMeters(field == PlaceEditField.LOCATION ? distance(state.place(), google) : null)
                    .build());
        }
        return changes;
    }

    /** Google's value when it differs from the place's, else null. */
    private ObjectNode googleValue(PlaceEditField field, PlaceEditPlaceState state, GooglePlace google) {
        Place place = state.place();
        ObjectNode value = objectMapper.createObjectNode();
        switch (field) {
            case BUSINESS_STATUS -> {
                PlaceBusinessStatus now = businessStatus(google.closed());
                if (now == PlaceBusinessStatus.fromStoredStatus(place.getStatus())) {
                    return null;
                }
                value.put("reason", switch (now) {
                    case OPEN -> PlaceStatusReportReason.REOPENED.name();
                    case TEMPORARILY_CLOSED -> PlaceStatusReportReason.TEMPORARILY_CLOSED.name();
                    case PERMANENTLY_CLOSED -> PlaceStatusReportReason.PERMANENTLY_CLOSED.name();
                });
            }
            case NAME -> {
                String name = firstNonBlank(google.nameVi(), google.nameEn());
                if (name == null || sameWords(name, state.displayName())) {
                    return null;
                }
                value.put("name", name);
            }
            case OPEN_HOURS -> {
                List<PlaceHoursDay> week = usualWeek(place, google);
                if (week == null || week.equals(storedWeek(place))) {
                    return null;
                }
                value.set("structured", objectMapper.valueToTree(week));
            }
            case ADDRESS -> {
                if (blank(google.address()) || sameAddress(google.address(), place.getAddress())) {
                    return null;
                }
                value.put("address", google.address());
            }
            case LOCATION -> {
                if (google.latitude() == null || google.longitude() == null) {
                    return null;
                }
                value.put("latitude", google.latitude());
                value.put("longitude", google.longitude());
            }
            case PHONE -> {
                if (blank(google.phone()) || samePhone(google.phone(), place.getPhone())) {
                    return null;
                }
                value.put("phone", google.phone());
            }
            default -> throw new IllegalArgumentException("Google does not carry " + field);
        }
        ObjectNode normalized = applier.normalize(field, value, state, false);
        return field == PlaceEditField.LOCATION && applier.isUnchanged(field, normalized, state) ? null : normalized;
    }

    static PlaceBusinessStatus businessStatus(String closed) {
        if ("FOREVER".equals(closed)) {
            return PlaceBusinessStatus.PERMANENTLY_CLOSED;
        }
        return "FOR_NOW".equals(closed) ? PlaceBusinessStatus.TEMPORARILY_CLOSED : PlaceBusinessStatus.OPEN;
    }

    /** Google's week, holiday days taken from the place; null when that leaves a day unknown. */
    private List<PlaceHoursDay> usualWeek(Place place, GooglePlace google) {
        List<PlaceHoursDay> week = PlaceOpenHoursFormatter.parse(google.openHours());
        if (week == null || google.specialDays() == null || google.specialDays().isEmpty()) {
            return week;
        }
        List<PlaceHoursDay> stored = storedWeek(place);
        if (stored == null) {
            return null;
        }
        Set<DayOfWeek> special = new HashSet<>();
        google.specialDays().forEach(day -> special.add(DayOfWeek.valueOf(day.toUpperCase(Locale.ROOT))));
        List<PlaceHoursDay> usual = new ArrayList<>(week.size());
        for (int index = 0; index < week.size(); index++) {
            usual.add(special.contains(week.get(index).getDay()) ? stored.get(index) : week.get(index));
        }
        return usual;
    }

    private List<PlaceHoursDay> storedWeek(Place place) {
        if (blank(place.getOpenHours())) {
            return null;
        }
        try {
            JsonNode stored = objectMapper.readTree(place.getOpenHours());
            return PlaceOpenHoursFormatter.parse(
                    objectMapper.convertValue(stored, new TypeReference<Map<String, List<String>>>() { }));
        } catch (com.fasterxml.jackson.core.JsonProcessingException | IllegalArgumentException unreadable) {
            return null;
        }
    }

    private static Integer distance(Place place, GooglePlace google) {
        Double meters = GeoDistance.betweenOrNull(place.getLatitude(), place.getLongitude(),
                google.latitude(), google.longitude());
        return meters == null ? null : (int) Math.round(meters);
    }

    /** Case, spacing and punctuation aside. */
    private static boolean sameWords(String a, String b) {
        return words(a).equals(words(b));
    }

    /** Google ends an address with the country in the language it was asked in; that is no change. */
    private static boolean sameAddress(String a, String b) {
        return COUNTRY_ENDING.matcher(words(a)).replaceFirst("")
                .equals(COUNTRY_ENDING.matcher(words(b)).replaceFirst(""));
    }

    private static String words(String text) {
        return text == null ? "" : java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** "+84 903 246 963" and "0903 246 963" are one number: the last nine digits decide. */
    private static boolean samePhone(String a, String b) {
        String left = digits(a);
        String right = digits(b);
        int compared = Math.min(9, Math.min(left.length(), right.length()));
        return compared >= 6 && left.substring(left.length() - compared).equals(right.substring(right.length() - compared));
    }

    private static String digits(String text) {
        return text == null ? "" : text.replaceAll("\\D", "");
    }

    private static String firstNonBlank(String a, String b) {
        return !blank(a) ? a : !blank(b) ? b : null;
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
