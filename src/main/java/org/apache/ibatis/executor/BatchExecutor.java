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

import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.executor.keygen.Jdbc3KeyGenerator;
import org.apache.ibatis.executor.keygen.KeyGenerator;
import org.apache.ibatis.executor.keygen.NoKeyGenerator;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.transaction.Transaction;

/**
 * 批处理执行器，使用 JDBC 的批处理功能。
 *
 * BatchExecutor 是 MyBatis 三个执行器中性能最高的一个，它利用 JDBC 的批处理功能，
 * 将多个 SQL 语句批量发送给数据库执行，从而减少网络往返次数。
 *
 * 工作原理：
 * 1. 调用 update() 时，不会立即执行 SQL，而是将 Statement 和参数缓存起来
 * 2. 相同的 SQL 会重用同一个 Statement，使用 addBatch() 添加批处理
 * 3. 调用 flushStatements()、commit() 或查询操作时，才真正执行批处理
 * 4. 查询操作会先触发批处理执行，再执行查询
 *
 * 与其他执行器的对比：
 * - SIMPLE：每次创建新 Statement，立即执行
 * - REUSE：重用 Statement，但仍然立即执行
 * - BATCH：重用 Statement + 批处理，延迟执行
 *
 * 适用场景：
 * - 大量插入/更新/删除操作
 * - 相同 SQL 多次执行（参数不同）
 * - 性能要求高的场景
 *
 * 注意：
 * - 批处理更新返回的是 BATCH_UPDATE_RETURN_VALUE，不是真正的更新行数
 * - 需要显式调用 flushStatements() 或 commit() 才会真正执行
 * - 查询操作会自动触发批处理执行
 *
 * @author Jeff Butler
 */
public class BatchExecutor extends BaseExecutor {

  /** 批处理更新的返回值标记（不是真正的更新行数） */
  public static final int BATCH_UPDATE_RETURN_VALUE = Integer.MIN_VALUE + 1002;

  /** Statement 列表，按添加顺序保存 */
  private final List<Statement> statementList = new ArrayList<>();
  /** 批处理结果列表，与 statementList 一一对应 */
  private final List<BatchResult> batchResultList = new ArrayList<>();
  /** 当前正在处理的 SQL */
  private String currentSql;
  /** 当前正在处理的 MappedStatement */
  private MappedStatement currentStatement;

  /**
   * 构造函数。
   *
   * @param configuration MyBatis 配置对象
   * @param transaction 事务对象
   */
  public BatchExecutor(Configuration configuration, Transaction transaction) {
    super(configuration, transaction);
  }

  /**
   * 执行更新/插入/删除操作。
   *
   * BatchExecutor 的 update 不会立即执行 SQL，而是：
   * 1. 如果是相同的 SQL 和 MappedStatement，重用上次的 Statement，调用 addBatch()
   * 2. 如果是不同的 SQL，创建新的 Statement，调用 addBatch()
   * 3. 返回 BATCH_UPDATE_RETURN_VALUE 标记
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @return BATCH_UPDATE_RETURN_VALUE（不是真正的更新行数）
   * @throws SQLException SQL 异常
   */
  @Override
  public int doUpdate(MappedStatement ms, Object parameterObject) throws SQLException {
    final Configuration configuration = ms.getConfiguration();
    final StatementHandler handler = configuration.newStatementHandler(this, ms, parameterObject, RowBounds.DEFAULT,
        null, null);
    final BoundSql boundSql = handler.getBoundSql();
    final String sql = boundSql.getSql();
    final Statement stmt;
    // 如果 SQL 和 MappedStatement 与上次相同，重用 Statement
    if (sql.equals(currentSql) && ms.equals(currentStatement)) {
      int last = statementList.size() - 1;
      stmt = statementList.get(last);
      applyTransactionTimeout(stmt);
      handler.parameterize(stmt);// 修复 Issues 322
      BatchResult batchResult = batchResultList.get(last);
      batchResult.addParameterObject(parameterObject);
    } else {
      // SQL 不同，创建新的 Statement
      Connection connection = getConnection(ms.getStatementLog());
      stmt = handler.prepare(connection, transaction.getTimeout());
      handler.parameterize(stmt); // 修复 Issues 322
      currentSql = sql;
      currentStatement = ms;
      statementList.add(stmt);
      batchResultList.add(new BatchResult(ms, sql, parameterObject));
    }
    // 添加到批处理
    handler.batch(stmt);
    return BATCH_UPDATE_RETURN_VALUE;
  }

