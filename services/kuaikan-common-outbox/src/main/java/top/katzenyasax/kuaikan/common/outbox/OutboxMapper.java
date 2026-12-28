package top.katzenyasax.kuaikan.common.outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OutboxMapper extends BaseMapper<OutboxEvent> {

    /** 在调用方的业务事务中保存快照。序列化失败必须回滚整笔业务写入。 */
    default void enqueue(String topic, String eventId, Object event, ObjectMapper json) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setTopic(topic);
        try {
            row.setPayload(json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("事件序列化失败 topic=" + topic, e);
        }
        row.setStatus(OutboxEvent.STATUS_PENDING);
        row.setRetryCount(0);
        row.setNextRetryAt(LocalDateTime.now());
        insert(row);
    }

    /**
     * 取一批待投递事件。
     *
     * 单实例 + 单线程 {@code @Scheduled} 不会并发取到同一批，所以目前不需要
     * {@code FOR UPDATE SKIP LOCKED}。上多实例时要么加它、要么加分布式锁。
     */
    @Select("""
            SELECT * FROM t_outbox
            WHERE status = 0 AND next_retry_at <= #{now}
            ORDER BY next_retry_at ASC, id ASC
            LIMIT #{limit}
            """)
    List<OutboxEvent> pickPending(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Update("""
            <script>
            UPDATE t_outbox SET status = 1
            WHERE status = 0 AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            </script>
            """)
    int markSentBatch(@Param("ids") List<Long> ids);

    /** 失败：重试次数 +1，并把下次尝试时间推到退避点 */
    @Update("""
            UPDATE t_outbox
            SET retry_count = retry_count + 1, next_retry_at = #{nextRetryAt}
            WHERE id = #{id} AND status = 0
            """)
    int scheduleRetry(@Param("id") Long id, @Param("nextRetryAt") LocalDateTime nextRetryAt);

    @Update("UPDATE t_outbox SET status = 2 WHERE id = #{id} AND status = 0")
    int markAbandoned(@Param("id") Long id);

    /** 已投递的行保留一段时间后分批清掉，否则表无限增长 */
    @Delete("DELETE FROM t_outbox WHERE status = 1 AND created_at < #{before} LIMIT 1000")
    int purgeDelivered(@Param("before") LocalDateTime before);
}
