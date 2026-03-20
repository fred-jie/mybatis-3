# MyBatis 3 源码学习指南

## 一、学习路径

### 阶段一：入门 - 理解核心概念（1-2周）

**推荐学习顺序：**

1. **Session 层** - 从用户API开始
   - `SqlSession.java` - 核心接口，了解MyBatis提供的所有操作
   - `SqlSessionFactory.java` - 工厂接口
   - `Configuration.java` - 配置中心，理解所有配置项

2. **默认实现**
   - `DefaultSqlSessionFactory.java` - 工厂实现
   - `DefaultSqlSession.java` - SqlSession默认实现

### 阶段二：深入 - 执行流程（2-3周）

3. **Binding 层** - Mapper接口绑定
   - `MapperProxy.java` - 动态代理
   - `MapperMethod.java` - Mapper方法执行
   - `MapperRegistry.java` - Mapper注册中心

4. **Executor 层** - SQL执行器
   - `Executor.java` - 执行器接口
   - `BaseExecutor.java` - 基础执行器
   - `SimpleExecutor.java` - 简单执行器
   - `CachingExecutor.java` - 缓存执行器

5. **Statement 层** - JDBC Statement处理
   - `StatementHandler.java` - Statement处理器
   - `RoutingStatementHandler.java` - 路由Statement处理器
   - `PreparedStatementHandler.java` - PreparedStatement处理器

### 阶段三：精通 - 核心机制（3-4周）

6. **Mapping 层** - SQL与结果映射
   - `MappedStatement.java` - 映射语句
   - `ResultMap.java` - 结果映射
   - `BoundSql.java` - 绑定SQL

7. **Scripting 层** - 动态SQL
   - `XMLLanguageDriver.java` - XML语言驱动
   - `SqlNode.java` - SQL节点
   - `DynamicSqlSource.java` - 动态SQL源

8. **Builder 层** - 配置解析
   - `XMLConfigBuilder.java` - 配置文件解析
   - `XMLMapperBuilder.java` - Mapper文件解析

9. **反射与类型处理**
   - `MetaObject.java` - 元对象
   - `Reflector.java` - 反射器
   - `TypeHandler.java` - 类型处理器

---

## 二、核心架构概览

```
┌─────────────────────────────────────────────────────────────┐
│                      用户应用层                                │
│           (Mapper接口 / SqlSession API)                       │
└─────────────────────────────────────────────────────────────┘
                              ↓
┌─────────────────────────────────────────────────────────────┐
│                   Binding 层 (动态代理)                       │
│              MapperProxy / MapperMethod                       │
└─────────────────────────────────────────────────────────────┘
                              ↓
┌─────────────────────────────────────────────────────────────┐
│                   Session 层                                  │
│              DefaultSqlSession / Configuration                │
└─────────────────────────────────────────────────────────────┘
                              ↓
┌─────────────────────────────────────────────────────────────┐
│                   Executor 层 (执行器)                        │
│    SimpleExecutor / ReuseExecutor / BatchExecutor            │
│              (CachingExecutor 装饰器)                          │
└─────────────────────────────────────────────────────────────┘
                              ↓
┌─────────────────────────────────────────────────────────────┐
│              StatementHandler 层 (JDBC处理)                   │
│     PreparedStatementHandler / CallableStatementHandler      │
└─────────────────────────────────────────────────────────────┘
                              ↓
┌─────────────────────────────────────────────────────────────┐
│              ParameterHandler / ResultSetHandler             │
│                   (参数设置 / 结果映射)                        │
└─────────────────────────────────────────────────────────────┘
                              ↓
┌─────────────────────────────────────────────────────────────┐
│                      JDBC / 数据库                             │
└─────────────────────────────────────────────────────────────┘
```

---

## 三、关键类文件索引

### 3.1 Session 层（入口）

