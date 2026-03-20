/*
 *    Copyright 2009-2024 the original author or authors.
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 */
package org.apache.ibatis.session;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;

import org.apache.ibatis.binding.MapperRegistry;
import org.apache.ibatis.builder.CacheRefResolver;
import org.apache.ibatis.builder.IncompleteElementException;
import org.apache.ibatis.builder.ResultMapResolver;
import org.apache.ibatis.builder.annotation.MethodResolver;
import org.apache.ibatis.builder.xml.XMLStatementBuilder;
import org.apache.ibatis.cache.Cache;
import org.apache.ibatis.cache.decorators.FifoCache;
import org.apache.ibatis.cache.decorators.LruCache;
import org.apache.ibatis.cache.decorators.SoftCache;
import org.apache.ibatis.cache.decorators.WeakCache;
import org.apache.ibatis.cache.impl.PerpetualCache;
import org.apache.ibatis.datasource.jndi.JndiDataSourceFactory;
import org.apache.ibatis.datasource.pooled.PooledDataSourceFactory;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSourceFactory;
import org.apache.ibatis.executor.BatchExecutor;
import org.apache.ibatis.executor.CachingExecutor;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.ReuseExecutor;
import org.apache.ibatis.executor.SimpleExecutor;
import org.apache.ibatis.executor.keygen.KeyGenerator;
import org.apache.ibatis.executor.loader.ProxyFactory;
import org.apache.ibatis.executor.loader.cglib.CglibProxyFactory;
import org.apache.ibatis.executor.loader.javassist.JavassistProxyFactory;
import org.apache.ibatis.executor.parameter.ParameterHandler;
import org.apache.ibatis.executor.resultset.DefaultResultSetHandler;
import org.apache.ibatis.executor.resultset.ResultSetHandler;
import org.apache.ibatis.executor.statement.RoutingStatementHandler;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.io.VFS;
import org.apache.ibatis.logging.Log;
import org.apache.ibatis.logging.LogFactory;
import org.apache.ibatis.logging.commons.JakartaCommonsLoggingImpl;
import org.apache.ibatis.logging.jdk14.Jdk14LoggingImpl;
import org.apache.ibatis.logging.log4j.Log4jImpl;
import org.apache.ibatis.logging.log4j2.Log4j2Impl;
import org.apache.ibatis.logging.nologging.NoLoggingImpl;
import org.apache.ibatis.logging.slf4j.Slf4jImpl;
import org.apache.ibatis.logging.stdout.StdOutImpl;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMap;
import org.apache.ibatis.mapping.ResultMap;
import org.apache.ibatis.mapping.ResultSetType;
import org.apache.ibatis.mapping.VendorDatabaseIdProvider;
import org.apache.ibatis.parsing.XNode;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.InterceptorChain;
import org.apache.ibatis.reflection.DefaultReflectorFactory;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.ReflectorFactory;
import org.apache.ibatis.reflection.factory.DefaultObjectFactory;
import org.apache.ibatis.reflection.factory.ObjectFactory;
import org.apache.ibatis.reflection.wrapper.DefaultObjectWrapperFactory;
import org.apache.ibatis.reflection.wrapper.ObjectWrapperFactory;
import org.apache.ibatis.scripting.LanguageDriver;
import org.apache.ibatis.scripting.LanguageDriverRegistry;
import org.apache.ibatis.scripting.defaults.RawLanguageDriver;
import org.apache.ibatis.scripting.xmltags.XMLLanguageDriver;
import org.apache.ibatis.transaction.Transaction;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.apache.ibatis.transaction.managed.ManagedTransactionFactory;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.TypeAliasRegistry;
import org.apache.ibatis.type.TypeHandler;
import org.apache.ibatis.type.TypeHandlerRegistry;

/**
 * MyBatis 全局配置对象，是 MyBatis 的核心类之一。
 *
 * Configuration 是 MyBatis 的中央配置存储库，包含了所有的配置信息、
 * 映射语句、缓存、类型别名、类型处理器等。它是 MyBatis 启动时创建的，
 * 一旦创建完成，通常在整个应用生命周期中保持不变。
 *
 * 主要功能：
 * 1. 存储全局配置设置（如是否启用缓存、是否启用延迟加载等）
 * 2. 管理 MappedStatement（SQL 映射语句）
 * 3. 管理 ResultMap（结果映射）
 * 4. 管理 Cache（二级缓存）
 * 5. 管理 TypeAlias（类型别名）
 * 6. 管理 TypeHandler（类型处理器）
 * 7. 管理 Interceptor（插件拦截器）
 * 8. 管理 Mapper（Mapper 接口注册表）
 * 9. 提供创建 Executor、StatementHandler、ParameterHandler、ResultSetHandler 的工厂方法
 *
 * @author Clinton Begin
 */
public class Configuration {

  /** 环境配置，包含数据源和事务管理器 */
  protected Environment environment;

  /** 是否允许在嵌套语句中使用 RowBounds，默认 false */
  protected boolean safeRowBoundsEnabled;
  /** 是否允许在嵌套语句中使用 ResultHandler，默认 true */
  protected boolean safeResultHandlerEnabled = true;
  /** 是否开启驼峰命名自动映射（下划线转驼峰），默认 false */
  protected boolean mapUnderscoreToCamelCase;
  /** 是否开启积极延迟加载（true：访问任意属性都会加载所有延迟加载属性；false：按需加载），默认 false */
  protected boolean aggressiveLazyLoading;
  /** 是否允许单一语句返回多结果集，默认 true */
  protected boolean multipleResultSetsEnabled = true;
  /** 是否允许 JDBC 自动生成主键，默认 false */
  protected boolean useGeneratedKeys;
  /** 是否使用列标签代替列名，默认 true */
  protected boolean useColumnLabel = true;
  /** 是否开启二级缓存，默认 true */
  protected boolean cacheEnabled = true;
  /** 是否当结果集中列为 null 时调用 setter 方法，默认 false */
  protected boolean callSettersOnNulls;
  /** 是否使用方法签名中的实际参数名，默认 true */
  protected boolean useActualParamName = true;
  /** 是否返回空行对应的对象实例，默认 false */
  protected boolean returnInstanceForEmptyRow;
  /** 是否压缩 SQL 中的空白字符，默认 false */
  protected boolean shrinkWhitespacesInSql;
  /** foreach 标签是否允许 null 集合，默认 false */
  protected boolean nullableOnForEach;
  /** 是否启用基于参数名的构造函数自动映射，默认 false */
  protected boolean argNameBasedConstructorAutoMapping;

  /** 日志前缀 */
  protected String logPrefix;
  /** 日志实现类 */
  protected Class<? extends Log> logImpl;
  /** VFS（虚拟文件系统）实现类 */
  protected Class<? extends VFS> vfsImpl;
  /** 默认的 SQL Provider 类型 */
  protected Class<?> defaultSqlProviderType;
  /** 本地缓存作用域（SESSION 或 STATEMENT），默认 SESSION */
  protected LocalCacheScope localCacheScope = LocalCacheScope.SESSION;
  /** 当没有为参数提供特定的 JDBC 类型时，为空值指定 JDBC 类型，默认 OTHER */
  protected JdbcType jdbcTypeForNull = JdbcType.OTHER;
  /** 触发延迟加载的方法集合，默认 equals、clone、hashCode、toString */
  protected Set<String> lazyLoadTriggerMethods = new HashSet<>(
      Arrays.asList("equals", "clone", "hashCode", "toString"));
  /** 默认的 Statement 超时时间（秒） */
  protected Integer defaultStatementTimeout;
  /** 默认的 fetchSize，用于控制批量从数据库获取的行数 */
  protected Integer defaultFetchSize;
  /** 默认的 ResultSet 类型 */
  protected ResultSetType defaultResultSetType;
  /** 默认的执行器类型（SIMPLE、REUSE、BATCH），默认 SIMPLE */
  protected ExecutorType defaultExecutorType = ExecutorType.SIMPLE;
  /** 自动映射行为（NONE、PARTIAL、FULL），默认 PARTIAL */
  protected AutoMappingBehavior autoMappingBehavior = AutoMappingBehavior.PARTIAL;
  /** 自动映射时遇到未知列的行为（NONE、WARNING、FAILING），默认 NONE */
  protected AutoMappingUnknownColumnBehavior autoMappingUnknownColumnBehavior = AutoMappingUnknownColumnBehavior.NONE;

