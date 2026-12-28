package top.katzenyasax.kuaikan.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import top.katzenyasax.kuaikan.common.api.CursorCodec;
import top.katzenyasax.kuaikan.common.api.Paging;
import top.katzenyasax.kuaikan.common.api.PageResult;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.error.CommunityErrorCode;
import top.katzenyasax.kuaikan.community.domain.Community;
import top.katzenyasax.kuaikan.community.domain.CommunityBan;
import top.katzenyasax.kuaikan.community.domain.CommunityHistory;
import top.katzenyasax.kuaikan.community.domain.CommunityMember;
import top.katzenyasax.kuaikan.community.mapper.CommunityBanMapper;
import top.katzenyasax.kuaikan.community.mapper.CommunityHistoryMapper;
import top.katzenyasax.kuaikan.community.mapper.CommunityMapper;
import top.katzenyasax.kuaikan.community.mapper.CommunityMemberMapper;
import top.katzenyasax.kuaikan.community.web.dto.AdminHistoryView;
import top.katzenyasax.kuaikan.community.web.dto.AdminTermView;
import top.katzenyasax.kuaikan.community.web.dto.BanCommunityMemberRequest;
import top.katzenyasax.kuaikan.community.web.dto.CommunityBanView;
import top.katzenyasax.kuaikan.community.web.dto.CommunityDetail;
import top.katzenyasax.kuaikan.community.web.dto.CommunityHistoryView;
import top.katzenyasax.kuaikan.community.web.dto.CommunityMemberView;
import top.katzenyasax.kuaikan.community.web.dto.MyCommunityStatus;
import top.katzenyasax.kuaikan.community.web.dto.UpdateCommunityInfoRequest;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** 管理员由 owner_id 确定。修改成员关系前先锁社群行，业务变更与历史记录在同一事务提交。 */
@Service
public class CommunityGovernanceService {

    private static final Logger log = LoggerFactory.getLogger(CommunityGovernanceService.class);

    private static final String SORT_MEMBERS = "community-members";
    private static final String SORT_BANS = "community-bans";

    /** 社群时间线按分类区分游标。 */
    private static final String SORT_HISTORY_PREFIX = "community-history-";

    private static final String QUERY_CATEGORY_ALL = "all";
    private static final String QUERY_CATEGORY_MILESTONE = "milestone";
    private static final String QUERY_CATEGORY_MODERATION = "moderation";

    /** 封禁时长白名单（天）。null 另有含义：永久封禁 */
    private static final Set<Integer> ALLOWED_BAN_DAYS = Set.of(1, 7, 30);

    private static final int MAX_REASON_LENGTH = 200;

    private final CommunityService communityService;
    private final CommunityMapper communityMapper;
    private final CommunityMemberMapper memberMapper;
    private final CommunityBanMapper banMapper;
    private final CommunityHistoryMapper historyMapper;

    public CommunityGovernanceService(CommunityService communityService,
                                      CommunityMapper communityMapper,
                                      CommunityMemberMapper memberMapper,
                                      CommunityBanMapper banMapper,
                                      CommunityHistoryMapper historyMapper) {
        this.communityService = communityService;
        this.communityMapper = communityMapper;
        this.memberMapper = memberMapper;
        this.banMapper = banMapper;
        this.historyMapper = historyMapper;
    }

    // --------------------------------------------------------------- 我的状态

    /** 被封禁时即使有成员记录也按非成员处理。 */
    public MyCommunityStatus myStatus(Long userId, String name) {
        CommunityMapper.MembershipStateRow state =
                communityMapper.selectMembershipStateByNameKey(NameKeys.of(name), userId);
        if (state == null) {
            throw new BizException(CommunityErrorCode.COMMUNITY_NOT_FOUND);
        }
        boolean admin = state.ownerId().equals(userId);
        boolean banned = !admin && state.banId() != null;
        boolean joined = !banned && (admin || state.memberStatus() != null);
        return new MyCommunityStatus(joined, admin, banned,
                banned ? state.banReason() : null,
                banned ? state.banExpiresAt() : null);
    }

    // --------------------------------------------------------------- 编辑信息

