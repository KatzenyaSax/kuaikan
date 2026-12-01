-- 性能索引（只加不删，向后兼容）：
--   1. 全部消息分页（type 为 null）：消除全量回表与 filesort
--   2. 未读计数按 type 分组：100% 覆盖索引，免回表与临时表
--   3. 未读消息列表（internal/messages/unread）：消除 filesort
CREATE INDEX idx_user_created ON t_message (user_id, created_at DESC, id DESC);
CREATE INDEX idx_unread_cover ON t_message (user_id, read_at, type);
CREATE INDEX idx_unread_created ON t_message (user_id, read_at, created_at DESC, id DESC);
