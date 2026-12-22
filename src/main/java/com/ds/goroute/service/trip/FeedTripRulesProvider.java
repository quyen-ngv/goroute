package com.ds.goroute.service.trip;

import com.ds.goroute.dto.FeedTripRules;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.utils.AppZones;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Reads {@link FeedTripRules} from the FEED config group on every call, so an edit applies at once.
 *
 * <p>Two readings of the same config: {@link #current()} is the Feed's (both rules), and
 * {@link #listing()} is what every other list of other people's public trips applies (only
 * the activities-per-day rule). One config value, so a trip too thin for the Feed is too
 * thin for Explore, Home, Place Detail, profiles, search and Pengoo as well.
 */
@Component
@RequiredArgsConstructor
public class FeedTripRulesProvider {

    private final BusinessConfigService config;
    private final Clock clock = Clock.system(AppZones.VIETNAM);

    /** The rules in force now; null when both are off. */
    public FeedTripRules current() {
        // Trip dates carry no zone and most trips are Vietnamese (AppZones.VIETNAM).
        LocalDate startedBy = config.getBoolean(BusinessConfigKey.FEED_TRIP_HIDE_UPCOMING)
                ? LocalDate.now(clock)
                : null;
        double perDay = config.getDecimal(BusinessConfigKey.FEED_TRIP_MIN_ACTIVITIES_PER_DAY);
        Double minActivitiesPerDay = perDay > 0 ? perDay : null;
        return startedBy == null && minActivitiesPerDay == null
                ? null
                : new FeedTripRules(startedBy, minActivitiesPerDay);
    }

    /**
     * The rule of every public trip list outside the Feed: enough activities per day
     * ({@code FEED.TRIP_MIN_ACTIVITIES_PER_DAY}); upcoming trips stay. Null when the value is 0.
     */
    public FeedTripRules listing() {
        double perDay = config.getDecimal(BusinessConfigKey.FEED_TRIP_MIN_ACTIVITIES_PER_DAY);
        return perDay > 0 ? new FeedTripRules(null, perDay) : null;
    }
}
