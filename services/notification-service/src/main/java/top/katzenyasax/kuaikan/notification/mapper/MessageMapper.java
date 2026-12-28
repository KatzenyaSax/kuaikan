package top.katzenyasax.kuaikan.notification.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import top.katzenyasax.kuaikan.notification.domain.Message;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MessageMapper extends BaseMapper<Message> {

    /** 同一用户对同一事件只收一条通知。只有实际插入时才推送。 */
    @Insert("""
            INSERT IGNORE INTO t_message
              (id, user_id, type, source_event_id, actor_id, actor_nickname, actor_avatar,
               target_type, target_id, target_title, community_name, post_id, comment_id,
               root_comment_id, excerpt, read_at, created_at)
            VALUES
              (#{id}, #{userId}, #{type}, #{sourceEventId}, #{actorId}, #{actorNickname}, #{actorAvatar},
               #{targetType}, #{targetId}, #{targetTitle}, #{communityName}, #{postId}, #{commentId},
               #{rootCommentId}, #{excerpt}, #{readAt}, #{createdAt})
            """)
    int insertIgnore(Message row);

    /** 一次查询各类未读数。 */
    @Select("""
            SELECT type, COUNT(*) AS cnt FROM t_message
            WHERE user_id = #{userId} AND read_at IS NULL
            GROUP BY type
            """)
    List<TypeCount> countUnreadByType(@Param("userId") Long userId);

    /** 关注冷却命中时返回 1，未命中时 MyBatis 返回 null。 */
    @Select("""
            SELECT 1 FROM t_message
            WHERE user_id = #{userId} AND type = 'FOLLOW' AND actor_id = #{actorId}
              AND created_at > #{cutoff}
            LIMIT 1
            """)
    Integer existsRecentFollow(@Param("userId") Long userId,
                               @Param("actorId") Long actorId,
                               @Param("cutoff") LocalDateTime cutoff);

    @Update("UPDATE t_message SET read_at = #{now} WHERE user_id = #{userId} AND read_at IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 按接收人限制更新范围，重复标记返回 0。 */
    @Update("""
            UPDATE t_message SET read_at = #{now}
            WHERE id = #{id} AND user_id = #{userId} AND read_at IS NULL
            """)
    int markRead(@Param("userId") Long userId,
                 @Param("id") Long id,
                 @Param("now") LocalDateTime now);

    @Select("""
            <script>
            SELECT * FROM t_message
            WHERE user_id = #{userId}
            <if test="type != null">
              AND type = #{type}
            </if>
            <if test="cursorAt != null">
              AND (created_at, id) &lt; (#{cursorAt}, #{cursorId})
            </if>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Message> pageMessages(@Param("userId") Long userId,
                               @Param("type") String type,
                               @Param("cursorAt") LocalDateTime cursorAt,
                               @Param("cursorId") Long cursorId,
                               @Param("limit") int limit);

    /** 一条 count 的小载体 */
    record TypeCount(String type, long cnt) {
    }
}
