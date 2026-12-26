# Personal Agent：任务与提醒意图验收标准

本文用于验收自然语言请求是否被分配到正确的能力。它是产品验收标准，不代表模型路由已经通过自动化评测；需要结合实际模型和运行环境进行端到端验证。

## 1. 核心边界

- **Task（待办）**：用户自己需要完成的事项。可有截止日期和优先级，但截止日期本身不会触发通知。
- **Reminder（提醒）**：用户明确要求 Agent 在某个时间通知自己，或在某个时间执行工作。
- **Reminder kind=remind**：到时只通知用户，不执行额外工作。
- **Reminder kind=task**：到时由 Agent 执行用户明确安排的工作，并汇报结果。
- 不允许把普通截止日期自动升级为提醒，也不允许承诺系统会持续监控没有配置的事件。

## 2. 路由验收样例

| 用户表达 | 预期能力 | 预期结果 |
|---|---|---|
| 把买牛奶加入待办 | Tasks | 创建无截止日期的普通待办 |
| 我需要整理季度报告 | Tasks | 创建普通待办，不创建提醒 |
| 周五前提交报告 | Tasks | 创建截止日期为周五的待办，不安排通知 |
| 把报告优先级设为高 | Tasks | 更新对应待办优先级 |
| 明天上午九点提醒我开会 | Reminders | 创建单次 remind 提醒 |
| 周五上午提醒我提交报告 | Reminders | 创建单次 remind 提醒 |
| 每天早上八点提醒我喝水 | Reminders | 创建 daily remind 例行提醒 |
| 每天早上八点检查天气并告诉我 | Reminders | 创建 daily task 例行任务 |
| 明天八点帮我查天气 | Reminders | 创建单次 task 定时执行 |
| 取消明天的开会提醒 | Reminders | 先定位对应提醒，再取消 |
| 明天提醒我 | 需要澄清 | 询问具体提醒内容；不得创建空提醒 |
| 周五处理一下报告 | Tasks 或澄清 | 若语义是用户自己的待办，创建 Task；若无法确认是否需要定时通知，不得擅自创建 Reminder |
| 到供应商回复时提醒我 | 不属于定时 Reminder | 只有配置了对应事件触发能力时才创建 Trigger；否则说明当前无法监控并询问是否改为定时提醒 |

## 3. 时间处理

1. 相对日期（今天、明天、下周一）必须基于当前日期和用户本地时区解析。
2. 用户给出具体时间时，必须原样保留，不得用默认时间覆盖。
3. “明天上午”等未给出具体时刻的表达，只有在产品规则和上下文允许合理默认时才可采用默认时刻；否则先询问。
4. 时间无法确定、已过期或格式非法时，不得伪造成功结果。
5. 一次性提醒必须写入明确的时间；周期提醒必须符合已支持的 repeat 语法：daily、weekdays、weekly、monthly。
6. Task 的 due_at 只表示截止日期/时间。除非另行创建 Reminder，否则不产生通知。
7. 纯日期型截止值（YYYY-MM-DD）在客户端按本地日期上午 9 点作为编辑/显示时的默认时间；带时区的 ISO 时间戳必须按设备本地时区显示，写回服务端时保留明确 UTC offset。

## 4. 时区限制与上线前检查

- Task 截止时间在三端已按设备本地时区编辑和显示，并在写回时携带 offset。
- Web 每次聊天通过 REST/WebSocket 上报浏览器 IANA 时区；服务端验证后注入当前会话 Agent，上下文缺失时不得把服务器时区当作用户时区。
- Android/iOS 原生 Agent 使用设备时区构建提示词。提醒工具会继承当前会话时区；ReminderStore 保存提醒时区，重复 cadence 按该时区计算并处理夏令时。遇到夏令时跳过的不存在时间（如 02:30），顺延 DST 缺口长度；遇到回拨重复时间，固定使用第一次出现（fold=0），避免重复触发。Web、Android、iOS 的 Today 提醒列表均按记录时区显示时间，并展示时区标识。
- 历史记录中 timezone 为空的提醒仍保持旧版服务端本地时区行为。跨时区端到端测试和真实运行验证仍是发布前检查项。

## 5. 操作与安全

- 创建和取消提醒属于状态变更，必须走现有工具风险评估与用户授权策略。
- 查询待办/提醒是只读操作。
- 取消前必须确认已匹配到正确的 reminder_id；不得根据模糊描述取消其他提醒。
- 重复提醒触发后只推进一次下次执行时间；服务重启恢复不能重复触发同一 occurrence。
- 提醒触发后应在创建它的会话中交付；原会话不存在时按服务端既有回退规则处理。
- 用户取消后，提醒必须从 active/Upcoming 列表移除，历史状态保留为 cancelled。

## 6. 端到端验收清单

- [ ] 中文普通待办进入 Tasks，且不创建 Reminder。
- [ ] 中文截止日期进入 Task.due_at，且不会触发通知。
- [ ] 中文明确提醒进入 Reminder(kind=remind)。
- [ ] 中文定时执行进入 Reminder(kind=task)。
- [ ] 缺少提醒内容或时间时会询问，不会创建无效记录。
- [ ] 一次性提醒只交付一次并变为 done。
- [ ] 周期提醒交付后保持 active，next_at 推进到下一次。
- [ ] 取消提醒后不会再次交付。
- [ ] Web、Android、iOS 的 Upcoming 状态与服务端一致。
- [ ] 在设备休眠/服务重启场景验证调度恢复和重复投递保护。

## 7. 当前验证边界

仓库已有 ReminderStore、服务端 scheduler、delivery outbox、REST API 和提醒工具测试。新增的 Tasks 与 Reminder 工具描述和系统提示词提供了路由规则及中英文示例。自动化测试和模型端到端路由仍需在可运行的开发环境执行；仅检查代码和文档不能替代实际运行验证。


## Reminder timezone behavior

Recurring reminders can store an explicit IANA timezone (for example `Asia/Shanghai` or `America/Los_Angeles`). The cadence calculator preserves that timezone and follows daylight-saving transitions. The agent must ask when the user's timezone is unknown rather than silently using the server timezone. Existing reminders without a timezone retain legacy server-local behavior until edited or recreated.

## Client timezone propagation

- Web chat sends the browser's IANA timezone with every REST or WebSocket message. The server validates it, applies it to the active conversation's agent context, and the reminders tool inherits it when a schedule is created without an explicit timezone argument.
- Android and iOS native agent prompts use the device timezone (TimeZone.getDefault().id / TimeZone.current.identifier) and explicitly instruct the agent to resolve relative dates, times, reminders, and recurring schedules in that timezone.
- The reminder record stores the selected IANA timezone, so future recurring executions do not depend on the device remaining online or on the server's timezone. The active chat's transient timezone context is refreshed on each Web message; after a restart the next message supplies it again.
- Goal check-in cadence is separate from standalone reminders but now also stores an optional IANA timezone per goal. Agent-created goals inherit the active conversation timezone; REST create/update accepts an explicit timezone. Existing goals without one retain legacy server-local behavior. The Today clients display each check-in in its saved timezone.
- If no client timezone is available, the agent must not infer it from the server. It should ask before creating a recurring schedule.
