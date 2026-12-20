package com.ds.goroute.mapper;

import org.apache.ibatis.annotations.Mapper;

/** Daily active users (V304): users whose last_login_at falls on today's Vietnam date. */
@Mapper
public interface DailyActiveUserMapper {

    /** Live count for today's Vietnam date. */
    int countToday();

    /** Stores today's count, replacing an earlier run of the same day; returns the count. */
    int snapshotToday();
}
