# Common 模块 — DI、Config 与 AST 模板参考

## DI 模式模板

```java
// 接口
@ImplementedBy(XxxServiceImpl.class)
public interface XxxService {

    ReturnType methodName(ArgType arg);

}

// 实现
@Singleton
@Slf4j
public class XxxServiceImpl implements XxxService {

    @Inject
    private Config config;

    @Override
    public ReturnType methodName(ArgType arg) { ...}

}
```

Module 模板：

```java

@Slf4j
@ToString
public class XxxModule extends Allison1875Module {

    private final Config config;

    public XxxModule(Config config) {
        this.config = config;
    }

    @Override
    public final Class<? extends Allison1875Game> declareGameType() {
        return Xxx.class;
    }

    @Override
    protected void configure() {
        bind(Config.class).toInstance(config);
    }

}
```

## AST 处理管道模板

```java

@Singleton
@Slf4j
public class Xxx implements Allison1875Game {

    @Inject
    private Config config;

    @Inject
    private ImportExprService importExprService;

    @Override
    public void play() {
        for (CompilationUnit cu : AstForestContext.get()) {
            // 1. detect 目标节点
            // 2. analyze / extract
            // 3. generate 新代码
            // 4. modify CU
        }
        // 5. importExprService.extractQualifiedTypeToImport(cu)  ← 必须先于 writeJava
        // 6. CompilationUnitUtils.writeJava(cu)
        // 7. log.info(BaseConstant.REMEMBER_REFORMAT_CODE_ANNOUNCE)
    }

}
```

## ExpansionService 模式

接口用 `@ImplementedBy` 声明无操作默认实现，通过 Guice 模块绑定覆盖。用于跨工具扩展而不引入硬依赖。

**机制：** 工具 A（如 form-generator）定义 ExpansionService 接口 + 无操作默认实现。工具 B（如 app-generator）通过 `Allison1875.prepareDomain()` + 自行构建注射器 + `Modules.override()` 注入自定义实现。

**`prepareDomain(Config, String)` 用法：** 调用此方法完成 domain 解析 + sourceRoot 解析 + DomainContext 设置后，调用方可自行构建注射器（跳过 `letsGo()` 的标准流程）。

**现有扩展点：**
- `ServiceLayerExpansionService` — handler-transformer 的 Service 层代码扩展点
- `CommonItemsExpansionService` — form-generator 的公共字段注入扩展点
- `MutationExpansionService` — form-generator 的 Create/Update/Delete 方法体扩展点
- `MapperLayerExpansionService` — query-transformer 的 Mapper 参数与 ORDER BY 扩展点

## Config 构造

- `Config` 和 `DomainConfig` 使用 `@Value` + `@Jacksonized` + `@Builder(toBuilder = true)`，反序列化后不可变
- `Config.fromYaml(File)` 是唯一的构造入口，内部依次完成：反序列化 → `applyDefaults()` 填充默认值 → `validate()` 校验（失败抛 `Allison1875Exception`）
- 默认值与校验规则以源码为单一真源：`common/src/main/java/com/spldeolin/allison1875/common/config/` 下的 `Config.java`（`applyDefaults()` / `validate()`）与 `DomainConfig.java`（`applyDefaults()`）；面向接入场景的字段参考见 `skills/integrate-allison1875/SKILL.md`
- 运行时需要覆盖配置时使用 `config.toBuilder().field(newValue).build()` 派生副本
- DTO（`DataModelArg`、`FieldArg` 等）通过编程式 `validate()` 在使用方内部校验（ADR-0002）

### Config 覆盖模式（toBuilder + 新 Injector）

当 composite tool（如 form-generator）需要以不同配置调用子 tool 时：

```java
// 派生新 Config
Config pgConfig = config.toBuilder()
        .jdbcUrl(null)
        .ddl(ddl)
        .enableGenerateDesign(true)
        .build();

// 通过反射构建子 tool 的 Module 并创建独立 Injector
Allison1875Module pgModule = (Allison1875Module) Class.forName(config.getPersistenceGeneratorModule())
        .getConstructor(Config.class).newInstance(pgConfig);
Injector pgInjector = Guice.createInjector(pgModule);
pgInjector.getInstance(pgModule.declareMainService()).play();
```

### DomainConfig SourceRoot 解析

`Allison1875.resolveSourceRoots(DomainConfig)` 返回新实例（不 mutate），自动从各 `*Module` 路径推导对应 `*SourceRoot`（如 `controllerSourceRoot = {controllerModule}/src/main/java`，其余同理）。SourceRoot 字段标注 `@JsonIgnore` + `@EqualsAndHashCode.Exclude` + `@ToString.Exclude`，不参与 YAML 反序列化和对象比较。

## File Snapshot & Rollback

```java
FileSystemSnapshot snapshot = FileSnapshotUtils.createSnapshot(basedir);
try{ /* mutate */ }
        catch(

Throwable e){FileSnapshotUtils.

rollback(snapshot); throw e; }
```
