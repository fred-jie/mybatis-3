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

import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.transaction.Transaction;

/**
 * MyBatis 执行器接口，是 SQL 执行的核心组件。
 *
 * Executor 负责：
 * - 执行 SQL 语句（查询、更新、插入、删除）
 * - 管理一级缓存（本地缓存）
 * - 管理事务
 * - 处理懒加载
 * - 维护 Statement 的生命周期
 *
 * MyBatis 提供了三种执行器实现：
 * - SIMPLE：简单执行器，每次执行都创建新的 Statement
 * - REUSE：重用执行器，重用 PreparedStatement
 * - BATCH：批处理执行器，用于批量操作
 *
 * @author Clinton Begin
 */
public interface Executor {

  /** 无结果处理器的常量 */
  ResultHandler NO_RESULT_HANDLER = null;

  /**
   * 执行更新/插入/删除语句。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @return 受影响的行数
   * @throws SQLException SQL 异常
   */
  int update(MappedStatement ms, Object parameter) throws SQLException;

  /**
   * 执行查询，使用已有的缓存键和 BoundSql。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param cacheKey 缓存键
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 返回结果元素的类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler,
      CacheKey cacheKey, BoundSql boundSql) throws SQLException;

  /**
   * 执行查询。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param <E> 返回结果元素的类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  <E> List<E> query(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler)
      throws SQLException;

  /**
   * 执行查询，返回游标（用于惰性遍历大数据集）。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param <E> 游标元素的类型
   * @return 结果游标
   * @throws SQLException SQL 异常
   */
  <E> Cursor<E> queryCursor(MappedStatement ms, Object parameter, RowBounds rowBounds) throws SQLException;

  /**
   * 刷新批处理语句。
   *
   * @return 批处理结果列表
   * @throws SQLException SQL 异常
   */
  List<BatchResult> flushStatements() throws SQLException;

  /**
   * 提交事务。
   *
   * @param required 是否必须提交（如果 false，只有在有更新操作时才提交）
   * @throws SQLException SQL 异常
   */
  void commit(boolean required) throws SQLException;

  /**
   * 回滚事务。
   *
   * @param required 是否必须回滚
   * @throws SQLException SQL 异常
   */
  void rollback(boolean required) throws SQLException;

  /**
   * 创建缓存键。
   * 缓存键由以下要素组成：
   * - 语句 ID
   * - 分页偏移量
   * - 分页限制
   * - SQL 语句
   * - 参数值
   * - 环境 ID
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param boundSql 绑定的 SQL 对象
   * @return 缓存键
   */
  CacheKey createCacheKey(MappedStatement ms, Object parameterObject, RowBounds rowBounds, BoundSql boundSql);

  /**
   * 判断某个缓存键是否已缓存。
   *
   * @param ms 映射语句对象
   * @param key 缓存键
   * @return 是否已缓存
   */
  boolean isCached(MappedStatement ms, CacheKey key);

  /**
   * 清空本地缓存（一级缓存）。
   */
  void clearLocalCache();

  /**
   * 延迟加载关联属性。
   *
   * @param ms 映射语句对象
   * @param resultObject 结果对象的元对象
   * @param property 要延迟加载的属性名
   * @param key 缓存键
   * @param targetType 目标类型
   */
  void deferLoad(MappedStatement ms, MetaObject resultObject, String property, CacheKey key, Class<?> targetType);

  /**
   * 获取事务对象。
   *
   * @return 事务对象
   */
  Transaction getTransaction();

  /**
   * 关闭执行器。
   *
   * @param forceRollback 是否强制回滚
   */
  void close(boolean forceRollback);

  /**
   * 判断执行器是否已关闭。
   *
   * @return 是否已关闭
   */
  boolean isClosed();

  /**
   * 设置执行器包装器（用于装饰器模式，如 CachingExecutor）。
   *
   * @param executor 执行器包装器
   */
  void setExecutorWrapper(Executor executor);

}
