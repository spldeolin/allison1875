# 独立持久层入口直接复用生成内核

`persistence-generator-cli` 作为独立入口直接组装持久层生成内核需要的内存配置，不读取 `.allison1875.yml`，并固定生成 Entity、Mapper 和 Mapper XML，不生成 Design。这样 Agent 可以用少量显式参数调用已有的 DDL/JDBC 分析与增量更新逻辑，同时保留通用 `allison1875` 入口对 Design 和其他 Tool 的兼容行为。
