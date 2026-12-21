-- 文件记录持久化对象存储原生 Multipart Upload 的 UploadId，供上下文校验和过期中止使用。
ALTER TABLE storage_file ADD COLUMN multipart_upload_id VARCHAR(256);
COMMENT ON COLUMN storage_file.multipart_upload_id IS '对象存储原生 Multipart Upload 的服务端 UploadId；普通上传为空';
