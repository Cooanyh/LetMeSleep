# ADR-0001: MVP-first delivery strategy

- Status: Accepted
- Date: 2026-12-15

## Context

项目需要尽快形成真实可运行的 Android 产品，当前没有必要投入较长时间做竞品拆解、复杂平台化架构或远期功能。

## Decision

先交付一个单应用、单进程、清晰分层的 MVP。首版只重点适配微信和 QQ 通知，完成来源策略、AI事件理解、本地唤醒计算、夜间/小憩、响铃与摘要。竞品研究、第三方代码合作和高级能力延后。

## Consequences

- 更快获得真实设备反馈。
- 首版功能边界更清晰，工程成本较低。
- 后续可能需要重构部分模块，但通过接口和纯 Kotlin domain logic 控制风险。
- 真实值守仍受 Android 权限、通知可见性和厂商后台限制，不能以 MVP 名义降低安全门槛。
