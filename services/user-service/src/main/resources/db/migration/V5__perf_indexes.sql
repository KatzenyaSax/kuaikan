-- 性能索引（只加不删，向后兼容）：
--   1. @mention 批量按昵称查正常用户：消除全表扫描
--   2. follows/states 查"谁关注了我"：覆盖索引替代全量回表
--   3. outbox 清理已投递记录：消除全表扫描
--   4. refresh_token 活跃会话与全端吊销：按 (user_id, revoked_at, issued_at) 过滤

CREATE INDEX idx_user_nickname ON t_user (nickname, status, id);
CREATE INDEX idx_followee_follower ON t_user_follow (followee_id, follower_id);
CREATE INDEX idx_outbox_status_created ON t_outbox (status, created_at);
CREATE INDEX idx_rt_user_revoked_issued ON t_refresh_token (user_id, revoked_at, issued_at);
