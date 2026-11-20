# MyBatis 3 源码学习指南（源码驱动版）

本指南不依赖任何既有学习文档，完全从当前仓库的源码结构、测试用例和构建配置出发制定。

目标：能够独立讲清楚 MyBatis 从配置解析、Mapper 代理、SQL 生成、JDBC 执行到结果映射的完整链路，并能用测试和断点验证自己的理解。

---

## 0. 如何使用本指南

### 0.1 学习方法

每个实验都遵循同一套动作：

1. 先跑通入口测试
2. 在 IDE 中打 3-5 个断点
3. 记录关键对象的运行时值
4. 用自己的话复述调用链
5. 回答“掌握标准”里的问题

不要一上来逐包通读源码。MyBatis 是框架源码，没有普通应用那样的单一 `main` 入口，应该围绕“能力问题”阅读。

### 0.2 建议节奏

每天约 1 小时时，可按 4 周完成：

| 周次 | 实验 | 目标 |
|---|---|---|
| 第 1 周 | 实验 1-3 | 跑通测试，理解配置构建和 Mapper 代理 |
| 第 2 周 | 实验 4-6 | 掌握 SQL 生成、Executor、缓存 |
| 第 3 周 | 实验 7-9 | 掌握 JDBC 执行、结果映射、扩展机制 |
| 第 4 周 | 实验 10 + 综合复盘 | 事务、连接池、回归用例、整体串联 |

### 0.3 单次学习记录模板

建议在 `study-notes/` 下按实验编号建文件，例如 `experiment-01-base.md`：

```markdown
# 实验 N：标题

## 目标
- 

## 入口测试
- 

## 打的断点
- 

## 观察到的关键对象
- 

## 调用链总结
- 

## 仍未理解的问题
- 
```

---

## 1. 项目速览

### 1.1 基本信息

- 项目：MyBatis SQL Mapper Framework for Java
- 版本：`org.mybatis:mybatis:3.5.16`
- 父 POM：`org.mybatis:mybatis-parent:42`
- 源码目录：`src/main/java/org/apache/ibatis`
- 测试目录：`src/test/java/org/apache/ibatis`
- 测试资源：`src/test/resources/org/apache/ibatis`

### 1.2 构建与测试

Windows PowerShell 下：

```powershell
cd d:/study/mybatis-3

$env:JAVA_HOME = "D:\jdk\jdk-21.0.12.1"; # 调整 JDK 版本


.\mvnw.cmd -v                          # 查看 Maven/Java 环境
.\mvnw.cmd -DskipTests package         # 编译并打包，跳过测试

.\mvnw.cmd -Dtest=SqlSessionTest test   # 只运行 SqlSessionTest，验证 Session 层
.\mvnw.cmd -Dtest=BindingTest test      # 只运行 BindingTest，验证 Mapper 绑定层
.\mvnw.cmd -Dtest=BaseExecutorTest test # 只运行 BaseExecutorTest，验证 Executor 执行层
```

默认排除 `TestcontainersTests`。JDK 16+ 还会额外排除 `RequireIllegalAccess`。这些规则定义在 `pom.xml` 的 profile 中。

### 1.3 包结构职责

| 包 | 职责 | 优先级 |
|---|---|---|
| `session` | 对外入口：`SqlSession`、`SqlSessionFactory`、`Configuration` | 最高 |
| `binding` | Mapper 接口动态代理 | 最高 |
| `builder` | XML/注解解析，构建运行时模型 | 高 |
| `mapping` | `MappedStatement`、`BoundSql`、`ResultMap` 等模型 | 高 |
| `executor` | SQL 执行策略、缓存、批处理 | 最高 |
| `executor.statement` | JDBC Statement 封装 | 高 |
| `executor.resultset` | 结果集映射 | 高 |
| `scripting` | 动态 SQL 与 OGNL 求值 | 高 |
| `reflection` / `type` | 元对象、反射、类型转换 | 中高 |
| `cache` | 一级/二级缓存基础设施 | 中高 |
| `plugin` | 插件拦截与责任链 | 中高 |
| `transaction` / `datasource` | 事务、连接池 | 中 |
| `io` / `parsing` / `logging` / `util` | 基础设施 | 低，遇到再看 |

---

## 2. 总体架构

### 2.1 构建期与运行期