  /** 变量属性，用于 <properties> 标签配置 */
  protected Properties variables = new Properties();
  /** 反射工厂，用于创建和缓存反射信息 */
  protected ReflectorFactory reflectorFactory = new DefaultReflectorFactory();
  /** 对象工厂，用于创建对象实例 */
  protected ObjectFactory objectFactory = new DefaultObjectFactory();
  /** 对象包装器工厂，用于创建对象的包装器 */
  protected ObjectWrapperFactory objectWrapperFactory = new DefaultObjectWrapperFactory();

  /** 是否启用延迟加载，默认 false */
  protected boolean lazyLoadingEnabled;
  /** 代理工厂，用于创建延迟加载的代理对象 */
  protected ProxyFactory proxyFactory = new JavassistProxyFactory(); // #224 使用内部 Javassist 而不是 OGNL

  /** 数据库厂商标识 */
  protected String databaseId;
  /**
   * 配置工厂类。用于在加载反序列化的未读属性时创建 Configuration。
   *
   * @see <a href='https://github.com/mybatis/old-google-code-issues/issues/300'>Issue 300 (google code)</a>
   */
  protected Class<?> configurationFactory;

  /** Mapper 注册表，管理 Mapper 接口 */
  protected final MapperRegistry mapperRegistry = new MapperRegistry(this);
  /** 拦截器链，管理插件拦截器 */
  protected final InterceptorChain interceptorChain = new InterceptorChain();
  /** 类型处理器注册表，管理 Java 类型与 JDBC 类型的转换 */
  protected final TypeHandlerRegistry typeHandlerRegistry = new TypeHandlerRegistry(this);
  /** 类型别名注册表，管理 Java 类型的别名 */
  protected final TypeAliasRegistry typeAliasRegistry = new TypeAliasRegistry();
  /** 语言驱动注册表，管理 SQL 语言驱动 */
  protected final LanguageDriverRegistry languageRegistry = new LanguageDriverRegistry();

  /** MappedStatement 集合，存储所有 SQL 映射语句 */
  protected final Map<String, MappedStatement> mappedStatements = new StrictMap<MappedStatement>(
      "Mapped Statements collection")
          .conflictMessageProducer((savedValue, targetValue) -> ". please check " + savedValue.getResource() + " and "
              + targetValue.getResource());
  /** Cache 集合，存储所有二级缓存 */
  protected final Map<String, Cache> caches = new StrictMap<>("Caches collection");
  /** ResultMap 集合，存储所有结果映射 */
  protected final Map<String, ResultMap> resultMaps = new StrictMap<>("Result Maps collection");
  /** ParameterMap 集合（已废弃），存储参数映射 */
  protected final Map<String, ParameterMap> parameterMaps = new StrictMap<>("Parameter Maps collection");
  /** KeyGenerator 集合，存储主键生成器 */
  protected final Map<String, KeyGenerator> keyGenerators = new StrictMap<>("Key Generators collection");

  /** 已加载的资源集合，防止重复加载 */
  protected final Set<String> loadedResources = new HashSet<>();
  /** SQL 片段集合，存储 <sql> 标签定义的片段 */
  protected final Map<String, XNode> sqlFragments = new StrictMap<>("XML fragments parsed from previous mappers");
  /** 未完成的语句集合（XMLStatementBuilder） */
  protected final Collection<XMLStatementBuilder> incompleteStatements = new LinkedList<>();
  /** 未完成的缓存引用集合（CacheRefResolver） */
  protected final Collection<CacheRefResolver> incompleteCacheRefs = new LinkedList<>();
  /** 未完成的 ResultMap 集合（ResultMapResolver） */
  protected final Collection<ResultMapResolver> incompleteResultMaps = new LinkedList<>();
  /** 未完成的方法集合（MethodResolver） */
  protected final Collection<MethodResolver> incompleteMethods = new LinkedList<>();

  /** 未完成 ResultMap 的锁 */
  private final ReentrantLock incompleteResultMapsLock = new ReentrantLock();
  /** 未完成缓存引用的锁 */
  private final ReentrantLock incompleteCacheRefsLock = new ReentrantLock();
  /** 未完成语句的锁 */
  private final ReentrantLock incompleteStatementsLock = new ReentrantLock();
  /** 未完成方法的锁 */
  private final ReentrantLock incompleteMethodsLock = new ReentrantLock();

  /*
   * 缓存引用关系映射。键是引用其他命名空间缓存的命名空间，
   * 值是实际绑定缓存的命名空间。
   */
  protected final Map<String, String> cacheRefMap = new HashMap<>();

  /**
   * 构造函数，指定环境配置。
   *
   * @param environment 环境配置
   */
  public Configuration(Environment environment) {
    this();
    this.environment = environment;
  }

  /**
   * 默认构造函数，初始化内置的类型别名和语言驱动。
   */
  public Configuration() {
    // 注册事务管理器的类型别名
    typeAliasRegistry.registerAlias("JDBC", JdbcTransactionFactory.class);
    typeAliasRegistry.registerAlias("MANAGED", ManagedTransactionFactory.class);

    // 注册数据源工厂的类型别名
    typeAliasRegistry.registerAlias("JNDI", JndiDataSourceFactory.class);
    typeAliasRegistry.registerAlias("POOLED", PooledDataSourceFactory.class);
    typeAliasRegistry.registerAlias("UNPOOLED", UnpooledDataSourceFactory.class);

    // 注册缓存的类型别名
    typeAliasRegistry.registerAlias("PERPETUAL", PerpetualCache.class);
    typeAliasRegistry.registerAlias("FIFO", FifoCache.class);
    typeAliasRegistry.registerAlias("LRU", LruCache.class);
    typeAliasRegistry.registerAlias("SOFT", SoftCache.class);
    typeAliasRegistry.registerAlias("WEAK", WeakCache.class);

    // 注册数据库厂商标识提供者的类型别名
    typeAliasRegistry.registerAlias("DB_VENDOR", VendorDatabaseIdProvider.class);

    // 注册语言驱动的类型别名
    typeAliasRegistry.registerAlias("XML", XMLLanguageDriver.class);
    typeAliasRegistry.registerAlias("RAW", RawLanguageDriver.class);

    // 注册日志实现的类型别名
    typeAliasRegistry.registerAlias("SLF4J", Slf4jImpl.class);
    typeAliasRegistry.registerAlias("COMMONS_LOGGING", JakartaCommonsLoggingImpl.class);
    typeAliasRegistry.registerAlias("LOG4J", Log4jImpl.class);
    typeAliasRegistry.registerAlias("LOG4J2", Log4j2Impl.class);
    typeAliasRegistry.registerAlias("JDK_LOGGING", Jdk14LoggingImpl.class);
    typeAliasRegistry.registerAlias("STDOUT_LOGGING", StdOutImpl.class);
    typeAliasRegistry.registerAlias("NO_LOGGING", NoLoggingImpl.class);

    // 注册代理工厂的类型别名
    typeAliasRegistry.registerAlias("CGLIB", CglibProxyFactory.class);
    typeAliasRegistry.registerAlias("JAVASSIST", JavassistProxyFactory.class);

    // 设置默认的语言驱动为 XML
    languageRegistry.setDefaultDriverClass(XMLLanguageDriver.class);
    languageRegistry.register(RawLanguageDriver.class);
  }

