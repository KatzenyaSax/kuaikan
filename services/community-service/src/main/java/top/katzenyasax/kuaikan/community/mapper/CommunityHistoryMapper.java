package top.katzenyasax.kuaikan.community.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import top.katzenyasax.kuaikan.community.domain.CommunityHistory;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CommunityHistoryMapper extends BaseMapper<CommunityHistory> {

    @Select("""
            <script>
            SELECT * FROM t_community_history
            WHERE community_id = #{communityId}
            <if test="category != null">
              AND category = #{category}
            </if>
            <if test="cursorAt != null">
              AND (created_at, id) &lt; (#{cursorAt}, #{cursorId})
            </if>
            ORDER BY created_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<CommunityHistory> pageHistory(@Param("communityId") Long communityId,
                                       @Param("category") String category,
                                       @Param("cursorAt") LocalDateTime cursorAt,
                                       @Param("cursorId") Long cursorId,
                                       @Param("limit") int limit);
}
