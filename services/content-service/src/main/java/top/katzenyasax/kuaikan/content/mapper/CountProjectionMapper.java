package top.katzenyasax.kuaikan.content.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/** 用相对更新避免并发写入互相覆盖。 */
@Mapper
public interface CountProjectionMapper {

    @Update("""
            UPDATE t_post
            SET like_count = like_count + #{delta},
                last_interaction_at = CASE
                    WHEN last_interaction_at IS NULL OR last_interaction_at < #{at} THEN #{at}
                    ELSE last_interaction_at
                END
            WHERE id = #{id} AND like_count + #{delta} >= 0
            """)
    int applyPostLikeAndTouch(@Param("id") Long id, @Param("delta") int delta, @Param("at") LocalDateTime at);

    @Update("""
            UPDATE t_post
            SET favorite_count = favorite_count + #{delta},
                last_interaction_at = CASE
                    WHEN last_interaction_at IS NULL OR last_interaction_at < #{at} THEN #{at}
                    ELSE last_interaction_at
                END
            WHERE id = #{id} AND favorite_count + #{delta} >= 0
            """)
    int applyPostFavoriteAndTouch(@Param("id") Long id, @Param("delta") int delta, @Param("at") LocalDateTime at);

    @Update("UPDATE t_comment SET like_count = like_count + #{delta} WHERE id = #{id} AND like_count + #{delta} >= 0")
    int applyCommentLike(@Param("id") Long id, @Param("delta") int delta);
}
