/*
 *    Copyright 2009-2023 the original author or authors.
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
package org.apache.ibatis.executor;

import static org.apache.ibatis.executor.ExecutionPlaceholder.EXECUTION_PLACEHOLDER;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.cache.impl.PerpetualCache;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.executor.statement.StatementUtil;
import org.apache.ibatis.logging.Log;
import org.apache.ibatis.logging.LogFactory;
import org.apache.ibatis.logging.jdbc.ConnectionLogger;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.ParameterMode;
import org.apache.ibatis.mapping.StatementType;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.factory.ObjectFactory;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.LocalCacheScope;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.transaction.Transaction;
import org.apache.ibatis.type.TypeHandlerRegistry;

/**
 * 执行器基类，使用模板方法模式定义执行器的通用骨架。
 *
 * BaseExecutor 是 MyBatis 执行器的核心基类，实现了 Executor 接口的大部分方法，
 * 并定义了一些抽象方法让子类实现。它主要负责：
 *
 * 1. 一级缓存（本地缓存）管理
 * 2. 事务管理
 * 3. 懒加载支持
 * 4. 查询堆栈管理（处理嵌套查询）
 * 5. 为子类提供通用的模板方法
 *
 * 子类需要实现的抽象方法：
 * - doUpdate() - 执行更新/插入/删除
 * - doQuery() - 执行查询
 * - doQueryCursor() - 执行游标查询
 * - doFlushStatements() - 刷新批处理语句
 *
 * @author Clinton Begin
 */
public abstract class BaseExecutor implements Executor {

  private static final Log log = LogFactory.getLog(BaseExecutor.class);

  /** 事务对象，管理数据库连接和事务 */
  protected Transaction transaction;
  /** 执行器包装器（用于装饰器模式，如 CachingExecutor） */
  protected Executor wrapper;

  /** 延迟加载队列，存储需要延迟加载的对象 */
  protected ConcurrentLinkedQueue<DeferredLoad> deferredLoads;
  /** 本地缓存（一级缓存），缓存查询结果 */
  protected PerpetualCache localCache;
  /** 本地输出参数缓存，缓存存储过程的输出参数 */
  protected PerpetualCache localOutputParameterCache;
  /** MyBatis 配置对象 */
  protected Configuration configuration;

  /** 查询堆栈深度，用于处理嵌套查询和循环依赖 */
  protected int queryStack;
  /** 执行器是否已关闭 */
  private boolean closed;

  /**
   * 构造函数。
   *
   * @param configuration MyBatis 配置对象
   * @param transaction 事务对象
   */
  protected BaseExecutor(Configuration configuration, Transaction transaction) {
    this.transaction = transaction;
    this.deferredLoads = new ConcurrentLinkedQueue<>();
    this.localCache = new PerpetualCache("LocalCache");
    this.localOutputParameterCache = new PerpetualCache("LocalOutputParameterCache");
    this.closed = false;
    this.configuration = configuration;
    this.wrapper = this;
  }

  /**
   * 获取事务对象。
   *
   * @return 事务对象
   */
  @Override
  public Transaction getTransaction() {
    if (closed) {
      throw new ExecutorException("Executor was closed.");
    }
    return transaction;
  }

  /**
   * 关闭执行器。
   * 会先回滚事务（如果需要），然后关闭事务，最后释放所有资源。
   *
   * @param forceRollback 是否强制回滚
   */
  @Override
  public void close(boolean forceRollback) {
    try {
      try {
        // 回滚事务（如果需要）
        rollback(forceRollback);
      } finally {
        // 关闭事务，释放数据库连接
        if (transaction != null) {
          transaction.close();
        }
      }
    } catch (SQLException e) {
      // 忽略异常，此时已经无法做什么了
      log.warn("Unexpected exception on closing transaction.  Cause: " + e);
    } finally {
      // 清空所有引用，帮助 GC
      transaction = null;
      deferredLoads = null;
      localCache = null;
      localOutputParameterCache = null;
      closed = true;
    }
  }

  /**
   * 判断执行器是否已关闭。
   *
   * @return 是否已关闭
   */
  @Override
  public boolean isClosed() {
    return closed;
  }