```mermaid
flowchart LR
    subgraph BUILD[构建期]
        A[mybatis-config.xml / mapper.xml / 注解] --> B[XMLConfigBuilder / XMLMapperBuilder / MapperAnnotationBuilder]
        B --> C[Configuration]
        C --> D[MappedStatement / ResultMap / Cache / TypeHandlerRegistry / MapperRegistry]
    end

    subgraph RUNTIME[运行期]
        E[Mapper 方法调用] --> F[MapperProxy / MapperMethod]
        F --> G[DefaultSqlSession]
        G --> H[CachingExecutor]
        H --> I[BaseExecutor]
        I --> J[SimpleExecutor / ReuseExecutor / BatchExecutor]
        J --> K[StatementHandler]
        K --> L[ParameterHandler]
        K --> M[ResultSetHandler]
        M --> N[Java 对象]
    end

    D --> C
    C --> G
```

构建期把声明式配置变成运行时模型；运行期围绕这些模型完成一次数据库操作。

### 2.2 一次查询主链路

```mermaid
flowchart TD
    A[调用 Mapper 接口方法] --> B[MapperProxy.invoke]
    B --> C[MapperMethod.execute]
    C --> D[DefaultSqlSession.selectOne/selectList]
    D --> E[CachingExecutor.query 二级缓存]
    E --> F[BaseExecutor.query 一级缓存]
    F --> G[SimpleExecutor.doQuery]
    G --> H[Configuration.newStatementHandler]
    H --> I[RoutingStatementHandler]
    I --> J[PreparedStatementHandler]
    J --> K[DefaultParameterHandler.setParameters]
    J --> L[JDBC Statement.execute]
    L --> M[DefaultResultSetHandler.handleResultSets]
    M --> N[返回 Java 对象]
```

---

## 3. 十个实验

### 实验 1：跑通测试基座

**目标**

搞清楚测试如何准备数据库、加载配置、创建 `SqlSessionFactory`。

**入口**

- `src/test/java/org/apache/ibatis/BaseDataTest.java`
- `src/test/java/org/apache/ibatis/session/SqlSessionTest.java`

**命令**

```powershell
.\mvnw.cmd -Dtest=SqlSessionTest test
```

**关键观察点**

- `BaseDataTest.createBlogDataSource()` 如何创建数据源
- `ScriptRunner` 如何执行 DDL 和数据脚本
- `Resources.getResourceAsReader()` 如何加载 `MapperConfig.xml`
- `new SqlSessionFactoryBuilder().build(reader)` 返回了什么

**掌握标准**

- 能说清楚测试为什么不依赖外部数据库。
- 能说清楚 `BaseDataTest`、`SqlSessionTest`、`MapperConfig.xml` 的关系。

---

### 实验 2：`Configuration` 是怎么被构建出来的

**目标**

不要通读 `Configuration`，而是观察它何时、被谁填充。

**入口源码**

- `src/main/java/org/apache/ibatis/session/SqlSessionFactoryBuilder.java`
- `src/main/java/org/apache/ibatis/builder/xml/XMLConfigBuilder.java`
- `src/main/java/org/apache/ibatis/builder/xml/XMLMapperBuilder.java`
- `src/main/java/org/apache/ibatis/builder/xml/XMLStatementBuilder.java`
- `src/main/java/org/apache/ibatis/session/Configuration.java`

**入口测试**

- `src/test/java/org/apache/ibatis/builder/XmlConfigBuilderTest.java`
- `src/test/java/org/apache/ibatis/builder/XmlMapperBuilderTest.java`

**关键观察点**

- `XMLConfigBuilder.parseConfiguration()` 的解析顺序
- 一个 `<select>` 节点如何变成 `MappedStatement`
- `Configuration` 中核心注册表的写入方和读取方

**建议记录**

| Configuration 字段 | 谁写入 | 谁读取 |
|---|---|---|
| `mappedStatements` | `XMLStatementBuilder` | `DefaultSqlSession` |
| `resultMaps` | `XMLMapperBuilder` | `DefaultResultSetHandler` |
| `mapperRegistry` | `Configuration.addMapper` | `DefaultSqlSession.getMapper` |
| `typeHandlerRegistry` | `XMLConfigBuilder` | 参数处理、结果映射 |
| `interceptorChain` | `XMLConfigBuilder` | `Configuration.newExecutor/newStatementHandler` |

**掌握标准**

- 能画出“配置文件 → `Configuration` → `MappedStatement`”的构建图。
- 能解释为什么插件必须在 Executor 创建前注册。