| 文件 | 作用 |
|------|------|
| [SqlSession.java](src/main/java/org/apache/ibatis/session/SqlSession.java) | 核心接口，定义所有数据库操作 |
| [SqlSessionFactory.java](src/main/java/org/apache/ibatis/session/SqlSessionFactory.java) | 创建SqlSession的工厂接口 |
| [Configuration.java](src/main/java/org/apache/ibatis/session/Configuration.java) | 全局配置对象，所有组件的中心 |
| [DefaultSqlSession.java](src/main/java/org/apache/ibatis/session/defaults/DefaultSqlSession.java) | SqlSession默认实现 |
| [DefaultSqlSessionFactory.java](src/main/java/org/apache/ibatis/session/defaults/DefaultSqlSessionFactory.java) | 工厂默认实现 |

### 3.2 Binding 层（Mapper代理）

| 文件 | 作用 |
|------|------|
| [MapperProxy.java](src/main/java/org/apache/ibatis/binding/MapperProxy.java) | Mapper接口动态代理 |
| [MapperMethod.java](src/main/java/org/apache/ibatis/binding/MapperMethod.java) | Mapper方法封装 |
| [MapperRegistry.java](src/main/java/org/apache/ibatis/binding/MapperRegistry.java) | Mapper注册管理 |
| [MapperProxyFactory.java](src/main/java/org/apache/ibatis/binding/MapperProxyFactory.java) | 代理工厂 |

### 3.3 Executor 层（执行器）

| 文件 | 作用 |
|------|------|
| [Executor.java](src/main/java/org/apache/ibatis/executor/Executor.java) | 执行器接口 |
| [BaseExecutor.java](src/main/java/org/apache/ibatis/executor/BaseExecutor.java) | 执行器基类 |
| [SimpleExecutor.java](src/main/java/org/apache/ibatis/executor/SimpleExecutor.java) | 简单执行器 |
| [ReuseExecutor.java](src/main/java/org/apache/ibatis/executor/ReuseExecutor.java) | 重用Statement执行器 |
| [BatchExecutor.java](src/main/java/org/apache/ibatis/executor/BatchExecutor.java) | 批处理执行器 |
| [CachingExecutor.java](src/main/java/org/apache/ibatis/executor/CachingExecutor.java) | 缓存装饰器 |

### 3.4 Statement 层

| 文件 | 作用 |
|------|------|
| [StatementHandler.java](src/main/java/org/apache/ibatis/executor/statement/StatementHandler.java) | Statement处理器接口 |
| [RoutingStatementHandler.java](src/main/java/org/apache/ibatis/executor/statement/RoutingStatementHandler.java) | 路由处理器 |
| [PreparedStatementHandler.java](src/main/java/org/apache/ibatis/executor/statement/PreparedStatementHandler.java) | PreparedStatement处理器 |
| [ParameterHandler.java](src/main/java/org/apache/ibatis/executor/parameter/ParameterHandler.java) | 参数处理器 |
| [ResultSetHandler.java](src/main/java/org/apache/ibatis/executor/resultset/ResultSetHandler.java) | 结果集处理器 |

### 3.5 Mapping 层

| 文件 | 作用 |
|------|------|
| [MappedStatement.java](src/main/java/org/apache/ibatis/mapping/MappedStatement.java) | 映射语句 |
| [ResultMap.java](src/main/java/org/apache/ibatis/mapping/ResultMap.java) | 结果映射 |
| [BoundSql.java](src/main/java/org/apache/ibatis/mapping/BoundSql.java) | 绑定SQL |
| [SqlSource.java](src/main/java/org/apache/ibatis/mapping/SqlSource.java) | SQL源接口 |

### 3.6 Scripting 层（动态SQL）

| 文件 | 作用 |
|------|------|
| [LanguageDriver.java](src/main/java/org/apache/ibatis/scripting/LanguageDriver.java) | 语言驱动接口 |
| [XMLLanguageDriver.java](src/main/java/org/apache/ibatis/scripting/xmltags/XMLLanguageDriver.java) | XML语言驱动 |
| [SqlNode.java](src/main/java/org/apache/ibatis/scripting/xmltags/SqlNode.java) | SQL节点接口 |
| [DynamicSqlSource.java](src/main/java/org/apache/ibatis/scripting/xmltags/DynamicSqlSource.java) | 动态SQL源 |

### 3.7 Builder 层（解析）