    /** 加锁后比较字段，只为实际变更写历史。 */
    @Transactional
    public CommunityDetail updateInfo(Long operatorId, String name, UpdateCommunityInfoRequest req) {
        Community community = requireAdminForUpdate(operatorId, name);

        // null = 不修改，空串 = 清空（见 UpdateCommunityInfoRequest 的注释）
        String description = normalizeText(req.description(), community.getDescription());
        String avatarUrl = normalizeText(req.avatarUrl(), community.getAvatarUrl());
        String announcement = normalizeText(req.announcement(), community.getAnnouncement());
        requireSafeAvatarUrl(avatarUrl);

        List<String> changed = new ArrayList<>(3);
        if (!Objects.equals(description, community.getDescription())) {
            changed.add("简介");
        }
        if (!Objects.equals(avatarUrl, community.getAvatarUrl())) {
            changed.add("头像");
        }
        if (!Objects.equals(announcement, community.getAnnouncement())) {
            changed.add("公告");
        }
        if (changed.isEmpty()) {
            return CommunityDetail.of(community);
        }

        communityMapper.updateInfo(community.getId(), description, avatarUrl, announcement);
        historyMapper.insert(CommunityHistory.of(community.getId(),
                CommunityHistory.EVENT_INFO_UPDATED, CommunityHistory.CATEGORY_MILESTONE,
                operatorId, null, "更新了社群" + String.join("、", changed)));

        // 响应要返回更新后的详情：库里已改，内存对象也必须改，否则前端拿到的
        // 是"保存成功但内容还是旧的"
        community.setDescription(description);
        community.setAvatarUrl(avatarUrl);
        community.setAnnouncement(announcement);
        log.info("社群信息已更新 id={} operatorId={} fields={}", community.getId(), operatorId, changed);
        return CommunityDetail.of(community);
    }

    // --------------------------------------------------------------- 转让

    /** 只允许转给在社且未被封禁的成员。原管理员保留普通成员身份。 */
    @Transactional
    public CommunityDetail transfer(Long operatorId, String name, Long targetUserId) {
        Community community = requireAdminForUpdate(operatorId, name);
        if (targetUserId == null || targetUserId.equals(operatorId)) {
            throw new BizException(CommunityErrorCode.TRANSFER_TARGET_INVALID);
        }
        if (!isActiveMember(community.getId(), targetUserId)) {
            throw new BizException(CommunityErrorCode.TRANSFER_TARGET_INVALID, "只能转让给本社群的在社成员");
        }
        if (banMapper.selectActive(community.getId(), targetUserId) != null) {
            throw new BizException(CommunityErrorCode.TRANSFER_TARGET_INVALID, "该用户正在本社群封禁中");
        }

        communityMapper.updateOwner(community.getId(), targetUserId);
        historyMapper.insert(CommunityHistory.of(community.getId(),
                CommunityHistory.EVENT_ADMIN_TRANSFERRED, CommunityHistory.CATEGORY_MILESTONE,
                operatorId, targetUserId, "将社群管理员转让"));

        community.setOwnerId(targetUserId);
        log.info("社群管理员已转让 id={} from={} to={}", community.getId(), operatorId, targetUserId);
        return CommunityDetail.of(community);
    }

    // --------------------------------------------------------------- 成员名单

    public PageResult<CommunityMemberView> members(Long operatorId, String name,
                                                   String cursor, Integer limit) {
        Community community = requireAdmin(operatorId, name);
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_MEMBERS);

        LocalDateTime ts = c == null ? null : Paging.fromMillis(c.timestampMillis());
        Long cursorId = c == null ? null : c.id();
        List<CommunityMember> rows = memberMapper.pageCommunityMembers(
                community.getId(), ts, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<CommunityMember> page = hasMore ? rows.subList(0, size) : rows;

        List<CommunityMemberView> items = new ArrayList<>(page.size());
        for (CommunityMember row : page) {
            items.add(new CommunityMemberView(row.getUserId(), row.getJoinedAt(),
                    community.getOwnerId().equals(row.getUserId())));
        }
        String next = null;
        if (hasMore) {
            CommunityMember last = page.get(page.size() - 1);
            next = CursorCodec.encode(SORT_MEMBERS, Paging.toMillis(last.getJoinedAt()), last.getId());
        }
        return PageResult.of(items, next);
    }

    // --------------------------------------------------------------- 封禁名单

    /** 生效中的封禁，按 banned_at DESC, id DESC 游标分页。已解封/已过期的不出现 */
    public PageResult<CommunityBanView> bans(Long operatorId, String name,
                                             String cursor, Integer limit) {
        Community community = requireAdmin(operatorId, name);
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_BANS);

        LocalDateTime beforeAt = null;
        Long beforeId = null;
        if (c != null) {
            beforeAt = Paging.fromMillis(c.timestampMillis());
            beforeId = c.id();
        }
        // 「有效封禁」的条件（status=1 且未过期）写在 SQL 里，与
        // CommunityBanMapper.selectActive / liftActive 是同一个判定
        List<CommunityBan> rows = beforeAt == null
                ? banMapper.selectActiveFirstPage(community.getId(), size + 1)
                : banMapper.selectActivePageAfter(community.getId(), beforeAt, beforeId, size + 1);
        boolean hasMore = rows.size() > size;
        List<CommunityBan> page = hasMore ? rows.subList(0, size) : rows;

