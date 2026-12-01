package top.katzenyasax.kuaikan.community.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;
import top.katzenyasax.kuaikan.community.domain.Community;
import top.katzenyasax.kuaikan.community.mapper.CommunityMapper;
import top.katzenyasax.kuaikan.community.web.dto.CommunityNameView;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 社群 id -> name 的 L1 缓存。
 * 社群名称创建后不可变更，缓存仅记录 status=1 的正常社群。
 */
@Component
public class CommunityNameCache {

    private final CommunityMapper communityMapper;
    private final Cache<Long, String> idToName = Caffeine.newBuilder()
            .maximumSize(5_000)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();

    public CommunityNameCache(CommunityMapper communityMapper) {
        this.communityMapper = communityMapper;
    }

    public String findName(Long id) {
        if (id == null) {
            return null;
        }
        String cached = idToName.getIfPresent(id);
        if (cached != null) {
            return cached;
        }
        Community c = communityMapper.selectById(id);
        if (c == null || c.getStatus() == null || c.getStatus() != Community.STATUS_NORMAL) {
            return null;
        }
        idToName.put(id, c.getName());
        return c.getName();
    }

    public List<CommunityNameView> getBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Map<Long, String> resolved = new LinkedHashMap<>(ids.size());
        List<Long> missing = new ArrayList<>();
        for (Long id : ids) {
            String cached = idToName.getIfPresent(id);
            if (cached != null) {
                resolved.put(id, cached);
            } else {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            List<Community> communities = communityMapper.selectByIds(missing);
            for (Community c : communities) {
                if (c.getStatus() != null && c.getStatus() == Community.STATUS_NORMAL) {
                    idToName.put(c.getId(), c.getName());
                    resolved.put(c.getId(), c.getName());
                }
            }
        }
        List<CommunityNameView> out = new ArrayList<>(resolved.size());
        for (Long id : ids) {
            String name = resolved.get(id);
            if (name != null) {
                out.add(new CommunityNameView(id, name));
            }
        }
        return out;
    }
}