---

### 实验 3：Mapper 接口为什么没有实现类也能调用

**目标**

彻底理解动态代理层。

**入口源码**

- `src/main/java/org/apache/ibatis/binding/MapperRegistry.java`
- `src/main/java/org/apache/ibatis/binding/MapperProxyFactory.java`
- `src/main/java/org/apache/ibatis/binding/MapperProxy.java`
- `src/main/java/org/apache/ibatis/binding/MapperMethod.java`

**入口测试**

- `src/test/java/org/apache/ibatis/binding/BindingTest.java`
- `src/test/java/org/apache/ibatis/binding/MapperMethodParamTest.java`
- `src/test/java/org/apache/ibatis/binding/WrongMapperTest.java`

**断点顺序**

1. `DefaultSqlSession.getMapper`
2. `Configuration.getMapper`
3. `MapperRegistry.getMapper`
4. `MapperProxyFactory.newInstance`
5. `MapperProxy.invoke`
6. `MapperProxy.cachedInvoker`
7. `MapperMethod.execute`

**关键问题**

- `mapper.selectBlog(1)` 如何变成 `sqlSession.selectOne("...selectBlog", 1)`？
- `methodCache` 缓存的是什么？
- `default method` 为什么要单独处理？
- 多参数时 `#{0}`、`#{param1}`、实际参数名如何解析？

**掌握标准**

- 能手写伪代码模拟一个最小 Mapper 代理。
- 能解释 `MapperMethod.SqlCommand` 和 `MapperMethod.MethodSignature` 的职责。

---

### 实验 4：抓住运行时中枢 `MappedStatement` 与 `BoundSql`

**目标**

区分“配置态”和“运行态”。

**入口源码**

- `src/main/java/org/apache/ibatis/mapping/MappedStatement.java`
- `src/main/java/org/apache/ibatis/mapping/BoundSql.java`
- `src/main/java/org/apache/ibatis/mapping/ParameterMapping.java`
- `src/main/java/org/apache/ibatis/mapping/ResultMap.java`
- `src/main/java/org/apache/ibatis/mapping/SqlSource.java`

**关键问题**

1. `MappedStatement` 是每次查询都创建，还是启动时创建？
2. `BoundSql` 为什么是每次调用才生成？
3. `BoundSql.sql` 与原始 XML SQL 有什么区别？
4. `parameterMappings` 从哪里来？
5. `resultMaps` 从哪里来？

**掌握标准**

- 能说清：`MappedStatement` 是“语句定义”，`BoundSql` 是“本次调用的具体 SQL + 参数映射”。

---

### 实验 5：动态 SQL 是一棵 `SqlNode` 树

**目标**

理解 `<if>`、`<where>`、`<foreach>` 的执行机制。

**入口源码**

- `src/main/java/org/apache/ibatis/scripting/xmltags/XMLLanguageDriver.java`
- `src/main/java/org/apache/ibatis/scripting/xmltags/XMLScriptBuilder.java`
- `src/main/java/org/apache/ibatis/scripting/xmltags/SqlNode.java`
- `src/main/java/org/apache/ibatis/scripting/xmltags/DynamicSqlSource.java`
- `src/main/java/org/apache/ibatis/builder/SqlSourceBuilder.java`
- `src/main/java/org/apache/ibatis/scripting/defaults/DefaultParameterHandler.java`

**入口测试**

- `src/test/java/org/apache/ibatis/builder/xml/dynamic/DynamicSqlSourceTest.java`
- `src/test/java/org/apache/ibatis/builder/xml/dynamic/ExpressionEvaluatorTest.java`
- `src/test/java/org/apache/ibatis/scripting/xmltags/OgnlCacheTest.java`

**关键观察点**

- `rootSqlNode.apply(context)` 后 `DynamicContext.getSql()` 的变化
- `#{xxx}` 如何被替换成 `?`
- `ParameterMapping` 如何加入 `BoundSql`
- OGNL 表达式在哪里求值

**掌握标准**

- 能解释 `<if test="...">` 从 XML 解析到运行求值的完整路径。
- 能说清 `#{}` 和 `${}` 的安全差异。

---

### 实验 6：Executor 与一级/二级缓存

**目标**

理解 MyBatis 的执行策略层。

**入口源码**

