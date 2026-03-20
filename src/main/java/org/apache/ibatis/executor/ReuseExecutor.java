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

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.logging.Log;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.transaction.Transaction;

/**
 * 重用 Statement 的执行器。
 *
 * ReuseExecutor 的核心特点是重用 PreparedStatement 对象，而不是每次都创建新的。
 * 它会在内部维护一个 Map，以 SQL 为 key 缓存 Statement 对象。
 *
 * 与 SimpleExecutor 的对比：
 * - SimpleExecutor：每次执行都创建新的 Statement
 * - ReuseExecutor：相同的 SQL 重用同一个 Statement
 *
 * 适用场景：
 * - 相同 SQL 多次执行（如批量插入、循环查询）
 * - 可以减少 Statement 创建和销毁的开销
 *
 * 注意：Statement 重用是在同一个 SqlSession 会话内有效，会话关闭后缓存清空。
 *
 * @author Clinton Begin
 */
public class ReuseExecutor extends BaseExecutor {

  /** Statement 缓存，key 是 SQL，value 是 Statement 对象 */
  private final Map<String, Statement> statementMap = new HashMap<>();

  /**
   * 构造函数。
   *
   * @param configuration MyBatis 配置对象
   * @param transaction 事务对象
   */
  public ReuseExecutor(Configuration configuration, Transaction transaction) {
    super(configuration, transaction);
  }

  /**
   * 执行更新/插入/删除操作。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @return 受影响的行数
   * @throws SQLException SQL 异常
   */
  @Override
  public int doUpdate(MappedStatement ms, Object parameter) throws SQLException {
    Configuration configuration = ms.getConfiguration();
    StatementHandler handler = configuration.newStatementHandler(this, ms, parameter, RowBounds.DEFAULT, null, null);
    Statement stmt = prepareStatement(handler, ms.getStatementLog());
    return handler.update(stmt);
  }

  /**
   * 执行查询操作。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param boundSql 绑定的 SQL
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public <E> List<E> doQuery(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler,
      BoundSql boundSql) throws SQLException {
    Configuration configuration = ms.getConfiguration();
    StatementHandler handler = configuration.newStatementHandler(wrapper, ms, parameter, rowBounds, resultHandler,
        boundSql);
    Statement stmt = prepareStatement(handler, ms.getStatementLog());
    return handler.query(stmt, resultHandler);
  }

  /**
   * 执行游标查询。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param boundSql 绑定的 SQL
   * @param <E> 游标元素类型
   * @return 游标对象
   * @throws SQLException SQL 异常
   */
  @Override
  protected <E> Cursor<E> doQueryCursor(MappedStatement ms, Object parameter, RowBounds rowBounds, BoundSql boundSql)
      throws SQLException {
    Configuration configuration = ms.getConfiguration();
    StatementHandler handler = configuration.newStatementHandler(wrapper, ms, parameter, rowBounds, null, boundSql);
    Statement stmt = prepareStatement(handler, ms.getStatementLog());
    return handler.queryCursor(stmt);
  }

  /**
   * 刷新批处理语句。
   * 对于 ReuseExecutor，这里关闭所有缓存的 Statement 并清空缓存。
   *
   * @param isRollback 是否是回滚操作
   * @return 空列表
   */
  @Override
  public List<BatchResult> doFlushStatements(boolean isRollback) {
    // 关闭所有缓存的 Statement
    for (Statement stmt : statementMap.values()) {
      closeStatement(stmt);
    }
    // 清空缓存
    statementMap.clear();
    return Collections.emptyList();
  }

  /**
   * 准备 Statement。
   * 这是 ReuseExecutor 的核心逻辑：
   * 1. 如果缓存中已有相同 SQL 的 Statement，直接重用
   * 2. 如果缓存中没有，创建新的 Statement 并缓存
   *
   * @param handler StatementHandler
   * @param statementLog 语句日志对象
   * @return 准备好的 Statement
   * @throws SQLException SQL 异常
   */
  private Statement prepareStatement(StatementHandler handler, Log statementLog) throws SQLException {
    Statement stmt;
    BoundSql boundSql = handler.getBoundSql();
    String sql = boundSql.getSql();
    // 检查是否已有相同 SQL 的 Statement
    if (hasStatementFor(sql)) {
      stmt = getStatement(sql);
      applyTransactionTimeout(stmt);
    } else {
      // 没有缓存，创建新的 Statement
      Connection connection = getConnection(statementLog);
      stmt = handler.prepare(connection, transaction.getTimeout());
      putStatement(sql, stmt);
    }
    // 设置参数
    handler.parameterize(stmt);
    return stmt;
  }

  /**
   * 判断是否存在指定 SQL 的缓存 Statement。
   *
   * @param sql SQL 语句
   * @return 是否存在可用的 Statement
   */
  private boolean hasStatementFor(String sql) {
    try {
      Statement statement = statementMap.get(sql);
      // Statement 存在且连接未关闭时才可用
      return statement != null && !statement.getConnection().isClosed();
    } catch (SQLException e) {
      return false;
    }
  }

  /**
   * 从缓存中获取 Statement。
   *
   * @param s SQL 语句
   * @return 缓存的 Statement
   */
  private Statement getStatement(String s) {
    return statementMap.get(s);
  }

  /**
   * 将 Statement 存入缓存。
   *
   * @param sql SQL 语句
   * @param stmt Statement 对象
   */
  private void putStatement(String sql, Statement stmt) {
    statementMap.put(sql, stmt);
  }

}
