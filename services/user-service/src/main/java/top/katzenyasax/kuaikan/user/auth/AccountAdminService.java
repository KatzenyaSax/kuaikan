package top.katzenyasax.kuaikan.user.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import top.katzenyasax.kuaikan.common.mq.Topics;
import top.katzenyasax.kuaikan.common.mq.UserBanned;
import top.katzenyasax.kuaikan.common.outbox.OutboxEvent;
import top.katzenyasax.kuaikan.common.outbox.OutboxMapper;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.user.domain.User;
import top.katzenyasax.kuaikan.user.domain.UserStatus;
import top.katzenyasax.kuaikan.user.mapper.UserMapper;
import top.katzenyasax.kuaikan.user.service.FollowService;
import top.katzenyasax.kuaikan.user.service.UserSummaryCache;

import java.time.LocalDateTime;

@Service
public class AccountAdminService {

    private static final Logger log = LoggerFactory.getLogger(AccountAdminService.class);

    private final UserMapper userMapper;
    private final SessionService sessionService;
    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate tx;
    private final UserSummaryCache userSummaryCache;
    private final FollowService followService;

    public AccountAdminService(UserMapper userMapper, SessionService sessionService,
                               OutboxMapper outboxMapper, ObjectMapper objectMapper,
                               TransactionTemplate tx, UserSummaryCache userSummaryCache,
                               FollowService followService) {
        this.userMapper = userMapper;
        this.sessionService = sessionService;
        this.outboxMapper = outboxMapper;
        this.objectMapper = objectMapper;
        this.tx = tx;
        this.userSummaryCache = userSummaryCache;
        this.followService = followService;
    }

    public record KickResult(long accessRevoked, int refreshRevoked) {
    }

    /**
     * 踢下线：让该用户所有已签发的凭证立即失效，但不改账号状态。
     */
    public KickResult kick(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getDeletedAt() != null) {
            throw new BizException(CommonErrorCode.NOT_FOUND);
        }
        return revokeAllCredentials(userId);
    }

    /**
     * 封禁：先在本地事务中改状态 + 写 outbox，提交后再批量清 Redis 与吊销 refresh（零重复 selectById）。
     */
    public KickResult ban(Long userId, String reason) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getDeletedAt() != null) {
            throw new BizException(CommonErrorCode.NOT_FOUND);
        }

        User patch = new User();
        patch.setId(userId);
        patch.setStatus(UserStatus.BANNED.code());
        patch.setBannedAt(LocalDateTime.now());
        patch.setBannedReason(reason);
        tx.executeWithoutResult(s -> {
            userMapper.updateById(patch);
            enqueueUserBanned(userId, reason);
        });
        userSummaryCache.evict(userId);
        followService.evictProfile(userId);

        KickResult result = revokeAllCredentials(userId);
        log.warn("封禁 userId={} reason={}", userId, reason);
        return result;
    }

    private KickResult revokeAllCredentials(Long userId) {
        long access = sessionService.revokeAllAccess(userId);
        Integer revoked = tx.execute(s -> sessionService.revokeAllForUser(userId));
        int refresh = revoked == null ? 0 : revoked;
        log.warn("踢下线 userId={} accessRevoked={} refreshRevoked={}", userId, access, refresh);
        return new KickResult(access, refresh);
    }

    /** 解封：只改状态。之前被吊销的凭证需要用户重新登录 */
    public void unban(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null || user.getDeletedAt() != null) {
            throw new BizException(CommonErrorCode.NOT_FOUND);
        }
        User patch = new User();
        patch.setId(userId);
        patch.setStatus(UserStatus.NORMAL.code());
        tx.executeWithoutResult(s -> userMapper.updateById(patch));
        userSummaryCache.evict(userId);
        followService.evictProfile(userId);
        log.info("解封 userId={}", userId);
    }

    /**
     * 写一条 {@code UserBanned} 到 outbox。
     *
     * 与状态变更在同一个本地事务里——事务提交 = 事件一定被记住。
     * 序列化失败直接抛，让整个事务回滚：宁可封禁失败，也不要"人被封了但记录没了"。
     */
    private void enqueueUserBanned(Long userId, String reason) {
        UserBanned event = new UserBanned(
                java.util.UUID.randomUUID().toString(),
                System.currentTimeMillis(),
                String.valueOf(userId),
                reason);

        OutboxEvent row = new OutboxEvent();
        row.setEventId(event.eventId());
        row.setTopic(Topics.USER_BANNED);
        try {
            row.setPayload(objectMapper.writeValueAsString(event));
        } catch (Exception e) {
            throw new IllegalStateException("事件序列化失败", e);
        }
        row.setStatus(OutboxEvent.STATUS_PENDING);
        row.setRetryCount(0);
        row.setNextRetryAt(java.time.LocalDateTime.now());
        outboxMapper.insert(row);
    }
}