- `src/main/java/org/apache/ibatis/executor/Executor.java`
- `src/main/java/org/apache/ibatis/executor/BaseExecutor.java`
- `src/main/java/org/apache/ibatis/executor/SimpleExecutor.java`
- `src/main/java/org/apache/ibatis/executor/ReuseExecutor.java`
- `src/main/java/org/apache/ibatis/executor/BatchExecutor.java`
- `src/main/java/org/apache/ibatis/executor/CachingExecutor.java`
- `src/main/java/org/apache/ibatis/cache/CacheKey.java`
- `src/main/java/org/apache/ibatis/cache/TransactionalCacheManager.java`

**入口测试**

- `src/test/java/org/apache/ibatis/executor/BaseExecutorTest.java`
- `src/test/java/org/apache/ibatis/executor/CachingSimpleExecutorTest.java`
- `src/test/java/org/apache/ibatis/cache/CacheKeyTest.java`

**关键问题**

1. `CachingExecutor` 和 `BaseExecutor` 的缓存职责分别是什么？
2. `CacheKey` 由哪些因素构成？
3. `flushCache=true` 何时生效？
4. `useCache=false` 跳过哪一层缓存？
5. `LocalCacheScope.STATEMENT` 和 `SESSION` 的差别是什么？
6. `SIMPLE/REUSE/BATCH` 的 Statement 生命周期有何不同？

**掌握标准**

- 能解释“同一 SqlSession 连续查两次”和“两个 SqlSession 查两次”的缓存差异。
- 能解释二级缓存为什么事务提交后才真正可见。

---

### 实验 7：JDBC 执行三段式

**目标**

打通 Executor 到 JDBC 的桥梁。

**入口源码**

- `src/main/java/org/apache/ibatis/executor/statement/StatementHandler.java`
- `src/main/java/org/apache/ibatis/executor/statement/RoutingStatementHandler.java`
- `src/main/java/org/apache/ibatis/executor/statement/BaseStatementHandler.java`
- `src/main/java/org/apache/ibatis/executor/statement/PreparedStatementHandler.java`
- `src/main/java/org/apache/ibatis/scripting/defaults/DefaultParameterHandler.java`

**入口测试**

- `src/test/java/org/apache/ibatis/executor/statement/BaseStatementHandlerTest.java`
- `src/test/java/org/apache/ibatis/scripting/defaults/DefaultParameterHandlerTest.java`

**断点顺序**

1. `Configuration.newStatementHandler`
2. `RoutingStatementHandler` 构造方法
3. `BaseStatementHandler.prepare`
4. `PreparedStatementHandler.instantiateStatement`
5. `PreparedStatementHandler.parameterize`
6. `DefaultParameterHandler.setParameters`
7. `PreparedStatementHandler.query`

**关键问题**

- `StatementType.STATEMENT/PREPARED/CALLABLE` 分别选择哪个 Handler？
- `?` 的值如何写进 `PreparedStatement`？
- `TypeHandler` 在参数阶段如何选择？
- `jdbcTypeForNull` 何时起作用？

**掌握标准**

- 能解释 `#{id}` 从 XML 到 `ps.setInt(1, id)` 的完整链路。

---

### 实验 8：结果集如何变成 Java 对象

**目标**

搞定 ResultMap、自动映射、嵌套映射、延迟加载。

**入口源码**

- `src/main/java/org/apache/ibatis/executor/resultset/DefaultResultSetHandler.java`
- `src/main/java/org/apache/ibatis/executor/resultset/ResultSetWrapper.java`
- `src/main/java/org/apache/ibatis/reflection/MetaObject.java`
- `src/main/java/org/apache/ibatis/reflection/wrapper/BeanWrapper.java`
- `src/main/java/org/apache/ibatis/reflection/wrapper/MapWrapper.java`
- `src/main/java/org/apache/ibatis/mapping/ResultMapping.java`

**入口测试**

- `src/test/java/org/apache/ibatis/executor/resultset/DefaultResultSetHandlerTest.java`
- `src/test/java/org/apache/ibatis/reflection/MetaObjectTest.java`
- `src/test/java/org/apache/ibatis/reflection/wrapper/BeanWrapperTest.java`
- `src/test/java/org/apache/ibatis/submitted/automapping/`
- `src/test/java/org/apache/ibatis/submitted/nestedresulthandler/`
- `src/test/java/org/apache/ibatis/submitted/discriminator/`

**关键问题**

