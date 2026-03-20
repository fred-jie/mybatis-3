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
package org.apache.ibatis.session;

import java.io.Closeable;
import java.sql.Connection;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.executor.BatchResult;

/**
 * 与 MyBatis 交互的主要 Java 接口。通过此接口，你可以执行命令、获取 Mapper 和管理事务。
 *
 * SqlSession 是 MyBatis 的核心接口，提供了所有数据库操作的方法。
 * 它不是线程安全的，每个线程都应该有自己的 SqlSession 实例。
 *
 * @author Clinton Begin
 */
public interface SqlSession extends Closeable {

  /**
   * 根据语句 ID 查询单行记录并映射为对象。
   *
   * @param <T>
   *          返回对象的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   *
   * @return 映射后的对象，如果没有结果返回 null
   */
  <T> T selectOne(String statement);

  /**
   * 根据语句 ID 和参数查询单行记录并映射为对象。
   *
   * @param <T>
   *          返回对象的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   * @param parameter
   *          传递给语句的参数对象
   *
   * @return 映射后的对象，如果没有结果返回 null；如果结果多于1个抛出 TooManyResultsException
   */
  <T> T selectOne(String statement, Object parameter);

  /**
   * 根据语句 ID 查询多行记录并映射为对象列表。
   *
   * @param <E>
   *          返回列表元素的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   *
   * @return 映射后的对象列表
   */
  <E> List<E> selectList(String statement);

  /**
   * 根据语句 ID 和参数查询多行记录并映射为对象列表。
   *
   * @param <E>
   *          返回列表元素的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   * @param parameter
   *          传递给语句的参数对象
   *
   * @return 映射后的对象列表
   */
  <E> List<E> selectList(String statement, Object parameter);

  /**
   * 根据语句 ID 和参数查询多行记录并映射为对象列表，在指定的行范围内。
   *
   * @param <E>
   *          返回列表元素的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   * @param parameter
   *          传递给语句的参数对象
   * @param rowBounds
   *          限制结果检索的边界（分页参数）
   *
   * @return 映射后的对象列表
   */
  <E> List<E> selectList(String statement, Object parameter, RowBounds rowBounds);

  /**
   * selectMap 是一个特殊的查询方法，它将结果列表转换为 Map，
   * 使用结果对象中的某个属性作为 Map 的键。
   * 例如：selectMap("selectAuthors","id") 返回 Map[Integer,Author]
   *
   * @param <K>
   *          返回 Map 键的类型
   * @param <V>
   *          返回 Map 值的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   * @param mapKey
   *          用作列表中每个值的键的属性名
   *
   * @return 包含键值对数据的 Map
   */
  <K, V> Map<K, V> selectMap(String statement, String mapKey);

  /**
   * The selectMap is a special case in that it is designed to convert a list of results into a Map based on one of the
   * properties in the resulting objects.
   *
   * @param <K>
   *          the returned Map keys type
   * @param <V>
   *          the returned Map values type
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param parameter
   *          A parameter object to pass to the statement.
   * @param mapKey
   *          The property to use as key for each value in the list.
   *
   * @return Map containing key pair data.
   */
  <K, V> Map<K, V> selectMap(String statement, Object parameter, String mapKey);

  /**
   * The selectMap is a special case in that it is designed to convert a list of results into a Map based on one of the
   * properties in the resulting objects.
   *
   * @param <K>
   *          the returned Map keys type
   * @param <V>
   *          the returned Map values type
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param parameter
   *          A parameter object to pass to the statement.
   * @param mapKey
   *          The property to use as key for each value in the list.
   * @param rowBounds
   *          Bounds to limit object retrieval
   *
   * @return Map containing key pair data.
   */
  <K, V> Map<K, V> selectMap(String statement, Object parameter, String mapKey, RowBounds rowBounds);

  /**
   * Cursor（游标）提供与 List 相同的结果，但它使用迭代器惰性地获取数据。
   * 适用于处理大数据集，避免一次性加载所有数据到内存。
   *
   * @param <T>
   *          返回游标元素的类型
   * @param statement
   *          映射语句的唯一标识符（namespace + id）
   *
   * @return 映射对象的游标
   */
  <T> Cursor<T> selectCursor(String statement);

  /**
   * A Cursor offers the same results as a List, except it fetches data lazily using an Iterator.
   *
   * @param <T>
   *          the returned cursor element type.
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param parameter
   *          A parameter object to pass to the statement.
   *
   * @return Cursor of mapped objects
   */
  <T> Cursor<T> selectCursor(String statement, Object parameter);

  /**
   * A Cursor offers the same results as a List, except it fetches data lazily using an Iterator.
   *
   * @param <T>
   *          the returned cursor element type.
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param parameter
   *          A parameter object to pass to the statement.
   * @param rowBounds
   *          Bounds to limit object retrieval
   *
   * @return Cursor of mapped objects
   */
  <T> Cursor<T> selectCursor(String statement, Object parameter, RowBounds rowBounds);

