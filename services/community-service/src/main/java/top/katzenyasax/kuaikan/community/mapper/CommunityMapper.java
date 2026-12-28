package top.katzenyasax.kuaikan.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import top.katzenyasax.kuaikan.community.domain.Community;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CommunityMapper extends BaseMapper<Community> {

    record MembershipStateRow(
            Long communityId,
            Long ownerId,
            Integer communityStatus,
            Long banId,
            String banReason,
            LocalDateTime banExpiresAt,
            Integer memberRole,
            Integer memberStatus
    ) {
    }

    @Select("""
            <script>
            SELECT id, name, description, avatar_url, member_count, owner_id, created_at
            FROM t_community
            WHERE status = 1
            <if test="cursorAt != null">
              AND (created_at, id) &lt; (#{cursorAt}, #{cursorId})
            </if>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Community> pageCommunities(@Param("cursorAt") LocalDateTime cursorAt,
                                    @Param("cursorId") Long cursorId,
                                    @Param("limit") int limit);

    @Select("""
            SELECT c.id AS communityId,
                   c.owner_id AS ownerId,
                   c.status AS communityStatus,
                   b.id AS banId,
                   b.reason AS banReason,
                   b.expires_at AS banExpiresAt,
                   m.role AS memberRole,
                   m.status AS memberStatus
            FROM t_community c
            LEFT JOIN t_community_ban b
              ON b.community_id = c.id AND b.user_id = #{userId}
             AND b.status = 1 AND (b.expires_at IS NULL OR b.expires_at > NOW(3))
            LEFT JOIN t_community_member m
              ON m.community_id = c.id AND m.user_id = #{userId} AND m.status = 1
            WHERE c.id = #{communityId}
            LIMIT 1
            """)
    MembershipStateRow selectMembershipStateById(@Param("communityId") Long communityId,
                                                 @Param("userId") Long userId);

    @Select("""
            SELECT c.id AS communityId,
                   c.owner_id AS ownerId,
                   c.status AS communityStatus,
                   b.id AS banId,
                   b.reason AS banReason,
                   b.expires_at AS banExpiresAt,
                   m.role AS memberRole,
                   m.status AS memberStatus
            FROM t_community c
            LEFT JOIN t_community_ban b
              ON b.community_id = c.id AND b.user_id = #{userId}
             AND b.status = 1 AND (b.expires_at IS NULL OR b.expires_at > NOW(3))
            LEFT JOIN t_community_member m
              ON m.community_id = c.id AND m.user_id = #{userId} AND m.status = 1
            WHERE c.name_key = #{nameKey} AND c.status = 1
            LIMIT 1
            """)
    MembershipStateRow selectMembershipStateByNameKey(@Param("nameKey") String nameKey,
                                                      @Param("userId") Long userId);

    /** 加入、退出、封禁都先锁社群行，避免并发写成员记录时出现锁升级冲突。 */
    @Select("""
            SELECT * FROM t_community
            WHERE name_key = #{nameKey} AND status = 1
            FOR UPDATE
            """)
    Community selectByNameKeyForUpdate(@Param("nameKey") String nameKey);

    /**
     * 成员数 +1。
     *
     * <b>相对更新，绝不读-改-写</b>：先 SELECT 再 UPDATE 在并发下会丢更新
     * （两个请求都读到 5、都写 6，实际加进来 2 个成员）。
     */
    @Update("UPDATE t_community SET member_count = member_count + 1 WHERE id = #{id}")
    int incrementMemberCount(@Param("id") Long id);

    /**
     * 成员数 -1。带 {@code member_count > 0} 保护：
     * 脏数据或重复扣减时不至于把无符号列减到回绕成 42 亿。
     */
    @Update("""
            UPDATE t_community SET member_count = member_count - 1
            WHERE id = #{id} AND member_count > 0
            """)
    int decrementMemberCount(@Param("id") Long id);

    /** 显式写入 NULL 才能清空头像和公告。 */
    @Update("""
            UPDATE t_community
            SET description = #{description,jdbcType=VARCHAR},
                avatar_url = #{avatarUrl,jdbcType=VARCHAR},
                announcement = #{announcement,jdbcType=VARCHAR}
            WHERE id = #{id} AND status = 1
            """)
    int updateInfo(@Param("id") Long id,
                   @Param("description") String description,
                   @Param("avatarUrl") String avatarUrl,
                   @Param("announcement") String announcement);

    /** 管理员身份以 owner_id 为准。 */
    @Update("UPDATE t_community SET owner_id = #{ownerId} WHERE id = #{id} AND status = 1")
    int updateOwner(@Param("id") Long id, @Param("ownerId") Long ownerId);
}
