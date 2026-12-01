-- 性能索引（只加不删，向后兼容）：
--   1. 我的收藏分页覆盖索引（含 target_id，免回表）
--   2. outbox 清理已投递记录：消除全表扫描
CREATE INDEX idx_user_kind_created_cover ON t_interaction (user_id, kind, target_type, created_at DESC, id DESC, target_id);
CREATE INDEX idx_outbox_status_created ON t_outbox (status, created_at);
