package top.katzenyasax.kuaikan.common.api;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** DATETIME(3) 与游标毫秒值都使用服务所在时区。 */
public final class Paging {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    public static int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    public static LocalDateTime fromMillis(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
    }

    public static long toMillis(LocalDateTime ts) {
        return ts.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private Paging() {
    }
}