  /**
   * 获取日志前缀。
   *
   * @return 日志前缀
   */
  public String getLogPrefix() {
    return logPrefix;
  }

  /**
   * 设置日志前缀。
   *
   * @param logPrefix 日志前缀
   */
  public void setLogPrefix(String logPrefix) {
    this.logPrefix = logPrefix;
  }

  /**
   * 获取日志实现类。
   *
   * @return 日志实现类
   */
  public Class<? extends Log> getLogImpl() {
    return logImpl;
  }

  /**
   * 设置日志实现类。
   *
   * @param logImpl 日志实现类
   */
  public void setLogImpl(Class<? extends Log> logImpl) {
    if (logImpl != null) {
      this.logImpl = logImpl;
      LogFactory.useCustomLogging(this.logImpl);
    }
  }

  /**
   * 获取 VFS 实现类。
   *
   * @return VFS 实现类
   */
  public Class<? extends VFS> getVfsImpl() {
    return this.vfsImpl;
  }

  /**
   * 设置 VFS 实现类。
   *
   * @param vfsImpl VFS 实现类
   */
  public void setVfsImpl(Class<? extends VFS> vfsImpl) {
    if (vfsImpl != null) {
      this.vfsImpl = vfsImpl;
      VFS.addImplClass(this.vfsImpl);
    }
  }

  /**
   * 获取默认的 SQL Provider 类型。
   * 当在 SQL Provider 注解（如 {@link org.apache.ibatis.annotations.SelectProvider}）中省略类型时使用。
   *
   * @return 默认的 SQL Provider 类型
   *
   * @since 3.5.6
   */
  public Class<?> getDefaultSqlProviderType() {
    return defaultSqlProviderType;
  }

  /**
   * 设置默认的 SQL Provider 类型。
   * 当在 SQL Provider 注解（如 {@link org.apache.ibatis.annotations.SelectProvider}）中省略类型时使用。
   *
   * @param defaultSqlProviderType 默认的 SQL Provider 类型
   *
   * @since 3.5.6
   */
  public void setDefaultSqlProviderType(Class<?> defaultSqlProviderType) {
    this.defaultSqlProviderType = defaultSqlProviderType;
  }

  /**
   * 是否当结果集中列为 null 时调用 setter 方法。
   *
   * @return 是否调用 setter
   */
  public boolean isCallSettersOnNulls() {
    return callSettersOnNulls;
  }

  /**
   * 设置是否当结果集中列为 null 时调用 setter 方法。
   *
   * @param callSettersOnNulls 是否调用 setter
   */
  public void setCallSettersOnNulls(boolean callSettersOnNulls) {
    this.callSettersOnNulls = callSettersOnNulls;
  }

  /**
   * 是否使用方法签名中的实际参数名。
   *
   * @return 是否使用实际参数名
   */
  public boolean isUseActualParamName() {
    return useActualParamName;
  }

  /**
   * 设置是否使用方法签名中的实际参数名。
   *
   * @param useActualParamName 是否使用实际参数名
   */
  public void setUseActualParamName(boolean useActualParamName) {
    this.useActualParamName = useActualParamName;
  }

  /**
   * 是否返回空行对应的对象实例。
   *
   * @return 是否返回空行实例
   */
  public boolean isReturnInstanceForEmptyRow() {
    return returnInstanceForEmptyRow;
  }

  /**
   * 设置是否返回空行对应的对象实例。
   *
   * @param returnEmptyInstance 是否返回空行实例
   */
  public void setReturnInstanceForEmptyRow(boolean returnEmptyInstance) {
    this.returnInstanceForEmptyRow = returnEmptyInstance;
  }

  /**
   * 是否压缩 SQL 中的空白字符。
   *
   * @return 是否压缩空白字符
   */
  public boolean isShrinkWhitespacesInSql() {
    return shrinkWhitespacesInSql;
  }

  /**
   * 设置是否压缩 SQL 中的空白字符。
   *
   * @param shrinkWhitespacesInSql 是否压缩空白字符
   */
  public void setShrinkWhitespacesInSql(boolean shrinkWhitespacesInSql) {
    this.shrinkWhitespacesInSql = shrinkWhitespacesInSql;
  }

  /**
   * 设置 foreach 标签是否允许 null 集合。
   *
   * @param nullableOnForEach 是否允许 null
   *
   * @since 3.5.9
   */
  public void setNullableOnForEach(boolean nullableOnForEach) {
    this.nullableOnForEach = nullableOnForEach;
  }

  /**
   * 获取 foreach 标签是否允许 null 集合。
   * <p>
   * 默认为 {@code false}。
   *
   * @return 是否允许 null
   *
   * @since 3.5.9
   */
  public boolean isNullableOnForEach() {
    return nullableOnForEach;
  }

  /**
   * 是否启用基于参数名的构造函数自动映射。
   *
   * @return 是否启用
   */
  public boolean isArgNameBasedConstructorAutoMapping() {
    return argNameBasedConstructorAutoMapping;
  }

  /**
   * 设置是否启用基于参数名的构造函数自动映射。
   *
   * @param argNameBasedConstructorAutoMapping 是否启用
   */
  public void setArgNameBasedConstructorAutoMapping(boolean argNameBasedConstructorAutoMapping) {
    this.argNameBasedConstructorAutoMapping = argNameBasedConstructorAutoMapping;
  }

  /**
   * 获取数据库厂商标识。
   *
   * @return 数据库厂商标识
   */
  public String getDatabaseId() {
    return databaseId;
  }

  /**
   * 设置数据库厂商标识。
   *
   * @param databaseId 数据库厂商标识
   */
  public void setDatabaseId(String databaseId) {
    this.databaseId = databaseId;
  }

  /**
   * 获取配置工厂类。
   *
   * @return 配置工厂类
   */
  public Class<?> getConfigurationFactory() {
    return configurationFactory;
  }

  /**
   * 设置配置工厂类。
   *
   * @param configurationFactory 配置工厂类
   */
  public void setConfigurationFactory(Class<?> configurationFactory) {
    this.configurationFactory = configurationFactory;
  }

  /**
   * 是否允许在嵌套语句中使用 ResultHandler。
   *
   * @return 是否允许
   */
  public boolean isSafeResultHandlerEnabled() {
    return safeResultHandlerEnabled;
  }

  /**
   * 设置是否允许在嵌套语句中使用 ResultHandler。
   *
   * @param safeResultHandlerEnabled 是否允许
   */
  public void setSafeResultHandlerEnabled(boolean safeResultHandlerEnabled) {
    this.safeResultHandlerEnabled = safeResultHandlerEnabled;
  }

  /**
   * 是否允许在嵌套语句中使用 RowBounds。
   *
   * @return 是否允许
   */
  public boolean isSafeRowBoundsEnabled() {
    return safeRowBoundsEnabled;
  }