  /**
   * 执行更新/插入/删除操作。
   * 会先清空本地缓存，然后调用子类的 doUpdate() 方法。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @return 受影响的行数
   * @throws SQLException SQL 异常
   */
  @Override
  public int update(MappedStatement ms, Object parameter) throws SQLException {
    // 设置错误上下文，便于出错时定位
    ErrorContext.instance().resource(ms.getResource()).activity("executing an update").object(ms.getId());
    if (closed) {
      throw new ExecutorException("Executor was closed.");
    }
    // 清空本地缓存（更新操作会使缓存失效）
    clearLocalCache();
    // 调用子类的 doUpdate() 执行实际的更新
    return doUpdate(ms, parameter);
  }

  /**
   * 刷新批处理语句。
   *
   * @return 批处理结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public List<BatchResult> flushStatements() throws SQLException {
    return flushStatements(false);
  }

  /**
   * 刷新批处理语句。
   *
   * @param isRollBack 是否是回滚操作
   * @return 批处理结果列表
   * @throws SQLException SQL 异常
   */
  public List<BatchResult> flushStatements(boolean isRollBack) throws SQLException {
    if (closed) {
      throw new ExecutorException("Executor was closed.");
    }
    // 调用子类的 doFlushStatements()
    return doFlushStatements(isRollBack);
  }

  /**
   * 执行查询。
   * 先获取 BoundSql 和 CacheKey，然后调用带缓存键的 query() 方法。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler)
      throws SQLException {
    // 获取 BoundSql（包含 SQL 和参数映射信息）
    BoundSql boundSql = ms.getBoundSql(parameter);
    // 创建缓存键
    CacheKey key = createCacheKey(ms, parameter, rowBounds, boundSql);
    // 调用带缓存键的查询方法
    return query(ms, parameter, rowBounds, resultHandler, key, boundSql);
  }

  /**
   * 执行查询，使用已有的缓存键和 BoundSql。
   * 这是查询的核心方法，实现了一级缓存的逻辑：
   * 1. 先查缓存
   * 2. 缓存未命中则查数据库
   * 3. 查询完成后处理延迟加载
   * 4. 根据配置决定是否清空缓存
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param key 缓存键
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  @SuppressWarnings("unchecked")
  @Override
  public <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler,
      CacheKey key, BoundSql boundSql) throws SQLException {
    // 设置错误上下文
    ErrorContext.instance().resource(ms.getResource()).activity("executing a query").object(ms.getId());
    if (closed) {
      throw new ExecutorException("Executor was closed.");
    }
    // 如果是顶层查询且语句要求刷新缓存，则清空本地缓存
    if (queryStack == 0 && ms.isFlushCacheRequired()) {
      clearLocalCache();
    }

    List<E> list;
    try {
      // 查询堆栈深度 +1（处理嵌套查询）
      queryStack++;
      // 如果没有结果处理器，尝试从本地缓存获取
      list = resultHandler == null ? (List<E>) localCache.getObject(key) : null;
      if (list != null) {
        // 缓存命中：处理存储过程的输出参数
        handleLocallyCachedOutputParameters(ms, key, parameter, boundSql);
      } else {
        // 缓存未命中：从数据库查询
        list = queryFromDatabase(ms, parameter, rowBounds, resultHandler, key, boundSql);
      }
    } finally {
      // 查询堆栈深度 -1
      queryStack--;
    }

    // 顶层查询完成后的处理
    if (queryStack == 0) {
      // 执行所有延迟加载
      for (DeferredLoad deferredLoad : deferredLoads) {
        deferredLoad.load();
      }
      // issue #601：清空延迟加载队列
      deferredLoads.clear();
      // 如果本地缓存范围是 STATEMENT，则清空缓存
      if (configuration.getLocalCacheScope() == LocalCacheScope.STATEMENT) {
        // issue #482：STATEMENT 级别缓存，查询完成后立即清空
        clearLocalCache();
      }
    }
    return list;
  }

  /**
   * 执行游标查询。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param <E> 游标元素类型
   * @return 游标对象
   * @throws SQLException SQL 异常
   */
  @Override
  public <E> Cursor<E> queryCursor(MappedStatement ms, Object parameter, RowBounds rowBounds) throws SQLException {
    BoundSql boundSql = ms.getBoundSql(parameter);
    return doQueryCursor(ms, parameter, rowBounds, boundSql);
  }

