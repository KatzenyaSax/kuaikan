package top.katzenyasax.kuaikan.user.web;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.web.annotation.PublicEndpoint;
import top.katzenyasax.kuaikan.user.service.UserSummaryCache;
import top.katzenyasax.kuaikan.user.web.dto.UserSummary;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@RestController
public class UserDirectoryController {

    private static final int MAX_IDS = 100;

    private final UserSummaryCache userSummaryCache;

    public UserDirectoryController(UserSummaryCache userSummaryCache) {
        this.userSummaryCache = userSummaryCache;
    }

    @Operation(operationId = "batchUserSummaries")
    @PublicEndpoint
    @GetMapping("/users")
    public Result<List<UserSummary>> batch(@RequestParam("ids") String ids) {
        List<Long> parsed = parseIds(ids);
        if (parsed.isEmpty()) {
            return Result.ok(List.of());
        }
        return Result.ok(userSummaryCache.getBatch(parsed));
    }

    private static List<Long> parseIds(String raw) {
        // LinkedHashSet 去重且保序：重复 id 不该让返回条数变多，也不该让顺序乱掉
        Set<Long> unique = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                unique.add(Long.parseLong(trimmed));
            } catch (NumberFormatException e) {
                throw new BizException(CommonErrorCode.PARAM_INVALID, "ids 必须是逗号分隔的数字");
            }
            if (unique.size() > MAX_IDS) {
                throw new BizException(CommonErrorCode.PARAM_INVALID,
                        "单次最多查询 " + MAX_IDS + " 个用户");
            }
        }
        return new ArrayList<>(unique);
    }
}