  /**
   * 设置是否允许在嵌套语句中使用 RowBounds。
   *
   * @param safeRowBoundsEnabled 是否允许
   */
  public void setSafeRowBoundsEnabled(boolean safeRowBoundsEnabled) {
    this.safeRowBoundsEnabled = safeRowBoundsEnabled;
  }

  /**
   * 是否开启驼峰命名自动映射（下划线转驼峰）。
   *
   * @return 是否开启
   */
  public boolean isMapUnderscoreToCamelCase() {
    return mapUnderscoreToCamelCase;
  }

  /**
   * 设置是否开启驼峰命名自动映射（下划线转驼峰）。
   *
   * @param mapUnderscoreToCamelCase 是否开启
   */
  public void setMapUnderscoreToCamelCase(boolean mapUnderscoreToCamelCase) {
    this.mapUnderscoreToCamelCase = mapUnderscoreToCamelCase;
  }

  /**
   * 添加已加载的资源。
   *
   * @param resource 资源路径
   */
  public void addLoadedResource(String resource) {
    loadedResources.add(resource);
  }

  /**
   * 判断资源是否已加载。
   *
   * @param resource 资源路径
   * @return 是否已加载
   */
  public boolean isResourceLoaded(String resource) {
    return loadedResources.contains(resource);
  }

  /**
   * 获取环境配置。
   *
   * @return 环境配置
   */
  public Environment getEnvironment() {
    return environment;
  }

  /**
   * 设置环境配置。
   *
   * @param environment 环境配置
   */
  public void setEnvironment(Environment environment) {
    this.environment = environment;
  }

  /**
   * 获取自动映射行为。
   *
   * @return 自动映射行为
   */
  public AutoMappingBehavior getAutoMappingBehavior() {
    return autoMappingBehavior;
  }

  /**
   * 设置自动映射行为。
   *
   * @param autoMappingBehavior 自动映射行为
   */
  public void setAutoMappingBehavior(AutoMappingBehavior autoMappingBehavior) {
    this.autoMappingBehavior = autoMappingBehavior;
  }

  /**
   * 获取自动映射时遇到未知列的行为。
   *
   * @return 未知列行为
   *
   * @since 3.4.0
   */
  public AutoMappingUnknownColumnBehavior getAutoMappingUnknownColumnBehavior() {
    return autoMappingUnknownColumnBehavior;
  }

  /**
   * 设置自动映射时遇到未知列的行为。
   *
   * @param autoMappingUnknownColumnBehavior 未知列行为
   *
   * @since 3.4.0
   */
  public void setAutoMappingUnknownColumnBehavior(AutoMappingUnknownColumnBehavior autoMappingUnknownColumnBehavior) {
    this.autoMappingUnknownColumnBehavior = autoMappingUnknownColumnBehavior;
  }

  /**
   * 是否启用延迟加载。
   *
   * @return 是否启用
   */
  public boolean isLazyLoadingEnabled() {
    return lazyLoadingEnabled;
  }

  /**
   * 设置是否启用延迟加载。
   *
   * @param lazyLoadingEnabled 是否启用
   */
  public void setLazyLoadingEnabled(boolean lazyLoadingEnabled) {
    this.lazyLoadingEnabled = lazyLoadingEnabled;
  }

  /**
   * 获取代理工厂。
   *
   * @return 代理工厂
   */
  public ProxyFactory getProxyFactory() {
    return proxyFactory;
  }

  /**
   * 设置代理工厂。
   *
   * @param proxyFactory 代理工厂
   */
  public void setProxyFactory(ProxyFactory proxyFactory) {
    if (proxyFactory == null) {
      proxyFactory = new JavassistProxyFactory();
    }
    this.proxyFactory = proxyFactory;
  }

  /**
   * 是否开启积极延迟加载。
   *
   * @return 是否开启
   */
  public boolean isAggressiveLazyLoading() {
    return aggressiveLazyLoading;
  }

  /**
   * 设置是否开启积极延迟加载。
   *
   * @param aggressiveLazyLoading 是否开启
   */
  public void setAggressiveLazyLoading(boolean aggressiveLazyLoading) {
    this.aggressiveLazyLoading = aggressiveLazyLoading;
  }

  /**
   * 是否允许单一语句返回多结果集。
   *
   * @return 是否允许
   */
  public boolean isMultipleResultSetsEnabled() {
    return multipleResultSetsEnabled;
  }

  /**
   * 设置是否允许单一语句返回多结果集。
   *
   * @param multipleResultSetsEnabled 是否允许
   */
  public void setMultipleResultSetsEnabled(boolean multipleResultSetsEnabled) {
    this.multipleResultSetsEnabled = multipleResultSetsEnabled;
  }

  /**
   * 获取触发延迟加载的方法集合。
   *
   * @return 方法名集合
   */
  public Set<String> getLazyLoadTriggerMethods() {
    return lazyLoadTriggerMethods;
  }

  /**
   * 设置触发延迟加载的方法集合。
   *
   * @param lazyLoadTriggerMethods 方法名集合
   */
  public void setLazyLoadTriggerMethods(Set<String> lazyLoadTriggerMethods) {
    this.lazyLoadTriggerMethods = lazyLoadTriggerMethods;
  }

  /**
   * 是否允许 JDBC 自动生成主键。
   *
   * @return 是否允许
   */
  public boolean isUseGeneratedKeys() {
    return useGeneratedKeys;
  }

  /**
   * 设置是否允许 JDBC 自动生成主键。
   *
   * @param useGeneratedKeys 是否允许
   */
  public void setUseGeneratedKeys(boolean useGeneratedKeys) {
    this.useGeneratedKeys = useGeneratedKeys;
  }

  /**
   * 获取默认的执行器类型。
   *
   * @return 执行器类型
   */
  public ExecutorType getDefaultExecutorType() {
    return defaultExecutorType;
  }

  /**
   * 设置默认的执行器类型。
   *
   * @param defaultExecutorType 执行器类型
   */
  public void setDefaultExecutorType(ExecutorType defaultExecutorType) {
    this.defaultExecutorType = defaultExecutorType;
  }

  /**
   * 是否开启二级缓存。
   *
   * @return 是否开启
   */
  public boolean isCacheEnabled() {
    return cacheEnabled;
  }

  /**
   * 设置是否开启二级缓存。
   *
   * @param cacheEnabled 是否开启
   */
  public void setCacheEnabled(boolean cacheEnabled) {
    this.cacheEnabled = cacheEnabled;
  }

  /**
   * 获取默认的 Statement 超时时间。
   *
   * @return 超时时间（秒）
   */
  public Integer getDefaultStatementTimeout() {
    return defaultStatementTimeout;
  }

  /**
   * 设置默认的 Statement 超时时间。
   *
   * @param defaultStatementTimeout 超时时间（秒）
   */
  public void setDefaultStatementTimeout(Integer defaultStatementTimeout) {
    this.defaultStatementTimeout = defaultStatementTimeout;
  }

  /**
   * 获取默认的 fetchSize。
   *
   * @return 默认 fetchSize
   *
   * @since 3.3.0
   */
  public Integer getDefaultFetchSize() {
    return defaultFetchSize;
  }

  /**
   * 设置默认的 fetchSize。
   *
   * @param defaultFetchSize 默认 fetchSize
   *
   * @since 3.3.0
   */
  public void setDefaultFetchSize(Integer defaultFetchSize) {
    this.defaultFetchSize = defaultFetchSize;
  }

