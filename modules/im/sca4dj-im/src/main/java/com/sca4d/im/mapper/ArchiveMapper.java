package com.sca4d.im.mapper;

import org.apache.ibatis.annotations.Param;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/** 读取连续消息范围、管理归档目录并按预期水位提交归档。所有写入方法由 MessageArchive 放在明确的短事务中调用。 */
public interface ArchiveMapper {
    /**
     * 领取当前没有待处理段且首条消息已达到截止时间的会话。
     * SQL 使用会话行级 {@code FOR UPDATE SKIP LOCKED}，调用方必须在同一事务中登记 WRITING 段后再提交。
     *
     * @param keep 每个会话必须保留在线的最近消息数
     * @param cutoff 允许归档的发送时间上界
     * @return 已锁定的会话标识，最多返回 Mapper SQL 规定的批量上限
     */
    @NotNull
    List<Long> selectCandidates(
            @Param("keep") int keep,
            @Param("cutoff") @NotNull Instant cutoff);

    /** @return 会话已经提交的最大连续归档序号，没有归档记录时为 0 */
    long selectWatermark(@Param("id") long id);

    /** @return 加行锁读取的会话最大消息序号；会话不存在时由数据库映射失败 */
    long selectLastSeqForUpdate(@Param("id") long id);

    /**
     * 在候选范围内选择最早不能跨越保留截止时间的消息序号。
     *
     * @return 本段最后序号；没有满足条件的连续消息时为空
     */
    @Nullable
    Long selectEnd(
            @Param("id") long id,
            @Param("first") long first,
            @Param("last") long last,
            @Param("cutoff") @NotNull Instant cutoff);

    /** @return 指定范围内按序号升序编码的消息 JSON，每行对应一条消息 */
    @NotNull
    List<String> selectMessages(@Param("id") long id, @Param("first") long first, @Param("last") long last);

    /** @return 会话参与方和成员的 JSON 对象文本，用于固定归档段读取快照 */
    @NotNull
    String selectParticipants(@Param("id") long id);

    /** @return 新增 WRITING 段为 1；首序号已被其他段占用时为 0 */
    int insertSegment(@NotNull ArchiveSegment segment);

    /** @return 将 WRITING 段标记为 READY 的影响行数；段已被清理或重复提交时为 0 */
    int updateSegment(
            @Param("segment") @NotNull ArchiveSegment segment,
            @Param("size") long size,
            @Param("digest") @NotNull String digest);

    /** @return 连续水位更新为 1；旧水位不是段首序号前一位时为 0 */
    int upsertWatermark(@NotNull ArchiveSegment segment);

    /** @return 写入归档客户端消息号去重记录的行数 */
    int insertDedup(@NotNull ArchiveSegment segment);

    /** @return 删除在线消息的行数；不是完整段时由调用方回滚事务 */
    int deleteMessages(@NotNull ArchiveSegment segment);

    /** @return 截止序号之前已提交的归档段数，用于检查导出目录是否重叠 */
    long countSegmentsThrough(@Param("id") long id, @Param("end") long end);

    /** @return 取得 WRITING 或 DISCARDING 清理权为 1；READY 段不会被清理 */
    int claimPending(@NotNull ArchiveSegment segment);

    /** @return 删除已超过客户端消息号去重保留期的记录数 */
    int deleteDedupBefore(@Param("before") @NotNull Instant before);

    /** @return 指定会话和首序号的 READY 段；没有时为空 */
    @Nullable
    ArchiveSegment selectSegment(@Param("id") long id, @Param("first") long first);

    /** @return 已超时且仍未 READY 的段，调用方在事务外删除对象后再删除目录 */
    @NotNull
    List<ArchiveSegment> selectPendingBefore(@Param("before") @NotNull Instant before);

    /** @return 删除指定清理段的行数；段已经被其他实例处理时为 0 */
    int deletePending(@NotNull ArchiveSegment segment);
}
