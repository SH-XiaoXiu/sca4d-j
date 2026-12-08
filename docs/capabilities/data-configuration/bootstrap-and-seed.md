# 启动步骤与默认数据

本页说明指定初始化节点在启动时写入默认数据的机制，包括 `BootstrapStep`、`Seed`、`SeedResource` 和 `SeedFiles`。适用于需要在新数据库里准备字典、模板、内置角色或默认配置，又不想把这些数据写进 Flyway 迁移的开发者。读完后，开发者能写出一个幂等的默认数据步骤，声明它与其他步骤的先后，并判断一项启动初始化是否属于这个机制。

只有结果保存在共享数据库或共享存储、集群里执行一次就足够的操作才是启动步骤。创建线程、连接、注册实例等每个节点都必须各自完成的初始化，继续使用 Spring 的生命周期机制。

## 概念

默认数据随应用版本演进：新版本多出一个内置角色、一份邮件模板，已有环境也要得到它。把这类数据写进迁移，每次调整都要新增迁移，已经执行过的迁移又不能修改。启动步骤把「系统应该有这些数据」写成代码和随应用发布的资源，由初始化节点在启动时补齐。

以下例子取自示例应用 `PlatformUserProfileSeed`：IAM 已经创建默认管理员 Account，这一步为它的 Principal 补写用户资料。

```java
@Component
public final class PlatformUserProfileSeed extends Seed<PlatformPrincipal> {

    public static final BootstrapStepCode CODE = new BootstrapStepCode("APP:PLATFORM_USER_PROFILE");

    public PlatformUserProfileSeed(
            PlatformIdentityService identities,
            PlatformUserProfileService profiles,
            @Value("${sca4dj.iam.bootstrap.username:admin}") String username) {
        super(CODE);
        // 保存 identities、profiles 和 username
    }

    @Override
    protected List<PlatformPrincipal> items() {
        return identities.resolvePlatformAccount(AccountIdentifierType.USERNAME, username)
                .map(account -> identities.activePrincipals(account.accountId()))
                .orElse(List.of());
    }

    @Override
    protected String label(PlatformPrincipal principal) {
        return String.valueOf(principal.principalId());
    }

    @Override
    protected boolean exists(PlatformPrincipal principal) {
        return profiles.find(principal.principalId()).isPresent();
    }

    @Override
    protected void create(PlatformPrincipal principal) {
        profiles.initialize(principal.principalId(), username);
    }
}
```

初始化节点启动时，`Seed` 逐个条目调用 `exists`：已经有资料的 Principal 保持原样，管理员改过的展示名称不会被还原；缺少资料的 Principal 调用 `create` 写入。条目可来自代码，也可由 `SeedResource` 从 JSON 读取。

同一个应用里的 `PlatformEmailIdentifierReconciliation` 是 `RECONCILE` 阶段的步骤，复核资料邮箱对应的登录标识。它直接实现 `BootstrapStep`，不需要声明依赖，因为阶段已经保证它在 `PlatformUserProfileSeed` 之后：

```java
@Component
public final class PlatformEmailIdentifierReconciliation implements BootstrapStep {

    public static final BootstrapStepCode CODE = new BootstrapStepCode("APP:PLATFORM_EMAIL_IDENTIFIER");

    @Override
    public BootstrapStepCode code() {
        return CODE;
    }

    @Override
    public BootstrapPhase phase() {
        return BootstrapPhase.RECONCILE;
    }

    @Override
    public void run() {
        accounts.synchronizeProfileEmailIdentifiers();
    }
}
```

## 核心对象

| 对象 | 负责 | 不负责 |
| --- | --- | --- |
| `BootstrapStep` | 声明步骤编码、阶段、依赖、失败策略，并实现 `run()`。 | 开启事务；事务由步骤调用的服务声明。 |
| `BootstrapStepCode` | 步骤的固定编码，至少两个节点、不含通配节点、冒号格式不超过 64 字符。各模块把自己的步骤编码公开为常量，供其他步骤引用。 | 表示业务数据的编码。 |
| `BootstrapPhase` | 按操作类型排序：`SEED` 写入，`RECONCILE` 重建派生数据，`VERIFY` 只读核对。 | 表示业务领域。 |
| `Seed<T>` | 逐条目确保默认数据存在，固定在 `SEED` 阶段，汇总补齐、已存在和失败的条目数及耗时。 | 覆盖已经存在的数据。 |
| `SeedResource` | 读取 classpath 下 `seed/` 目录中的单个 JSON 对象、JSON 数组、properties 和文件内容。 | 解析业务含义。 |
| `SeedFiles` | 以系统身份上传随应用发布的文件，返回等待绑定的 `StoredFile`。 | 绑定文件、判断文件是否已经种过。 |

