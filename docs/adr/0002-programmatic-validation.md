# DTO 校验用编程式 validate() 而非 Bean Validation 注解

工具自身的 DTO 一律通过编程式 `validate()` 方法校验，源码不引入 `javax.validation` / `jakarta.validation` 注解。工具基于 Guice 而非容器运行（ADR-0001），DTO 校验不依赖 Bean Validation 框架；编程式校验同时能表达跨字段规则（如 codeSnippet 的 requestResult 四字段全有或全无）。