  /**
   * 延迟加载关联属性。
   *
   * @param ms 映射语句对象
   * @param resultObject 结果对象的元对象
   * @param property 要延迟加载的属性名
   * @param key 缓存键
   * @param targetType 目标类型
   */
  @Override
  public void deferLoad(MappedStatement ms, MetaObject resultObject, String property, CacheKey key,
      Class<?> targetType) {
    if (closed) {
      throw new ExecutorException("Executor was closed.");
    }
    // 创建延迟加载对象
    DeferredLoad deferredLoad = new DeferredLoad(resultObject, property, key, localCache, configuration, targetType);
    if (deferredLoad.canLoad()) {
      // 如果缓存中已有数据，立即加载
      deferredLoad.load();
    } else {
      // 否则加入延迟加载队列，等待查询完成后加载
      deferredLoads.add(new DeferredLoad(resultObject, property, key, localCache, configuration, targetType));
    }
  }

  /**
   * 创建缓存键。
   * 缓存键由以下要素组成：
   * 1. 语句 ID
   * 2. 分页偏移量
   * 3. 分页限制
   * 4. SQL 语句
   * 5. 参数值
   * 6. 环境 ID
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param boundSql 绑定的 SQL 对象
   * @return 缓存键
   */
  @Override
  public CacheKey createCacheKey(MappedStatement ms, Object parameterObject, RowBounds rowBounds, BoundSql boundSql) {
    if (closed) {
      throw new ExecutorException("Executor was closed.");
    }
    CacheKey cacheKey = new CacheKey();
    // 1. 语句 ID
    cacheKey.update(ms.getId());
    // 2. 分页偏移量
    cacheKey.update(rowBounds.getOffset());
    // 3. 分页限制
    cacheKey.update(rowBounds.getLimit());
    // 4. SQL 语句
    cacheKey.update(boundSql.getSql());

    // 5. 参数值
    List<ParameterMapping> parameterMappings = boundSql.getParameterMappings();
    TypeHandlerRegistry typeHandlerRegistry = ms.getConfiguration().getTypeHandlerRegistry();
    // 模拟 DefaultParameterHandler 的逻辑来获取参数值
    MetaObject metaObject = null;
    for (ParameterMapping parameterMapping : parameterMappings) {
      // 只处理 IN 和 INOUT 参数
      if (parameterMapping.getMode() != ParameterMode.OUT) {
        Object value;
        String propertyName = parameterMapping.getProperty();
        if (boundSql.hasAdditionalParameter(propertyName)) {
          // 如果是动态 SQL 生成的附加参数
          value = boundSql.getAdditionalParameter(propertyName);
        } else if (parameterObject == null) {
          // 参数为 null
          value = null;
        } else if (typeHandlerRegistry.hasTypeHandler(parameterObject.getClass())) {
          // 参数有对应的 TypeHandler
          value = parameterObject;
        } else {
          // 普通对象，通过反射获取属性值
          if (metaObject == null) {
            metaObject = configuration.newMetaObject(parameterObject);
          }
          value = metaObject.getValue(propertyName);
        }
        // 将参数值加入缓存键
        cacheKey.update(value);
      }
    }

    // 6. 环境 ID
    if (configuration.getEnvironment() != null) {
      // issue #176：确保不同环境的缓存不冲突
      cacheKey.update(configuration.getEnvironment().getId());
    }
    return cacheKey;
  }

  /**
   * 判断某个缓存键是否已缓存。
   *
   * @param ms 映射语句对象
   * @param key 缓存键
   * @return 是否已缓存
   */
  @Override
  public boolean isCached(MappedStatement ms, CacheKey key) {
    return localCache.getObject(key) != null;
  }

