-- Outbox 记录增加是否要求路由。已有记录按命令型消息处理，没有匹配路由时仍按发布失败重试。
ALTER TABLE messaging_outbox
    ADD COLUMN route_required BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN messaging_outbox.route_required IS '没有匹配 RabbitMQ 路由时是否按发布失败处理；命令型消息为 TRUE，允许没有订阅者的 Event 为 FALSE';