需要代码作为权威、每次启动都收敛到声明状态的数据，例如固定为全量权限的内置角色，直接实现 `BootstrapStep`，不使用 `Seed`。

## 聚合条目与重试

一个种子条目可包含多个对象。例如，字典及其全部选项作为一个条目，`label()` 使用字典键。不同字典的键必须唯一。执行器在查询业务数据前校验整个步骤的条目标识，发现重复时中止启动。

- `items()` 读取发布时声明的字典定义。资源根节点为单个对象时使用 `readJson(mapper, type)`，包含多个字典的数组使用 `readJsonList(mapper, type)`。
- `exists(item)` 查询字典及其现有选项。只比较稳定编码，所有声明的编码都存在时返回 `true`。
- `create(item)` 使用字典的唯一键补齐字典，再按父先于子的顺序补齐选项。在方法内维护「选项编码 → ID」映射，用于解析子选项引用。已存在的选项沿用原 ID 和内容。写入方法应有对应的唯一约束和幂等语义，使中途失败后下次启动能继续补齐。

汇总中的 `created` 统计本次完成补齐的条目数。一个补了三个选项的字典计为一个条目。已经完整的字典计入 `existing`，每个步骤的 `elapsedMs` 以毫秒记录读取声明、校验和处理的总耗时。

种子保留已有对象的内容，包括运营人员调整过的值。软删除或停用的对象是否视为存在，由具体步骤按照领域规则决定。物理删除会使下一次执行重新创建仍在声明中的对象。支持运营删除的默认数据需要在启用前确认重建规则。

## 执行条件和顺序

只有设置 `sca4dj.bootstrap.enabled=true` 的初始化节点装配执行器，普通运行节点不执行任何步骤。执行器以顺序值 `150` 运行。IAM 初始化（`0`）和初始密码凭据（`100`）先完成，依赖默认数据的应用运行器从 `@Order(200)` 起安排。可纳入执行计划的步骤通过 `after()` 表达依赖。执行器在应用就绪事件前完成，Gateway 注册在此之后发生。

部署时先启动初始化节点并等待就绪，再启动依赖这些默认数据的普通节点。启动锁协调的是初始化节点之间的并发执行，普通节点不会等待初始化节点。

执行器取得 `LockKey` 为 `LOCK:BOOTSTRAP` 的分布式锁后，串行运行全部步骤。等待超过 `sca4dj.bootstrap.lock-wait`（默认 5 分钟）时锁实现抛出异常，节点启动失败。多个初始化节点同时启动时，后取得锁的节点重新执行所有步骤，已经满足声明的数据保持不变，所以步骤必须可以重复执行。

步骤的顺序按以下规则确定：

1. 阶段按 `SEED`、`RECONCILE`、`VERIFY` 的顺序，对账依赖写入的结果，核对必须在全部写入之后；
2. 同一阶段内，先执行 `after()` 声明的依赖；
3. 多个步骤同时就绪时，先执行编码较小的，使顺序和日志可以重复得到。

同一阶段内的步骤需要先后时，覆盖 `after()`。下面的步骤要求默认资料先写入，`PlatformUserProfileSeed.CODE` 是该步骤公开的编码常量：

```java
@Override
public Set<BootstrapStepCode> after() {
    return Set.of(PlatformUserProfileSeed.CODE);
}
```

依赖写成对常量的引用，编码被重命名或删除时编译失败，不会等到启动时才发现。

## 启动时的校验和失败结果

执行器在创建时校验全部步骤声明，并一次列出所有问题。任一项不满足，初始化节点启动失败：

| 声明 | 结果 |
| --- | --- |
| 两个步骤使用同一编码 | 启动失败 |
| `after()` 引用不存在的步骤 | 启动失败 |
| `after()` 引用更晚阶段的步骤 | 启动失败 |
| 步骤依赖成环 | 启动失败，消息列出该阶段无法排序的步骤 |
| `VERIFY` 阶段的步骤使用 `WARN_AND_CONTINUE` | 启动失败 |

运行时按 `failurePolicy()` 处理失败。默认 `ABORT_STARTUP`，步骤抛出的任何异常都使节点启动失败，异常消息带步骤编码。步骤声明 `WARN_AND_CONTINUE` 时，只有 `BusinessException` 记录警告后继续启动，管理员之后可以在管理端补配；资源缺失、状态不一致等其他异常仍然使节点启动失败。`Seed` 中条目互相独立，一个条目被业务规则拒绝时，后面的条目继续写入。

