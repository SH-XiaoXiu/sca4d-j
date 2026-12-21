-- IM 归档增加段目录、连续水位和已归档客户端消息号去重表。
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
