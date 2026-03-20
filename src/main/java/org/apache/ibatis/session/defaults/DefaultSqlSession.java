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
package org.apache.ibatis.session.defaults;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.binding.BindingException;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.exceptions.ExceptionFactory;
import org.apache.ibatis.exceptions.TooManyResultsException;
import org.apache.ibatis.executor.BatchResult;
import org.apache.ibatis.executor.ErrorContext;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.result.DefaultMapResultHandler;
import org.apache.ibatis.executor.result.DefaultResultContext;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.reflection.ParamNameResolver;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.session.SqlSession;

/**
 * {@link SqlSession} 的默认实现。注意：此类不是线程安全的。
 *
 * DefaultSqlSession 是 MyBatis 与用户交互的主要接口实现。
 * 它将用户的操作委托给 Executor 来执行实际的 SQL。
 * 每个线程都应该有自己的 DefaultSqlSession 实例。
 *
 * @author Clinton Begin
 */
public class DefaultSqlSession implements SqlSession {

  /** MyBatis 全局配置对象 */
  private final Configuration configuration;
  /** SQL 执行器，实际执行 SQL 的组件 */
  private final Executor executor;

  /** 是否自动提交事务 */
  private final boolean autoCommit;
  /** 会话是否已脏（执行过 insert/update/delete） */
  private boolean dirty;
  /** 当前会话打开的游标列表，用于在会话关闭时统一关闭 */
  private List<Cursor<?>> cursorList;

  /**
   * 构造函数，创建一个 DefaultSqlSession。
   *
   * @param configuration MyBatis 配置对象
   * @param executor SQL 执行器
   * @param autoCommit 是否自动提交事务
   */
  public DefaultSqlSession(Configuration configuration, Executor executor, boolean autoCommit) {
    this.configuration = configuration;
    this.executor = executor;
    this.dirty = false;
    this.autoCommit = autoCommit;
  }

  /**
   * 构造函数，创建一个 DefaultSqlSession，默认不自动提交。
   *
   * @param configuration MyBatis 配置对象
   * @param executor SQL 执行器
   */
  public DefaultSqlSession(Configuration configuration, Executor executor) {
    this(configuration, executor, false);
  }

  /**
   * 查询单行记录。
   *
   * @param statement 映射语句的唯一标识符
   * @param <T> 返回对象的类型
   * @return 映射后的对象
   */
  @Override
  public <T> T selectOne(String statement) {
    return this.selectOne(statement, null);
  }

  /**
   * 查询单行记录，带参数。
   * selectOne 的实现实际上是调用 selectList，然后判断结果数量：
   * - 0 个结果：返回 null
   * - 1 个结果：返回该结果
   * - 多个结果：抛出 TooManyResultsException
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param <T> 返回对象的类型
   * @return 映射后的对象
   */
  @Override
  public <T> T selectOne(String statement, Object parameter) {
    // 大家的投票决定：0 个结果返回 null，结果过多抛出异常
    List<T> list = this.selectList(statement, parameter);
    if (list.size() == 1) {
      return list.get(0);
    }
    if (list.size() > 1) {
      throw new TooManyResultsException(
          "Expected one result (or null) to be returned by selectOne(), but found: " + list.size());
    } else {
      return null;
    }
  }

  /**
   * 查询结果并转换为 Map。
   *
   * @param statement 映射语句的唯一标识符
   * @param mapKey 用作 Map 键的属性名
   * @param <K> Map 键的类型
   * @param <V> Map 值的类型
   * @return 包含结果的 Map
   */
  @Override
  public <K, V> Map<K, V> selectMap(String statement, String mapKey) {
    return this.selectMap(statement, null, mapKey, RowBounds.DEFAULT);
  }

  /**
   * 查询结果并转换为 Map，带参数。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param mapKey 用作 Map 键的属性名
   * @param <K> Map 键的类型
   * @param <V> Map 值的类型
   * @return 包含结果的 Map
   */
  @Override
  public <K, V> Map<K, V> selectMap(String statement, Object parameter, String mapKey) {
    return this.selectMap(statement, parameter, mapKey, RowBounds.DEFAULT);
  }

  /**
   * 查询结果并转换为 Map，带参数和分页。
   * 实现方式：先查询得到 List，然后通过 DefaultMapResultHandler 转换为 Map。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param mapKey 用作 Map 键的属性名
   * @param rowBounds 分页参数
   * @param <K> Map 键的类型
   * @param <V> Map 值的类型
   * @return 包含结果的 Map
   */
  @Override
  public <K, V> Map<K, V> selectMap(String statement, Object parameter, String mapKey, RowBounds rowBounds) {
    // 先查询得到 List
    final List<? extends V> list = selectList(statement, parameter, rowBounds);
    // 创建 Map 结果处理器
    final DefaultMapResultHandler<K, V> mapResultHandler = new DefaultMapResultHandler<>(mapKey,
        configuration.getObjectFactory(), configuration.getObjectWrapperFactory(), configuration.getReflectorFactory());
    final DefaultResultContext<V> context = new DefaultResultContext<>();
    // 遍历 List，使用处理器转换为 Map
    for (V o : list) {
      context.nextResultObject(o);
      mapResultHandler.handleResult(context);
    }
    return mapResultHandler.getMappedResults();
  }

