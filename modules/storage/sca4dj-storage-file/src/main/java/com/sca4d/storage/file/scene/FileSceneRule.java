package com.sca4d.storage.file.scene;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.storage.FileUse;
import com.sca4d.core.api.storage.StoredFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.Set;

/**
 * 一个应用对某个上传场景的全部规则：谁能申请、文件指向哪个业务对象、允许的类型和大小、谁能读取。
 *
 * <p>规则由应用以 Spring Bean 提供，文件模块不认识具体业务。{@link FileSceneRegistry} 在启动时收集全部规则，
 * 要求场景编码互不相同；申请上传和读取文件时只按场景找到规则，调用方没有按业务分支的代码。
 *
 * <p>文件绑定到业务对象和释放不在规则里。它们属于业务自己的保存流程，由业务服务在自己的事务中调用
 * {@code FileService#bind} 和 {@code FileService#release}。
 */
public interface FileSceneRule {

    /**
     * @return 场景编码，同时用作申请上传请求里的场景、文件记录里的用途场景（{@link FileUse#scene()}）和日志字段；
     *     长度不超过 64，创建后不能改名
     */
    @NotNull
    String scene();

    /**
     * 判断当前调用的身份是否可能申请这个场景，用于列出当前身份可用的场景。只按身份判断，不检查具体目标。
     *
     * @param call 已完成认证和主体选择的调用
     * @return 当前身份可以申请本场景时为 {@code true}
     */
    boolean appliesTo(@NotNull Call call);

    /**
     * 签发上传许可：确认当前调用能为目标上传这个场景的文件，并给出文件的用途（场景加目标资源）。
     * 许可由应用在这里签发，文件模块只按返回的用途保存文件记录；绑定文件时的用途必须与这里返回的一致。
     *
     * @param call 已完成认证和主体选择的调用，申请者就是它的当前 Principal，也是文件记录的上传者
     * @param target 申请里声明的目标，如被代为维护头像的账号标识；场景不需要目标时为空
     * @return 文件的用途
     * @throws BusinessException 申请者不能申请本场景或不能为目标上传时抛出权限不足；
     *     目标格式不正确或不存在时抛出 {@code FileErrorCode.INVALID}
     */
    @NotNull
    FileUse grant(@NotNull Call call, @Nullable String target);

    /** @return 允许上传的媒体类型，全部小写 */
    @NotNull
    Set<@NotNull String> contentTypes();

    /**
     * @return 单个文件的字节数上限，必须为正数。文件存储的全局大小上限（{@code FileSettings#MAXIMUM_SIZE_BYTES}）
     *     仍然生效，实际上限取两者中较小的一个
     */
    long maxBytes();

    /**
     * 判断当前调用能否读取这个场景下的文件。拒绝时调用方统一按「文件不存在」处理，不暴露文件是否存在。
     *
     * @param call 已完成认证和主体选择的调用
     * @param file 要读取的文件记录，场景一定是本规则的场景
     * @return 可以读取时为 {@code true}
     */
    boolean mayRead(@NotNull Call call, @NotNull StoredFile file);

    /** @return 客户端压缩图片的目标规格；场景不是图片时为空 */
    default @NotNull Optional<ImageSpec> image() {
        return Optional.empty();
    }

    /** @return 客户端转码视频的目标规格；场景不是视频时为空 */
    default @NotNull Optional<VideoSpec> video() {
        return Optional.empty();
    }
}
