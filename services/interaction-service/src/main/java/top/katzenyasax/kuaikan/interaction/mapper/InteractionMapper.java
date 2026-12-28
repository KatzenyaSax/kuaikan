package top.katzenyasax.kuaikan.interaction.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import top.katzenyasax.kuaikan.interaction.domain.Interaction;
import top.katzenyasax.kuaikan.interaction.web.dto.TargetDelta;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface InteractionMapper extends BaseMapper<Interaction> {

    /** 只有实际插入新行时才发 ADDED。 */
    @Insert("""
            INSERT IGNORE INTO t_interaction (id, user_id, kind, target_type, target_id, created_at)
            VALUES (#{id}, #{userId}, #{kind}, #{targetType}, #{targetId}, #{createdAt})
            """)
    int insertIgnore(Interaction row);

    @Delete("""
            DELETE FROM t_interaction
            WHERE user_id = #{userId} AND kind = #{kind}
              AND target_type = #{targetType} AND target_id = #{targetId}
            """)
    int deleteByUnique(@Param("userId") Long userId,
                       @Param("kind") Integer kind,
                       @Param("targetType") Integer targetType,
                       @Param("targetId") Long targetId);

    record KindTargetCount(int kind, Long targetId, long cnt) {
    }

    record UserTargetKind(int kind, Long targetId) {
    }

    @Select("""
            <script>
            SELECT kind, target_id AS targetId, COUNT(*) AS cnt FROM t_interaction
            WHERE kind IN (1, 2) AND target_type = #{targetType} AND target_id IN
              <foreach collection="targetIds" item="tid" open="(" separator="," close=")">#{tid}</foreach>
            GROUP BY kind, target_id
            </script>
            """)
    List<KindTargetCount> countByTargetType(@Param("targetType") int targetType,
                                            @Param("targetIds") List<Long> targetIds);

    @Select("""
            <script>
            SELECT kind, target_id AS targetId FROM t_interaction
            WHERE user_id = #{userId} AND kind IN (1, 2) AND target_type = 1 AND target_id IN
              <foreach collection="targetIds" item="tid" open="(" separator="," close=")">#{tid}</foreach>
            </script>
            """)
    List<UserTargetKind> selectUserPostStates(@Param("userId") Long userId,
                                              @Param("targetIds") List<Long> targetIds);

    @Select("""
            <script>
            SELECT target_id AS targetId FROM t_interaction
            WHERE user_id = #{userId} AND kind = 1 AND target_type = 2 AND target_id IN
              <foreach collection="targetIds" item="tid" open="(" separator="," close=")">#{tid}</foreach>
            </script>
            """)
    List<Long> selectUserCommentLikes(@Param("userId") Long userId,
                                      @Param("targetIds") List<Long> targetIds);

    @Select("""
            <script>
            SELECT id, target_id, created_at FROM t_interaction
            WHERE user_id = #{userId} AND kind = #{kind} AND target_type = #{targetType}
            <if test="cursorAt != null">
              AND (created_at, id) &lt; (#{cursorAt}, #{cursorId})
            </if>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Interaction> pageByUserKind(@Param("userId") Long userId,
                                     @Param("kind") Integer kind,
                                     @Param("targetType") Integer targetType,
                                     @Param("cursorAt") LocalDateTime cursorAt,
                                     @Param("cursorId") Long cursorId,
                                     @Param("limit") int limit);

    // kind 和 target_type 是 idx_kind_type_created 的前缀，按种类分别查询时间窗口。
    @Select("""
            <script>
            SELECT target_id AS targetId, COUNT(*) AS cnt FROM t_interaction
            WHERE kind = #{kind} AND target_type = #{targetType} AND created_at &gt;= #{since}
              AND target_id IN
              <foreach collection="targetIds" item="tid" open="(" separator="," close=")">#{tid}</foreach>
            GROUP BY target_id
            </script>
            """)
    List<TargetDelta> countSince(@Param("kind") Integer kind,
                                 @Param("targetType") Integer targetType,
                                 @Param("since") LocalDateTime since,
                                 @Param("targetIds") List<Long> targetIds);
}