  /**
   * Retrieve a single row mapped from the statement key and parameter using a {@code ResultHandler}.
   *
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param parameter
   *          A parameter object to pass to the statement.
   * @param handler
   *          ResultHandler that will handle each retrieved row
   */
  void select(String statement, Object parameter, ResultHandler handler);

  /**
   * Retrieve a single row mapped from the statement using a {@code ResultHandler}.
   *
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param handler
   *          ResultHandler that will handle each retrieved row
   */
  void select(String statement, ResultHandler handler);

  /**
   * Retrieve a single row mapped from the statement key and parameter using a {@code ResultHandler} and
   * {@code RowBounds}.
   *
   * @param statement
   *          Unique identifier matching the statement to use.
   * @param parameter
   *          the parameter
   * @param rowBounds
   *          RowBound instance to limit the query results
   * @param handler
   *          ResultHandler that will handle each retrieved row
   */
  void select(String statement, Object parameter, RowBounds rowBounds, ResultHandler handler);

  /**
   * 执行插入语句。
   *
   * @param statement
   *          要执行的映射语句的唯一标识符（namespace + id）
   *
   * @return 插入操作影响的行数
   */
  int insert(String statement);

  /**
   * 执行插入语句，使用给定的参数对象。
   * 任何生成的自增值或 selectKey 条目都会修改给定参数对象的属性。
   * 只返回受影响的行数。
   *
   * @param statement
   *          要执行的映射语句的唯一标识符（namespace + id）
   * @param parameter
   *          传递给语句的参数对象
   *
   * @return 插入操作影响的行数
   */
  int insert(String statement, Object parameter);

  /**
   * 执行更新语句。返回受影响的行数。
   *
   * @param statement
   *          要执行的映射语句的唯一标识符（namespace + id）
   *
   * @return 更新操作影响的行数
   */
  int update(String statement);

  /**
   * 执行更新语句，使用给定的参数对象。返回受影响的行数。
   *
   * @param statement
   *          要执行的映射语句的唯一标识符（namespace + id）
   * @param parameter
   *          传递给语句的参数对象
   *
   * @return 更新操作影响的行数
   */
  int update(String statement, Object parameter);

  /**
   * 执行删除语句。返回受影响的行数。
   *
   * @param statement
   *          要执行的映射语句的唯一标识符（namespace + id）
   *
   * @return 删除操作影响的行数
   */
  int delete(String statement);

  /**
   * 执行删除语句，使用给定的参数对象。返回受影响的行数。
   *
   * @param statement
   *          要执行的映射语句的唯一标识符（namespace + id）
   * @param parameter
   *          传递给语句的参数对象
   *
   * @return 删除操作影响的行数
   */
  int delete(String statement, Object parameter);

  /**
   * 刷新批处理语句并提交数据库连接。
   * 注意：如果没有调用过 update/delete/insert，数据库连接将不会被提交。
   * 要强制提交，请调用 {@link SqlSession#commit(boolean)}
   */
  void commit();

  /**
   * 刷新批处理语句并提交数据库连接。
   *
   * @param force
   *          是否强制提交连接
   */
  void commit(boolean force);

  /**
   * 丢弃待处理的批处理语句并回滚数据库连接。
   * 注意：如果没有调用过 update/delete/insert，数据库连接将不会被回滚。
   * 要强制回滚，请调用 {@link SqlSession#rollback(boolean)}
   */
  void rollback();

  /**
   * 丢弃待处理的批处理语句并回滚数据库连接。
   * 注意：如果没有调用过 update/delete/insert，数据库连接将不会被回滚。
   *
   * @param force
   *          是否强制回滚连接
   */
  void rollback(boolean force);

  /**
   * 刷新批处理语句。
   *
   * @return 批处理结果列表，包含更新记录的信息
   *
   * @since 3.0.6
   */
  List<BatchResult> flushStatements();

  /**
   * 关闭会话。释放所有资源，包括数据库连接。
   */
  @Override
  void close();

  /**
   * 清空本地会话缓存（一级缓存）。
   */
  void clearCache();

  /**
   * 获取当前的配置对象。
   *
   * @return Configuration 配置对象，包含所有 MyBatis 配置信息
   */
  Configuration getConfiguration();

  /**
   * 获取 Mapper 接口的动态代理实现。
   *
   * @param <T>
   *          Mapper 接口的类型
   * @param type
   *          Mapper 接口的 Class 对象
   *
   * @return 绑定到此 SqlSession 的 Mapper 代理对象
   */
  <T> T getMapper(Class<T> type);

  /**
   * 获取内部的数据库连接。
   *
   * @return JDBC Connection 对象
   */
  Connection getConnection();
}
