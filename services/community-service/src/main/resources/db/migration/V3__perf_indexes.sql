-- 性能索引（只加不删，向后兼容）：
--   社群成员分页列表：消除按 community_id 拉全表再 filesort
CREATE INDEX idx_community_status_joined ON t_community_member (community_id, status, joined_at DESC, id DESC);
