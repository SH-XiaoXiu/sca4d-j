# WebRealtimeSubscriptionPolicy

源码：`modules/web-realtime/sca4dj-web-realtime/src/main/java/com/sca4d/web/realtime/WebRealtimeSubscriptionPolicy.java`

浏览器订阅 Resource 或 Topic 时，SSE 连接和 STOMP `SUBSCRIBE` 使用同一个订阅策略授权。浏览器把每个订阅写成 `<code>:<id>`，例如 `IOT/DEVICE:123`。模块只按第一个冒号拆分，`code` 是应用定义的斜杠编码，`id` 是冒号之后的全部文本。

- `code()` 返回策略负责的编码，例如 `IOT/DEVICE`。模块按编码精确选择策略，不做前缀匹配。编码不能包含通配符；两个策略使用相同编码时应用启动失败。
- `authorize(call, id)` 接收当前请求或当前 `SUBSCRIBE` 帧的 Call。该 Call 已经认证 Session，并已选择业务 Principal。`authorize` 检查权限后，返回 Resource 或 Topic 目标。

没有对应编码的策略、订阅格式无效、返回 Resource 和 Topic 以外的目标，或 `authorize` 抛出异常时，订阅都不会登记。STOMP 返回 `ERROR` 帧。SSE 在建立连接之前失败，同一连接的其余订阅也不登记，浏览器收到普通 HTTP 错误响应。

## 浏览器写法

SSE 连接在查询参数中重复提交订阅，数量不能超过 `sseMaxSubscriptions`：

```text
GET /events?subscriptions=DOC/WORKSPACE:42&subscriptions=DOC/WORKSPACE:43
```

STOMP 把订阅写在 `/topic/` 之后：

```text
SUBSCRIBE
id:sub-1
destination:/topic/DOC/WORKSPACE:42
principal-id:1001

^@
```

## 示例

以下示例对应工作区文档协作应用。成员订阅某个工作区的文档变化时，策略检查该成员是否属于此工作区，通过后返回 Topic 目标。

```java
import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import com.sca4d.web.realtime.WebRealtimeSubscriptionPolicy;
import org.springframework.stereotype.Component;

@Component
public class WorkspaceSubscriptionPolicy implements WebRealtimeSubscriptionPolicy {

    private static final TreeCode CODE = TreeCode.ofSlash("DOC/WORKSPACE");

    private final WorkspaceMemberAccess memberAccess;

    public WorkspaceSubscriptionPolicy(WorkspaceMemberAccess memberAccess) {
        this.memberAccess = memberAccess;
    }

    @Override
    public TreeCode code() {
        return CODE;
    }

    @Override
    public WebRealtimeTarget authorize(Call call, String id) {
        long workspaceId = Long.parseLong(id);
        // 应用检查当前 Principal 是否为该 Workspace 的 Member，不是则抛出异常。
        memberAccess.requireMember(call, workspaceId);
        return WebRealtimeTarget.topic("workspace:" + workspaceId);
    }
}
```

`WorkspaceMemberAccess` 是应用自己的权限服务，不属于 Web Realtime 模块。`requireMember` 在成员关系不成立时抛出异常，此时订阅不会被登记。

订阅中的 `id` 由浏览器提供，策略把它转换为服务端定义的 Topic。发布端使用同一个 Topic 字符串，见 [实时通信规则](/capabilities/realtime-gateway/development)。

## 授权的时效

订阅只在建连或 `SUBSCRIBE` 时授权一次，之后的每次推送只查共享索引。权限变化或 Session 终止后，已登记的订阅不会再经过这个策略，由 Web Realtime 撤销对应连接，浏览器重连时重新授权，见 [撤销连接](/capabilities/realtime-gateway/realtime#撤销连接)。RBAC 之外由应用自己判断的授权变化，应用调用 `WebRealtimePublisher.revoke`。

## 扩展方式

具体应用实现 `WebRealtimeSubscriptionPolicy` 并注册为 Spring Bean。模块注入全部策略，按 `code()` 建立索引，SSE 和 STOMP 对每个订阅按编码选择策略。每种订阅编码只能有一个策略。
