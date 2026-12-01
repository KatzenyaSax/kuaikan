package top.katzenyasax.kuaikan.user.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import top.katzenyasax.kuaikan.user.domain.RefreshToken;
import top.katzenyasax.kuaikan.user.mapper.RefreshTokenMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);

    /** 重放检测的宽限期：多标签页同时刷新不算攻击 */
    private static final Duration REPLAY_GRACE = Duration.ofSeconds(30);

    private static final DefaultRedisScript<Long> REGISTER_ACCESS_SCRIPT = new DefaultRedisScript<>("""
            redis.call('SETEX', KEYS[1], tonumber(ARGV[3]), ARGV[1])
            redis.call('ZADD', KEYS[2], tonumber(ARGV[5]), ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[2], 0, tonumber(ARGV[4]))
            redis.call('EXPIRE', KEYS[2], tonumber(ARGV[3]))
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> REVOKE_ACCESS_SCRIPT = new DefaultRedisScript<>("""
            local uid = redis.call('GET', KEYS[1])
            redis.call('DEL', KEYS[1])
            if uid then
              redis.call('ZREM', ARGV[2] .. uid .. ARGV[3], ARGV[1])
            end
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final RefreshTokenMapper refreshTokenMapper;

    public SessionService(StringRedisTemplate redis, RefreshTokenMapper refreshTokenMapper) {
        this.redis = redis;
        this.refreshTokenMapper = refreshTokenMapper;
    }

    // ---------------- access 白名单 ----------------

    /**
     * 登录/刷新后登记 access jti（单次 Redis Lua RTT）。
     */
    public void registerAccess(Long userId, String jti, Duration ttl) {
        long ttlSec = ttl.toSeconds();
        double nowSec = System.currentTimeMillis() / 1000.0;
        double expireAt = nowSec + ttlSec;
        redis.execute(
                REGISTER_ACCESS_SCRIPT,
                List.of(AuthKeys.session(jti), AuthKeys.userAccessJtis(userId)),
                String.valueOf(userId),
                jti,
                String.valueOf(ttlSec),
                String.valueOf(nowSec),
                String.valueOf(expireAt));
    }

    /** 只访问而不签发时（如登出）也要能清掉自己那一条（单次 Redis Lua RTT） */
    public void revokeAccess(String jti) {
        redis.execute(
                REVOKE_ACCESS_SCRIPT,
                List.of(AuthKeys.session(jti)),
                jti,
                "auth:user:",
                ":access");
    }

    /** 剔除 score 已过期的成员（access 已失效，留着只是占内存） */
    private void pruneExpiredJtis(String zsetKey) {
        redis.opsForZSet().removeRangeByScore(zsetKey, 0, System.currentTimeMillis() / 1000.0);
    }

    public boolean isAccessActive(String jti) {
        Boolean exists = redis.hasKey(AuthKeys.session(jti));
        return Boolean.TRUE.equals(exists);
    }

    /** 踢下线：删除该用户全部仍有效的 access 白名单（单次批量 DEL，无 N+1） */
    public long revokeAllAccess(Long userId) {
        String key = AuthKeys.userAccessJtis(userId);
        pruneExpiredJtis(key);

        var members = redis.opsForZSet().range(key, 0, -1);
        if (members == null || members.isEmpty()) {
            redis.delete(key);
            return 0;
        }
        List<String> keysToDelete = new ArrayList<>(members.size() + 1);
        for (String jti : members) {
            keysToDelete.add(AuthKeys.session(jti));
        }
        keysToDelete.add(key);
        redis.delete(keysToDelete);
        return members.size();
    }

    // ---------------- refresh 家族 ----------------

    @Transactional
    public void saveRefresh(RefreshToken token) {
        refreshTokenMapper.insert(token);
    }

    public RefreshToken findByJti(String jti) {
        return refreshTokenMapper.selectOne(
                new LambdaQueryWrapper<RefreshToken>().eq(RefreshToken::getJti, jti));
    }

    /**
     * 判断一次 refresh 使用是"正常轮换"、"宽限期内的重复提交"，还是"重放攻击"。
     */
    public ReplayVerdict judge(RefreshToken token) {
        if (token.getRevokedAt() != null) {
            return ReplayVerdict.REVOKED;
        }
        if (token.getExpiresAt().isBefore(LocalDateTime.now())) {
            return ReplayVerdict.EXPIRED;
        }
        if (token.getConsumedAt() == null) {
            return ReplayVerdict.FIRST_USE;
        }
        Duration since = Duration.between(token.getConsumedAt(), LocalDateTime.now());
        return since.compareTo(REPLAY_GRACE) <= 0 ? ReplayVerdict.WITHIN_GRACE : ReplayVerdict.REPLAY;
    }

    public enum ReplayVerdict {
        FIRST_USE,
        WITHIN_GRACE,
        REPLAY,
        REVOKED,
        EXPIRED
    }

    /** 标记为已消费，并记录轮换去向（审计用）。首次消费时间不覆盖，避免宽限被无限延长 */
    public void markConsumed(RefreshToken token, String replacedByJti) {
        LocalDateTime now = LocalDateTime.now();
        refreshTokenMapper.update(null, new LambdaUpdateWrapper<RefreshToken>()
                .eq(RefreshToken::getId, token.getId())
                .set(RefreshToken::getReplacedByJti, replacedByJti)
                .set(RefreshToken::getLastUsedAt, now)
                .set(token.getConsumedAt() == null, RefreshToken::getConsumedAt, now));
    }

    /** 吊销整族：检测到重放时用，假定该族已泄漏 */
    public int revokeFamily(String familyId) {
        return refreshTokenMapper.update(null, new LambdaUpdateWrapper<RefreshToken>()
                .eq(RefreshToken::getFamilyId, familyId)
                .isNull(RefreshToken::getRevokedAt)
                .set(RefreshToken::getRevokedAt, LocalDateTime.now()));
    }

    /** 按用户吊销全部 refresh（踢下线 / 封禁用）。返回受影响行数 */
    public int revokeAllForUser(Long userId) {
        return refreshTokenMapper.update(null, new LambdaUpdateWrapper<RefreshToken>()
                .eq(RefreshToken::getUserId, userId)
                .isNull(RefreshToken::getRevokedAt)
                .set(RefreshToken::getRevokedAt, LocalDateTime.now()));
    }

    public void revokeOne(String jti) {
        refreshTokenMapper.update(null, new LambdaUpdateWrapper<RefreshToken>()
                .eq(RefreshToken::getJti, jti)
                .isNull(RefreshToken::getRevokedAt)
                .set(RefreshToken::getRevokedAt, LocalDateTime.now()));
    }

    /** 该用户仍然有效的会话（每个家族一条），供 /auth/sessions 使用 */
    public List<RefreshToken> activeSessions(Long userId) {
        return refreshTokenMapper.selectList(new LambdaQueryWrapper<RefreshToken>()
                .eq(RefreshToken::getUserId, userId)
                .isNull(RefreshToken::getConsumedAt)
                .isNull(RefreshToken::getRevokedAt)
                .gt(RefreshToken::getExpiresAt, LocalDateTime.now())
                .orderByDesc(RefreshToken::getIssuedAt));
    }

    public static LocalDateTime toLocal(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    /** 定时分批清理过期 refresh_token，防止表无限膨胀 */
    @Scheduled(cron = "0 30 * * * *")
    public void scheduledCleanupExpired() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(1);
        int total = 0;
        for (int i = 0; i < 20; i++) {
            int deleted = refreshTokenMapper.deleteExpiredBatch(cutoff);
            total += deleted;
            if (deleted < 1000) {
                break;
            }
        }
        if (total > 0) {
            log.info("已清理 {} 条过期 refresh_token", total);
        }
    }

    public int deleteExpiredBefore(LocalDateTime before) {
        return refreshTokenMapper.delete(new LambdaQueryWrapper<RefreshToken>()
                .lt(RefreshToken::getExpiresAt, before));
    }

    /** 该用户仍有效的 access token 数量（会先剔除过期成员） */
    public long activeAccessCount(Long userId) {
        String key = AuthKeys.userAccessJtis(userId);
        pruneExpiredJtis(key);
        Long size = redis.opsForZSet().zCard(key);
        return size == null ? 0 : size;
    }

    public Long ttlOf(String jti) {
        return redis.getExpire(AuthKeys.session(jti), TimeUnit.SECONDS);
    }

    static void warnReplay(String familyId, String jti) {
        log.warn("检测到 refresh 重放，吊销整族 familyId={} jti={}", familyId, jti);
    }
}