  /**
   * 提交事务。
   *
   * @param required 是否必须提交
   * @throws SQLException SQL 异常
   */
  @Override
  public void commit(boolean required) throws SQLException {
    if (closed) {
      throw new ExecutorException("Cannot commit, transaction is already closed");
    }
    // 清空本地缓存
    clearLocalCache();
    // 刷新批处理语句
    flushStatements();
    // 如果需要，提交事务
    if (required) {
      transaction.commit();
    }
  }

  /**
   * 回滚事务。
   *
   * @param required 是否必须回滚
   * @throws SQLException SQL 异常
   */
  @Override
  public void rollback(boolean required) throws SQLException {
    if (!closed) {
      try {
        // 清空本地缓存
        clearLocalCache();
        // 刷新批处理语句（回滚模式）
        flushStatements(true);
      } finally {
        // 如果需要，回滚事务
        if (required) {
          transaction.rollback();
        }
      }
    }
  }

  /**
   * 清空本地缓存（一级缓存）。
   */
  @Override
  public void clearLocalCache() {
    if (!closed) {
      // 清空查询结果缓存
      localCache.clear();
      // 清空输出参数缓存
      localOutputParameterCache.clear();
    }
  }

  /**
   * 执行更新/插入/删除操作的抽象方法，由子类实现。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @return 受影响的行数
   * @throws SQLException SQL 异常
   */
  protected abstract int doUpdate(MappedStatement ms, Object parameter) throws SQLException;

  /**
   * 刷新批处理语句的抽象方法，由子类实现。
   *
   * @param isRollback 是否是回滚操作
   * @return 批处理结果列表
   * @throws SQLException SQL 异常
   */
  protected abstract List<BatchResult> doFlushStatements(boolean isRollback) throws SQLException;

  /**
   * 执行查询的抽象方法，由子类实现。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  protected abstract <E> List<E> doQuery(MappedStatement ms, Object parameter, RowBounds rowBounds,
      ResultHandler resultHandler, BoundSql boundSql) throws SQLException;

  /**
   * 执行游标查询的抽象方法，由子类实现。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 游标元素类型
   * @return 游标对象
   * @throws SQLException SQL 异常
   */
  protected abstract <E> Cursor<E> doQueryCursor(MappedStatement ms, Object parameter, RowBounds rowBounds,
      BoundSql boundSql) throws SQLException;

  /**
   * 关闭 Statement，释放资源。
   *
   * @param statement 要关闭的 Statement
   */
  protected void closeStatement(Statement statement) {
    if (statement != null) {
      try {
        statement.close();
      } catch (SQLException e) {
        // 忽略异常
      }
    }
  }

  /**
   * 应用事务超时。
   *
   * @param statement 当前的 Statement
   * @throws SQLException 如果数据库访问错误发生，或者在已关闭的 Statement 上调用此方法
   * @since 3.4.0
   * @see StatementUtil#applyTransactionTimeout(Statement, Integer, Integer)
   */
  protected void applyTransactionTimeout(Statement statement) throws SQLException {
    StatementUtil.applyTransactionTimeout(statement, statement.getQueryTimeout(), transaction.getTimeout());
  }

  /**
   * 处理本地缓存的输出参数（存储过程的 OUT 参数）。
   *
   * @param ms 映射语句对象
   * @param key 缓存键
   * @param parameter 参数对象
   * @param boundSql 绑定的 SQL 对象
   */
  private void handleLocallyCachedOutputParameters(MappedStatement ms, CacheKey key, Object parameter,
      BoundSql boundSql) {
    // 只处理存储过程（CALLABLE）
    if (ms.getStatementType() == StatementType.CALLABLE) {
      // 从输出参数缓存中获取缓存的参数
      final Object cachedParameter = localOutputParameterCache.getObject(key);
      if (cachedParameter != null && parameter != null) {
        final MetaObject metaCachedParameter = configuration.newMetaObject(cachedParameter);
        final MetaObject metaParameter = configuration.newMetaObject(parameter);
        // 将缓存的 OUT/INOUT 参数值复制到当前参数对象
        for (ParameterMapping parameterMapping : boundSql.getParameterMappings()) {
          if (parameterMapping.getMode() != ParameterMode.IN) {
            final String parameterName = parameterMapping.getProperty();
            final Object cachedValue = metaCachedParameter.getValue(parameterName);
            metaParameter.setValue(parameterName, cachedValue);
          }
        }
      }
    }
  }

