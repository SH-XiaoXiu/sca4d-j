# IM 模块

`modules/im/sca4dj-im` 保存会话、参与方、成员和消息，按会话内序号保证消息顺序和断线补拉，用每条消息上的已读位图记录哪些成员读过，并在事务提交后通过 Web Realtime 把新消息和已读变化推送给在线客户端。Web Realtime 是可选的投递方式：应用没有装配它时，会话、消息和已读照常保存，只是不推送事件。HTTP 路由、谁可以代表哪个参与方、参与方的名称和头像由具体应用负责。

## 概念

| 概念 | 类型 | 说明 |
|---|---|---|
| 会话 | `Conversation` | 一组参与方之间的对话，带种类、当前关联的业务对象、各参与方已读水位、已登记成员和最近一条消息 |
| 参与方 | `Party` | 会话的一方，是一个 `Resource`。类型为 `Principal.RESOURCE_TYPE`、`Subject.RESOURCE_TYPE` 或 `Account.RESOURCE_TYPE` 的参与方（如 `IAM/PRINCIPAL:123`）直接代表一个 IAM 身份；具体应用声明的资源（如一家店铺 `SHOP/STORE:45`）代表一组可以替它发言的身份。参与方键即 `Resource.Ref.key()` |
| 成员 | `Member` | 以某个参与方名义发言或阅读的 IAM 身份，由 Subject、可选的 Account 和可选的 Principal 联合定位。没有 Principal 的应用 Subject（如 AI 助手）也可以是成员 |
| 消息 | `Message` | 会话内的一条消息，带从 1 开始连续递增的序号、发送成员、内容和已读成员 |
| 种类 | `TreeCode` | 具体应用声明的会话种类，如一对一咨询 `DIRECT`、客服 `SUPPORT` |
| 关联对象 | `Resource` | 会话当前在谈的业务对象，如一条商品信息；可为空 |

消息内容复用 `MessageContent` 和 `MessageContentCodec`：文字是内联文本，图片和文件先上传，再以外部内容引用（如 scheme `storage`、key 为文件标识）发送。IM 不接受内联二进制。一条消息可以携带多项内容。

## 核心对象

| 对象 | 负责 | 不负责 |
|---|---|---|
| `ConversationService` | 打开、读取、列出和隐藏会话；同一种类、同一组参与方只有一个会话 | 判断调用者能否代表某个参与方 |
| `MessageService` | 发送消息、按序号读消息、推进已读水位、提交后推送事件 | 敏感词处理、翻译、离线推送 |
| `ConversationRepository` | 会话聚合读写、内容 JSON 编码、已读位图的置位和解码 | 业务规则 |
| `ImEvents` | 声明推送给在线客户端的事件 | 可靠投递 |

```mermaid
flowchart LR
    App[具体应用 Controller] --> CS[ConversationService]
    App --> MS[MessageService]
    CS --> MS
    CS --> Repo[ConversationRepository]
    MS --> Repo
    MS --> RT[WebRealtimePublisher]
    Repo --> DB[(im_* 表)]
```

## 数据

| 表 | 内容 |
|---|---|
| `im_conversation` | 种类、参与方键、关联对象、最大序号、最近消息、下一个可分配的成员槽位 |
| `im_conversation_party` | 参与方、参与方已读水位、列表活动标识、隐藏时间、加入与退出时间 |
| `im_conversation_member` | 成员身份、已读位图槽位、成员已读水位 |
| `im_message` | 序号、发送成员、内容 JSON 数组、已读位图、客户端消息号；只追加 |

**参与方键。** 需要按参与方去重的会话把「种类 + 排序后的参与方键」写入 `party_key`，唯一索引保证并发打开时只建一个会话。群聊等允许同样成员重复创建的会话不写 `party_key`。

**消息序号与幂等。** 追加消息前锁定会话行，序号取最大序号加 1。同一成员在同一会话内用相同 `clientMessageId` 重复提交时返回第一次保存的消息，不分配新序号也不再推送。

**已读位图。** 成员第一次发言或阅读时在会话中登记，并从 0 开始分配槽位，槽位不复用。`im_message.read_bits` 是 PostgreSQL `BIT VARYING`，第 n 位（从左起）为 1 表示槽位 n 的成员读过这条消息。槽位是会话内的小整数，位图稠密，一千个成员也只占 125 字节，因此不使用稀疏位图。

- 发送消息时只置发送成员自己的位，发送成员读到这条消息为止的全部消息记为已读。
- `markRead(upToSeq)` 先锁定成员行，把成员水位推进到 `upToSeq`，再用一条 `UPDATE ... SET read_bits = set_bit(...)` 对序号在旧水位与新水位之间的消息置位。位图长度不足时先补 0。
- 参与方水位等于其成员水位的最大值，未读数等于会话最大序号减参与方水位。
- 某条消息的已读名单由位图直接解出，人数可用 `bit_count`。参与方「已读」等于它任一成员的位为 1。成本只与成员数有关，群聊同样适用。

**列表与隐藏。** 每个参与方行保存 `activity_id`，即最近一条消息的标识，没有消息时为会话标识。会话列表按它倒序翻页，游标是上一页最后一个会话的 `Conversation.activityId()`。隐藏只影响该参与方的列表；会话有新消息或该参与方再次打开会话时重新出现。会话和消息不删除。

## 未读汇总

