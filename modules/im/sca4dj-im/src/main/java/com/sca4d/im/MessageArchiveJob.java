package com.sca4d.im;

import com.sca4d.core.api.job.DirectJob;
import com.sca4d.core.api.job.Job;
import com.sca4d.core.api.job.JobExecution;
import com.sca4d.core.api.job.JobKey;
import com.sca4d.core.api.job.JobRunRecording;
import com.sca4d.core.api.job.JobTarget;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.retry.RetryRule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

/**
 * 把 IM 归档扫描声明为由全部在线 Job worker 执行的无记录任务。
 *
 * <p>Job 本身不保存运行结果，也不使用 JVM 内互斥。每个实例执行同一扫描时由 IM 归档表的行锁、待处理段和连续水位仲裁，
 * 因此任务重复触发只会继续未完成段，不会使同一段重复提交。
 */
public final class MessageArchiveJob extends DirectJob<Void, Void> {

    static final JobKey KEY = new JobKey("IM/ARCHIVE");

    private static final TreeCode CAPABILITY = TreeCode.ofColon("JOB:WORKER");

    private final @NotNull MessageArchive archive;

    /**
     * 创建归档 Job。
     *
     * @param archive 执行数据库领取、外部存储和水位提交的归档服务
     */
    public MessageArchiveJob(@NotNull MessageArchive archive) {
        this.archive = Objects.requireNonNull(archive, "MessageArchive 不能为空");
    }

    @Override
    public @NotNull JobKey key() {
        return KEY;
    }

    @Override
    public int definitionVersion() {
        return 1;
    }

    @Override
    public @NotNull Class<Void> inputType() {
        return Void.class;
    }

    @Override
    public @NotNull Class<Void> outputType() {
        return Void.class;
    }

    @Override
    public @NotNull TreeCode requiredCapability() {
        return CAPABILITY;
    }

    @Override
    public @NotNull JobRunRecording runRecording() {
        return JobRunRecording.NONE;
    }

    @Override
    public @NotNull RetryRule retryRule() {
        return RetryRule.once();
    }

    @Override
    public @NotNull JobTarget target(@Nullable Void input) {
        // 每个在线且具备 JOB:WORKER 能力的实例都领取自己的数据库分段，不能把归档集中到一个实例。
        return JobTarget.all(Duration.ofMinutes(5));
    }

    @Override
    protected @Nullable Void execute(@NotNull JobExecution execution, @Nullable Void input) {
        // 无记录 Job 的重复执行由归档水位和待处理段保证幂等，失败直接交给下一次调度重试。
        archive.runOnce();
        return null;
    }
}