1. `ResultSetWrapper` 做了什么封装？
2. 自动映射和显式 `ResultMap` 如何合并？
3. 嵌套查询和嵌套结果映射有什么区别？
4. 延迟加载代理在哪里创建？
5. `MetaObject` 为什么能统一操作 Bean、Map、Collection？

**掌握标准**

- 能解释一次简单 `select` 从 `ResultSet` 到 `List<Blog>` 的映射过程。
- 能区别 `association` 的两种加载方式。

---

### 实验 9：扩展点——插件、类型处理器、缓存装饰器

**目标**

理解 MyBatis 为什么可扩展。

**入口源码**

- `src/main/java/org/apache/ibatis/plugin/Interceptor.java`
- `src/main/java/org/apache/ibatis/plugin/InterceptorChain.java`
- `src/main/java/org/apache/ibatis/plugin/Plugin.java`
- `src/main/java/org/apache/ibatis/cache/decorators/`
- `src/main/java/org/apache/ibatis/type/TypeHandlerRegistry.java`
- `src/main/java/org/apache/ibatis/type/TypeHandler.java`

**入口测试**

- `src/test/java/org/apache/ibatis/plugin/PluginTest.java`
- `src/test/java/org/apache/ibatis/cache/` 下的测试
- `src/test/java/org/apache/ibatis/type/TypeHandlerRegistryTest.java`
- `src/test/java/org/apache/ibatis/type/UnknownTypeHandlerTest.java`

**关键问题**

- 插件能拦截哪些对象？
- `pluginAll()` 如何一层层包装？
- 多个插件的执行顺序如何？
- 缓存装饰器链通常如何组合？
- 自定义 `TypeHandler` 注册后在哪里使用？

**掌握标准**

- 能解释一个自定义插件从注册到拦截方法调用的全过程。
- 能解释为什么“插件修改了 SQL 但缓存 Key 没变”可能导致错误结果。

---

### 实验 10：事务、连接池与回归用例

**目标**

补上工程闭环，并用 `submitted` 测试训练排错能力。

**入口源码**

- `src/main/java/org/apache/ibatis/transaction/jdbc/JdbcTransaction.java`
- `src/main/java/org/apache/ibatis/transaction/managed/ManagedTransaction.java`
- `src/main/java/org/apache/ibatis/datasource/pooled/PooledDataSource.java`
- `src/main/java/org/apache/ibatis/datasource/pooled/PooledConnection.java`
- `src/main/java/org/apache/ibatis/cache/TransactionalCacheManager.java`

**入口测试**

- `src/test/java/org/apache/ibatis/transaction/jdbc/JdbcTransactionTest.java`
- `src/test/java/org/apache/ibatis/transaction/managed/ManagedTransactionFactoryTest.java`
- `src/test/java/org/apache/ibatis/datasource/pooled/PooledDataSourceTest.java`

**推荐回归专题**

| 专题 | 目录 |
|---|---|
| 缓存 | `src/test/java/org/apache/ibatis/submitted/blocking_cache/` |
| 缓存 | `src/test/java/org/apache/ibatis/submitted/nested_query_cache/` |
| 延迟加载 | `src/test/java/org/apache/ibatis/submitted/lazy_properties/` |
| 嵌套结果 | `src/test/java/org/apache/ibatis/submitted/nestedresulthandler/` |
| 多结果集 | `src/test/java/org/apache/ibatis/submitted/multiple_resultsets/` |
| 主键生成 | `src/test/java/org/apache/ibatis/submitted/keygen/` |
| 动态 SQL | `src/test/java/org/apache/ibatis/submitted/foreach/` |
| 参数解析 | `src/test/java/org/apache/ibatis/submitted/param_name_resolve/` |

**掌握标准**

- 能根据一个 `submitted` 测试反推出它覆盖的问题场景。
- 能解释 `commit()`、`rollback()`、`close()` 对事务、连接、二级缓存的影响。

---

## 4. 关键调用链速查

### 4.1 启动与配置

```text
SqlSessionFactoryBuilder.build(...)
  -> XMLConfigBuilder.parse()
  -> XMLConfigBuilder.parseConfiguration()
  -> XMLMapperBuilder.parse()
  -> XMLStatementBuilder.parseStatementNode()
  -> Configuration.addMappedStatement(...)
  -> new DefaultSqlSessionFactory(configuration)
```

### 4.2 获取 Mapper