        List<CommunityBanView> items = new ArrayList<>(page.size());
        for (CommunityBan row : page) {
            items.add(new CommunityBanView(row.getUserId(), row.getBannedBy(), row.getReason(),
                    row.getBannedAt(), row.getExpiresAt()));
        }
        String next = null;
        if (hasMore) {
            CommunityBan last = page.get(page.size() - 1);
            next = CursorCodec.encode(SORT_BANS, Paging.toMillis(last.getBannedAt()), last.getId());
        }
        return PageResult.of(items, next);
    }

    // --------------------------------------------------------------- 封禁 / 解封

    /** 可封禁已退群用户。只有实际移出成员才扣减计数。 */
    @Transactional
    public CommunityBanView ban(Long operatorId, String name, BanCommunityMemberRequest req) {
        Community community = requireAdminForUpdate(operatorId, name);
        Long targetUserId = req.userId();
        if (community.getOwnerId().equals(targetUserId)) {
            throw new BizException(CommunityErrorCode.CANNOT_BAN_ADMIN);
        }

        Integer durationDays = req.durationDays();
        if (durationDays != null && !ALLOWED_BAN_DAYS.contains(durationDays)) {
            throw new BizException(CommonErrorCode.PARAM_INVALID,
                    "封禁时长只能是 1 天、7 天、30 天或永久");
        }
        String reason = normalizeReason(req.reason());

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime expiresAt = durationDays == null ? null : now.plusDays(durationDays);

        // 在社就踢出去。markLeft 返回 1 才是"真的从在社变成已退出"，才扣计数
        if (memberMapper.markLeft(community.getId(), targetUserId) == 1) {
            communityMapper.decrementMemberCount(community.getId());
        }

        CommunityBan row = new CommunityBan();
        row.setCommunityId(community.getId());
        row.setUserId(targetUserId);
        row.setBannedBy(operatorId);
        row.setReason(reason);
        row.setExpiresAt(expiresAt);
        row.setStatus(CommunityBan.STATUS_ACTIVE);
        row.setBannedAt(now);
        try {
            banMapper.insert(row);
        } catch (DuplicateKeyException e) {
            // 之前被封过（uk_community_user）：覆盖那一行，而不是再插一条。
            // 让唯一键做最终裁判，与成员表的 revive 同一手法
            banMapper.reban(community.getId(), targetUserId, operatorId, reason, expiresAt, now);
        }

        String detail = durationDays == null ? "永久封禁" : "封禁 " + durationDays + " 天";
        historyMapper.insert(CommunityHistory.of(community.getId(),
                CommunityHistory.EVENT_MEMBER_BANNED, CommunityHistory.CATEGORY_MODERATION,
                operatorId, targetUserId, reason == null ? detail : detail + "：" + reason));

        log.info("社群封禁 id={} operatorId={} targetUserId={} durationDays={}",
                community.getId(), operatorId, targetUserId, durationDays);
        return new CommunityBanView(targetUserId, operatorId, reason, now, expiresAt);
    }

    /** 自然过期和已解封都无需改动。 */
    @Transactional
    public void unban(Long operatorId, String name, Long targetUserId) {
        Community community = requireAdminForUpdate(operatorId, name);
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        if (banMapper.liftActive(community.getId(), targetUserId, operatorId, now) == 1) {
            historyMapper.insert(CommunityHistory.of(community.getId(),
                    CommunityHistory.EVENT_MEMBER_UNBANNED, CommunityHistory.CATEGORY_MODERATION,
                    operatorId, targetUserId, "解除社群封禁"));
            log.info("社群解封 id={} operatorId={} targetUserId={}",
                    community.getId(), operatorId, targetUserId);
        } else {
            log.info("无需解封（未生效封禁）id={} targetUserId={}", community.getId(), targetUserId);
        }
    }

    // --------------------------------------------------------------- 编年史

    /** 筛选分类与游标标记必须匹配。 */
    public PageResult<CommunityHistoryView> history(String name, String category,
                                                    String cursor, Integer limit) {
        Community community = communityService.requireByName(name);
        String normalized = normalizeCategory(category);
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_HISTORY_PREFIX + normalized);

        String dbCategory = apiCategoryToDb(normalized);
        LocalDateTime ts = c == null ? null : Paging.fromMillis(c.timestampMillis());
        Long cursorId = c == null ? null : c.id();
        List<CommunityHistory> rows = historyMapper.pageHistory(
                community.getId(), dbCategory, ts, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<CommunityHistory> page = hasMore ? rows.subList(0, size) : rows;

        List<CommunityHistoryView> items = new ArrayList<>(page.size());
        for (CommunityHistory row : page) {
            items.add(CommunityHistoryView.of(row));
        }
        String next = null;
        if (hasMore) {
            CommunityHistory last = page.get(page.size() - 1);
            next = CursorCodec.encode(SORT_HISTORY_PREFIX + normalized,
                    Paging.toMillis(last.getCreatedAt()), last.getId());
        }
        return PageResult.of(items, next);
    }

    /** 从创建和转让事件推算任期，下一任的开始时间就是上一任的结束时间。 */
    public AdminHistoryView adminHistory(String name) {
        Community community = communityService.requireByName(name);
        List<CommunityHistory> events = historyMapper.selectList(
                new LambdaQueryWrapper<CommunityHistory>()
                        .eq(CommunityHistory::getCommunityId, community.getId())
                        .in(CommunityHistory::getEventType, List.of(
                                CommunityHistory.EVENT_COMMUNITY_CREATED,
                                CommunityHistory.EVENT_ADMIN_TRANSFERRED))
                        .orderByAsc(CommunityHistory::getCreatedAt)
                        .orderByAsc(CommunityHistory::getId));

        List<AdminTermView> items = new ArrayList<>(events.size());
        for (int i = 0; i < events.size(); i++) {
            CommunityHistory event = events.get(i);
            // 创建事件的两个 id 都是创建者；转让事件的 target 才是新管理员。
            // 统一取 target，回填/应用层都保证它非空
            Long adminId = event.getTargetUserId() != null
                    ? event.getTargetUserId()
                    : event.getOperatorId();
            LocalDateTime endedAt = i + 1 < events.size() ? events.get(i + 1).getCreatedAt() : null;
            items.add(new AdminTermView(items.size() + 1, adminId, event.getCreatedAt(),
                    endedAt, endedAt == null));
        }

        // 兜底：事件流里没有 COMMUNITY_CREATED（理论上只有 V2 回填漏掉的脏数据才会出现）
        // 时仍然回答"现任管理员是谁"，而不是给前端一个空区块
        if (items.isEmpty()) {
            items.add(new AdminTermView(1, community.getOwnerId(), community.getCreatedAt(),
                    null, true));
        }
        return new AdminHistoryView(items);
    }

    // --------------------------------------------------------------- 内部工具

    /** 只读场景的管理员校验：不加锁 */
    private Community requireAdmin(Long operatorId, String name) {
        Community community = communityService.requireByName(name);
        if (!community.getOwnerId().equals(operatorId)) {
            throw new BizException(CommunityErrorCode.NOT_COMMUNITY_ADMIN);
        }
        return community;
    }

    /** 先锁社群行再核实管理员，防止校验期间所有权转移。 */
    private Community requireAdminForUpdate(Long operatorId, String name) {
        Community community = communityService.requireByNameForUpdate(name);
        if (!community.getOwnerId().equals(operatorId)) {
            throw new BizException(CommunityErrorCode.NOT_COMMUNITY_ADMIN);
        }
        return community;
    }

    private boolean isActiveMember(Long communityId, Long userId) {
        Long count = memberMapper.selectCount(new LambdaQueryWrapper<CommunityMember>()
                .eq(CommunityMember::getCommunityId, communityId)
                .eq(CommunityMember::getUserId, userId)
                .eq(CommunityMember::getStatus, CommunityMember.STATUS_ACTIVE));
        return count != null && count > 0;
    }

    /** null 保持原值，空字符串清空。 */
    private static String normalizeText(String raw, String current) {
        if (raw == null) {
            return current;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 只允许 HTTP 和 HTTPS 头像地址。 */
    private static void requireSafeAvatarUrl(String avatarUrl) {
        if (avatarUrl == null) {
            return;
        }
        String lower = avatarUrl.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new BizException(CommonErrorCode.PARAM_INVALID,
                    "头像链接必须以 http:// 或 https:// 开头");
        }
    }

    private static String normalizeReason(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_REASON_LENGTH) {
            throw new BizException(CommonErrorCode.PARAM_INVALID, "封禁原因不能超过 200 字");
        }
        return trimmed;
    }

    /** 查询用的分类参数归一：null/空 → all，未知 → 40010 */
    private static String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return QUERY_CATEGORY_ALL;
        }
        String normalized = category.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case QUERY_CATEGORY_ALL, QUERY_CATEGORY_MILESTONE, QUERY_CATEGORY_MODERATION -> normalized;
            default -> throw new BizException(CommonErrorCode.PARAM_INVALID,
                    "分类只能是 all、milestone 或 moderation");
        };
    }

    /** 查询分类 → 库里的 category 值；all 返回 null 表示不过滤 */
    private static String apiCategoryToDb(String normalized) {
        return switch (normalized) {
            case QUERY_CATEGORY_MILESTONE -> CommunityHistory.CATEGORY_MILESTONE;
            case QUERY_CATEGORY_MODERATION -> CommunityHistory.CATEGORY_MODERATION;
            default -> null;
        };
    }
}
