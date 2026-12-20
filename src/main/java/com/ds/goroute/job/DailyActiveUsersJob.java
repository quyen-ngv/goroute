package com.ds.goroute.job;

import com.ds.goroute.mapper.DailyActiveUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Snapshots how many users opened the app today (Vietnam time) into daily_active_users at 23:50,
 * for the admin dashboard. Opens after 23:50 are not counted for that day.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DailyActiveUsersJob {

    private final DailyActiveUserMapper dailyActiveUserMapper;

    @Scheduled(cron = "${goroute.jobs.daily-active-users-cron:0 50 23 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void snapshot() {
        try {
            log.info("Daily active users today: {}", dailyActiveUserMapper.snapshotToday());
        } catch (Exception exception) {
            log.error("Daily active users snapshot failed: {}", exception.getMessage(), exception);
        }
    }
}