  /**
   * 获取默认的 ResultSet 类型。
   *
   * @return 默认 ResultSet 类型
   *
   * @since 3.5.2
   */
  public ResultSetType getDefaultResultSetType() {
    return defaultResultSetType;
  }

  /**
   * 设置默认的 ResultSet 类型。
   *
   * @param defaultResultSetType 默认 ResultSet 类型
   *
   * @since 3.5.2
   */
  public void setDefaultResultSetType(ResultSetType defaultResultSetType) {
    this.defaultResultSetType = defaultResultSetType;
  }

  /**
   * 是否使用列标签代替列名。
   *
   * @return 是否使用列标签
   */
  public boolean isUseColumnLabel() {
    return useColumnLabel;
  }

  /**
   * 设置是否使用列标签代替列名。
   *
   * @param useColumnLabel 是否使用列标签
   */
  public void setUseColumnLabel(boolean useColumnLabel) {
    this.useColumnLabel = useColumnLabel;
  }

  /**
   * 获取本地缓存作用域。
   *
   * @return 本地缓存作用域
   */
  public LocalCacheScope getLocalCacheScope() {
    return localCacheScope;
  }

  /**
   * 设置本地缓存作用域。
   *
   * @param localCacheScope 本地缓存作用域
   */
  public void setLocalCacheScope(LocalCacheScope localCacheScope) {
    this.localCacheScope = localCacheScope;
  }

  /**
   * 获取为空值指定的 JDBC 类型。
   *
   * @return JDBC 类型
   */
  public JdbcType getJdbcTypeForNull() {
    return jdbcTypeForNull;
  }

  /**
   * 设置为空值指定的 JDBC 类型。
   *
   * @param jdbcTypeForNull JDBC 类型
   */
  public void setJdbcTypeForNull(JdbcType jdbcTypeForNull) {
    this.jdbcTypeForNull = jdbcTypeForNull;
  }

  /**
   * 获取变量属性。
   *
   * @return 变量属性
   */
  public Properties getVariables() {
    return variables;
  }

  /**
   * 设置变量属性。
   *
   * @param variables 变量属性
   */
  public void setVariables(Properties variables) {
    this.variables = variables;
  }

  /**
   * 获取类型处理器注册表。
   *
   * @return 类型处理器注册表
   */
  public TypeHandlerRegistry getTypeHandlerRegistry() {
    return typeHandlerRegistry;
  }

  /**
   * 设置枚举类型的默认 {@link TypeHandler}。默认的 {@link TypeHandler} 是
   * {@link org.apache.ibatis.type.EnumTypeHandler}。
   *
   * @param typeHandler 枚举类型处理器
   *
   * @since 3.4.5
   */
  public void setDefaultEnumTypeHandler(Class<? extends TypeHandler> typeHandler) {
    if (typeHandler != null) {
      getTypeHandlerRegistry().setDefaultEnumTypeHandler(typeHandler);
    }
  }

  /**
   * 获取类型别名注册表。
   *
   * @return 类型别名注册表
   */
  public TypeAliasRegistry getTypeAliasRegistry() {
    return typeAliasRegistry;
  }

  /**
   * 获取 Mapper 注册表。
   *
   * @return Mapper 注册表
   *
   * @since 3.2.2
   */
  public MapperRegistry getMapperRegistry() {
    return mapperRegistry;
  }

  /**
   * 获取反射工厂。
   *
   * @return 反射工厂
   */
  public ReflectorFactory getReflectorFactory() {
    return reflectorFactory;
  }

  /**
   * 设置反射工厂。
   *
   * @param reflectorFactory 反射工厂
   */
  public void setReflectorFactory(ReflectorFactory reflectorFactory) {
    this.reflectorFactory = reflectorFactory;
  }

  /**
   * 获取对象工厂。
   *
   * @return 对象工厂
   */
  public ObjectFactory getObjectFactory() {
    return objectFactory;
  }

  /**
   * 设置对象工厂。
   *
   * @param objectFactory 对象工厂
   */
  public void setObjectFactory(ObjectFactory objectFactory) {
    this.objectFactory = objectFactory;
  }

  /**
   * 获取对象包装器工厂。
   *
   * @return 对象包装器工厂
   */
  public ObjectWrapperFactory getObjectWrapperFactory() {
    return objectWrapperFactory;
  }

  /**
   * 设置对象包装器工厂。
   *
   * @param objectWrapperFactory 对象包装器工厂
   */
  public void setObjectWrapperFactory(ObjectWrapperFactory objectWrapperFactory) {
    this.objectWrapperFactory = objectWrapperFactory;
  }

  /**
   * 获取拦截器列表。
   *
   * @return 拦截器列表
   *
   * @since 3.2.2
   */
  public List<Interceptor> getInterceptors() {
    return interceptorChain.getInterceptors();
  }

  /**
   * 获取语言驱动注册表。
   *
   * @return 语言驱动注册表
   */
  public LanguageDriverRegistry getLanguageRegistry() {
    return languageRegistry;
  }

  /**
   * 设置默认的脚本语言驱动。
   *
   * @param driver 语言驱动类
   */
  public void setDefaultScriptingLanguage(Class<? extends LanguageDriver> driver) {
    if (driver == null) {
      driver = XMLLanguageDriver.class;
    }
    getLanguageRegistry().setDefaultDriverClass(driver);
  }

  /**
   * 获取默认的脚本语言驱动实例。
   *
   * @return 语言驱动实例
   */
  public LanguageDriver getDefaultScriptingLanguageInstance() {
    return languageRegistry.getDefaultDriver();
  }

  /**
   * 获取语言驱动。
   *
   * @param langClass 语言驱动类
   *
   * @return 语言驱动
   *
   * @since 3.5.1
   */
  public LanguageDriver getLanguageDriver(Class<? extends LanguageDriver> langClass) {
    if (langClass == null) {
      return languageRegistry.getDefaultDriver();
    }
    languageRegistry.register(langClass);
    return languageRegistry.getDriver(langClass);
  }

  /**
   * 获取默认的脚本语言驱动实例。
   *
   * @return 语言驱动实例
   *
   * @deprecated Use {@link #getDefaultScriptingLanguageInstance()}
   */
  @Deprecated
  public LanguageDriver getDefaultScriptingLanuageInstance() {
    return getDefaultScriptingLanguageInstance();
  }

  /**
   * 创建对象的 MetaObject（元对象）。
   * MetaObject 提供了方便地访问对象属性的方法。
   *
   * @param object 目标对象
   * @return MetaObject 实例
   */
  public MetaObject newMetaObject(Object object) {
    return MetaObject.forObject(object, objectFactory, objectWrapperFactory, reflectorFactory);
  }

  /**
   * 创建 ParameterHandler（参数处理器）。
   * 会通过拦截器链包装，支持插件。
   *
   * @param mappedStatement 映射语句
   * @param parameterObject 参数对象
   * @param boundSql 绑定的 SQL
   * @return ParameterHandler 实例（已被插件包装）
   */
  public ParameterHandler newParameterHandler(MappedStatement mappedStatement, Object parameterObject,
      BoundSql boundSql) {
    ParameterHandler parameterHandler = mappedStatement.getLang().createParameterHandler(mappedStatement,
        parameterObject, boundSql);
    return (ParameterHandler) interceptorChain.pluginAll(parameterHandler);
  }

