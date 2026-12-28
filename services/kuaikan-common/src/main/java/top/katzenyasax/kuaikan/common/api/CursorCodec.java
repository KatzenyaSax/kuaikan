package top.katzenyasax.kuaikan.common.api;

import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Base64URL 载荷为「排序标记:时间戳:ID」，热度序在时间戳前多一个整数分数。
 * 空游标代表首页，其他游标必须匹配当前列表的标记和字段数。
 */
public final class CursorCodec {

    public record Cursor(String sort, long timestampMillis, long id) {
    }

    public record ScoredCursor(String sort, long score, long timestampMillis, long id) {
    }

    public static String encode(String sort, long timestampMillis, long id) {
        String raw = sort + ":" + timestampMillis + ":" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String raw, String expectedSort) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = split(raw, expectedSort, 3);
        try {
            return new Cursor(parts[0], Long.parseLong(parts[1]), Long.parseLong(parts[2]));
        } catch (NumberFormatException e) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "游标无效");
        }
    }

    public static String encodeScored(String sort, long score, long timestampMillis, long id) {
        String raw = sort + ":" + score + ":" + timestampMillis + ":" + id;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static ScoredCursor decodeScored(String raw, String expectedSort) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = split(raw, expectedSort, 4);
        try {
            return new ScoredCursor(parts[0], Long.parseLong(parts[1]),
                    Long.parseLong(parts[2]), Long.parseLong(parts[3]));
        } catch (NumberFormatException e) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "游标无效");
        }
    }

    private static String[] split(String raw, String expectedSort, int fieldCount) {
        String decoded;
        try {
            decoded = new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "游标无效");
        }
        String[] parts = decoded.split(":");
        if (parts.length != fieldCount) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "游标无效");
        }
        if (!expectedSort.equals(parts[0])) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "游标与排序方式不匹配");
        }
        return parts;
    }

    private CursorCodec() {
    }
}
