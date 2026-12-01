package top.katzenyasax.kuaikan.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import top.katzenyasax.kuaikan.ai.domain.AiNote;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AiNoteMapper extends BaseMapper<AiNote> {

    record NoteSummaryRow(
            Long id,
            Long ownerId,
            String title,
            String contentPreview,
            Integer charLen,
            Integer enabled,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {}

    @Select("""
            <script>
            SELECT id, owner_id, title,
                   LEFT(TRIM(content), 420) AS content_preview,
                   CHAR_LENGTH(content) AS char_len,
                   enabled, created_at, updated_at
            FROM t_ai_note
            WHERE owner_id = #{ownerId}
            <if test="cursorUpdatedAt != null and cursorId != null">
              AND (updated_at, id) &lt; (#{cursorUpdatedAt}, #{cursorId})
            </if>
            ORDER BY updated_at DESC, id DESC
            LIMIT #{limit}
            </script>
            """)
    List<NoteSummaryRow> pageNoteSummaries(@Param("ownerId") Long ownerId,
                                             @Param("cursorUpdatedAt") LocalDateTime cursorUpdatedAt,
                                             @Param("cursorId") Long cursorId,
                                             @Param("limit") int limit);
}
