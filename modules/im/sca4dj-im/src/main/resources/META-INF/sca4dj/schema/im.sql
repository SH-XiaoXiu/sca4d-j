CREATE TABLE im_conversation (
    id BIGINT PRIMARY KEY,
    kind VARCHAR(128) NOT NULL,
    party_key VARCHAR(1024),
    subject_type VARCHAR(128),
    subject_id VARCHAR(256),
    last_seq BIGINT NOT NULL DEFAULT 0,
    last_message_id BIGINT,
    last_message_at TIMESTAMP WITH TIME ZONE,
    next_slot INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 按种类和全部创始参与方唯一的会话（如一对一咨询）才有 party_key；群聊等允许同样成员重复创建的会话为空。
CREATE UNIQUE INDEX uk_im_conversation_party_key
    ON im_conversation (party_key) WHERE party_key IS NOT NULL;

COMMENT ON TABLE im_conversation IS '保存 IM 会话：种类、关联业务对象、消息序号和成员槽位分配进度';
COMMENT ON COLUMN im_conversation.id IS '会话全局标识';
COMMENT ON COLUMN im_conversation.kind IS '具体应用声明的会话种类编码，冒号格式';
COMMENT ON COLUMN im_conversation.party_key IS '种类加排序后的创始参与方键，保证同一组参与方只有一个会话；为空表示不按参与方去重';
COMMENT ON COLUMN im_conversation.subject_type IS '当前关联业务对象的 Resource 类型，斜杠格式；为空表示没有关联对象';
COMMENT ON COLUMN im_conversation.subject_id IS '当前关联业务对象的 Resource 标识；与 subject_type 同时为空或同时有值';
COMMENT ON COLUMN im_conversation.last_seq IS '会话内已分配的最大消息序号；没有消息时为 0';
COMMENT ON COLUMN im_conversation.last_message_id IS '最近一条消息的标识；没有消息时为空';
COMMENT ON COLUMN im_conversation.last_message_at IS '最近一条消息的发送时间；没有消息时为空';
COMMENT ON COLUMN im_conversation.next_slot IS '下一个成员可分配的已读位图槽位；槽位从 0 递增且不复用';
COMMENT ON COLUMN im_conversation.created_at IS '会话创建时间';
COMMENT ON COLUMN im_conversation.updated_at IS '会话最近更新时间，由数据库触发器维护';

CREATE TRIGGER set_im_conversation_updated_at
    BEFORE UPDATE ON im_conversation
    FOR EACH ROW EXECUTE FUNCTION sca4dj_set_updated_at();

CREATE TABLE im_conversation_party (
    id BIGINT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    party_type VARCHAR(128) NOT NULL,
    party_id VARCHAR(256) NOT NULL,
    party_key VARCHAR(400) NOT NULL,
    last_read_seq BIGINT NOT NULL DEFAULT 0,
    activity_id BIGINT NOT NULL,
    hidden_at TIMESTAMP WITH TIME ZONE,
    joined_at TIMESTAMP WITH TIME ZONE NOT NULL,
    left_at TIMESTAMP WITH TIME ZONE
);

CREATE UNIQUE INDEX uk_im_conversation_party_member
    ON im_conversation_party (conversation_id, party_key);
-- 会话列表按参与方读取未隐藏、未退出的会话，按最近活动倒序翻页。
CREATE INDEX idx_im_conversation_party_activity
    ON im_conversation_party (party_key, activity_id DESC) WHERE hidden_at IS NULL AND left_at IS NULL;

COMMENT ON TABLE im_conversation_party IS '保存会话的各个参与方及参与方级别的已读水位和列表状态';
COMMENT ON COLUMN im_conversation_party.id IS '参与方记录全局标识';
COMMENT ON COLUMN im_conversation_party.conversation_id IS '所属 im_conversation.id';
COMMENT ON COLUMN im_conversation_party.party_type IS '参与方 Resource 类型，斜杠格式，如 IAM/PRINCIPAL 或具体应用声明的类型';
COMMENT ON COLUMN im_conversation_party.party_id IS '参与方 Resource 标识';
COMMENT ON COLUMN im_conversation_party.party_key IS '参与方键：类型斜杠格式、冒号、标识';
COMMENT ON COLUMN im_conversation_party.last_read_seq IS '该参与方任一成员读到的最大消息序号；未读数为会话 last_seq 减去该值';
COMMENT ON COLUMN im_conversation_party.activity_id IS '会话最近活动标识：最近一条消息的标识，没有消息时为会话标识；会话列表按它倒序';
COMMENT ON COLUMN im_conversation_party.hidden_at IS '该参与方从列表隐藏会话的时间；会话有新消息时清空；为空表示显示';
COMMENT ON COLUMN im_conversation_party.joined_at IS '参与方加入会话的时间';
COMMENT ON COLUMN im_conversation_party.left_at IS '参与方退出会话的时间；为空表示仍在会话中';

CREATE TABLE im_conversation_member (
    id BIGINT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    party_key VARCHAR(400) NOT NULL,
    subject_id BIGINT NOT NULL,
    account_id BIGINT,
    principal_id BIGINT,
    slot INTEGER NOT NULL,
    last_read_seq BIGINT NOT NULL DEFAULT 0,
    read_at TIMESTAMP WITH TIME ZONE,
    joined_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX uk_im_conversation_member_slot
    ON im_conversation_member (conversation_id, slot);
-- 同一参与方名义下，同一 Subject 与 Principal 组合只登记一次；没有 Principal 的 Subject（如 AI 应用）按 0 参与唯一判断。
CREATE UNIQUE INDEX uk_im_conversation_member_identity
    ON im_conversation_member (conversation_id, party_key, subject_id, COALESCE(principal_id, 0));

COMMENT ON TABLE im_conversation_member IS '保存以某个参与方名义在会话中发言或阅读的 IAM 身份、已读位图槽位和成员级已读水位';
COMMENT ON COLUMN im_conversation_member.id IS '成员记录全局标识';
COMMENT ON COLUMN im_conversation_member.conversation_id IS '所属 im_conversation.id';
COMMENT ON COLUMN im_conversation_member.party_key IS '成员代表的参与方键，对应 im_conversation_party.party_key';
COMMENT ON COLUMN im_conversation_member.subject_id IS '成员的 IAM Subject 标识';
COMMENT ON COLUMN im_conversation_member.account_id IS '成员最近一次登记时使用的 IAM Account 标识；系统或应用身份可为空';
COMMENT ON COLUMN im_conversation_member.principal_id IS '成员的 IAM Principal 标识；没有业务身份的 Subject 为空';
COMMENT ON COLUMN im_conversation_member.slot IS '成员在 im_message.read_bits 中的位序号，从 0 开始，会话内不复用';
COMMENT ON COLUMN im_conversation_member.last_read_seq IS '成员读到的最大消息序号';
COMMENT ON COLUMN im_conversation_member.read_at IS '成员最近一次推进已读水位的时间；从未阅读时为空';
COMMENT ON COLUMN im_conversation_member.joined_at IS '成员首次在会话中发言或阅读的时间';

CREATE TABLE im_message (
    id BIGINT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    seq BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    contents JSONB NOT NULL,
    read_bits BIT VARYING NOT NULL,
    client_message_id VARCHAR(64) NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX uk_im_message_seq
    ON im_message (conversation_id, seq);
CREATE UNIQUE INDEX uk_im_message_client
    ON im_message (conversation_id, member_id, client_message_id);

COMMENT ON TABLE im_message IS '只追加保存 IM 消息、发送成员和按成员槽位记录的已读位图';
COMMENT ON COLUMN im_message.id IS '消息全局标识';
COMMENT ON COLUMN im_message.conversation_id IS '所属 im_conversation.id';
COMMENT ON COLUMN im_message.seq IS '会话内从 1 开始连续递增的消息序号，客户端按它排序、补拉和去重';
COMMENT ON COLUMN im_message.member_id IS '发送成员 im_conversation_member.id';
COMMENT ON COLUMN im_message.contents IS '按 MessageContentCodec 编码的消息内容数组';
COMMENT ON COLUMN im_message.read_bits IS '已读位图：第 n 位（从左起，0 开始）为 1 表示槽位 n 的成员已读；长度不足的位视为未读';
COMMENT ON COLUMN im_message.client_message_id IS '发送端生成的消息号；同一成员在同一会话内重复提交只保存一次';
COMMENT ON COLUMN im_message.sent_at IS '服务端接收消息的时间';

CREATE TABLE im_archive_segment (
    conversation_id BIGINT NOT NULL,
    first_seq BIGINT NOT NULL,
    last_seq BIGINT NOT NULL,
    message_count INTEGER NOT NULL,
    size_bytes BIGINT NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    format_version INTEGER NOT NULL,
    archived_at TIMESTAMP WITH TIME ZONE NOT NULL,
    cutoff TIMESTAMP WITH TIME ZONE NOT NULL,
    backend_id TEXT NOT NULL,
    container TEXT NOT NULL,
    object_key TEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    PRIMARY KEY (conversation_id, first_seq),
    CHECK (first_seq > 0),
    CHECK (last_seq >= first_seq),
    CHECK (message_count = last_seq - first_seq + 1),
    CHECK (status IN ('WRITING', 'DISCARDING', 'READY'))
);

CREATE UNIQUE INDEX uk_im_archive_object
    ON im_archive_segment (backend_id, container, object_key);
CREATE INDEX idx_im_archive_cleanup
    ON im_archive_segment (archived_at) WHERE status IN ('WRITING', 'DISCARDING');

COMMENT ON TABLE im_archive_segment IS '会话归档段，写入期间保留对象位置供中断清理';
COMMENT ON COLUMN im_archive_segment.first_seq IS '首条消息序号，含该条';
COMMENT ON COLUMN im_archive_segment.last_seq IS '末条消息序号，含该条';
COMMENT ON COLUMN im_archive_segment.sha256 IS '归档对象原始字节的 SHA-256 十六进制摘要';
COMMENT ON COLUMN im_archive_segment.status IS 'WRITING 写入中，DISCARDING 清理中，READY 已校验并提交';

CREATE TABLE im_archive_watermark (
    conversation_id BIGINT PRIMARY KEY,
    archived_up_to_seq BIGINT NOT NULL CHECK (archived_up_to_seq >= 0)
);

COMMENT ON TABLE im_archive_watermark IS '每个会话已连续归档的最大序号';

CREATE TABLE im_archive_dedup (
    conversation_id BIGINT NOT NULL,
    member_id BIGINT NOT NULL,
    client_message_id VARCHAR(64) NOT NULL,
    seq BIGINT NOT NULL,
    archived_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (conversation_id, member_id, client_message_id)
);

CREATE INDEX idx_im_archive_dedup_expiry ON im_archive_dedup (archived_at);

COMMENT ON TABLE im_archive_dedup IS '按会话和发送成员保留已归档消息的客户端消息号';
COMMENT ON COLUMN im_archive_dedup.archived_at IS '去重保留期的起算时间';
