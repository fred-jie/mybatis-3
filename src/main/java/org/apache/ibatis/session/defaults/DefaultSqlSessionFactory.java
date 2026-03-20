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

import java.sql.Connection;
import java.sql.SQLException;

import org.apache.ibatis.exceptions.ExceptionFactory;
import org.apache.ibatis.executor.ErrorContext;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.TransactionIsolationLevel;
import org.apache.ibatis.transaction.Transaction;
import org.apache.ibatis.transaction.TransactionFactory;
import org.apache.ibatis.transaction.managed.ManagedTransactionFactory;

/**
 * SqlSessionFactory 的默认实现。
 *
 * 负责根据配置创建 DefaultSqlSession 实例。
 * 可以从数据源或现有连接创建 SqlSession。
 *
 * @author Clinton Begin
 */
public class DefaultSqlSessionFactory implements SqlSessionFactory {

  /** MyBatis 全局配置对象，包含所有配置信息 */
  private final Configuration configuration;

  /**
   * 构造函数，使用给定的配置对象创建 DefaultSqlSessionFactory。
   *
   * @param configuration MyBatis 配置对象
   */
  public DefaultSqlSessionFactory(Configuration configuration) {
    this.configuration = configuration;
  }

  /**
   * 打开一个新的 SqlSession，使用默认配置。
   *
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession() {
    return openSessionFromDataSource(configuration.getDefaultExecutorType(), null, false);
  }

  /**
   * 打开一个新的 SqlSession，指定是否自动提交。
   *
   * @param autoCommit 是否自动提交事务
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(boolean autoCommit) {
    return openSessionFromDataSource(configuration.getDefaultExecutorType(), null, autoCommit);
  }

  /**
   * 打开一个新的 SqlSession，指定执行器类型。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(ExecutorType execType) {
    return openSessionFromDataSource(execType, null, false);
  }

  /**
   * 打开一个新的 SqlSession，指定事务隔离级别。
   *
   * @param level 事务隔离级别
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(TransactionIsolationLevel level) {
    return openSessionFromDataSource(configuration.getDefaultExecutorType(), level, false);
  }

  /**
   * 打开一个新的 SqlSession，指定执行器类型和事务隔离级别。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param level 事务隔离级别
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(ExecutorType execType, TransactionIsolationLevel level) {
    return openSessionFromDataSource(execType, level, false);
  }

  /**
   * 打开一个新的 SqlSession，指定执行器类型和是否自动提交。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param autoCommit 是否自动提交事务
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(ExecutorType execType, boolean autoCommit) {
    return openSessionFromDataSource(execType, null, autoCommit);
  }

  /**
   * 打开一个新的 SqlSession，使用现有的数据库连接。
   *
   * @param connection 已存在的数据库连接
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(Connection connection) {
    return openSessionFromConnection(configuration.getDefaultExecutorType(), connection);
  }

  /**
   * 打开一个新的 SqlSession，指定执行器类型和现有连接。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param connection 已存在的数据库连接
   * @return 一个新的 DefaultSqlSession 实例
   */
  @Override
  public SqlSession openSession(ExecutorType execType, Connection connection) {
    return openSessionFromConnection(execType, connection);
  }

  /**
   * 获取 MyBatis 配置对象。
   *
   * @return Configuration 配置对象
   */
  @Override
  public Configuration getConfiguration() {
    return configuration;
  }

  /**
   * 从数据源打开一个新的 SqlSession。
   * 这是创建 SqlSession 的核心方法，会创建事务、执行器等核心组件。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param level 事务隔离级别，可以为 null
   * @param autoCommit 是否自动提交事务
   * @return 一个新的 DefaultSqlSession 实例
   */
  private SqlSession openSessionFromDataSource(ExecutorType execType, TransactionIsolationLevel level,
      boolean autoCommit) {
    Transaction tx = null;
    try {
      // 获取环境配置（包含数据源和事务工厂）
      final Environment environment = configuration.getEnvironment();
      // 从环境中获取事务工厂
      final TransactionFactory transactionFactory = getTransactionFactoryFromEnvironment(environment);
      // 创建事务对象
      tx = transactionFactory.newTransaction(environment.getDataSource(), level, autoCommit);
      // 创建执行器（Executor 是 SQL 执行的核心组件）
      final Executor executor = configuration.newExecutor(tx, execType);
      // 创建并返回 DefaultSqlSession
      return new DefaultSqlSession(configuration, executor, autoCommit);
    } catch (Exception e) {
      // 出现异常时关闭事务（可能已经获取了连接）
      closeTransaction(tx);
      throw ExceptionFactory.wrapException("Error opening session.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 从现有连接打开一个新的 SqlSession。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param connection 已存在的数据库连接
   * @return 一个新的 DefaultSqlSession 实例
   */
  private SqlSession openSessionFromConnection(ExecutorType execType, Connection connection) {
    try {
      boolean autoCommit;
      try {
        // 尝试从连接获取自动提交设置
        autoCommit = connection.getAutoCommit();
      } catch (SQLException e) {
        // 如果获取失败，默认设置为 true，因为大多数驱动或数据库不支持事务
        autoCommit = true;
      }
      // 获取环境配置
      final Environment environment = configuration.getEnvironment();
      // 获取事务工厂
      final TransactionFactory transactionFactory = getTransactionFactoryFromEnvironment(environment);
      // 基于现有连接创建事务
      final Transaction tx = transactionFactory.newTransaction(connection);
      // 创建执行器
      final Executor executor = configuration.newExecutor(tx, execType);
      // 创建并返回 DefaultSqlSession
      return new DefaultSqlSession(configuration, executor, autoCommit);
    } catch (Exception e) {
      throw ExceptionFactory.wrapException("Error opening session.  Cause: " + e, e);
    } finally {
      // 重置错误上下文
      ErrorContext.instance().reset();
    }
  }

  /**
   * 从环境中获取事务工厂。
   * 如果环境中没有配置事务工厂，则返回 ManagedTransactionFactory。
   *
   * @param environment 环境配置对象
   * @return 事务工厂
   */
  private TransactionFactory getTransactionFactoryFromEnvironment(Environment environment) {
    if (environment == null || environment.getTransactionFactory() == null) {
      // 如果环境为空或没有事务工厂，使用 ManagedTransactionFactory（容器管理事务）
      return new ManagedTransactionFactory();
    }
    return environment.getTransactionFactory();
  }

  /**
   * 关闭事务，释放连接资源。
   *
   * @param tx 要关闭的事务对象
   */
  private void closeTransaction(Transaction tx) {
    if (tx != null) {
      try {
        tx.close();
      } catch (SQLException ignore) {
        // 故意忽略，优先保留之前的异常
      }
    }
  }

}
