package top.katzenyasax.kuaikan.community.web;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.community.service.CommunityNameCache;
import top.katzenyasax.kuaikan.community.web.dto.BatchCommunitiesRequest;
import top.katzenyasax.kuaikan.community.web.dto.CommunityNameView;
import top.katzenyasax.kuaikan.community.web.dto.CommunityRef;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Hidden
@RestController
@RequestMapping("/internal")
public class InternalCommunityController {

    /** 内部批量查询上限，与 content 的 by-authors、user 的 batch 对齐 */
    private static final int MAX_BATCH_IDS = 200;

    private final CommunityNameCache nameCache;

    public InternalCommunityController(CommunityNameCache nameCache) {
        this.nameCache = nameCache;
    }

    @GetMapping("/communities/{id}")
    public Result<CommunityRef> byId(@PathVariable("id") Long id) {
        String name = nameCache.findName(id);
        return Result.ok(name == null ? CommunityRef.missing() : CommunityRef.of(name));
    }

    @PostMapping("/communities/batch")
    public Result<List<CommunityNameView>> batch(
            @RequestBody(required = false) BatchCommunitiesRequest body) {
        List<Long> ids = parseIds(body == null ? null : body.ids());
        if (ids.isEmpty()) {
            return Result.ok(List.of());
        }
        return Result.ok(nameCache.getBatch(ids));
    }

    /** 字符串雪花 id → 正 Long，去重保序，超过上限报 40010 */
    private static List<Long> parseIds(List<String> raw) {
        Set<Long> unique = new LinkedHashSet<>();
        if (raw == null) {
            return List.of();
        }
        for (String part : raw) {
            if (part == null || part.isBlank()) {
                continue;
            }
            long id;
            try {
                id = Long.parseLong(part.trim());
            } catch (NumberFormatException e) {
                throw new BizException(CommonErrorCode.PARAM_INVALID, "社群 id 里含非法值");
            }
            if (id <= 0) {
                throw new BizException(CommonErrorCode.PARAM_INVALID, "社群 id 里含非法值");
            }
            unique.add(id);
            if (unique.size() > MAX_BATCH_IDS) {
                throw new BizException(CommonErrorCode.PARAM_INVALID,
                        "单次最多查询 " + MAX_BATCH_IDS + " 个社群");
            }
        }
        return new ArrayList<>(unique);
    }
}
