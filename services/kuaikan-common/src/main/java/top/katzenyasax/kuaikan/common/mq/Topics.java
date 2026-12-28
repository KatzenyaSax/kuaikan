package top.katzenyasax.kuaikan.common.mq;

/** RocketMQ 主题与事件结构是跨服务契约。不兼容变更需另开主题，名称用下划线分隔。 */
public final class Topics {

    /** P0 冒烟专用 topic，P3 起由真实的领域事件取代 */
    public static final String P0_SMOKE = "kuaikan_p0_smoke";

    /** {@link InteractionChange} 用 kind 区分赞和收藏，用 change 区分新增和取消。 */
    public static final String INTERACTION_CHANGED = "kuaikan_interaction_changed";

    /** {@link CommentCreated} 包含一级评论和回复。 */
    public static final String COMMENT_CREATED = "kuaikan_comment_created";

    /** {@link UserBanned} 只在封禁时发送。 */
    public static final String USER_BANNED = "kuaikan_user_banned";

    /** {@link UserFollowed} 只在新增关注时发送。 */
    public static final String USER_FOLLOWED = "kuaikan_user_followed";

    /** {@link PostCreated} 异步写入关键词和向量索引。 */
    public static final String POST_CREATED = "kuaikan_post_created";

    /** {@link PostDeleted} 从两个索引中删除帖子。 */
    public static final String POST_DELETED = "kuaikan_post_deleted";

    /** {@link UserProfileUpdated} 同步历史帖子的作者昵称。 */
    public static final String USER_PROFILE_UPDATED = "kuaikan_user_profile_updated";

    /** {@link NoteChanged} 只含标识信息，禁止携带私密笔记正文。 */
    public static final String NOTE_CHANGED = "kuaikan_note_changed";

    private Topics() {
    }
}
