# Web Realtime

Web Realtime 向当前在线浏览器发送短暂通知。数据库、Session 存储和 HTTP API 保存权威状态。浏览器收到消息后重新读取完整数据。断线、节点退出、缓冲溢出或路由失败都不回滚业务事务，也不会触发消息回放。

Web Realtime 支持 SSE，以及在原生 WebSocket 连接中交换 STOMP 帧。两种协议共用 [WebRealtimeTarget](/javadoc/core/sca4dj-core-api/com/sca4d/core/api/webrealtime/WebRealtimeTarget.html)、共享连接索引和节点路由，不暴露 RabbitMQ exchange、Redis key 或本地连接对象。

## 连接和发布路径

```mermaid
flowchart TB
    App[应用或模块]
    Publisher[WebRealtimePublisher]
    Index[(Redis 目标与节点索引)]
    Local[当前节点连接]
    NodeQueue[(RabbitMQ 节点临时队列)]
    Remote[其他 App 节点]
    SSE[SSE]
    WS[WebSocket / STOMP]

    App --> Publisher --> Index
    Index -->|当前节点| Local
    Index -->|RABBIT 模式的其他节点| NodeQueue --> Remote
    Local --> SSE
    Local --> WS
    Remote --> SSE
    Remote --> WS
```

Redis 保存 Account、Subject、Principal、Resource、Topic、Session、Connection 与节点之间的共享索引。应用节点只保存本机连接和有界写出队列。发布时先解析目标连接，本节点连接直接投递。`LOCAL` 模式只支持单个应用实例。`RABBIT` 模式把其他节点的连接分批发送到独占、自动删除且带短 TTL 的 RabbitMQ 队列。

这些 RabbitMQ 队列不持久化消息，Web Realtime 也不使用 Outbox。浏览器通知允许丢失，与 RabbitMQ 持久业务消息的投递保证无关。节点传输模式由配置键 `sca4dj.web-realtime.node.transport` 决定，取值类型为 `NodeRouterMode`，可选 `LOCAL` 或 `RABBIT`。

## 自动目标与动态订阅

连接建立后，自动登记当前 Account、Subject、Session 中的 Principal 和当前 Connection。Resource 与 Topic 订阅必须由具体应用实现 [WebRealtimeSubscriptionPolicy](/capabilities/realtime-gateway/subscription-policy)。STOMP 的每个 `SUBSCRIBE` 使用独立的 Call 授权后才能登记，SSE 在建立连接时使用当前 HTTP 请求的 Call 授权。

连接租约默认每 30 秒续期、90 秒失效。断开、写出失败、缓冲溢出或租约到期会删除共享索引。每轮续期还会关闭建连时 Session 已经过期的连接，Session 自然过期没有事件通知，最长在一个续期周期后关闭。续期本身抛出异常（例如 Redis 短暂不可用）时保留连接，下一轮重试；共享索引已经删除时续期失败并关闭连接。单个连接的投递或心跳失败只关闭该连接，不影响同批其他连接。相同消息匹配同一连接的多个目标时只投递一次。

## 撤销连接

订阅只在建连或 `SUBSCRIBE` 时授权一次，之后的每次推送只查共享索引。授权依据变化后，应撤销依据旧授权建立的连接：

| 变化 | 触发 | 撤销目标 |
|---|---|---|
| Account 的 Session 全部失效 | Auth 调用 `SessionInvalidationListener.invalidated` | Account |
| 单个 Session 注销 | Auth 调用 `SessionInvalidationListener.terminated` | Session |
| Principal 的 RBAC 权限变化提交 | IAM 调用 `SessionInvalidationListener.permissionsChanged` | Principal |
| 应用自己判断的授权变化 | 应用调用 `WebRealtimePublisher.revoke` | 应用选择的目标 |

撤销先同步删除共享索引，方法返回后这些连接收不到后续发布；再向持有连接的节点发送 `AUTHENTICATION/SESSION/CHANGED` 并关闭连接，浏览器收到后重新读取 Session 并重新建连，建连时订阅会被重新授权。关闭通知只走节点路由，允许丢失，丢失时连接在下一次租约续期时发现索引已删除并自行关闭，期间不会再收到推送。

撤销删除的是匹配连接的全部索引，包括与这次变化无关的订阅，代价是浏览器重连一次。共享索引删除失败时只记录错误，已经提交的认证和权限变化不会回滚，这些连接在 Redis 恢复后仍可能收到推送，直到租约到期。推送带业务数据的应用应保证授权变化时调用上表中的撤销入口。

## SSE

具体应用通过 [WebRealtimeSseConnector](/javadoc/modules/web-realtime/sca4dj-web-realtime/com/sca4d/web/realtime/sse/WebRealtimeSseConnector.html) 显式注册 HTTP 路由。示例应用使用 `GET /events` 和 Bearer Session Token 建立连接。默认每 25 秒发送心跳，连接最长 30 分钟，每个连接最多等待 64 条消息。慢连接队列溢出时直接断开并清理索引。

额外订阅 Resource 或 Topic 时，应用调用 `connect(session, subscriptions)`，`subscriptions` 是浏览器提交的 `<code>:<id>` 文本。模块在当前 HTTP 请求的 Call 中，把每个订阅交给编码对应的订阅策略授权；数量超过 `sseMaxSubscriptions` 或任一订阅授权失败时，不创建连接。授权通过后，模块在创建本机连接前复制目标集合，再把身份目标和额外目标原子登记到 Redis。订阅集合在连接期间固定，变化后应关闭旧连接并重新授权建连；租约续期和关闭清理同时覆盖全部目标。