  /**
   * 查询结果并返回游标。
   *
   * @param statement 映射语句的唯一标识符
   * @param <T> 游标元素的类型
   * @return 结果游标
   */
  @Override
  public <T> Cursor<T> selectCursor(String statement) {
    return selectCursor(statement, null);
  }

  /**
   * 查询结果并返回游标，带参数。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param <T> 游标元素的类型
   * @return 结果游标
   */
  @Override
  public <T> Cursor<T> selectCursor(String statement, Object parameter) {
    return selectCursor(statement, parameter, RowBounds.DEFAULT);
  }

  /**
   * 查询结果并返回游标，带参数和分页。
   * 游标允许惰性遍历大数据集，而不需要一次性加载所有数据到内存。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param <T> 游标元素的类型
   * @return 结果游标
   */
  @Override
  public <T> Cursor<T> selectCursor(String statement, Object parameter, RowBounds rowBounds) {
    try {
      // 获取映射语句
      MappedStatement ms = configuration.getMappedStatement(statement);
      // 标记会话是否为脏（如果查询会修改数据）
      dirty |= ms.isDirtySelect();
      // 委托给执行器查询游标
      Cursor<T> cursor = executor.queryCursor(ms, wrapCollection(parameter), rowBounds);
      // 注册游标，以便在会话关闭时统一关闭
      registerCursor(cursor);
      return cursor;
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error querying database.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 查询多行记录。
   *
   * @param statement 映射语句的唯一标识符
   * @param <E> 返回列表元素的类型
   * @return 结果列表
   */
  @Override
  public <E> List<E> selectList(String statement) {
    return this.selectList(statement, null);
  }

  /**
   * 查询多行记录，带参数。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param <E> 返回列表元素的类型
   * @return 结果列表
   */
  @Override
  public <E> List<E> selectList(String statement, Object parameter) {
    return this.selectList(statement, parameter, RowBounds.DEFAULT);
  }

  /**
   * 查询多行记录，带参数和分页。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param <E> 返回列表元素的类型
   * @return 结果列表
   */
  @Override
  public <E> List<E> selectList(String statement, Object parameter, RowBounds rowBounds) {
    return selectList(statement, parameter, rowBounds, Executor.NO_RESULT_HANDLER);
  }

  /**
   * 查询多行记录的私有方法，带参数、分页和结果处理器。
   * 这是 selectList 的核心实现，委托给 Executor 执行。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param handler 结果处理器
   * @param <E> 返回列表元素的类型
   * @return 结果列表
   */
  private <E> List<E> selectList(String statement, Object parameter, RowBounds rowBounds, ResultHandler handler) {
    try {
      // 从配置中获取映射语句
      MappedStatement ms = configuration.getMappedStatement(statement);
      // 标记会话是否为脏（如果查询会修改数据）
      dirty |= ms.isDirtySelect();
      // 委托给执行器执行查询
      return executor.query(ms, wrapCollection(parameter), rowBounds, handler);
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error querying database.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 查询并使用结果处理器处理，带参数。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param handler 结果处理器
   */
  @Override
  public void select(String statement, Object parameter, ResultHandler handler) {
    select(statement, parameter, RowBounds.DEFAULT, handler);
  }

  /**
   * 查询并使用结果处理器处理。
   *
   * @param statement 映射语句的唯一标识符
   * @param handler 结果处理器
   */
  @Override
  public void select(String statement, ResultHandler handler) {
    select(statement, null, RowBounds.DEFAULT, handler);
  }

  /**
   * 查询并使用结果处理器处理，带参数和分页。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param handler 结果处理器
   */
  @Override
  public void select(String statement, Object parameter, RowBounds rowBounds, ResultHandler handler) {
    selectList(statement, parameter, rowBounds, handler);
  }

  /**
   * 执行插入语句。
   *
   * @param statement 映射语句的唯一标识符
   * @return 受影响的行数
   */
  @Override
  public int insert(String statement) {
    return insert(statement, null);
  }

  /**
   * 执行插入语句，带参数。
   * 注意：insert 实际上是调用 update 方法，因为它们在执行层面是一样的。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @return 受影响的行数
   */
  @Override
  public int insert(String statement, Object parameter) {
    return update(statement, parameter);
  }

  /**
   * 执行更新语句。
   *
   * @param statement 映射语句的唯一标识符
   * @return 受影响的行数
   */
  @Override
  public int update(String statement) {
    return update(statement, null);
  }

  /**
   * 执行更新语句，带参数。
   * 这是 insert/update/delete 的核心实现。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @return 受影响的行数
   */
  @Override
  public int update(String statement, Object parameter) {
    try {
      // 标记会话为脏（执行了修改操作）
      dirty = true;
      // 获取映射语句
      MappedStatement ms = configuration.getMappedStatement(statement);
      // 委托给执行器执行更新
      return executor.update(ms, wrapCollection(parameter));
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error updating database.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 执行删除语句。
   * delete 实际上是调用 update 方法。
   *
   * @param statement 映射语句的唯一标识符
   * @return 受影响的行数
   */
  @Override
  public int delete(String statement) {
    return update(statement, null);
  }

  /**
   * 执行删除语句，带参数。
   * delete 实际上是调用 update 方法。
   *
   * @param statement 映射语句的唯一标识符
   * @param parameter 参数对象
   * @return 受影响的行数
   */
  @Override
  public int delete(String statement, Object parameter) {
    return update(statement, parameter);
  }

  /**
   * 提交事务。
   */
  @Override
  public void commit() {
    commit(false);
  }

  /**
   * 提交事务。
   *
   * @param force 是否强制提交
   */
  @Override
  public void commit(boolean force) {
    try {
      // 委托给执行器提交事务
      executor.commit(isCommitOrRollbackRequired(force));
      // 重置脏标记
      dirty = false;
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error committing transaction.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 回滚事务。
   */
  @Override
  public void rollback() {
    rollback(false);
  }

  /**
   * 回滚事务。
   *
   * @param force 是否强制回滚
   */
  @Override
  public void rollback(boolean force) {
    try {
      // 委托给执行器回滚事务
      executor.rollback(isCommitOrRollbackRequired(force));
      // 重置脏标记
      dirty = false;
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error rolling back transaction.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 刷新批处理语句。
   *
   * @return 批处理结果列表
   */
  @Override
  public List<BatchResult> flushStatements() {
    try {
      return executor.flushStatements();
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error flushing statements.  Cause: " + e, e);
    } finally {
      ErrorContext.instance().reset();
    }
  }

  /**
   * 关闭会话。
   * 会提交或回滚事务（根据需要），并关闭所有打开的游标。
   */
  @Override
  public void close() {
    try {
      // 关闭执行器，可能会提交或回滚事务
      executor.close(isCommitOrRollbackRequired(false));
      // 关闭所有游标
      closeCursors();
      // 重置脏标记
      dirty = false;
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }

  }

  /**
   * 关闭所有打开的游标。
   */
  private void closeCursors() {
    if (cursorList != null && !cursorList.isEmpty()) {
      for (Cursor<?> cursor : cursorList) {
        try {
          cursor.close();
        } catch (IOException e) {
          throw ExceptionFactory.wrapException("Error closing cursor.  Cause: " + e, e);
        }
      }
      cursorList.clear();
    }
  }

  /**
   * 获取配置对象。
   *
   * @return Configuration 配置对象
   */
  @Override
  public Configuration getConfiguration() {
    return configuration;
  }

  /**
   * 获取 Mapper 接口的动态代理。
   *
   * @param type Mapper 接口的 Class 对象
   * @param <T> Mapper 接口的类型
   * @return Mapper 代理对象
   */
  @Override
  public <T> T getMapper(Class<T> type) {
    return configuration.getMapper(type, this);
  }

  /**
   * 获取数据库连接。
   *
   * @return JDBC Connection 对象
   */
  @Override
  public Connection getConnection() {
    try {
      return executor.getTransaction().getConnection();
    } catch (SQLException e) {
      throw ExceptionFactory.wrapException("Error getting a new connection.  Cause: " + e, e);
    }
  }

  /**
   * 清空本地缓存（一级缓存）。
   */
  @Override
  public void clearCache() {
    executor.clearLocalCache();
  }

  /**
   * 注册游标，以便在会话关闭时统一关闭。
   *
   * @param cursor 要注册的游标
   * @param <T> 游标元素的类型
   */
  private <T> void registerCursor(Cursor<T> cursor) {
    if (cursorList == null) {
      cursorList = new ArrayList<>();
    }
    cursorList.add(cursor);
  }

  /**
   * 判断是否需要提交或回滚。
   * 需要提交/回滚的条件：
   * - 不是自动提交模式，并且会话是脏的（执行过修改操作）
   * - 或者强制提交/回滚
   *
   * @param force 是否强制
   * @return 是否需要提交或回滚
   */
  private boolean isCommitOrRollbackRequired(boolean force) {
    return !autoCommit && dirty || force;
  }

  /**
   * 如果参数是集合或数组，将其包装为 Map。
   * 这样可以在 SQL 中通过特定的键引用集合参数。
   *
   * @param object 参数对象
   * @return 包装后的参数
   */
  private Object wrapCollection(final Object object) {
    return ParamNameResolver.wrapToMapIfCollection(object, null);
  }

  /**
   * StrictMap 内部类，严格的 Map 实现。
   * 当获取不存在的键时，会抛出 BindingException 而不是返回 null。
   *
   * @deprecated Since 3.5.5
   */
  @Deprecated
  public static class StrictMap<V> extends HashMap<String, V> {

    private static final long serialVersionUID = -5741767162221585340L;

    @Override
    public V get(Object key) {
      if (!super.containsKey(key)) {
        throw new BindingException("Parameter '" + key + "' not found. Available parameters are " + this.keySet());
      }
      return super.get(key);
    }

  }

}