  /**
   * 创建 ResultSetHandler（结果集处理器）。
   * 会通过拦截器链包装，支持插件。
   *
   * @param executor 执行器
   * @param mappedStatement 映射语句
   * @param rowBounds 分页参数
   * @param parameterHandler 参数处理器
   * @param resultHandler 结果处理器
   * @param boundSql 绑定的 SQL
   * @return ResultSetHandler 实例（已被插件包装）
   */
  public ResultSetHandler newResultSetHandler(Executor executor, MappedStatement mappedStatement, RowBounds rowBounds,
      ParameterHandler parameterHandler, ResultHandler resultHandler, BoundSql boundSql) {
    ResultSetHandler resultSetHandler = new DefaultResultSetHandler(executor, mappedStatement, parameterHandler,
        resultHandler, boundSql, rowBounds);
    return (ResultSetHandler) interceptorChain.pluginAll(resultSetHandler);
  }

  /**
   * 创建 StatementHandler（语句处理器）。
   * 会通过拦截器链包装，支持插件。
   *
   * @param executor 执行器
   * @param mappedStatement 映射语句
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param boundSql 绑定的 SQL
   * @return StatementHandler 实例（已被插件包装）
   */
  public StatementHandler newStatementHandler(Executor executor, MappedStatement mappedStatement,
      Object parameterObject, RowBounds rowBounds, ResultHandler resultHandler, BoundSql boundSql) {
    StatementHandler statementHandler = new RoutingStatementHandler(executor, mappedStatement, parameterObject,
        rowBounds, resultHandler, boundSql);
    return (StatementHandler) interceptorChain.pluginAll(statementHandler);
  }

  /**
   * 创建 Executor（执行器），使用默认执行器类型。
   *
   * @param transaction 事务
   * @return Executor 实例（已被插件包装）
   */
  public Executor newExecutor(Transaction transaction) {
    return newExecutor(transaction, defaultExecutorType);
  }

  /**
   * 创建 Executor（执行器）。
   * 根据执行器类型创建对应的 Executor，并应用插件包装。
   * 如果开启了缓存，还会用 CachingExecutor 装饰。
   *
   * @param transaction 事务
   * @param executorType 执行器类型
   * @return Executor 实例（已被插件包装）
   */
  public Executor newExecutor(Transaction transaction, ExecutorType executorType) {
    executorType = executorType == null ? defaultExecutorType : executorType;
    Executor executor;
    if (ExecutorType.BATCH == executorType) {
      executor = new BatchExecutor(this, transaction);
    } else if (ExecutorType.REUSE == executorType) {
      executor = new ReuseExecutor(this, transaction);
    } else {
      executor = new SimpleExecutor(this, transaction);
    }
    // 如果开启了缓存，用 CachingExecutor 装饰
    if (cacheEnabled) {
      executor = new CachingExecutor(executor);
    }
    // 应用插件
    return (Executor) interceptorChain.pluginAll(executor);
  }

  /**
   * 添加 KeyGenerator（主键生成器）。
   *
   * @param id 主键生成器 ID
   * @param keyGenerator 主键生成器
   */
  public void addKeyGenerator(String id, KeyGenerator keyGenerator) {
    keyGenerators.put(id, keyGenerator);
  }

  /**
   * 获取所有 KeyGenerator 的名称集合。
   *
   * @return KeyGenerator 名称集合
   */
  public Collection<String> getKeyGeneratorNames() {
    return keyGenerators.keySet();
  }

  /**
   * 获取所有 KeyGenerator 集合。
   *
   * @return KeyGenerator 集合
   */
  public Collection<KeyGenerator> getKeyGenerators() {
    return keyGenerators.values();
  }

  /**
   * 根据 ID 获取 KeyGenerator。
   *
   * @param id KeyGenerator ID
   * @return KeyGenerator 实例
   */
  public KeyGenerator getKeyGenerator(String id) {
    return keyGenerators.get(id);
  }

  /**
   * 判断是否存在指定 ID 的 KeyGenerator。
   *
   * @param id KeyGenerator ID
   * @return 是否存在
   */
  public boolean hasKeyGenerator(String id) {
    return keyGenerators.containsKey(id);
  }

  /**
   * 添加 Cache（二级缓存）。
   *
   * @param cache 缓存对象
   */
  public void addCache(Cache cache) {
    caches.put(cache.getId(), cache);
  }

  /**
   * 获取所有 Cache 的名称集合。
   *
   * @return Cache 名称集合
   */
  public Collection<String> getCacheNames() {
    return caches.keySet();
  }

  /**
   * 获取所有 Cache 集合。
   *
   * @return Cache 集合
   */
  public Collection<Cache> getCaches() {
    return caches.values();
  }

  /**
   * 根据 ID 获取 Cache。
   *
   * @param id Cache ID
   * @return Cache 实例
   */
  public Cache getCache(String id) {
    return caches.get(id);
  }

  /**
   * 判断是否存在指定 ID 的 Cache。
   *
   * @param id Cache ID
   * @return 是否存在
   */
  public boolean hasCache(String id) {
    return caches.containsKey(id);
  }

  /**
   * 添加 ResultMap（结果映射）。
   * 添加后会检查鉴别器的嵌套结果映射。
   *
   * @param rm ResultMap 实例
   */
  public void addResultMap(ResultMap rm) {
    resultMaps.put(rm.getId(), rm);
    checkLocallyForDiscriminatedNestedResultMaps(rm);
    checkGloballyForDiscriminatedNestedResultMaps(rm);
  }

  /**
   * 获取所有 ResultMap 的名称集合。
   *
   * @return ResultMap 名称集合
   */
  public Collection<String> getResultMapNames() {
    return resultMaps.keySet();
  }

  /**
   * 获取所有 ResultMap 集合。
   *
   * @return ResultMap 集合
   */
  public Collection<ResultMap> getResultMaps() {
    return resultMaps.values();
  }

  /**
   * 根据 ID 获取 ResultMap。
   *
   * @param id ResultMap ID
   * @return ResultMap 实例
   */
  public ResultMap getResultMap(String id) {
    return resultMaps.get(id);
  }

  /**
   * 判断是否存在指定 ID 的 ResultMap。
   *
   * @param id ResultMap ID
   * @return 是否存在
   */
  public boolean hasResultMap(String id) {
    return resultMaps.containsKey(id);
  }

  /**
   * 添加 ParameterMap（参数映射，已废弃）。
   *
   * @param pm ParameterMap 实例
   */
  public void addParameterMap(ParameterMap pm) {
    parameterMaps.put(pm.getId(), pm);
  }

  /**
   * 获取所有 ParameterMap 的名称集合。
   *
   * @return ParameterMap 名称集合
   */
  public Collection<String> getParameterMapNames() {
    return parameterMaps.keySet();
  }

  /**
   * 获取所有 ParameterMap 集合。
   *
   * @return ParameterMap 集合
   */
  public Collection<ParameterMap> getParameterMaps() {
    return parameterMaps.values();
  }

  /**
   * 根据 ID 获取 ParameterMap。
   *
   * @param id ParameterMap ID
   * @return ParameterMap 实例
   */
  public ParameterMap getParameterMap(String id) {
    return parameterMaps.get(id);
  }

  /**
   * 判断是否存在指定 ID 的 ParameterMap。
   *
   * @param id ParameterMap ID
   * @return 是否存在
   */
  public boolean hasParameterMap(String id) {
    return parameterMaps.containsKey(id);
  }

  /**
   * 添加 MappedStatement（SQL 映射语句）。
   *
   * @param ms MappedStatement 实例
   */
  public void addMappedStatement(MappedStatement ms) {
    mappedStatements.put(ms.getId(), ms);
  }