  /**
   * 执行查询操作。
   * 查询操作会先触发批处理执行（flushStatements），然后再执行查询。
   *
   * @param ms 映射语句对象
   * @param parameterObject 参数对象
   * @param rowBounds 分页参数
   * @param resultHandler 结果处理器
   * @param boundSql 绑定的 SQL
   * @param <E> 结果元素类型
   * @return 查询结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public <E> List<E> doQuery(MappedStatement ms, Object parameterObject, RowBounds rowBounds,
      ResultHandler resultHandler, BoundSql boundSql) throws SQLException {
    Statement stmt = null;
    try {
      // 查询前先执行批处理
      flushStatements();
      Configuration configuration = ms.getConfiguration();
      StatementHandler handler = configuration.newStatementHandler(wrapper, ms, parameterObject, rowBounds,
          resultHandler, boundSql);
      Connection connection = getConnection(ms.getStatementLog());
      stmt = handler.prepare(connection, transaction.getTimeout());
      handler.parameterize(stmt);
      return handler.query(stmt, resultHandler);
    } finally {
      closeStatement(stmt);
    }
  }

  /**
   * 执行游标查询。
   * 游标查询会先触发批处理执行（flushStatements），然后再执行查询。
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
    // 查询前先执行批处理
    flushStatements();
    Configuration configuration = ms.getConfiguration();
    StatementHandler handler = configuration.newStatementHandler(wrapper, ms, parameter, rowBounds, null, boundSql);
    Connection connection = getConnection(ms.getStatementLog());
    Statement stmt = handler.prepare(connection, transaction.getTimeout());
    handler.parameterize(stmt);
    Cursor<E> cursor = handler.queryCursor(stmt);
    stmt.closeOnCompletion();
    return cursor;
  }

  /**
   * 刷新批处理语句，真正执行批处理。
   *
   * 这是 BatchExecutor 的核心方法：
   * 1. 遍历所有缓存的 Statement
   * 2. 调用 executeBatch() 执行批处理
   * 3. 处理主键生成
   * 4. 清空缓存
   *
   * @param isRollback 是否是回滚操作
   * @return 批处理结果列表
   * @throws SQLException SQL 异常
   */
  @Override
  public List<BatchResult> doFlushStatements(boolean isRollback) throws SQLException {
    try {
      List<BatchResult> results = new ArrayList<>();
      // 如果是回滚，直接返回空列表
      if (isRollback) {
        return Collections.emptyList();
      }

      // 遍历所有 Statement，执行批处理
      for (int i = 0, n = statementList.size(); i < n; i++) {
        Statement stmt = statementList.get(i);
        applyTransactionTimeout(stmt);
        BatchResult batchResult = batchResultList.get(i);
        try {
          // 执行批处理，设置更新计数
          batchResult.setUpdateCounts(stmt.executeBatch());
          MappedStatement ms = batchResult.getMappedStatement();
          List<Object> parameterObjects = batchResult.getParameterObjects();
          KeyGenerator keyGenerator = ms.getKeyGenerator();
          // 处理主键生成
          if (Jdbc3KeyGenerator.class.equals(keyGenerator.getClass())) {
            Jdbc3KeyGenerator jdbc3KeyGenerator = (Jdbc3KeyGenerator) keyGenerator;
            jdbc3KeyGenerator.processBatch(ms, stmt, parameterObjects);
          } else if (!NoKeyGenerator.class.equals(keyGenerator.getClass())) { // issue #141
            // 非 JDBC3 方式的主键生成，逐个处理
            for (Object parameter : parameterObjects) {
              keyGenerator.processAfter(this, ms, stmt, parameter);
            }
          }
          // 关闭 Statement 以关闭游标 #1109
          closeStatement(stmt);
        } catch (BatchUpdateException e) {
          // 批处理异常处理
          StringBuilder message = new StringBuilder();
          message.append(batchResult.getMappedStatement().getId()).append(" (batch index #").append(i + 1).append(")")
              .append(" failed.");
          if (i > 0) {
            message.append(" ").append(i)
                .append(" prior sub executor(s) completed successfully, but will be rolled back.");
          }
          throw new BatchExecutorException(message.toString(), e, results, batchResult);
        }
        results.add(batchResult);
      }
      return results;
    } finally {
      // 清空缓存
      for (Statement stmt : statementList) {
        closeStatement(stmt);
      }
      currentSql = null;
      statementList.clear();
      batchResultList.clear();
    }
  }

}
