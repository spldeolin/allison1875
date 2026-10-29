# Design chain 采用编译时桩

Design chain DSL 以编译时桩（stub）形式存在于业务源码中：chain 方法在编译期固定返回 `List<TXxxEntity>`，使 DSL 代码在转换前后均可编译、IDE 可导航。query-transformer 在 AST 转换阶段按选中的属性推导真实返回类型并落地为 MyBatis；代价是编译时类型与转换时类型分离——带赋值的语句会锁定 Entity 类型（赋值规则表见 `query-transformer/CLAUDE.md`）。