| 文件 | 作用 |
|------|------|
| [XMLConfigBuilder.java](src/main/java/org/apache/ibatis/builder/xml/XMLConfigBuilder.java) | 配置文件解析 |
| [XMLMapperBuilder.java](src/main/java/org/apache/ibatis/builder/xml/XMLMapperBuilder.java) | Mapper文件解析 |
| [XMLStatementBuilder.java](src/main/java/org/apache/ibatis/builder/xml/XMLStatementBuilder.java) | Statement解析 |
| [MapperAnnotationBuilder.java](src/main/java/org/apache/ibatis/builder/annotation/MapperAnnotationBuilder.java) | 注解解析 |

### 3.8 缓存层

| 文件 | 作用 |
|------|------|
| [Cache.java](src/main/java/org/apache/ibatis/cache/Cache.java) | 缓存接口 |
| [PerpetualCache.java](src/main/java/org/apache/ibatis/cache/impl/PerpetualCache.java) | 基础缓存实现 |
| [LruCache.java](src/main/java/org/apache/ibatis/cache/decorators/LruCache.java) | LRU缓存装饰器 |
| [LoggingCache.java](src/main/java/org/apache/ibatis/cache/decorators/LoggingCache.java) | 日志缓存装饰器 |

### 3.9 事务与数据源

| 文件 | 作用 |
|------|------|
| [Transaction.java](src/main/java/org/apache/ibatis/transaction/Transaction.java) | 事务接口 |
| [JdbcTransaction.java](src/main/java/org/apache/ibatis/transaction/jdbc/JdbcTransaction.java) | JDBC事务 |
| [DataSourceFactory.java](src/main/java/org/apache/ibatis/datasource/DataSourceFactory.java) | 数据源工厂 |
| [PooledDataSource.java](src/main/java/org/apache/ibatis/datasource/pooled/PooledDataSource.java) | 连接池数据源 |

### 3.10 反射工具

| 文件 | 作用 |
|------|------|
| [MetaObject.java](src/main/java/org/apache/ibatis/reflection/MetaObject.java) | 元对象 |
| [Reflector.java](src/main/java/org/apache/ibatis/reflection/Reflector.java) | 反射器 |
| [ObjectWrapper.java](src/main/java/org/apache/ibatis/reflection/ObjectWrapper.java) | 对象包装器 |
| [TypeHandler.java](src/main/java/org/apache/ibatis/type/TypeHandler.java) | 类型处理器 |

---

## 四、一次完整的查询流程

### 步骤1：获取 SqlSession

```java
String resource = "mybatis-config.xml";
InputStream inputStream = Resources.getResourceAsStream(resource);
SqlSessionFactory sqlSessionFactory = new SqlSessionFactoryBuilder().build(inputStream);
SqlSession session = sqlSessionFactory.openSession();
```

**源码追踪：**
1. `SqlSessionFactoryBuilder.build()` → 调用 `XMLConfigBuilder.parse()`
2. `XMLConfigBuilder` 解析配置文件，创建 `Configuration` 对象
3. `DefaultSqlSessionFactory.openSession()` → 创建 `Executor`
4. 返回 `DefaultSqlSession` 实例

### 步骤2：获取 Mapper 代理

```java
UserMapper mapper = session.getMapper(UserMapper.class);
```

**源码追踪：**
1. `DefaultSqlSession.getMapper()` → 调用 `Configuration.getMapper()`
2. `MapperRegistry.getMapper()` → 创建 `MapperProxyFactory`
3. `MapperProxyFactory.newInstance()` → 创建 `MapperProxy` 动态代理

### 步骤3：执行查询方法

```java
User user = mapper.selectUserById(1);
```

**源码追踪：**
1. `MapperProxy.invoke()` → 调用 `MapperMethod.execute()`
2. `MapperMethod.execute()` → 根据SQL类型选择执行方式
3. `DefaultSqlSession.selectOne()` → 调用 `Executor.query()`
4. `Executor.query()` → 先查缓存，缓存未命中则查数据库
5. `SimpleExecutor.doQuery()` → 创建 `StatementHandler`
6. `StatementHandler.prepare()` → 创建 JDBC PreparedStatement
7. `StatementHandler.parameterize()` → 设置参数
8. `StatementHandler.query()` → 执行 SQL
9. `ResultSetHandler.handleResultSets()` → 映射结果集
10. 返回结果对象