  /**
   * 从数据库查询数据。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param key 缓存键
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  private <E> List<E> queryFromDatabase(MappedStatement ms, Object parameter, RowBounds rowBounds,
      ResultHandler resultHandler, CacheKey key, BoundSql boundSql) throws SQLException {
    List<E> list;
    // 先在缓存中放入占位符（防止循环依赖）
    localCache.putObject(key, EXECUTION_PLACEHOLDER);
    try {
      // 调用子类的 doQuery() 执行实际查询
      list = doQuery(ms, parameter, rowBounds, resultHandler, boundSql);
    } finally {
      // 查询失败时移除占位符
      localCache.removeObject(key);
    }
    // 将查询结果放入缓存
    localCache.putObject(key, list);
    // 如果是存储过程，缓存输出参数
    if (ms.getStatementType() == StatementType.CALLABLE) {
      localOutputParameterCache.putObject(key, parameter);
    }
    return list;
  }

  /**
   * 获取数据库连接。
   * 如果启用了 debug 日志，会返回一个带日志的连接代理。
   *
   * @param statementLog 语句日志对象
   * @return 数据库连接
   * @throws SQLException SQL 异常
   */
  protected Connection getConnection(Log statementLog) throws SQLException {
    Connection connection = transaction.getConnection();
    // 如果启用了 debug 日志，包装连接以记录 SQL
    if (statementLog.isDebugEnabled()) {
      return ConnectionLogger.newInstance(connection, statementLog, queryStack);
    }
    return connection;
  }

  /**
   * 设置执行器包装器（用于装饰器模式）。
   *
   * @param wrapper 执行器包装器
   */
  @Override
  public void setExecutorWrapper(Executor wrapper) {
    this.wrapper = wrapper;
  }

  /**
   * 延迟加载对象。
   * 用于支持关联对象的懒加载。
   */
  private static class DeferredLoad {

    /** 结果对象的元对象 */
    private final MetaObject resultObject;
    /** 要延迟加载的属性名 */
    private final String property;
    /** 目标类型 */
    private final Class<?> targetType;
    /** 缓存键 */
    private final CacheKey key;
    /** 本地缓存引用 */
    private final PerpetualCache localCache;
    /** 对象工厂 */
    private final ObjectFactory objectFactory;
    /** 结果提取器 */
    private final ResultExtractor resultExtractor;

    /**
     * 构造函数。
     *
     * @param resultObject 结果对象的元对象
     * @param property 要延迟加载的属性名
     * @param key 缓存键
     * @param localCache 本地缓存
     * @param configuration 配置对象
     * @param targetType 目标类型
     */
    // issue #781
    public DeferredLoad(MetaObject resultObject, String property, CacheKey key, PerpetualCache localCache,
        Configuration configuration, Class<?> targetType) {
      this.resultObject = resultObject;
      this.property = property;
      this.key = key;
      this.localCache = localCache;
      this.objectFactory = configuration.getObjectFactory();
      this.resultExtractor = new ResultExtractor(configuration, objectFactory);
      this.targetType = targetType;
    }

    /**
     * 判断是否可以加载（缓存中已有数据）。
     *
     * @return 是否可以加载
     */
    public boolean canLoad() {
      return localCache.getObject(key) != null && localCache.getObject(key) != EXECUTION_PLACEHOLDER;
    }

    /**
     * 执行加载。
     * 从缓存中获取数据并设置到结果对象的属性上。
     */
    public void load() {
      @SuppressWarnings("unchecked")
      // 假设返回的是 List
      List<Object> list = (List<Object>) localCache.getObject(key);
      // 从 List 中提取目标类型的对象
      Object value = resultExtractor.extractObjectFromList(list, targetType);
      // 设置到结果对象的属性上
      resultObject.setValue(property, value);
    }

  }

}
