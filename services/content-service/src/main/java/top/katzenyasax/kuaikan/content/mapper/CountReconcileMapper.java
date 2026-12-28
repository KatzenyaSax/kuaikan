package top.katzenyasax.kuaikan.content.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CountReconcileMapper {

    record CountRow(Long id, long likeCount, long favoriteCount) {
    }

    @Select("SELECT id, like_count AS likeCount, favorite_count AS favoriteCount FROM t_post WHERE id > #{cursor} ORDER BY id ASC LIMIT #{limit}")
    List<CountRow> pagePostCounts(@Param("cursor") long cursor, @Param("limit") int limit);

    @Select("SELECT id, like_count AS likeCount, 0 AS favoriteCount FROM t_comment WHERE id > #{cursor} ORDER BY id ASC LIMIT #{limit}")
    List<CountRow> pageCommentCounts(@Param("cursor") long cursor, @Param("limit") int limit);

    @Update("""
            UPDATE t_post
            SET like_count = #{likeCount}, favorite_count = #{favoriteCount}
            WHERE id = #{id}
            """)
    int overwritePostCounts(@Param("id") Long id,
                            @Param("likeCount") long likeCount,
                            @Param("favoriteCount") long favoriteCount);

    @Update("UPDATE t_comment SET like_count = #{likeCount} WHERE id = #{id}")
    int overwriteCommentLikeCount(@Param("id") Long id, @Param("likeCount") long likeCount);
}
