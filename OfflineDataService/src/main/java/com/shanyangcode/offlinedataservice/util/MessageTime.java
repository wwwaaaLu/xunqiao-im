package com.shanyangcode.offlinedataservice.util;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** MySQL DATETIME(3) 经 Canal 传入上海本地时间，查询游标使用 Unix 毫秒。 */
public final class MessageTime {
    private static final ZoneId DATABASE_ZONE = ZoneId.of("Asia/Shanghai");

    private MessageTime() {
    }

    public static long toMillis(String value) {
        if (value.indexOf(' ') < 0) {
            return Long.parseLong(value);
        }
        return LocalDateTime.parse(value.replace(' ', 'T'))
                .atZone(DATABASE_ZONE).toInstant().toEpochMilli();
    }
}