`SeedResource` 在资源不存在、路径含 `..` 或不是相对 `seed/` 的路径时抛出异常，不返回空数据。

## 文件和图片

默认数据带图片或附件时，把文件放在 `seed/` 下，在 `create` 中用 `SeedFiles.upload` 上传，再在业务服务的事务里调用 `FileService.bind` 绑定。`SeedFiles.upload` 以 `SystemPrincipals.mainPrincipal()` 的身份上传，需要系统身份已经发布，启动步骤运行时已经满足这一点。

以下例子取自示例应用 `PlatformDefaultAvatarSeed`：默认头像是 `seed/platform/default-avatar.png`，为默认管理员的资料设置头像。

```java
@Component
public final class PlatformDefaultAvatarSeed extends Seed<PlatformPrincipal> {

    public static final BootstrapStepCode CODE = new BootstrapStepCode("APP:PLATFORM_DEFAULT_AVATAR");

    private static final String AVATAR = "platform/default-avatar.png";

    // 构造函数省略：super(CODE)，并保存 identities、profiles、seedFiles 和 username

    @Override
    public Set<BootstrapStepCode> after() {
        return Set.of(PlatformUserProfileSeed.CODE);
    }

    @Override
    protected List<PlatformPrincipal> items() {
        return identities.resolvePlatformAccount(AccountIdentifierType.USERNAME, username)
                .map(account -> identities.activePrincipals(account.accountId()))
                .orElse(List.of());
    }

    @Override
    protected boolean exists(PlatformPrincipal principal) {
        return profiles.loadByPrincipalId(principal.principalId()).avatarFileId() != null;
    }

    @Override
    protected void create(PlatformPrincipal principal) throws IOException {
        StoredFile avatar = seedFiles.upload(
                PlatformUserProfileService.avatarUse(principal.principalId()),
                SeedResource.classpath(AVATAR));
        profiles.initializeAvatar(principal.principalId(), avatar.fileId());
    }
}
```

`label` 与前一个例子相同，这里省略。`after()` 要求资料先由 `PlatformUserProfileSeed` 写入，头像才有可以绑定的目标。

是否已经种过由业务对象判断，不由文件判断：资料已经有头像时 `exists` 返回 `true`，`create` 不会运行，文件也不会重复上传，用户换掉默认头像后也不会被还原。`PlatformUserProfileService.initializeAvatar` 在资料锁和同一事务里绑定文件；它只接受系统身份上传的文件，用户已经有头像时保持不变。绑定失败或两者并发时，已经上传的文件保持 `READY`，超过保留期后由文件清理任务回收。

`SeedFiles.upload` 绕过了上传场景的权限和申请流程，所以种子文件需要自己满足场景规则：头像场景只允许 JPEG、PNG 和 WebP，最大 5 MiB。文件名、媒体类型和字节数取自资源本身，`SeedResource.contentType()` 按扩展名确定媒体类型，扩展名没有对应类型时抛出异常。

## 默认数据与 Flyway

种子用于首次创建和补齐缺失的默认数据。修改种子资源中的已有条目只影响以后创建的对象。需要让已部署的数据应用内容变更时，新增 Flyway 迁移。

`Seed` 和执行器不创建整体事务。事务范围由具体步骤和写入服务决定。启动中断时，已经提交的写入会保留，下一次启动继续补齐。需要从权威来源重建已存在的派生数据时，定义 `RECONCILE` 步骤。数据库规则见[数据库规范](/standards/06_database)。

## 不属于启动步骤的初始化

- 创建线程、连接池、消费者、定时任务：使用 `SmartLifecycle`；
- 校验代码里的两份声明是否一致，例如枚举取值是否都有规则：使用 `SmartInitializingSingleton`，每个节点都必须执行；
- 发布只存在于当前进程的运行期常量，例如系统身份：使用 `SmartInitializingSingleton`；
- 向 Gateway 注册当前实例、输出启动信息：使用 `ApplicationReadyEvent`。

## 相关页面

- [字典与系统设置](/capabilities/data-configuration/dictionaries-and-settings)：`SettingBootstrap` 是内置的启动步骤 `SETTING:ENVIRONMENT`；
- [分布式锁](/capabilities/data-configuration/distributed-lock)；
- [Sca4d Server 运行配置](/reference/runtime/sca4d-server#setting-初始化节点)：`sca4dj.bootstrap` 的配置键。
