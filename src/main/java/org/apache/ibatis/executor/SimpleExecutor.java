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
import java.util.List;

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
 * 简单执行器，MyBatis 的默认执行器。
 *
 * SimpleExecutor 是最简单的执行器实现，每次执行都会创建一个新的 Statement。
 * 它不重用 Statement，也不做批处理优化。
 *
 * 工作原理：
 * 1. 每次执行 SQL 时，创建新的 StatementHandler
 * 2. 通过 StatementHandler 准备 Statement
 * 3. 通过 StatementHandler 设置参数
 * 4. 通过 StatementHandler 执行 SQL
 * 5. 执行完成后关闭 Statement
 *
 * 与其他执行器的对比：
 * - SIMPLE（本类）：每次创建新 Statement
 * - REUSE：重用 PreparedStatement
 * - BATCH：批量执行
 *
 * @author Clinton Begin
 */
public class SimpleExecutor extends BaseExecutor {

  /**
   * 构造函数。
   *
   * @param configuration MyBatis 配置对象
   * @param transaction 事务对象
   */
  public SimpleExecutor(Configuration configuration, Transaction transaction) {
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
    Statement stmt = null;
    try {
      Configuration configuration = ms.getConfiguration();
      // 创建 StatementHandler（路由到具体的 StatementHandler 实现）
      StatementHandler handler = configuration.newStatementHandler(this, ms, parameter, RowBounds.DEFAULT, null, null);
      // 准备 Statement（创建、设置超时等）
      stmt = prepareStatement(handler, ms.getStatementLog());
      // 执行更新
      return handler.update(stmt);
    } finally {
      // 关闭 Statement
      closeStatement(stmt);
    }
  }

  /**
   * 执行查询操作。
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
  @Override
  public <E> List<E> doQuery(MappedStatement ms, Object parameter, RowBounds rowBounds, ResultHandler resultHandler,
      BoundSql boundSql) throws SQLException {
    Statement stmt = null;
    try {
      Configuration configuration = ms.getConfiguration();
      // 创建 StatementHandler
      StatementHandler handler = configuration.newStatementHandler(wrapper, ms, parameter, rowBounds, resultHandler,
          boundSql);
      // 准备 Statement
      stmt = prepareStatement(handler, ms.getStatementLog());
      // 执行查询
      return handler.query(stmt, resultHandler);
    } finally {
      // 关闭 Statement
      closeStatement(stmt);
    }
  }

  /**
   * 执行游标查询。
   *
   * @param ms 映射语句对象
   * @param parameter 参数对象
   * @param rowBounds 分页参数
   * @param boundSql 绑定的 SQL 对象
   * @param <E> 游标元素类型
   * @return 游标对象
   * @throws SQLException SQL 异常
   */
  @Override
  protected <E> Cursor<E> doQueryCursor(MappedStatement ms, Object parameter, RowBounds rowBounds, BoundSql boundSql)
      throws SQLException {
    Configuration configuration = ms.getConfiguration();
    // 创建 StatementHandler
    StatementHandler handler = configuration.newStatementHandler(wrapper, ms, parameter, rowBounds, null, boundSql);
    // 准备 Statement
    Statement stmt = prepareStatement(handler, ms.getStatementLog());
    // 执行游标查询
    Cursor<E> cursor = handler.queryCursor(stmt);
    // 设置 Statement 在 ResultSet 关闭时自动关闭
    stmt.closeOnCompletion();
    return cursor;
  }

  /**
   * 刷新批处理语句。
   * SimpleExecutor 不支持批处理，所以返回空列表。
   *
   * @param isRollback 是否是回滚操作
   * @return 空列表
   */
  @Override
  public List<BatchResult> doFlushStatements(boolean isRollback) {
    return Collections.emptyList();
  }

  /**
   * 准备 Statement。
   * 这个方法封装了 Statement 的创建和参数设置流程：
   * 1. 获取数据库连接
   * 2. 通过 StatementHandler 准备 Statement（创建 Statement/PreparedStatement）
   * 3. 通过 StatementHandler 设置参数
   *
   * @param handler StatementHandler
   * @param statementLog 语句日志对象
   * @return 准备好的 Statement
   * @throws SQLException SQL 异常
   */
  private Statement prepareStatement(StatementHandler handler, Log statementLog) throws SQLException {
    Statement stmt;
    // 获取数据库连接（带日志包装）
    Connection connection = getConnection(statementLog);
    // 准备 Statement（创建、设置超时等）
    stmt = handler.prepare(connection, transaction.getTimeout());
    // 设置参数
    handler.parameterize(stmt);
    return stmt;
  }

}
