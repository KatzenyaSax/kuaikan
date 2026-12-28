package top.katzenyasax.kuaikan.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import top.katzenyasax.kuaikan.community.domain.CommunityBan;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CommunityBanMapper extends BaseMapper<CommunityBan> {

    /** 按当前时间判断是否仍在封禁期。 */
    @Select("""
            SELECT * FROM t_community_ban
            WHERE community_id = #{communityId} AND user_id = #{userId}
              AND status = 1 AND (expires_at IS NULL OR expires_at > NOW(3))
            """)
    CommunityBan selectActive(@Param("communityId") Long communityId, @Param("userId") Long userId);

    /** 只展示仍有效的封禁。 */
    @Select("""
            SELECT * FROM t_community_ban
            WHERE community_id = #{communityId}
              AND status = 1 AND (expires_at IS NULL OR expires_at > NOW(3))
            ORDER BY banned_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<CommunityBan> selectActiveFirstPage(@Param("communityId") Long communityId,
                                             @Param("limit") int limit);

    @Select("""
            SELECT * FROM t_community_ban
            WHERE community_id = #{communityId}
              AND status = 1 AND (expires_at IS NULL OR expires_at > NOW(3))
              AND (banned_at, id) < (#{bannedAt}, #{id})
            ORDER BY banned_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<CommunityBan> selectActivePageAfter(@Param("communityId") Long communityId,
                                             @Param("bannedAt") LocalDateTime bannedAt,
                                             @Param("id") Long id,
                                             @Param("limit") int limit);

    /** 同一社群和用户仅保留一条封禁记录，重新封禁时覆盖。 */
    @Update("""
            UPDATE t_community_ban
            SET status = 1,
                banned_by = #{bannedBy},
                reason = #{reason,jdbcType=VARCHAR},
                expires_at = #{expiresAt,jdbcType=TIMESTAMP},
                banned_at = #{bannedAt},
                unbanned_at = NULL,
                unbanned_by = NULL
            WHERE community_id = #{communityId} AND user_id = #{userId}
            """)
    int reban(@Param("communityId") Long communityId,
              @Param("userId") Long userId,
              @Param("bannedBy") Long bannedBy,
              @Param("reason") String reason,
              @Param("expiresAt") LocalDateTime expiresAt,
              @Param("bannedAt") LocalDateTime bannedAt);

    /** 只解封仍有效的记录，只有更新成功才写历史。 */
    @Update("""
            UPDATE t_community_ban
            SET status = 0, unbanned_at = #{now}, unbanned_by = #{operatorId}
            WHERE community_id = #{communityId} AND user_id = #{userId}
              AND status = 1 AND (expires_at IS NULL OR expires_at > NOW(3))
            """)
    int liftActive(@Param("communityId") Long communityId,
                   @Param("userId") Long userId,
                   @Param("operatorId") Long operatorId,
                   @Param("now") LocalDateTime now);
}
