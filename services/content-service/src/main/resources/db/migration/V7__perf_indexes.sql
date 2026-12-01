-- 性能索引（只加不删，向后兼容）：
--   1. 按作者查帖（含 /following 多作者）：补齐 status 覆盖条件
--   2. 热榜统计窗口内评论增量：按 (post_id, status, created_at) 覆盖扫描
--   3. outbox 清理已投递记录：消除全表扫描
CREATE INDEX idx_author_status_created ON t_post (author_id, status, created_at DESC, id DESC);
CREATE INDEX idx_comment_post_status_created ON t_comment (post_id, status, created_at);
CREATE INDEX idx_outbox_status_created ON t_outbox (status, created_at);