### 步骤4：提交/关闭

```java
session.commit();
session.close();
```

---

## 五、学习建议

### 5.1 按功能模块学习

1. **先跑通一个示例** - 写一个简单的MyBatis应用，理解基本使用
2. **Debug 跟踪流程** - 在关键方法打断点，跟着执行路径走一遍
3. **画流程图** - 把理解的流程画出来，加深印象
4. **修改源码测试** - 加日志、修改逻辑，观察行为变化

### 5.2 关键设计模式

MyBatis 源码中使用了大量设计模式，学习时注意识别：

| 设计模式 | 应用位置 |
|---------|---------|
| **工厂模式** | SqlSessionFactory, ObjectFactory, TypeHandler |
| **建造者模式** | SqlSessionFactoryBuilder, XMLConfigBuilder, CacheBuilder |
| **代理模式** | MapperProxy, Plugin, 懒加载代理 |
| **装饰器模式** | CachingExecutor, 各种Cache装饰器 |
| **策略模式** | Executor (Simple/Reuse/Batch), LanguageDriver |
| **模板方法模式** | BaseExecutor |
| **责任链模式** | InterceptorChain |

### 5.3 调试技巧

1. **在 Configuration 构造方法打断点** - 查看配置初始化
2. **在 MapperProxy.invoke 打断点** - 查看Mapper方法调用
3. **在 Executor.query/update 打断点** - 查看SQL执行
4. **在 BaseExecutor.queryFromDatabase 打断点** - 查看数据库查询
5. **在 ResultSetHandler.handleResultSets 打断点** - 查看结果映射

---

## 六、已添加中文注释的核心类

### 6.1 Session 层
- [x] [SqlSession.java](src/main/java/org/apache/ibatis/session/SqlSession.java) - 核心接口，已添加详细中文注释
- [x] [SqlSessionFactory.java](src/main/java/org/apache/ibatis/session/SqlSessionFactory.java) - 工厂接口，已添加详细中文注释
- [x] [DefaultSqlSessionFactory.java](src/main/java/org/apache/ibatis/session/defaults/DefaultSqlSessionFactory.java) - 工厂实现，已添加详细中文注释
- [x] [DefaultSqlSession.java](src/main/java/org/apache/ibatis/session/defaults/DefaultSqlSession.java) - SqlSession默认实现，已添加详细中文注释
- [x] [Configuration.java](src/main/java/org/apache/ibatis/session/Configuration.java) - 全局配置对象，已添加详细中文注释

### 6.2 Binding 层
- [x] [MapperProxy.java](src/main/java/org/apache/ibatis/binding/MapperProxy.java) - Mapper接口动态代理，已添加详细中文注释
- [x] [MapperMethod.java](src/main/java/org/apache/ibatis/binding/MapperMethod.java) - Mapper方法封装，已添加详细中文注释

### 6.3 Executor 层
- [x] [Executor.java](src/main/java/org/apache/ibatis/executor/Executor.java) - 执行器接口，已添加详细中文注释
- [x] [BaseExecutor.java](src/main/java/org/apache/ibatis/executor/BaseExecutor.java) - 执行器基类，已添加详细中文注释
- [x] [SimpleExecutor.java](src/main/java/org/apache/ibatis/executor/SimpleExecutor.java) - 简单执行器，已添加详细中文注释
- [x] [CachingExecutor.java](src/main/java/org/apache/ibatis/executor/CachingExecutor.java) - 缓存装饰器，已添加详细中文注释

### 6.4 Mapping 层
- [x] [MappedStatement.java](src/main/java/org/apache/ibatis/mapping/MappedStatement.java) - 映射语句，已添加详细中文注释
- [x] [ResultMap.java](src/main/java/org/apache/ibatis/mapping/ResultMap.java) - 结果映射，已添加详细中文注释
- [x] [BoundSql.java](src/main/java/org/apache/ibatis/mapping/BoundSql.java) - 绑定SQL，已添加详细中文注释

