# 上传场景规则

上传场景把「谁能申请上传、文件指向哪个业务对象、允许什么类型和大小、谁能读取」写成一个 Spring Bean，文件模块按场景编码找到它，不再有按业务分支的代码。适用于一个应用有多种上传用途（头像、封面、证照等）的开发者。

场景规则只决定申请和读取。文件绑定到业务对象和释放仍由业务在自己的事务中调用 `FileService#bind` 和 `FileService#release`，见[文件上传、使用与清理](/capabilities/file-storage/file-lifecycle)。

## 主要对象

| 对象 | 职责 |
|---|---|
| [FileSceneRule](/javadoc/modules/storage/sca4dj-storage-file/com/sca4d/storage/file/scene/FileSceneRule.html) | 应用对一个场景的全部规则，由应用以 Spring Bean 提供 |
| [FileSceneRegistry](/javadoc/modules/storage/sca4dj-storage-file/com/sca4d/storage/file/scene/FileSceneRegistry.html) | 启动时汇总全部规则，要求场景编码互不重复，是按场景取规则的唯一位置 |
| [FileSceneService](/javadoc/modules/storage/sca4dj-storage-file/com/sca4d/storage/file/scene/FileSceneService.html) | 申请上传、确认上传完成、列出可用场景和换取读取地址 |
| [FileScenePermissionPolicy](/javadoc/modules/storage/sca4dj-storage-file/com/sca4d/storage/file/scene/FileScenePermissionPolicy.html) | 文件资源的 `PermissionPolicy`，按文件记录里的场景交给规则判断 |
| `ImageSpec`、`VideoSpec` | 规则可选声明的客户端图片压缩和视频转码目标，服务端不核对 |

场景编码就是 `FileUse.scene`，字符串，长度 1 到 64，创建后不能改名。它同时出现在申请上传的请求、文件记录的用途和日志里。

## 申请上传的顺序

```mermaid
sequenceDiagram
    participant C as Controller
    participant S as FileSceneService
    participant R as FileSceneRule
    participant F as FileService
    C->>S: createUpload(call, scene, target, 文件名, 类型, 字节数)
    S->>R: grant(call, target)
    R-->>S: FileUse（场景加目标资源）
    S->>S: 检查媒体类型和大小
    S->>F: createUpload(上传者 Principal, 意图)
    F-->>S: FileUpload
    S-->>C: FileUpload
```

1. `FileSceneService` 先调用规则的 `grant`。规则检查当前身份能否为目标上传，返回文件的用途；没有资格时规则抛出权限不足，申请者不会知道场景的类型和大小要求。
2. 许可通过后检查媒体类型（忽略首尾空白和大小写）是否在 `contentTypes()` 内，字节数是否为正数且不超过 `maxBytes()`。不合格返回 `FileErrorCode.INVALID`，此时不创建文件记录。
3. 调用 `FileService.createUpload`，上传者是 `Call` 当前选定的 Principal。文件存储的全局大小上限（`setting.storage.file.maximum-size-bytes`）仍然生效，实际上限取场景上限和全局上限中较小的一个。

没有选定 Principal 的调用按权限不足处理；场景编码没有规则时返回 `FileErrorCode.INVALID`。

## 读取

`FileSceneService.access` 读取文件记录，按它的场景找到规则，调用 `mayRead(call, file)`，通过后签发短期读取地址。规则不允许读取、文件不存在、场景没有规则（例如已经删除的历史场景）都返回同一个 `FileErrorCode.NOT_FOUND`，不暴露文件是否存在。其他人读取已保存的业务媒体应走业务自己的接口，不走文件读取地址。

应用有 `FileSceneRule` Bean 时，模块还安装 `FileScenePermissionPolicy`，认领文件资源：

- `READ`：交给规则的 `mayRead`，被拒绝时抛出 `FileErrorCode.NOT_FOUND`；
- `WRITE`：用于确认上传完成，只允许申请上传的 Principal，目标资源的权限在申请上传时已经由规则判断；
- 场景没有规则的文件，读取一律拒绝。

应用没有提供任何场景规则时不安装这个策略，应用可以继续用自己的 `PermissionPolicy` 判断文件权限，见[文件开发规则](/capabilities/file-storage/development)。同一应用不要同时安装另一个认领文件资源的策略。

## 编写规则

```java
@Component
public class DocumentCoverScene implements FileSceneRule {

    @Override
    public String scene() {
        return "workspace:document:cover";
    }

    @Override
    public boolean appliesTo(Call call) {
        return call.grants("workspace:documents:update");
    }

    @Override
    public FileUse grant(Call call, String target) {
        // target 是被维护的文档标识；检查当前身份能否修改它，不能时抛出权限不足。
        Document document = documents.requireWritable(call, target);
        return new FileUse(scene(), new Resource.Ref(Document.RESOURCE_TYPE, document.id()));
    }

    @Override
    public Set<String> contentTypes() {
        return Set.of("image/jpeg", "image/png");
    }

    @Override
    public long maxBytes() {
        return 2L * 1024 * 1024;
    }

    @Override
    public boolean mayRead(Call call, StoredFile file) {
        return call.grants("workspace:documents:read");
    }

    @Override
    public Optional<ImageSpec> image() {
        return Optional.of(new ImageSpec(1280, 85));
    }
}
```

`grant` 返回的用途必须使用本规则的场景，否则 `FileSceneService` 抛出 `IllegalStateException`；之后业务绑定文件时传入的 `FileUse` 必须与它一致。

HTTP 路由由应用的 Controller 提供，模块不暴露路由。典型的四个入口是：列出场景（`FileSceneService.scenes`）、申请上传、确认上传完成和换取读取地址。示例应用的头像上传使用同一套规则，见 `ProfileAvatarFileScene`。

## 失败结果与限制

| 情况 | 结果 |
|---|---|
| 两个规则使用同一个场景编码，或场景编码为空、过长、带首尾空白 | 应用启动失败 |
| 规则声明的大小上限不是正数，或没有任何媒体类型 | 应用启动失败 |
| 申请的场景没有规则 | `FileErrorCode.INVALID` |
| 媒体类型不在场景范围、字节数不是正数或超过场景上限 | `FileErrorCode.INVALID`，不创建文件记录 |
| 当前身份不能为目标上传 | 规则抛出权限不足 |
| 读取被规则拒绝，或场景没有规则 | `FileErrorCode.NOT_FOUND` |

- 规则是无状态的单例，不保存请求数据。
- 图片和视频规格只是提示客户端处理，服务端不探测实际像素、码率和时长；上传完成后文件模块只核对实际媒体类型和精确字节数。
- 一个场景只有一个规则。同一个文件用途需要多种资格时，在规则内部判断。