  /**
   * 获取所有 MappedStatement 的名称集合。
   * 会先构建所有未完成的语句。
   *
   * @return MappedStatement 名称集合
   */
  public Collection<String> getMappedStatementNames() {
    buildAllStatements();
    return mappedStatements.keySet();
  }

  /**
   * 获取所有 MappedStatement 集合。
   * 会先构建所有未完成的语句。
   *
   * @return MappedStatement 集合
   */
  public Collection<MappedStatement> getMappedStatements() {
    buildAllStatements();
    return mappedStatements.values();
  }

  /**
   * @deprecated 请调用 {@link #parsePendingStatements(boolean)}
   */
  @Deprecated
  public Collection<XMLStatementBuilder> getIncompleteStatements() {
    return incompleteStatements;
  }

  /**
   * 添加未完成的语句。
   *
   * @param incompleteStatement 未完成的语句构建器
   */
  public void addIncompleteStatement(XMLStatementBuilder incompleteStatement) {
    incompleteStatementsLock.lock();
    try {
      incompleteStatements.add(incompleteStatement);
    } finally {
      incompleteStatementsLock.unlock();
    }
  }

  /**
   * @deprecated 请调用 {@link #parsePendingCacheRefs(boolean)}
   */
  @Deprecated
  public Collection<CacheRefResolver> getIncompleteCacheRefs() {
    return incompleteCacheRefs;
  }

  /**
   * 添加未完成的缓存引用。
   *
   * @param incompleteCacheRef 未完成的缓存引用解析器
   */
  public void addIncompleteCacheRef(CacheRefResolver incompleteCacheRef) {
    incompleteCacheRefsLock.lock();
    try {
      incompleteCacheRefs.add(incompleteCacheRef);
    } finally {
      incompleteCacheRefsLock.unlock();
    }
  }

  /**
   * @deprecated 请调用 {@link #parsePendingResultMaps(boolean)}
   */
  @Deprecated
  public Collection<ResultMapResolver> getIncompleteResultMaps() {
    return incompleteResultMaps;
  }

  /**
   * 添加未完成的 ResultMap。
   *
   * @param resultMapResolver ResultMap 解析器
   */
  public void addIncompleteResultMap(ResultMapResolver resultMapResolver) {
    incompleteResultMapsLock.lock();
    try {
      incompleteResultMaps.add(resultMapResolver);
    } finally {
      incompleteResultMapsLock.unlock();
    }
  }

  /**
   * 添加未完成的方法。
   *
   * @param builder 方法解析器
   */
  public void addIncompleteMethod(MethodResolver builder) {
    incompleteMethodsLock.lock();
    try {
      incompleteMethods.add(builder);
    } finally {
      incompleteMethodsLock.unlock();
    }
  }

  /**
   * @deprecated 请调用 {@link #parsePendingMethods(boolean)}
   */
  @Deprecated
  public Collection<MethodResolver> getIncompleteMethods() {
    return incompleteMethods;
  }

  /**
   * 根据 ID 获取 MappedStatement。
   *
   * @param id MappedStatement ID
   * @return MappedStatement 实例
   */
  public MappedStatement getMappedStatement(String id) {
    return this.getMappedStatement(id, true);
  }

  /**
   * 根据 ID 获取 MappedStatement。
   *
   * @param id MappedStatement ID
   * @param validateIncompleteStatements 是否验证并构建未完成的语句
   * @return MappedStatement 实例
   */
  public MappedStatement getMappedStatement(String id, boolean validateIncompleteStatements) {
    if (validateIncompleteStatements) {
      buildAllStatements();
    }
    return mappedStatements.get(id);
  }

  /**
   * 获取 SQL 片段集合。
   *
   * @return SQL 片段集合
   */
  public Map<String, XNode> getSqlFragments() {
    return sqlFragments;
  }

  /**
   * 添加拦截器（插件）。
   *
   * @param interceptor 拦截器
   */
  public void addInterceptor(Interceptor interceptor) {
    interceptorChain.addInterceptor(interceptor);
  }

  /**
   * 扫描指定包下的 Mapper 接口，并注册指定父类型的 Mapper。
   *
   * @param packageName 包名
   * @param superType Mapper 父类型
   */
  public void addMappers(String packageName, Class<?> superType) {
    mapperRegistry.addMappers(packageName, superType);
  }

  /**
   * 扫描指定包下的所有 Mapper 接口并注册。
   *
   * @param packageName 包名
   */
  public void addMappers(String packageName) {
    mapperRegistry.addMappers(packageName);
  }

  /**
   * 注册单个 Mapper 接口。
   *
   * @param type Mapper 接口类型
   * @param <T> Mapper 类型
   */
  public <T> void addMapper(Class<T> type) {
    mapperRegistry.addMapper(type);
  }

  /**
   * 获取 Mapper 接口的代理实例。
   *
   * @param type Mapper 接口类型
   * @param sqlSession SqlSession 实例
   * @param <T> Mapper 类型
   * @return Mapper 代理实例
   */
  public <T> T getMapper(Class<T> type, SqlSession sqlSession) {
    return mapperRegistry.getMapper(type, sqlSession);
  }

  /**
   * 判断是否已注册指定的 Mapper 接口。
   *
   * @param type Mapper 接口类型
   * @return 是否已注册
   */
  public boolean hasMapper(Class<?> type) {
    return mapperRegistry.hasMapper(type);
  }

  /**
   * 判断是否存在指定名称的 MappedStatement。
   *
   * @param statementName 语句名称
   * @return 是否存在
   */
  public boolean hasStatement(String statementName) {
    return hasStatement(statementName, true);
  }

  /**
   * 判断是否存在指定名称的 MappedStatement。
   *
   * @param statementName 语句名称
   * @param validateIncompleteStatements 是否验证并构建未完成的语句
   * @return 是否存在
   */
  public boolean hasStatement(String statementName, boolean validateIncompleteStatements) {
    if (validateIncompleteStatements) {
      buildAllStatements();
    }
    return mappedStatements.containsKey(statementName);
  }

  /**
   * 添加缓存引用关系。
   *
   * @param namespace 当前命名空间
   * @param referencedNamespace 引用的命名空间
   */
  public void addCacheRef(String namespace, String referencedNamespace) {
    cacheRefMap.put(namespace, referencedNamespace);
  }

  /*
   * 解析缓存中所有未处理的语句节点。建议在添加所有 mapper 后调用此方法，
   * 因为它提供快速失败的语句验证。
   */
  protected void buildAllStatements() {
    parsePendingResultMaps(true);
    parsePendingCacheRefs(true);
    parsePendingStatements(true);
    parsePendingMethods(true);
  }

  /**
   * 解析待处理的方法。
   *
   * @param reportUnresolved 是否报告未解析的元素
   */
  public void parsePendingMethods(boolean reportUnresolved) {
    if (incompleteMethods.isEmpty()) {
      return;
    }
    incompleteMethodsLock.lock();
    try {
      incompleteMethods.removeIf(x -> {
        x.resolve();
        return true;
      });
    } catch (IncompleteElementException e) {
      if (reportUnresolved) {
        throw e;
      }
    } finally {
      incompleteMethodsLock.unlock();
    }
  }

  /**
   * 解析待处理的语句。
   *
   * @param reportUnresolved 是否报告未解析的元素
   */
  public void parsePendingStatements(boolean reportUnresolved) {
    if (incompleteStatements.isEmpty()) {
      return;
    }
    incompleteStatementsLock.lock();
    try {
      incompleteStatements.removeIf(x -> {
        x.parseStatementNode();
        return true;
      });
    } catch (IncompleteElementException e) {
      if (reportUnresolved) {
        throw e;
      }
    } finally {
      incompleteStatementsLock.unlock();
    }
  }

