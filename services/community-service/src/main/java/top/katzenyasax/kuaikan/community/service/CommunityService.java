package top.katzenyasax.kuaikan.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import top.katzenyasax.kuaikan.common.api.CursorCodec;
import top.katzenyasax.kuaikan.common.api.Paging;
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
import top.katzenyasax.kuaikan.community.web.dto.CommunityDetail;
import top.katzenyasax.kuaikan.community.web.dto.CommunityPage;
import top.katzenyasax.kuaikan.community.web.dto.CommunitySummary;
import top.katzenyasax.kuaikan.community.web.dto.CreateCommunityRequest;
import top.katzenyasax.kuaikan.community.web.dto.MembershipResponse;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** 社群由不可变的名称标识，查询使用规范化的 name_key。 */
@Service
public class CommunityService {

    private static final Logger log = LoggerFactory.getLogger(CommunityService.class);

    /** 列表之间不能共用游标。 */
    private static final String SORT_NEW = "community-new";

    /** /mine 的排序标记：按加入时间倒序，与会话游标分开 */
    private static final String SORT_MINE = "mine";

    /** 公开列表与当前用户的社群列表使用不同标记。 */
    private static final String SORT_USER_JOINED = "user-joined";

    /** 封禁到期的展示格式。与响应里的其他时间字段不同：这是一句话里的时间 */
    private static final DateTimeFormatter BAN_UNTIL_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final CommunityMapper communityMapper;
    private final CommunityMemberMapper memberMapper;
    private final CommunityBanMapper banMapper;
    private final CommunityHistoryMapper historyMapper;

    public CommunityService(CommunityMapper communityMapper,
                            CommunityMemberMapper memberMapper,
                            CommunityBanMapper banMapper,
                            CommunityHistoryMapper historyMapper) {
        this.communityMapper = communityMapper;
        this.memberMapper = memberMapper;
        this.banMapper = banMapper;
        this.historyMapper = historyMapper;
    }

    /** 创建社群、添加首位成员和记录创建历史必须一起提交。 */
    @Transactional
    public CommunityDetail create(Long userId, CreateCommunityRequest req) {
        String name = req.name().trim();
        String nameKey = NameKeys.of(name);
        // 字符集校验放在规范化**之后**：全角输入先被 NFKC 折叠成半角再判断，
        // 否则中文输入法下的 "ＡＢＣ" 会在校验阶段就被拒，NFKC 等于没生效。
        if (!NameKeys.isValidKey(nameKey)) {
            throw new BizException(CommonErrorCode.PARAM_INVALID,
                    "社群名只能包含中文、字母、数字、空格、下划线和连字符");
        }

        // 预检查给出友好错误；并发下仍可能撞唯一键，靠下面的 catch 兜底。
        // 只靠预检查会在并发时抛 500，只靠唯一键则错误信息不够明确——两者都要。
        Long exists = communityMapper.selectCount(new LambdaQueryWrapper<Community>()
                .eq(Community::getNameKey, nameKey));
        if (exists != null && exists > 0) {
            throw new BizException(CommunityErrorCode.COMMUNITY_NAME_TAKEN);
        }

        Community community = new Community();
        community.setName(name);
        community.setNameKey(nameKey);
        community.setDescription(req.description() == null ? null : req.description().trim());
        community.setOwnerId(userId);
        community.setMemberCount(1);
        community.setStatus(Community.STATUS_NORMAL);
        try {
            communityMapper.insert(community);
        } catch (DuplicateKeyException e) {
            // 并发建同名社群：唯一键是最终裁判
            throw new BizException(CommunityErrorCode.COMMUNITY_NAME_TAKEN);
        }

        // 创建者成为第一个成员。与"加入"走同一条代码路径，不会出现两套插入逻辑
        memberMapper.insert(newMember(community.getId(), userId));

        // 首条编年史，与社群同一个事务：历史是"这个社群发生过什么"的事实，
        // 不能出现「社群在、但没人记得它是什么时候由谁建的」。
        // 存量社群由 V2 迁移用同样的口径回填（detail 一字不差）
        historyMapper.insert(CommunityHistory.of(community.getId(),
                CommunityHistory.EVENT_COMMUNITY_CREATED, CommunityHistory.CATEGORY_MILESTONE,
                userId, userId, "创建了社群"));

        log.info("社群已创建 id={} name={} ownerId={}", community.getId(), name, userId);
        return CommunityDetail.of(community);
    }