### 6.5 Configuration 类详解

Configuration 是 MyBatis 的全局配置中心，核心功能包括：

**主要配置项：**
- `environment` - 环境配置（数据源+事务管理器）
- `cacheEnabled` - 是否启用二级缓存（默认true）
- `lazyLoadingEnabled` - 是否启用延迟加载（默认false）
- `mapUnderscoreToCamelCase` - 是否开启下划线转驼峰（默认false）
- `defaultExecutorType` - 默认执行器类型（SIMPLE/REUSE/BATCH）

**核心注册表：**
- `mappedStatements` - MappedStatement 集合（SQL映射语句）
- `resultMaps` - ResultMap 集合（结果映射）
- `caches` - Cache 集合（二级缓存）
- `typeAliasRegistry` - 类型别名注册表
- `typeHandlerRegistry` - 类型处理器注册表
- `mapperRegistry` - Mapper 接口注册表

**工厂方法：**
- `newExecutor()` - 创建执行器（带缓存装饰和插件包装）
- `newStatementHandler()` - 创建语句处理器（带插件包装）
- `newParameterHandler()` - 创建参数处理器（带插件包装）
- `newResultSetHandler()` - 创建结果集处理器（带插件包装）
- `newMetaObject()` - 创建元对象

---

## 七、推荐测试实例

通过阅读测试用例可以快速理解 MyBatis 的使用方式和内部原理。以下是推荐的测试类：

### 7.1 Session 层测试（入门必看）

| 测试类 | 学习重点 |
|--------|---------|
| [SqlSessionTest.java](src/test/java/org/apache/ibatis/session/SqlSessionTest.java) | SqlSession 的基本使用：CRUD、事务、缓存、Mapper 接口调用 |
| [SqlSessionManagerTest.java](src/test/java/org/apache/ibatis/session/SqlSessionManagerTest.java) | SqlSessionManager 的使用 |

### 7.2 Binding 层测试（理解 Mapper 代理）

| 测试类 | 学习重点 |
|--------|---------|
| [BindingTest.java](src/test/java/org/apache/ibatis/binding/BindingTest.java) | Mapper 接口动态代理、参数绑定、延迟加载、结果映射 |

### 7.3 Executor 层测试（理解 SQL 执行）

| 测试类 | 学习重点 |
|--------|---------|
| [BaseExecutorTest.java](src/test/java/org/apache/ibatis/executor/BaseExecutorTest.java) | 执行器的基本功能：查询、更新、缓存键生成、延迟加载 |
| [CachingSimpleExecutorTest.java](src/test/java/org/apache/ibatis/executor/CachingSimpleExecutorTest.java) | 二级缓存的使用 |
| [BatchExecutorTest.java](src/test/java/org/apache/ibatis/executor/BatchExecutorTest.java) | 批处理执行器 |

### 7.4 配置解析测试

| 测试类 | 学习重点 |
|--------|---------|
| [XmlConfigBuilderTest.java](src/test/java/org/apache/ibatis/builder/XmlConfigBuilderTest.java) | 配置文件解析过程、各种配置项的使用 |

### 7.5 缓存测试

| 测试类 | 学习重点 |
|--------|---------|
| [PerpetualCacheTest.java](src/test/java/org/apache/ibatis/cache/PerpetualCacheTest.java) | 基础缓存实现 |
| [CacheKeyTest.java](src/test/java/org/apache/ibatis/cache/CacheKeyTest.java) | 缓存键的生成 |

### 7.6 调试测试的技巧

1. **在 setup 方法打断点** - 查看测试数据的初始化
2. **在 shouldXxx 测试方法打断点** - 单步跟踪具体功能
3. **查看对应的 XML 配置** - 测试通常在 `src/test/resources` 下有对应的 XML
4. **对比不同执行器的测试** - 理解 SIMPLE/REUSE/BATCH 的区别

---

## 八、扩展阅读

- MyBatis 官方文档: https://mybatis.org/mybatis-3/
- MyBatis GitHub: https://github.com/mybatis/mybatis-3
- 《MyBatis技术内幕》
- 《深入浅出MyBatis技术原理与实战》

