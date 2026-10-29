# 工具自身 DI 用 Guice 而非 Spring

allison1875 是独立 CLI 工具，运行在目标项目之外，不共享目标项目的运行时。选用 Google Guice 做依赖注入：无容器启动成本，且 `Modules.override()` 机制支撑了 ExpansionService 跨工具扩展（工具 B 注入自己的实现覆盖工具 A 的默认实现）。Spring 只属于被生成的目标项目。
