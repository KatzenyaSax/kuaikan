package top.katzenyasax.kuaikan.user.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;
import top.katzenyasax.kuaikan.user.domain.User;
import top.katzenyasax.kuaikan.user.mapper.UserMapper;
import top.katzenyasax.kuaikan.user.web.dto.UserSummary;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户摘要 L1 Caffeine 缓存（userId -> UserSummary）。
 * 资料更新、注册、封禁、解封时同步主动失效，保证立即可见。
 */
@Component
public class UserSummaryCache {

    private final UserMapper userMapper;
    private final Cache<Long, UserSummary> cache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(5))
            .build();

    public UserSummaryCache(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    public List<UserSummary> getBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        Map<Long, UserSummary> found = new LinkedHashMap<>(ids.size());
        List<Long> missing = new ArrayList<>();
        for (Long id : ids) {
            UserSummary cached = cache.getIfPresent(id);
            if (cached != null) {
                found.put(id, cached);
            } else {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            List<User> loaded = userMapper.selectSummariesByIds(missing);
            for (User u : loaded) {
                if (u.getDeletedAt() == null) {
                    UserSummary summary = UserSummary.of(u);
                    cache.put(u.getId(), summary);
                    found.put(u.getId(), summary);
                }
            }
        }
        List<UserSummary> out = new ArrayList<>(found.size());
        for (Long id : ids) {
            UserSummary s = found.get(id);
            if (s != null) {
                out.add(s);
            }
        }
        return out;
    }

    public void evict(Long userId) {
        if (userId != null) {
            cache.invalidate(userId);
        }
    }

    public void evictAll(Collection<Long> userIds) {
        if (userIds != null && !userIds.isEmpty()) {
            cache.invalidateAll(userIds);
        }
    }
}