    /** 社群列表，按创建时间倒序（游标分页，行值比较 + 参数化 LIMIT） */
    public CommunityPage list(String cursor, Integer limit) {
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, SORT_NEW);

        LocalDateTime ts = c == null ? null : Paging.fromMillis(c.timestampMillis());
        Long cursorId = c == null ? null : c.id();
        List<Community> rows = communityMapper.pageCommunities(ts, cursorId, size + 1);

        List<CommunitySummary> items = new ArrayList<>(Math.min(rows.size(), size));
        for (int i = 0; i < rows.size() && i < size; i++) {
            items.add(CommunitySummary.of(rows.get(i)));
        }
        String next = rows.size() > size
                ? CursorCodec.encode(SORT_NEW,
                    Paging.toMillis(rows.get(size - 1).getCreatedAt()), rows.get(size - 1).getId())
                : null;
        return new CommunityPage(items, next);
    }

    public CommunityDetail getByName(String name) {
        return CommunityDetail.of(requireByName(name));
    }

    /** 供后续阶段（发帖校验、加入/退出）复用的按名查找 */
    public Community requireByName(String name) {
        String nameKey = NameKeys.of(name);
        Community community = communityMapper.selectOne(new LambdaQueryWrapper<Community>()
                .eq(Community::getNameKey, nameKey)
                .eq(Community::getStatus, Community.STATUS_NORMAL));
        if (community == null) {
            throw new BizException(CommunityErrorCode.COMMUNITY_NOT_FOUND);
        }
        return community;
    }

    /** 已有成员重复加入不增加计数。 */
    @Transactional
    public CommunityDetail join(Long userId, String name) {
        // 先用 FOR UPDATE 锁住社群行：成员变更的写路径必须先拿到这个锁，
        // 否则"插入撞唯一键（留下 S 锁）+ 更新成 X 锁"会死锁（见 CommunityMapper）
        Community community = requireByNameForUpdate(name);

        // **封禁判定必须在插入之前**：封禁会把这人的成员行置为已退出，
        // 如果先 revive 再判封禁，就得在同一个事务里回滚刚刚做的"复活"——
        // 靠抛异常回滚也能对，但读代码的人需要同时相信三件事才能确认它是对的。
        // 封禁只作用于当前社群，不影响登录与其他社群
        CommunityBan ban = banMapper.selectActive(community.getId(), userId);
        if (ban != null) {
            // 封禁是业务规则（HTTP 403 + 41006），message 里带上原因与到期，
            // 否则用户只能看到"你已被封禁"而不知道封到什么时候、找谁问
            throw new BizException(CommunityErrorCode.COMMUNITY_BANNED, banMessage(ban));
        }

        CommunityMember row = newMember(community.getId(), userId);
        boolean added;
        try {
            memberMapper.insert(row);
            added = true;                     // 新插入
        } catch (DuplicateKeyException e) {
            // 已有一行（可能 status=0 已退出，也可能 status=1 本来就在）
            added = memberMapper.revive(community.getId(), userId, row.getJoinedAt()) == 1;
        }
        if (added) {
            communityMapper.incrementMemberCount(community.getId());
            int cur = community.getMemberCount() == null ? 0 : community.getMemberCount();
            community.setMemberCount(cur + 1);
            log.info("加入社群 id={} userId={}", community.getId(), userId);
        } else {
            log.info("已在社群，幂等返回 id={} userId={}", community.getId(), userId);
        }
        return CommunityDetail.of(community);
    }

    /** 允许重复退出。所有者必须先转让社群。 */
    @Transactional
    public CommunityDetail leave(Long userId, String name) {
        Community community = requireByNameForUpdate(name);
        if (community.getOwnerId().equals(userId)) {
            throw new BizException(CommunityErrorCode.OWNER_CANNOT_LEAVE);
        }
        // 只有真的从"在社"变成"已退出"（affected=1）才扣计数，避免重复扣
        if (memberMapper.markLeft(community.getId(), userId) == 1) {
            communityMapper.decrementMemberCount(community.getId());
            int cur = community.getMemberCount() == null ? 0 : community.getMemberCount();
            community.setMemberCount(Math.max(0, cur - 1));
            log.info("退出社群 id={} userId={}", community.getId(), userId);
        }
        return CommunityDetail.of(community);
    }

    /** 我加入的社群。按 joined_at DESC, id DESC 游标分页（见 {@link #joinedCommunities}） */
    public CommunityPage mine(Long userId, String cursor, Integer limit) {
        return joinedCommunities(userId, cursor, limit, SORT_MINE);
    }

    public CommunityPage userCommunities(Long userId, String cursor, Integer limit) {
        return joinedCommunities(userId, cursor, limit, SORT_USER_JOINED);
    }

    private CommunityPage joinedCommunities(Long userId, String cursor, Integer limit, String sort) {
        int size = Paging.normalizeLimit(limit);
        CursorCodec.Cursor c = CursorCodec.decode(cursor, sort);

        LocalDateTime ts = c == null ? null : Paging.fromMillis(c.timestampMillis());
        Long cursorId = c == null ? null : c.id();
        List<CommunityMemberMapper.JoinedCommunityRow> rows =
                memberMapper.pageJoinedCommunities(userId, ts, cursorId, size + 1);
        int pageCount = Math.min(rows.size(), size);

        List<CommunitySummary> items = new ArrayList<>(pageCount);
        for (int i = 0; i < pageCount; i++) {
            CommunityMemberMapper.JoinedCommunityRow r = rows.get(i);
            items.add(new CommunitySummary(
                    r.id(),
                    r.name(),
                    r.description(),
                    r.avatarUrl(),
                    r.memberCount() == null ? 0 : r.memberCount(),
                    r.ownerId(),
                    r.createdAt()));
        }
        String next = null;
        if (rows.size() > size) {
            CommunityMemberMapper.JoinedCommunityRow last = rows.get(size - 1);
            next = CursorCodec.encode(sort, Paging.toMillis(last.joinedAt()), last.memberId());
        }
        return new CommunityPage(items, next);
    }

    /** 成员 ID 由持久层生成。 */
    private CommunityMember newMember(Long communityId, Long userId) {
        CommunityMember row = new CommunityMember();
        row.setCommunityId(communityId);
        row.setUserId(userId);
        row.setRole(CommunityMember.ROLE_MEMBER);
        row.setStatus(CommunityMember.STATUS_ACTIVE);
        row.setJoinedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        return row;
    }

    /** 先看所有者，再判封禁，最后查成员记录。封禁优先于残留的成员状态。 */
    public MembershipResponse membership(Long communityId, Long userId) {
        CommunityMapper.MembershipStateRow state = communityMapper.selectMembershipStateById(communityId, userId);
        if (state == null || state.communityStatus() == null || Community.STATUS_NORMAL != state.communityStatus()) {
            return MembershipResponse.notFound();
        }
        if (state.ownerId().equals(userId)) {
            return MembershipResponse.of(true, CommunityMember.ROLE_MEMBER, true);
        }
        if (state.banId() != null) {
            return MembershipResponse.banned(false, state.banReason(), state.banExpiresAt());
        }
        if (state.memberStatus() == null) {
            return MembershipResponse.of(false, null, false);
        }
        return MembershipResponse.of(true, state.memberRole(), false);
    }

    /** 所有成员写操作都先锁社群行。 */
    public Community requireByNameForUpdate(String name) {
        Community community = communityMapper.selectByNameKeyForUpdate(NameKeys.of(name));
        if (community == null) {
            throw new BizException(CommunityErrorCode.COMMUNITY_NOT_FOUND);
        }
        return community;
    }

    /** 封禁提示直接展示给用户，包含原因与到期时间。 */
    private static String banMessage(CommunityBan ban) {
        StringBuilder message = new StringBuilder(CommunityErrorCode.COMMUNITY_BANNED.message());
        if (ban.getReason() != null && !ban.getReason().isBlank()) {
            message.append("：").append(ban.getReason());
        }
        if (ban.getExpiresAt() == null) {
            message.append("；永久封禁");
        } else {
            message.append("；解封时间 ").append(BAN_UNTIL_FORMAT.format(ban.getExpiresAt()));
        }
        return message.toString();
    }
}