`ConversationService.unreadCount(party)` 返回指定参与方全部未隐藏、未退出会话的未读消息总数。每个会话取 `max(0, lastSeq - lastReadSeq)`，与 `Conversation.unreadFor(party)` 一致；没有会话时返回 0。汇总不受列表页数和每页条数限制。

汇总由数据库在一条查询的快照内计算，只读取会话最大序号和参与方已读水位，不读取消息内容。隐藏的会话暂不计入，有新消息或参与方再次打开后重新计入；推进已读水位后，下次汇总返回新的结果。并发提交发生在读取之后时，客户端在收到实时事件或重连后重新读取。

具体应用先确认当前身份可以代表该参与方，再调用汇总接口。IM 不向客户端开放任意参与方的统计查询。

## 打开会话

`ConversationService.open(kind, parties, subject, opener, subjectMessage)`：

1. 参与方少于两个、有重复，或发起成员不代表其中任何一方时返回 `ImErrorCode.PARTIES_INVALID`。
2. 按参与方键找到会话，没有时新建。发起成员的参与方重新在列表中看到会话。
3. 新建会话，或传入的关联对象与当前不同时，把会话关联到传入对象，并以发起成员名义写入 `subjectMessage`，例如一张商品卡片。关联对象为空时保持原关联对象。

## 实时事件

`MessageService` 在事务提交后，向会话每个参与方的 `WebRealtimeTarget.resource(party)` 发布事件。应用没有装配 `WebRealtimePublisher` 时，IM 自动配置仍然装配全部服务，`MessageService` 不发布事件并在启动时记录一条 `INFO` 日志，客户端按下文的补拉方式获取新消息和已读变化。身份方返回 Principal、Subject 或 Account 目标，连接建立时自动登记，客户端只需订阅 `/user/queue/events`。资源方返回 Resource 目标，客户端需要订阅具体应用授权的 Topic，见 [订阅策略](/capabilities/realtime-gateway/subscription-policy)。

| 事件 | 载荷 |
|---|---|
| `IM/MESSAGE/SENT` | `conversationId`；`message` 含 `id`、`seq`、`sender`、`contents`、`clientMessageId`、`sentAt` |
| `IM/CONVERSATION/READ` | `conversationId`、`member`、`lastReadSeq` |

成员写作 `{"party":"IAM/PRINCIPAL:123","subjectId":"9","principalId":"123"}`。事件只用于在线刷新，断线期间允许丢失。客户端重连后用 `afterSeq` 补拉，发现收到的序号与本地最大序号不连续时也应补拉。发送成员自己的已读推进包含在 `IM/MESSAGE/SENT` 中，不另推已读事件。

## 配置

| 配置键 | 默认值 | 说明 |
|---|---:|---|
| `sca4dj.im.max-contents` | `9` | 一条消息最多的内容项数，1 至 50 |
| `sca4dj.im.max-text-length` | `5000` | 一项文字内容最多的字符数，1 至 100000 |
| `sca4dj.im.max-page-size` | `100` | 会话列表和消息列表一页最多的条数，1 至 500 |

接入步骤：

1. 应用依赖 `modules/im/sca4dj-im`。需要在线推送时，再依赖提供 `WebRealtimePublisher` 的 Web Realtime 模块。
2. 把结构片段 `META-INF/sca4dj/schema/im.sql` 纳入具体应用的迁移。
3. 具体应用声明会话种类和资源参与方类型，在 Controller 中确认调用者可以代表哪个参与方，再调用服务。
4. 资源参与方需要实时事件时，具体应用实现 `WebRealtimeSubscriptionPolicy`，授权后返回 `WebRealtimeTarget.resource(party)`。

## 示例

以下示例对应在线课程平台：学员在课程页向机构咨询，机构的多名助教以机构名义回复。

```java
Party student = Party.principal(studentPrincipalId);
Party academy = new Party(TreeCode.ofSegment("ACADEMY"), Long.toString(academyId));

Conversation conversation = conversations.open(
        TreeCode.ofSegment("DIRECT"),
        List.of(student, academy),
        new Resource.Ref("COURSE", Long.toString(courseId)),
        new Member(student, subjectId, accountId, studentPrincipalId),
        List.of(MessageContent.text("application/vnd.course-card+json", cardJson)));

// 助教以机构名义回复，已读名单记录的是这位助教。
messages.send(
        conversation.id(),
        new Member(academy, tutorSubjectId, tutorAccountId, tutorPrincipalId),
        List.of(MessageContent.text("text/plain", "可以试听第一节")),
        clientMessageId);
```

机构参与方的事件推送到 `WebRealtimeTarget.resource(academy)`，助教的页面订阅应用授权的 Topic 后才能收到。

执行模块测试：

```bash
./gradlew :modules:im:sca4dj-im:test :modules:im:sca4dj-im:integrationTest
```

## 扩展方式

- **新的会话种类。** 具体应用声明新的 `TreeCode` 种类，不修改模块。
- **AI 助手或机器人。** 它是一个应用 Subject。作为平台方成员发言时使用 `new Member(platform, subjectId, null, null)`；自成一方时使用 `Party.subject(subjectId)`。
- **客服接管、排队、敏感信息处理、翻译、离线推送。** 建在会话之上，由具体应用或其他模块实现，读取会话和消息，不改写已保存的消息。

## 相关页面

- [Web Realtime 设计](/capabilities/realtime-gateway/realtime)
- [订阅策略](/capabilities/realtime-gateway/subscription-policy)
- [错误模型](/capabilities/foundation/error-model)