```text
DefaultSqlSession.getMapper(...)
  -> Configuration.getMapper(...)
  -> MapperRegistry.getMapper(...)
  -> MapperProxyFactory.newInstance(...)
  -> MapperProxy.invoke(...)
```

### 4.3 查询

```text
MapperProxy.invoke
  -> MapperMethod.execute
  -> DefaultSqlSession.selectOne/selectList
  -> CachingExecutor.query
  -> BaseExecutor.query
  -> SimpleExecutor.doQuery
  -> RoutingStatementHandler
  -> PreparedStatementHandler.prepare/parameterize/query
  -> DefaultParameterHandler.setParameters
  -> DefaultResultSetHandler.handleResultSets
```

### 4.4 动态 SQL

```text
XMLLanguageDriver.createSqlSource
  -> XMLScriptBuilder.parseScriptNode
  -> MixedSqlNode.apply
  -> IfNode/WhereNode/ForEachNode.apply
  -> DynamicContext.getSql
  -> SqlSourceBuilder.parse
  -> BoundSql
```

### 4.5 插件包装

```text
Configuration.newExecutor
  -> CachingExecutor(可选)
  -> InterceptorChain.pluginAll(executor)

Configuration.newStatementHandler
  -> RoutingStatementHandler
  -> InterceptorChain.pluginAll(statementHandler)
```

---

## 5. 全局断点清单

按一次查询顺序建议打这些断点：

1. `SqlSessionFactoryBuilder.build`
2. `XMLConfigBuilder.parseConfiguration`
3. `XMLMapperBuilder.configurationElement`
4. `DefaultSqlSessionFactory.openSessionFromDataSource`
5. `Configuration.newExecutor`
6. `MapperProxy.invoke`
7. `MapperMethod.execute`
8. `DefaultSqlSession.selectList`
9. `CachingExecutor.query`
10. `BaseExecutor.query`
11. `DynamicSqlSource.getBoundSql`
12. `SimpleExecutor.doQuery`
13. `RoutingStatementHandler.<init>`
14. `PreparedStatementHandler.parameterize`
15. `DefaultParameterHandler.setParameters`
16. `PreparedStatementHandler.query`
17. `DefaultResultSetHandler.handleResultSets`

能讲清楚这 17 个断点处的输入输出，核心链路就基本掌握了。

---

## 6. 掌握度自测题

1. `Configuration` 在什么时候创建？谁持有它？
2. `mapper.xml` 的一个 `<select>` 最终变成哪个对象？
3. `MapperProxy.invoke()` 如何决定调用 `selectOne` 还是 `selectList`？
4. `BoundSql` 里的 SQL 和原始 XML SQL 有什么区别？
5. `#{id}` 和 `${id}` 的处理路径有什么本质区别？
6. 一级缓存和二级缓存的生命周期分别是什么？
7. `CacheKey` 通常由哪些元素构成？
8. `SimpleExecutor`、`ReuseExecutor`、`BatchExecutor` 的核心差异是什么？
9. `TypeHandler` 在参数阶段和结果阶段分别怎么用？
10. 插件为什么能拦截四大对象？包装发生在哪里？
11. 事务提交和二级缓存写入是什么关系？
12. 延迟加载代理是怎么创建的？什么时候触发加载？

---

## 7. 常见误区

1. **不要一开始通读 `Configuration`**  
  它没有单一主线，应围绕“谁写入字段、谁读取字段”来读。

2. **不要按包名平均用力**  
  `logging`、`io`、`util` 先跳过，主链路遇到再看。

3. **不要一次看完所有 `TypeHandler`**  
  先看接口、`TypeHandlerRegistry`、`UnknownTypeHandler`，具体处理器按需查。

4. **不要只看主流程，忽略 `submitted` 测试**  
  很多边界行为和历史 bug 修复都藏在那里。

5. **不要只看类，不看测试资源文件**  
  `src/test/resources/org/apache/ibatis/...` 下的 XML 和 SQL 往往决定测试行为。

---

## 8. 最终产出

学完后应能产出以下材料：

1. 一张 MyBatis 启动流程图
2. 一张 `selectOne` 调用链图
3. 一张一级/二级缓存对比表
4. 一份 `MappedStatement → BoundSql → PreparedStatement → ResultMap` 对象生命周期表
5. 5 个 `submitted` 测试的复盘记录

如果这些材料都能独立写出来，并且不看源码也能讲清楚关键节点，就算真正掌握了这个项目。
