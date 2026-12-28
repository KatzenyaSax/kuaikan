package top.katzenyasax.kuaikan.content.service;

import org.slf4j.Logger;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import top.katzenyasax.kuaikan.common.api.Result;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.common.error.CommonErrorCode;
import top.katzenyasax.kuaikan.common.error.CommunityErrorCode;
import top.katzenyasax.kuaikan.content.feign.CommunityMembershipClient;
import top.katzenyasax.kuaikan.content.feign.MembershipView;

/** 发帖、评论及管理操作共用的社群权限检查。 */
final class MembershipGuard {

    /**
     * 封禁到期展示格式。**必须与 community-service 的 BAN_UNTIL_FORMAT 一样**：
     * 同一个用户在"加入社群"和"发帖"两个入口看到的提示必须逐字相同，
     * 否则会被当成两件不同的事。
     */
    private static final DateTimeFormatter BAN_UNTIL_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private MembershipGuard() {
    }

    /** 依次校验社群、封禁和成员身份，保证被封用户得到正确提示。 */
    static void requireCanWrite(CommunityMembershipClient client, Long communityId, Long userId,
                                String action, Logger log) {
        MembershipView view = fetch(client, communityId, userId, action, log);
        if (!view.exists()) {
            throw new BizException(CommunityErrorCode.COMMUNITY_NOT_FOUND);
        }
        if (view.banned()) {
            throw new BizException(CommunityErrorCode.COMMUNITY_BANNED, banMessage(view));
        }
        if (!view.member()) {
            throw new BizException(CommunityErrorCode.NOT_MEMBER);
        }
    }

    /** 删除他人内容需要当前社群的管理权限。 */
    static void requireCommunityAdmin(CommunityMembershipClient client, Long communityId, Long userId,
                                      String action, String forbiddenMessage, Logger log) {
        MembershipView view = fetch(client, communityId, userId, action, log);
        if (!view.exists() || !view.admin()) {
            throw new BizException(CommonErrorCode.FORBIDDEN, forbiddenMessage);
        }
    }

    /** 41006 的 message：原因 + 到期时间 / 永久，与 community-service 逐字一致 */
    static String banMessage(MembershipView view) {
        StringBuilder message = new StringBuilder(CommunityErrorCode.COMMUNITY_BANNED.message());
        if (view.banReason() != null && !view.banReason().isBlank()) {
            message.append("：").append(view.banReason());
        }
        message.append(banTail(view.bannedUntil()));
        return message.toString();
    }

    private static String banTail(LocalDateTime bannedUntil) {
        // banned=true 且 bannedUntil=null 表示永久封禁
        return bannedUntil == null ? "；永久封禁" : "；解封时间 " + BAN_UNTIL_FORMAT.format(bannedUntil);
    }

    private static MembershipView fetch(CommunityMembershipClient client, Long communityId, Long userId,
                                        String action, Logger log) {
        Result<MembershipView> result;
        try {
            result = client.membership(communityId, userId);
        } catch (Exception e) {
            log.error("{}：社群权限校验失败 communityId={} userId={}", action, communityId, userId, e);
            throw new BizException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
        }
        if (result == null || result.data() == null) {
            log.error("{}：社群权限校验返回空 body communityId={} userId={}", action, communityId, userId);
            throw new BizException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
        }
        return result.data();
    }
}
