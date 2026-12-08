# 数据与配置

本目录说明数据访问、局部更新、组合查询、字典与系统设置、区域与手机号数据、敏感值加密，以及并发、缓存和幂等约定。适用于开发后端数据访问、配置项和持久化相关功能的开发者。

## 数据模型与持久化

- [数据访问与持久化设计](/capabilities/data-configuration/data-access-and-persistence)
- [DataGraph](/capabilities/data-configuration/data-graph)
- [DataOps](/capabilities/data-configuration/data-operations)
- [JsonCodec 读写器](/capabilities/data-configuration/json-codec-reader)
- [Patch 更新](/capabilities/data-configuration/patch-updates)
- [查询与分页](/capabilities/data-configuration/query-and-pagination)
- [字典与系统设置](/capabilities/data-configuration/dictionaries-and-settings)
- [启动步骤与默认数据](/capabilities/data-configuration/bootstrap-and-seed)

## 值、校验与安全

- [RegionCatalog](/capabilities/data-configuration/region-and-phone)
- [手机号校验](/capabilities/data-configuration/phone-number-validation)
- [敏感数据加密与密钥轮换](/capabilities/data-configuration/secret-encryption)
- [输入校验](/capabilities/data-configuration/input-validation)
- [幂等](/capabilities/data-configuration/idempotency)

## 并发与限流

- [限流](/capabilities/data-configuration/rate-limit)
- [分布式锁](/capabilities/data-configuration/distributed-lock)

## 开发规则

- [配置规则](/capabilities/data-configuration/configuration-development)
- [缓存规则](/capabilities/data-configuration/cache-development)
- [并发规则](/capabilities/data-configuration/concurrency-development)
- [持久化分层](/engineering/stack/persistence-boundary)