  /**
   * 解析待处理的缓存引用。
   *
   * @param reportUnresolved 是否报告未解析的元素
   */
  public void parsePendingCacheRefs(boolean reportUnresolved) {
    if (incompleteCacheRefs.isEmpty()) {
      return;
    }
    incompleteCacheRefsLock.lock();
    try {
      incompleteCacheRefs.removeIf(x -> x.resolveCacheRef() != null);
    } catch (IncompleteElementException e) {
      if (reportUnresolved) {
        throw e;
      }
    } finally {
      incompleteCacheRefsLock.unlock();
    }
  }

  /**
   * 解析待处理的 ResultMap。
   * 由于 ResultMap 之间可能存在相互引用，需要循环解析直到全部完成。
   *
   * @param reportUnresolved 是否报告未解析的元素
   */
  public void parsePendingResultMaps(boolean reportUnresolved) {
    if (incompleteResultMaps.isEmpty()) {
      return;
    }
    incompleteResultMapsLock.lock();
    try {
      boolean resolved;
      IncompleteElementException ex = null;
      do {
        resolved = false;
        Iterator<ResultMapResolver> iterator = incompleteResultMaps.iterator();
        while (iterator.hasNext()) {
          try {
            iterator.next().resolve();
            iterator.remove();
            resolved = true;
          } catch (IncompleteElementException e) {
            ex = e;
          }
        }
      } while (resolved);
      if (reportUnresolved && !incompleteResultMaps.isEmpty() && ex != null) {
        // 至少有一个 ResultMap 无法解析
        throw ex;
      }
    } finally {
      incompleteResultMapsLock.unlock();
    }
  }

  /**
   * 从完全限定的语句 ID 中提取命名空间。
   *
   * @param statementId 语句 ID
   *
   * @return 命名空间，如果 ID 不包含点则返回 null
   */
  protected String extractNamespace(String statementId) {
    int lastPeriod = statementId.lastIndexOf('.');
    return lastPeriod > 0 ? statementId.substring(0, lastPeriod) : null;
  }

  // 速度较慢但只执行一次。欢迎更好的解决方案。
  /**
   * 全局检查鉴别器的嵌套 ResultMap。
   * 如果某个 ResultMap 被鉴别器引用且包含嵌套映射，则标记鉴别器所在的 ResultMap 也包含嵌套映射。
   *
   * @param rm ResultMap
   */
  protected void checkGloballyForDiscriminatedNestedResultMaps(ResultMap rm) {
    if (rm.hasNestedResultMaps()) {
      final String resultMapId = rm.getId();
      for (Object resultMapObject : resultMaps.values()) {
        if (resultMapObject instanceof ResultMap) {
          ResultMap entryResultMap = (ResultMap) resultMapObject;
          if (!entryResultMap.hasNestedResultMaps() && entryResultMap.getDiscriminator() != null) {
            Collection<String> discriminatedResultMapNames = entryResultMap.getDiscriminator().getDiscriminatorMap()
                .values();
            if (discriminatedResultMapNames.contains(resultMapId)) {
              entryResultMap.forceNestedResultMaps();
            }
          }
        }
      }
    }
  }

  // 速度较慢但只执行一次。欢迎更好的解决方案。
  /**
   * 本地检查鉴别器的嵌套 ResultMap。
   * 如果当前 ResultMap 有鉴别器，且鉴别器引用的 ResultMap 包含嵌套映射，则标记当前 ResultMap 也包含嵌套映射。
   *
   * @param rm ResultMap
   */
  protected void checkLocallyForDiscriminatedNestedResultMaps(ResultMap rm) {
    if (!rm.hasNestedResultMaps() && rm.getDiscriminator() != null) {
      for (String discriminatedResultMapName : rm.getDiscriminator().getDiscriminatorMap().values()) {
        if (hasResultMap(discriminatedResultMapName)) {
          ResultMap discriminatedResultMap = resultMaps.get(discriminatedResultMapName);
          if (discriminatedResultMap.hasNestedResultMaps()) {
            rm.forceNestedResultMaps();
            break;
          }
        }
      }
    }
  }

  /**
   * 严格的 Map 实现，用于存储 MyBatis 的配置组件。
   * 特点：
   * 1. 不允许重复的 key（否则抛出异常）
   * 2. 支持短名称访问（不带命名空间的部分）
   * 3. 如果短名称有歧义，会抛出异常
   *
   * @param <V> 值类型
   */
  protected static class StrictMap<V> extends ConcurrentHashMap<String, V> {

    private static final long serialVersionUID = -4950446264854982944L;
    /** 集合名称，用于错误提示 */
    private final String name;
    /** 冲突消息生成器 */
    private BiFunction<V, V, String> conflictMessageProducer;

    public StrictMap(String name, int initialCapacity, float loadFactor) {
      super(initialCapacity, loadFactor);
      this.name = name;
    }

    public StrictMap(String name, int initialCapacity) {
      super(initialCapacity);
      this.name = name;
    }

    public StrictMap(String name) {
      this.name = name;
    }

    public StrictMap(String name, Map<String, ? extends V> m) {
      super(m);
      this.name = name;
    }

    /**
     * 设置冲突错误消息生成函数。
     * <p>
     * 函数的第一个参数是已保存的值，第二个参数是目标值。
     *
     * @param conflictMessageProducer 冲突错误消息生成函数
     *
     * @return 当前 StrictMap 实例
     *
     * @since 3.5.0
     */
    public StrictMap<V> conflictMessageProducer(BiFunction<V, V, String> conflictMessageProducer) {
      this.conflictMessageProducer = conflictMessageProducer;
      return this;
    }

    @Override
    @SuppressWarnings("unchecked")
    public V put(String key, V value) {
      // 检查是否已存在相同的 key
      if (containsKey(key)) {
        throw new IllegalArgumentException(name + " already contains key " + key
            + (conflictMessageProducer == null ? "" : conflictMessageProducer.apply(super.get(key), value)));
      }
      // 如果 key 包含点，同时注册短名称（最后一个点之后的部分）
      if (key.contains(".")) {
        final String shortKey = getShortName(key);
        if (super.get(shortKey) == null) {
          super.put(shortKey, value);
        } else {
          // 如果短名称已存在，标记为歧义
          super.put(shortKey, (V) new Ambiguity(shortKey));
        }
      }
      return super.put(key, value);
    }

    @Override
    public boolean containsKey(Object key) {
      if (key == null) {
        return false;
      }

      return super.get(key) != null;
    }

    @Override
    public V get(Object key) {
      V value = super.get(key);
      if (value == null) {
        throw new IllegalArgumentException(name + " does not contain value for " + key);
      }
      // 如果是歧义项，抛出异常
      if (value instanceof Ambiguity) {
        throw new IllegalArgumentException(((Ambiguity) value).getSubject() + " is ambiguous in " + name
            + " (try using the full name including the namespace, or rename one of the entries)");
      }
      return value;
    }

    /**
     * 歧义标记类，用于标记短名称存在歧义。
     */
    protected static class Ambiguity {
      private final String subject;

      public Ambiguity(String subject) {
        this.subject = subject;
      }

      public String getSubject() {
        return subject;
      }
    }

    /**
     * 获取短名称（最后一个点之后的部分）。
     *
     * @param key 完整的 key
     * @return 短名称
     */
    private String getShortName(String key) {
      final String[] keyParts = key.split("\\.");
      return keyParts[keyParts.length - 1];
    }
  }

}
