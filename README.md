# Bulk Timer Trigger

Jenkins 插件：批量设置/清空 Job 的定时构建 Trigger，支持模糊匹配、默认全选、预览确认、执行结果回执与响应式布局。

## 功能

- 🔍 **模糊匹配**：输入关键字即可筛选 Job（名称任意位置包含即命中，不区分大小写）；支持逗号/空格分隔多个关键字，一次匹配多个项目
- ✅ **默认全选**：匹配出的 Job 默认全部勾选，全选框默认勾选；支持手动取消部分 Job 并实时联动半选状态与已选计数
- ⏰ **时间设置**：默认当年该日 21:00，支持自定义执行时间，自动校验格式
- 📋 **预览确认**：展示即将设置的 Job 列表和具体执行时间，确认后才生效
- 📄 **结果回执**：确认执行后直接返回执行结果页，列出每个已设置工程项目及下次计划执行时间，失败的工程单独列出
- 🗑️ **清空定时**：一键清空匹配 Job 的所有定时构建设置，避免历史定时自动触发
- 🔄 **自动 Reload**：操作后可选自动 Reload Jenkins（后台异步执行，避免 403）
- 🏥 **健康检测**：提供 `/health` 端点，供外部监控检查插件状态

## 环境要求

- Jenkins ≥ 2.555.2（Jakarta EE）
- OpenJDK 21
- Maven 3.9.6+（已在 Maven 3.9.9 + JDK 21 下验证构建）

## 技术要点

本次版本针对 Jenkins 2.555.2 (Jakarta EE) 做了以下核心适配：

| 适配项 | 说明 |
|--------|------|
| **parent POM** | `5.27`，支持 Jakarta EE 命名空间 |
| **Stapler API** | `StaplerRequest` → `StaplerRequest2`，`StaplerResponse` → `StaplerResponse2` |
| **hpi-plugin** | `3.1814`（支持 Java 21），通过 `webResources` 配置确保 `.class` 正确打包 |
| **Cron 格式** | 5 字段标准格式（分 时 日 月 星期），如 `0 21 20 5 *`（每年 5 月 20 日 21:00）|
| **Trigger 管理** | 使用 `removeTrigger` + `addTrigger` 操作 `AbstractProject`，兼容 Jenkins 2.479+ |

## 构建

```bash
mvn clean package -Dmaven.test.skip=true
```

构建产物：`target/bulk-timer-trigger.hpi`

> 注：`-Dmaven.test.skip=true` 用于跳过 `InjectedTest` 测试编译（Jenkins 测试 harness 依赖问题）。

## 安装

1. 打开 Jenkins → Manage Jenkins → Plugins → Advanced
2. 选择 `bulk-timer-trigger.hpi` 上传
3. **重启 Jenkins**（必需，`RootAction` 扩展点需重启才能注册）

## 使用

安装后，在 Jenkins 左侧菜单找到 **Bulk Timer Trigger**，点击进入：

### 设置定时构建

1. 输入 Job 名称关键字（如 `edc`，或多个关键字 `edc, pay-api`）→ 点击 🔍 **搜索**
2. 匹配出的 Job 默认已全部勾选（全选框同步勾选），可按需取消个别 Job 或使用全选框批量切换
3. 填写执行时间（格式 `YYYY-MM-DD HH:mm`，如 `2026-05-20 21:00`）
   - 输入框旁实时显示中文格式时间，如 `（2026年5月20日21点）`
   - 时间已过时自动智能顺延：本月→第二天；非本月→调整为当月
4. 可选勾选 **应用后自动 Reload Jenkins**
5. 点击 📋 **预览执行计划**
6. 核对预览确认页信息后，点击 ✅ **确认执行**（预览页即确认环节，点击后直接执行，不再弹出额外确认框）
7. 自动跳转到**执行结果页**：
   - 展示成功设置数量与失败数量、Cron 表达式及下次计划执行时间
   - 表格逐行列出**已设置的工程项目名称**和**计划执行时间**（格式如 `2027年05月20日 21时00分`）
   - 若有设置失败的 Job，单独用表格列出失败名单，并给出系统日志排查提示
   - 可点击「↩ 返回继续设置」回到主页；若开启了自动 Reload，页面会提示后台正在执行 Reload

> 设置后 Job 将**每年在该日期**自动触发构建（Cron 格式如 `0 21 20 5 *`）。

### 清空定时构建

1. 搜索需要清空的 Job（关键字模糊匹配，支持多个关键字）
2. 点击 🗑️ **清空所有定时**（注意：清空按搜索关键字匹配全部 Job，与上方勾选状态无关）
3. 清空属于不可逆的重大操作，保留确认对话框，确认后系统自动移除匹配 Job 的所有定时 Trigger

> 清空操作同样支持 **应用后自动 Reload Jenkins**。

## 页面特性

| 特性 | 说明 |
|------|------|
| **响应式布局** | 依据屏幕分辨率自动适配列数，最小列宽 240px，大屏约 6 列 |
| **Job 名称换行** | 超长 Job 名称自动换行显示，不再截断为 `...` |
| **定时标签高亮** | 已设置定时的 Job 显示绿色背景标签，未设置显示灰色标签 |
| **视觉风格** | 绿色圆角按钮、emoji 图标，整体布局紧凑清爽 |
| **默认全选与联动** | 匹配结果与全选框均默认勾选，取消部分子项时全选框自动进入半选状态并实时统计已选数量 |
| **结果回执页** | 确认执行后展示成功/失败明细、每个已设置工程的计划执行时间及 Cron，支持一键返回主页 |

## 健康检测

插件提供健康检测端点，无需登录即可访问基础状态：

```
GET {JENKINS_URL}/bulk-timer-trigger/health
```

返回示例：
```json
{
  "status": "ok",
  "jenkins_version": "2.555.2",
  "permission_ok": true,
  "job_accessible": true,
  "trigger_available": true,
  "message": "healthy"
}
```

## 常见问题

**Q: 安装后访问 `/bulk-timer-trigger` 返回 404？**
A: 确保已**重启 Jenkins**。`RootAction` 扩展点必须在 Jenkins 启动时注册。

**Q: 设置后定时没有生效？**
A: 检查 Jenkins 日志中是否有 `ANTLRException` 异常。通常是因为 cron 格式不合法。本插件使用标准 5 字段 Jenkins cron 格式。

**Q: 执行结果页显示部分或全部失败？**
A: 失败工程会在结果页下方单独列出（可能已被删除或路径变更）。同时可查看 Jenkins 系统日志（`Failed to set trigger for ...`）获取具体异常堆栈。

**Q: 勾选"应用后自动 Reload Jenkins"后返回 403？**
A: 请升级到此版本。旧版本中 Reload 为同步执行会阻塞 HTTP 响应，现已改为后台异步执行。

## License

MIT
