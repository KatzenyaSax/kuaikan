package top.katzenyasax.kuaikan.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import top.katzenyasax.kuaikan.content.domain.Post;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PostMapper extends BaseMapper<Post> {

    @Select("""
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE community_id = #{communityId} AND status = 1
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<Post> firstPage(@Param("communityId") Long communityId, @Param("limit") int limit);

    /** 后续页。参数是上一页最后一行的 (created_at, id) */
    @Select("""
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE community_id = #{communityId} AND status = 1
              AND (created_at, id) < (#{createdAt}, #{id})
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<Post> pageAfter(@Param("communityId") Long communityId,
                         @Param("createdAt") LocalDateTime createdAt,
                         @Param("id") Long id,
                         @Param("limit") int limit);

    @Select("""
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE author_id = #{authorId} AND status = 1
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<Post> firstPageByAuthor(@Param("authorId") Long authorId, @Param("limit") int limit);

    /** 某个作者的后续页。参数是上一页最后一行的 (created_at, id) */
    @Select("""
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE author_id = #{authorId} AND status = 1
              AND (created_at, id) < (#{createdAt}, #{id})
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<Post> pageAfterByAuthor(@Param("authorId") Long authorId,
                                 @Param("createdAt") LocalDateTime createdAt,
                                 @Param("id") Long id,
                                 @Param("limit") int limit);

    @Select("""
            <script>
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE status = 1 AND author_id IN
            <foreach collection="authorIds" item="authorId" open="(" separator="," close=")">
              #{authorId}
            </foreach>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Post> firstPageByAuthors(@Param("authorIds") List<Long> authorIds,
                                  @Param("limit") int limit);

    /** 一批作者的后续页。游标仍是 (created_at, id)，与单作者列表完全一致 */
    @Select("""
            <script>
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE status = 1 AND author_id IN
            <foreach collection="authorIds" item="authorId" open="(" separator="," close=")">
              #{authorId}
            </foreach>
              AND (created_at, id) &lt; (#{createdAt}, #{id})
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Post> pageAfterByAuthors(@Param("authorIds") List<Long> authorIds,
                                  @Param("createdAt") LocalDateTime createdAt,
                                  @Param("id") Long id,
                                  @Param("limit") int limit);

    @Select("""
            <script>
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE status = 1 AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY created_at DESC, id DESC
            </script>
            """)
    List<Post> selectByIdsNormal(@Param("ids") List<Long> ids);

    @Select("""
            SELECT id, community_id, author_id, title, created_at FROM t_post
            WHERE status = 1
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            """)
    List<Post> latestPosts(@Param("limit") int limit);

    /** 窄投影元信息：免拉 MEDIUMTEXT body */
    @Select("SELECT id, community_id, author_id, title, status, share_count FROM t_post WHERE id = #{id}")
    Post selectMetaById(@Param("id") Long id);

    /** 内部目标快照用：只截前 200 字符正文，避免传输整篇 MEDIUMTEXT */
    @Select("SELECT id, community_id, author_id, title, LEFT(body, 200) AS body, status FROM t_post WHERE id = #{id}")
    Post selectTargetMetaById(@Param("id") Long id);

    @Select("SELECT share_count FROM t_post WHERE id = #{id}")
    Long selectShareCount(@Param("id") Long id);

    @Update("""
            UPDATE t_post
            SET comment_count = comment_count + 1,
                last_interaction_at = CASE
                    WHEN last_interaction_at IS NULL OR last_interaction_at < #{at} THEN #{at}
                    ELSE last_interaction_at
                END
            WHERE id = #{id}
            """)
    int incrementCommentCountAndTouch(@Param("id") Long id, @Param("at") LocalDateTime at);

    @Update("""
            UPDATE t_post SET comment_count = comment_count - 1
            WHERE id = #{id} AND comment_count > 0
            """)
    int decrementCommentCount(@Param("id") Long id);

    /** 按原状态做条件更新，只有实际删除时才写删除事件。 */
    @Update("UPDATE t_post SET status = 0 WHERE id = #{id} AND status = 1")
    int softDelete(@Param("id") Long id);

    /** 搜索重建按 ID 分页，仅取可见帖子。 */
    @Select("""
            <script>
            SELECT * FROM t_post
            WHERE status = 1
            <if test="cursor != null"> AND id &gt; #{cursor} </if>
            ORDER BY id ASC
            LIMIT #{limit}
            </script>
            """)
    List<Post> indexPage(@Param("cursor") Long cursor, @Param("limit") int limit);

    /** 浏览量批量回写。由 PostViewCounter 定时调用，一次一批增量 */
    @Update("UPDATE t_post SET view_count = view_count + #{delta} WHERE id = #{id}")
    int addViewCount(@Param("id") Long id, @Param("delta") int delta);

    @Update("UPDATE t_post SET share_count = share_count + 1 WHERE id = #{id}")
    int incrementShareCount(@Param("id") Long id);

    /**
     * 热榜候选帖：窗口内**创建**或**有过互动**的帖子。
     *
     * <b>为什么写成 UNION 而不是 OR</b>：`WHERE a >= x OR b >= y` 在 MySQL 里
     * 通常退化成全表扫描。拆成两条各走各的索引（`idx_status_created` /
     * `idx_status_last_interaction`）再 UNION 去重，两个分支都能用上索引。
     *
     * <b>为什么用 id 游标而不是 offset</b>：不变量 11。这里按 id 倒序翻页，
     * 与"最新帖"无关——候选集不需要有意义的时间序，只需要**不重不漏**。
     *
     * 窗口 `since` 由调用方按"半衰期的若干倍"算出来（见 p5-rank.md §3），
     * 不是拍脑袋的一刀切。
     */
    @Select("""
            <script>
            (
              SELECT id, title, author_id, community_id, comment_count, like_count,
                     favorite_count, view_count, share_count, last_interaction_at, created_at
              FROM t_post
              WHERE status = 1 AND created_at &gt;= #{since}
              <if test="cursor != null"> AND id &lt; #{cursor} </if>
              ORDER BY id DESC
              LIMIT #{limit}
            )
            UNION
            (
              SELECT id, title, author_id, community_id, comment_count, like_count,
                     favorite_count, view_count, share_count, last_interaction_at, created_at
              FROM t_post
              WHERE status = 1 AND last_interaction_at &gt;= #{since}
              <if test="cursor != null"> AND id &lt; #{cursor} </if>
              ORDER BY id DESC
              LIMIT #{limit}
            )
            ORDER BY id DESC
            LIMIT #{limit}
            </script>
            """)
    List<Post> rankCandidates(@Param("since") LocalDateTime since,
                              @Param("cursor") Long cursor,
                              @Param("limit") int limit);

    /**
     * 刷新最后互动时刻。热度用它当衰减基准。
     *
     * <b>只在更晚时更新</b>：并发下两个事件可能乱序到达，
     * 不加条件会把时间往回拨，让帖子凭空"变旧"。
     */
    @Update("""
            UPDATE t_post SET last_interaction_at = #{at}
            WHERE id = #{id}
              AND (last_interaction_at IS NULL OR last_interaction_at < #{at})
            """)
    int touchLastInteraction(@Param("id") Long id, @Param("at") LocalDateTime at);
}
