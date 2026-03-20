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

import java.sql.SQLException;
import java.util.List;

import org.apache.ibatis.cache.Cache;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.cache.TransactionalCacheManager;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.ParameterMode;
import org.apache.ibatis.mapping.StatementType;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.transaction.Transaction;

/**
 * 缓存执行器，使用装饰器模式为 Executor 添加二级缓存功能。
 *
 * CachingExecutor 是 MyBatis 二级缓存的核心实现类。
 * 它包装了另一个 Executor（如 SimpleExecutor），在执行查询前先查二级缓存，
 * 缓存未命中时再委托给底层 Executor 执行查询，并将结果放入缓存。
 *
 * 工作原理：
 * 1. 查询时，先根据 MappedStatement 获取 Cache 对象
 * 2. 如果 Cache 存在且语句配置了 useCache=true，先查缓存
 * 3. 缓存命中直接返回结果
 * 4. 缓存未命中则查询数据库，结果放入缓存
 * 5. 更新操作（insert/update/delete）会清空缓存
 *
 * 注意：二级缓存是事务级别的，事务提交后才会真正写入缓存。
 *
 * @author Clinton Begin
 * @author Eduardo Macarron
 */
public class CachingExecutor implements Executor {

  /** 被装饰的底层 Executor */
  private final Executor delegate;
  /** 事务缓存管理器，管理事务级别的缓存操作 */
  private final TransactionalCacheManager tcm = new TransactionalCacheManager();

  /**
   * 构造函数。
   *
   * @param delegate 被装饰的底层 Executor
   */
  public CachingExecutor(Executor delegate) {
    this.delegate = delegate;
    // 设置执行器包装器，指向自己
    delegate.setExecutorWrapper(this);
  }

  /**
   * 获取事务对象。
   * 委托给底层 Executor。
   *
   * @return 事务对象
   */
  @Override
  public Transaction getTransaction() {
    return delegate.getTransaction();
  }

  /**
   * 关闭执行器。
   * 在关闭前会根据情况提交或回滚缓存。
   *
   * @param forceRollback 是否强制回滚
   */
  @Override
  public void close(boolean forceRollback) {
    try {
      // issues #499, #524 and #573
      if (forceRollback) {
        // 强制回滚：回滚缓存
        tcm.rollback();
      } else {
        // 正常关闭：提交缓存
        tcm.commit();
      }
    } finally {
      // 关闭底层 Executor
      delegate.close(forceRollback);
    }
  }

  /**
   * 判断执行器是否已关闭。
   * 委托给底层 Executor。
   *
   * @return 是否已关闭
   */
  @Override
  public boolean isClosed() {
    return delegate.isClosed();
  }

  /**
   * 执行更新/插入/删除操作。
   * 更新操作会清空二级缓存。
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @return 受影响的行数
   * @throws SQLException SQL 异常
   */
  @Override
  public int update(MappedStatement ms, Object parameterObject) throws SQLException {
    // 如果需要，清空缓存
    flushCacheIfRequired(ms);
    // 委托给底层 Executor 执行更新
    return delegate.update(ms, parameterObject);
  }

