/*
 *    Copyright 2009-2022 the original author or authors.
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

import java.sql.Connection;

/**
 * 从连接或数据源创建 {@link SqlSession} 的工厂接口。
 *
 * SqlSessionFactory 是 MyBatis 的核心工厂类，负责创建 SqlSession 实例。
 * 通常在应用启动时创建一次，然后在整个应用生命周期中共享。
 *
 * @author Clinton Begin
 */
public interface SqlSessionFactory {

  /**
   * 打开一个新的 SqlSession，使用默认配置。
   *
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession();

  /**
   * 打开一个新的 SqlSession，指定是否自动提交。
   *
   * @param autoCommit 是否自动提交事务
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(boolean autoCommit);

  /**
   * 打开一个新的 SqlSession，使用现有的数据库连接。
   *
   * @param connection 已存在的数据库连接
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(Connection connection);

  /**
   * 打开一个新的 SqlSession，指定事务隔离级别。
   *
   * @param level 事务隔离级别
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(TransactionIsolationLevel level);

  /**
   * 打开一个新的 SqlSession，指定执行器类型。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(ExecutorType execType);

  /**
   * 打开一个新的 SqlSession，指定执行器类型和是否自动提交。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param autoCommit 是否自动提交事务
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(ExecutorType execType, boolean autoCommit);

  /**
   * 打开一个新的 SqlSession，指定执行器类型和事务隔离级别。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param level 事务隔离级别
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(ExecutorType execType, TransactionIsolationLevel level);

  /**
   * 打开一个新的 SqlSession，指定执行器类型和现有连接。
   *
   * @param execType 执行器类型（SIMPLE, REUSE, BATCH）
   * @param connection 已存在的数据库连接
   * @return 一个新的 SqlSession 实例
   */
  SqlSession openSession(ExecutorType execType, Connection connection);

  /**
   * 获取 MyBatis 配置对象。
   *
   * @return Configuration 配置对象，包含所有 MyBatis 配置信息
   */
  Configuration getConfiguration();

}