## WebSocket 票据和 STOMP

浏览器不能把 access Token 或 Session Token 放入 WebSocket URL。浏览器先通过已认证的 HTTP 请求向具体应用申请随机票据。票据默认 10 秒有效，且只能消费一次。随后，浏览器把票据用于 `/events/ws` Upgrade。

```mermaid
sequenceDiagram
    participant Browser as 浏览器
    participant HTTP as App HTTP API
    participant Redis as Redis 票据存储
    participant WS as WebSocket 入口
    participant STOMP as STOMP 处理器

    Browser->>HTTP: 携带 Session Token 申请票据
    HTTP->>Redis: 保存 SessionId、入口和到期时间
    HTTP-->>Browser: ticket + expiresAt
    Browser->>WS: Origin + 一次性票据
    WS->>WS: 校验 Origin
    WS->>Redis: 原子消费票据
    WS->>WS: 重新确认 Session 在线
    WS-->>Browser: Upgrade 成功
    Browser->>STOMP: CONNECT 协议参数
    STOMP-->>Browser: CONNECTED
```

Origin 在票据消费前检查。Origin 不在允许列表且与请求自身来源不同、票据缺失或重复、无效、过期、入口不匹配或对应 Session 已离线时，以 HTTP 403 拒绝 Upgrade；客户端应重新申请票据后再连接，不应原样重试。入口不匹配也会消费票据，避免同一凭据探测多个端点。反向代理和应用访问日志必须隐藏票据查询参数。

STOMP `CONNECT` 不认证身份，只确认协议参数，并使用握手阶段绑定的权威 `Session`。服务端在 `CONNECTED` 帧中声明心跳间隔，客户端应开启双向心跳，见 [WebRealtimeProperties](configuration.md)。浏览器收到的事件 `eventCode` 是大写斜杠形式，例如 `AUTHENTICATION/SESSION/CHANGED`，客户端按原样比较，不自行改写大小写或分隔符。Spring 拒绝重复命令和连接前命令。模块拒绝非 STOMP 1.2、过期 Session 和超过限额的 CONNECT。入站命令检查失败时，Spring 返回 `ERROR` 帧。WebSocket transport 在 Upgrade 后超过配置时间仍未收到第一条消息时关闭连接。

每个 `SUBSCRIBE` 和 `/app/**` `SEND` 都新建并清理各自的 Call。动态订阅策略在当前 `SUBSCRIBE` 的 Call 中执行。具体应用的消息处理方法在当前 `SEND` 的 Call 中执行。业务 destination 由具体应用显式提供。

默认限额为 `CONNECT` 每 IP 10 秒 20 次、`SUBSCRIBE` 每 Subject 和 Connection 10 秒 120 次、`SEND` 每 Subject 和 Connection 10 秒 60 次。限额由 Redis 共享令牌桶执行，各维度的判断方式见 [Web Realtime 模块](/capabilities/realtime-gateway/web-realtime)。单个入站帧默认不超过 64 KiB。

STOMP 帧解析、命令状态机、`ERROR` 帧、用户 destination 和 broker 转发全部由 Spring Messaging 与 Spring WebSocket 处理。Web Realtime 只实现 Spring 拦截器、握手扩展、连接生命周期和消息发布。模块不自行解析或编码 STOMP 帧。

## Web Realtime 不处理设备连接

Web Realtime 只处理浏览器连接。MQTT、TCP、设备 WebSocket、设备心跳、设备命令确认和 EMQX 属于 IoT 模块的职责范围，不能通过 STOMP destination 或浏览器连接注册表实现。

完整配置与类型见 [Web Realtime 模块](/capabilities/realtime-gateway/web-realtime)。

## 示例

以下示例对应工作区文档协作应用。成员在浏览器中打开某个工作区后，前端通过 SSE 接收文档变化通知。需要 WebSocket 的页面先申请票据，再用票据建立 STOMP 连接。

```java
import com.sca4d.core.api.authentication.Session;
import com.sca4d.web.realtime.sse.WebRealtimeSseConnector;
import com.sca4d.web.realtime.ticket.WebRealtimeTicket;
import com.sca4d.web.realtime.ticket.WebRealtimeTicketService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class WorkspaceRealtimeController {

    private final WebRealtimeSseConnector sseConnector;
    private final WebRealtimeTicketService ticketService;

    public WorkspaceRealtimeController(
            WebRealtimeSseConnector sseConnector,
            WebRealtimeTicketService ticketService) {
        this.sseConnector = sseConnector;
        this.ticketService = ticketService;
    }

    @GetMapping("/events")
    public SseEmitter events(Session session) {
        return sseConnector.connect(session);
    }

    @PostMapping("/events/tickets")
    public WebRealtimeTicket ticket(Session session) {
        return ticketService.issue(session, "/events/ws");
    }
}
```

`Session` 参数由应用的认证链提供。示例没有处理认证失败，认证失败的结果由应用的 HTTP 认证规则决定。`/events` 与 `/events/tickets` 的路径由应用声明。`/events` 与 Gateway 的 SSE 路由保持一致时，才能通过 Gateway 访问。
## 扩展方式

具体应用通过 Spring Bean 接入 Web Realtime。HTTP 路由调用 `WebRealtimeSseConnector.connect(session)` 建立 SSE 连接。认证路由调用 `WebRealtimeTicketService.issue(session, endpointPath)` 签发票据。订阅授权通过实现 `WebRealtimeSubscriptionPolicy` 完成。模块注入全部策略 Bean，并按 `code()` 精确选择负责该订阅编码的策略。
