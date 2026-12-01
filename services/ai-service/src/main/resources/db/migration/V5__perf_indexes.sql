-- 性能索引（只加不删，向后兼容）：
--   1. 会话列表（带 status=1）
--   2. 过期会话定时清理（status=0 或 updated_at < cutoff）
--   3. 消息关联动作按分页 ID 批量查询
--   4. 个人 AI 档案注入（带 category 排序，消除 filesort）
--   5. outbox 清理已投递记录：消除全表扫描
CREATE INDEX idx_conv_user_status_updated ON t_ai_conversation (user_id, status, updated_at DESC, id DESC);
CREATE INDEX idx_conv_status_updated ON t_ai_conversation (status, updated_at);
CREATE INDEX idx_action_conv_msg ON t_ai_action (conversation_id, message_id);
CREATE INDEX idx_profile_user_enabled_cat ON t_ai_profile_entry (user_id, enabled, category, updated_at DESC);
CREATE INDEX idx_outbox_status_created ON t_outbox (status, created_at);
