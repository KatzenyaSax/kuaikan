package top.katzenyasax.kuaikan.community.service;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 社群名 → 规范化唯一键。
 *
 * 这是全项目唯一一处"名称如何变成 URL"的定义，改动必须同时考虑已有数据。
 *
 * 三步：
 *   1. **NFKC**：全角转半角。中文输入法下 "ＡＢＣ" 与 "ABC" 必须视为同名，
 *      这不是洁癖——不处理就会出现两个看起来一样的社群。
 *   2. **trim + toLowerCase**：`Frontend` 与 `frontend` 是同一个社群。
 *   3. **连续空白转 "-"**：名字里的空格不能直接进 URL 路径（会变成 %20），
 *      折成连字符后 `/c/前端-周刊` 仍然可读。
 *
 * URL 里用 name_key 查找，所以 `/c/FRONTEND` 与 `/c/frontend` 都能命中。
 */
public final class NameKeys {

    private static final java.util.regex.Pattern VALID =
            java.util.regex.Pattern.compile("^[\\p{IsHan}a-z0-9 _-]+$");
    private static final java.util.regex.Pattern WHITESPACE =
            java.util.regex.Pattern.compile("\\s+");

    public static String of(String name) {
        if (name == null) {
            return "";
        }
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC)
                .trim()
                .toLowerCase(Locale.ROOT);
        String key = WHITESPACE.matcher(normalized).replaceAll("-");
        return key.length() > 64 ? key.substring(0, 64) : key;
    }

    /**
     * 规范化后的键是否可接受。
     *
     * 允许中文、字母、数字、空格、下划线、连字符。禁止 `/ ? # %` 与控制字符——
     * 它们会破坏 URL 或被当成通配符。
     */
    public static boolean isValidKey(String key) {
        return key != null && !key.isEmpty() && VALID.matcher(key).matches();
    }

    private NameKeys() {
    }
}