  /**
   * 执行游标查询。
   * 游标查询不使用二级缓存。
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
    // 如果需要，清空缓存
    flushCacheIfRequired(ms);
    // 游标查询不使用缓存，直接委托给底层 Executor
    return delegate.queryCursor(ms, parameter, rowBounds);
  }

  /**
   * 执行查询。
   * 先获取 BoundSql 和 CacheKey，然后调用带缓存键的 query 方法。
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public <E> List<E> query(MappedStatement ms, Object parameterObject, RowBounds rowBounds, ResultHandler resultHandler)
      throws SQLException {
    // 获取 BoundSql
    BoundSql boundSql = ms.getBoundSql(parameterObject);
    // 创建缓存键
    CacheKey key = createCacheKey(ms, parameterObject, rowBounds, boundSql);
    // 调用带缓存键的查询方法
    return query(ms, parameterObject, rowBounds, resultHandler, key, boundSql);
  }

  /**
   * 执行查询，使用已有的缓存键和 BoundSql。
   * 这是二级缓存的核心逻辑：
   * 1. 获取 MappedStatement 的 Cache
   * 2. 如果 Cache 存在且配置了 useCache=true，先查缓存
   * 3. 缓存命中直接返回
   * 4. 缓存未命中则查询数据库，结果放入缓存
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param key 缓存键
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public <E> List<E> query(MappedStatement ms, Object parameterObject, RowBounds rowBounds, ResultHandler resultHandler,
      CacheKey key, BoundSql boundSql) throws SQLException {
    // 获取二级缓存对象
    Cache cache = ms.getCache();
    if (cache != null) {
      // 如果 Cache 存在，先检查是否需要清空缓存
      flushCacheIfRequired(ms);
      // 如果语句配置了使用缓存且没有结果处理器
      if (ms.isUseCache() && resultHandler == null) {
        // 确保没有 OUT 参数（带 OUT 参数的存储过程不能缓存）
        ensureNoOutParams(ms, boundSql);
        // 从事务缓存管理器中获取缓存结果
        @SuppressWarnings("unchecked")
        List<E> list = (List<E>) tcm.getObject(cache, key);
        if (list == null) {
          // 缓存未命中：委托给底层 Executor 查询数据库
          list = delegate.query(ms, parameterObject, rowBounds, resultHandler, key, boundSql);
          // 将结果放入事务缓存（事务提交后才会真正写入二级缓存）
          tcm.putObject(cache, key, list); // issue #578 and #116
        }
        return list;
      }
    }
    // 没有配置缓存或不使用缓存：直接委托给底层 Executor
    return delegate.query(ms, parameterObject, rowBounds, resultHandler, key, boundSql);
  }

  /**
   * 刷新批处理语句。
   * 委托给底层 Executor。
   *
   * @return 批处理结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public List<BatchResult> flushStatements() throws SQLException {
    return delegate.flushStatements();
  }

  /**
   * 提交事务。
   * 先委托底层 Executor 提交，然后提交事务缓存。
   *
   * @param required 是否必须提交
   * @throws SQLException SQL 异常
   */
  @Override
  public void commit(boolean required) throws SQLException {
    // 委托底层 Executor 提交事务
    delegate.commit(required);
    // 提交事务缓存（将暂存的缓存数据真正写入二级缓存）
    tcm.commit();
  }

  /**
   * 回滚事务。
   * 先委托底层 Executor 回滚，然后回滚事务缓存。
   *
   * @param required 是否必须回滚
   * @throws SQLException SQL 异常
   */
  @Override
  public void rollback(boolean required) throws SQLException {
    try {
      // 委托底层 Executor 回滚事务
      delegate.rollback(required);
    } finally {
      if (required) {
        // 回滚事务缓存（清空暂存的缓存数据）
        tcm.rollback();
      }
    }
  }

  /**
   * 确保没有 OUT 参数。
   * 带 OUT 参数的存储过程不能使用二级缓存。
   *
   * @param ms 映射语句对象
   * @param boundSql 绑定的 SQL 对象
   */
  private void ensureNoOutParams(MappedStatement ms, BoundSql boundSql) {
    // 只对存储过程（CALLABLE）检查
    if (ms.getStatementType() == StatementType.CALLABLE) {
      for (ParameterMapping parameterMapping : boundSql.getParameterMappings()) {
        // 如果有 OUT 或 INOUT 参数，抛出异常
        if (parameterMapping.getMode() != ParameterMode.IN) {
          throw new ExecutorException(
              "Caching stored procedures with OUT params is not supported.  Please configure useCache=false in "
                  + ms.getId() + " statement.");
        }
      }
    }
  }

  /**
   * 创建缓存键。
   * 委托给底层 Executor。
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param boundSql 绑定的 SQL 对象
   * @return 缓存键
   */
  @Override
  public CacheKey createCacheKey(MappedStatement ms, Object parameterObject, RowBounds rowBounds, BoundSql boundSql) {
    return delegate.createCacheKey(ms, parameterObject, rowBounds, boundSql);
  }

  /**
   * 判断某个缓存键是否已缓存。
   * 委托给底层 Executor（检查一级缓存）。
   *
   * @param ms 映射语句对象
   * @param key 缓存键
   * @return 是否已缓存
   */
  @Override
  public boolean isCached(MappedStatement ms, CacheKey key) {
    return delegate.isCached(ms, key);
  }

  /**
   * 延迟加载关联属性。
   * 委托给底层 Executor。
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
    delegate.deferLoad(ms, resultObject, property, key, targetType);
  }

  /**
   * 清空本地缓存（一级缓存）。
   * 委托给底层 Executor。
   */
  @Override
  public void clearLocalCache() {
    delegate.clearLocalCache();
  }

  /**
   * 根据配置决定是否清空缓存。
   *
   * @param ms 映射语句对象
   */
  private void flushCacheIfRequired(MappedStatement ms) {
    Cache cache = ms.getCache();
    // 如果语句配置了 flushCache=true，则清空缓存
    if (cache != null && ms.isFlushCacheRequired()) {
      tcm.clear(cache);
    }
  }

  /**
   * 设置执行器包装器。
   * CachingExecutor 不允许被包装，所以抛出异常。
   *
   * @param executor 执行器包装器
   */
  @Override
  public void setExecutorWrapper(Executor executor) {
    throw new UnsupportedOperationException("This method should not be called");
  }

}
