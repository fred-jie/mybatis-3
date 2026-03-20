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
package org.apache.ibatis.mapping;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.ibatis.cache.Cache;
import org.apache.ibatis.executor.keygen.Jdbc3KeyGenerator;
import org.apache.ibatis.executor.keygen.KeyGenerator;
import org.apache.ibatis.executor.keygen.NoKeyGenerator;
import org.apache.ibatis.logging.Log;
import org.apache.ibatis.logging.LogFactory;
import org.apache.ibatis.scripting.LanguageDriver;
import org.apache.ibatis.session.Configuration;

/**
 * 映射语句，MyBatis 中最核心的类之一。
 *
 * MappedStatement 代表一个完整的映射语句（来自 XML 或注解），
 * 包含了执行 SQL 所需的所有信息。
 *
 * 每个 &lt;select&gt;、&lt;insert&gt;、&lt;update&gt;、&lt;delete&gt; 标签
 * 或对应的注解方法，都会被解析成一个 MappedStatement 对象，
 * 并存储在 Configuration 的 mappedStatements 集合中。
 *
 * 主要包含的信息：
 * - SQL 语句（SqlSource）
 * - SQL 命令类型（INSERT/UPDATE/DELETE/SELECT）
 * - Statement 类型（STATEMENT/PREPARED/CALLABLE）
 * - 参数映射（ParameterMap）
 * - 结果映射（ResultMap）
 * - 缓存配置（Cache）
 * - 主键生成策略（KeyGenerator）
 * - 等等...
 *
 * @author Clinton Begin
 */
public final class MappedStatement {

  /** 资源文件路径（XML 文件路径） */
  private String resource;
  /** MyBatis 配置对象 */
  private Configuration configuration;
  /** 语句的唯一标识符（namespace + id） */
  private String id;
  /** JDBC fetchSize，用于控制批量从数据库获取的行数 */
  private Integer fetchSize;
  /** JDBC 超时时间（秒） */
  private Integer timeout;
  /** Statement 类型（STATEMENT/PREPARED/CALLABLE） */
  private StatementType statementType;
  /** ResultSet 类型（FORWARD_ONLY/SCROLL_INSENSITIVE/SCROLL_SENSITIVE） */
  private ResultSetType resultSetType;
  /** SQL 源，用于获取 BoundSql（包含 SQL 和参数映射） */
  private SqlSource sqlSource;
  /** 二级缓存（可选） */
  private Cache cache;
  /** 参数映射（已废弃，现在使用内联参数映射） */
  private ParameterMap parameterMap;
  /** 结果映射列表 */
  private List<ResultMap> resultMaps;
  /** 是否需要在执行前清空缓存 */
  private boolean flushCacheRequired;
  /** 是否使用二级缓存 */
  private boolean useCache;
  /** 结果是否需要排序（适用于嵌套结果映射） */
  private boolean resultOrdered;
  /** SQL 命令类型（INSERT/UPDATE/DELETE/SELECT/FLUSH） */
  private SqlCommandType sqlCommandType;
  /** 主键生成器 */
  private KeyGenerator keyGenerator;
  /** 主键属性名（多个用逗号分隔） */
  private String[] keyProperties;
  /** 主键列名（多个用逗号分隔） */
  private String[] keyColumns;
  /** 是否包含嵌套的结果映射 */
  private boolean hasNestedResultMaps;
  /** 数据库厂商标识 */
  private String databaseId;
  /** 语句日志对象 */
  private Log statementLog;
  /** 语言驱动（用于解析动态 SQL） */
  private LanguageDriver lang;
  /** 多结果集名称（用于存储过程返回多个结果集） */
  private String[] resultSets;
  /** 查询是否是脏查询（即使是 SELECT 也会修改数据，应该清空缓存） */
  private boolean dirtySelect;

  /**
   * 私有构造函数，禁用直接实例化。
   * 必须使用 Builder 来创建 MappedStatement。
   */
  MappedStatement() {
    // constructor disabled
  }

  /**
   * MappedStatement 构建器，使用建造者模式创建不可变的 MappedStatement。
   *
   * MappedStatement 是一个不可变类，所有属性都通过 Builder 设置。
   */
  public static class Builder {
    /** 要构建的 MappedStatement 实例 */
    private final MappedStatement mappedStatement = new MappedStatement();

    /**
     * 构造函数，初始化 MappedStatement 的必填字段。
     *
     * @param configuration MyBatis 配置对象
     * @param id 语句的唯一标识符
     * @param sqlSource SQL 源
     * @param sqlCommandType SQL 命令类型
     */
    public Builder(Configuration configuration, String id, SqlSource sqlSource, SqlCommandType sqlCommandType) {
      mappedStatement.configuration = configuration;
      mappedStatement.id = id;
      mappedStatement.sqlSource = sqlSource;
      // 默认使用 PREPARED Statement
      mappedStatement.statementType = StatementType.PREPARED;
      // 默认 ResultSet 类型
      mappedStatement.resultSetType = ResultSetType.DEFAULT;
      // 默认参数映射
      mappedStatement.parameterMap = new ParameterMap.Builder(configuration, "defaultParameterMap", null,
          new ArrayList<>()).build();
      // 空的结果映射列表
      mappedStatement.resultMaps = new ArrayList<>();
      mappedStatement.sqlCommandType = sqlCommandType;
      // 如果全局启用了 useGeneratedKeys 且是 INSERT 语句，默认使用 Jdbc3KeyGenerator
      mappedStatement.keyGenerator = configuration.isUseGeneratedKeys() && SqlCommandType.INSERT.equals(sqlCommandType)
          ? Jdbc3KeyGenerator.INSTANCE : NoKeyGenerator.INSTANCE;
      // 初始化日志对象
      String logId = id;
      if (configuration.getLogPrefix() != null) {
        logId = configuration.getLogPrefix() + id;
      }
      mappedStatement.statementLog = LogFactory.getLog(logId);
      // 使用默认的语言驱动
      mappedStatement.lang = configuration.getDefaultScriptingLanguageInstance();
    }

    /**
     * 设置资源文件路径。
     *
     * @param resource 资源文件路径
     * @return Builder
     */
    public Builder resource(String resource) {
      mappedStatement.resource = resource;
      return this;
    }

    /**
     * 获取语句 ID。
     *
     * @return 语句 ID
     */
    public String id() {
      return mappedStatement.id;
    }

    /**
     * 设置参数映射。
     *
     * @param parameterMap 参数映射
     * @return Builder
     */
    public Builder parameterMap(ParameterMap parameterMap) {
      mappedStatement.parameterMap = parameterMap;
      return this;
    }

    /**
     * 设置结果映射列表。
     * 同时会检查是否包含嵌套的结果映射。
     *
     * @param resultMaps 结果映射列表
     * @return Builder
     */
    public Builder resultMaps(List<ResultMap> resultMaps) {
      mappedStatement.resultMaps = resultMaps;
      // 检查是否包含嵌套的结果映射
      for (ResultMap resultMap : resultMaps) {
        mappedStatement.hasNestedResultMaps = mappedStatement.hasNestedResultMaps || resultMap.hasNestedResultMaps();
      }
      return this;
    }

    /**
     * 设置 fetchSize。
     *
     * @param fetchSize JDBC fetchSize
     * @return Builder
     */
    public Builder fetchSize(Integer fetchSize) {
      mappedStatement.fetchSize = fetchSize;
      return this;
    }

    /**
     * 设置超时时间。
     *
     * @param timeout 超时时间（秒）
     * @return Builder
     */
    public Builder timeout(Integer timeout) {
      mappedStatement.timeout = timeout;
      return this;
    }

    /**
     * 设置 Statement 类型。
     *
     * @param statementType Statement 类型
     * @return Builder
     */
    public Builder statementType(StatementType statementType) {
      mappedStatement.statementType = statementType;
      return this;
    }

    /**
     * 设置 ResultSet 类型。
     *
     * @param resultSetType ResultSet 类型
     * @return Builder
     */
    public Builder resultSetType(ResultSetType resultSetType) {
      mappedStatement.resultSetType = resultSetType == null ? ResultSetType.DEFAULT : resultSetType;
      return this;
    }

    /**
     * 设置二级缓存。
     *
     * @param cache 缓存对象
     * @return Builder
     */
    public Builder cache(Cache cache) {
      mappedStatement.cache = cache;
      return this;
    }

    /**
     * 设置是否需要清空缓存。
     *
     * @param flushCacheRequired 是否需要清空缓存
     * @return Builder
     */
    public Builder flushCacheRequired(boolean flushCacheRequired) {
      mappedStatement.flushCacheRequired = flushCacheRequired;
      return this;
    }

    /**
     * 设置是否使用二级缓存。
     *
     * @param useCache 是否使用二级缓存
     * @return Builder
     */
    public Builder useCache(boolean useCache) {
      mappedStatement.useCache = useCache;
      return this;
    }

    /**
     * 设置结果是否需要排序。
     *
     * @param resultOrdered 结果是否需要排序
     * @return Builder
     */
    public Builder resultOrdered(boolean resultOrdered) {
      mappedStatement.resultOrdered = resultOrdered;
      return this;
    }

    /**
     * 设置主键生成器。
     *
     * @param keyGenerator 主键生成器
     * @return Builder
     */
    public Builder keyGenerator(KeyGenerator keyGenerator) {
      mappedStatement.keyGenerator = keyGenerator;
      return this;
    }

    /**
     * 设置主键属性名（多个用逗号分隔）。
     *
     * @param keyProperty 主键属性名
     * @return Builder
     */
    public Builder keyProperty(String keyProperty) {
      mappedStatement.keyProperties = delimitedStringToArray(keyProperty);
      return this;
    }

    /**
     * 设置主键列名（多个用逗号分隔）。
     *
     * @param keyColumn 主键列名
     * @return Builder
     */
    public Builder keyColumn(String keyColumn) {
      mappedStatement.keyColumns = delimitedStringToArray(keyColumn);
      return this;
    }

    /**
     * 设置数据库厂商标识。
     *
     * @param databaseId 数据库厂商标识
     * @return Builder
     */
    public Builder databaseId(String databaseId) {
      mappedStatement.databaseId = databaseId;
      return this;
    }

    /**
     * 设置语言驱动。
     *
     * @param driver 语言驱动
     * @return Builder
     */
    public Builder lang(LanguageDriver driver) {
      mappedStatement.lang = driver;
      return this;
    }

    /**
     * 设置多结果集名称。
     *
     * @param resultSet 结果集名称（多个用逗号分隔）
     * @return Builder
     */
    public Builder resultSets(String resultSet) {
      mappedStatement.resultSets = delimitedStringToArray(resultSet);
      return this;
    }

    /**
     * 设置是否是脏查询。
     *
     * @param dirtySelect 是否是脏查询
     * @return Builder
     */
    public Builder dirtySelect(boolean dirtySelect) {
      mappedStatement.dirtySelect = dirtySelect;
      return this;
    }

    /**
     * 设置多结果集名称（拼写错误的版本，已废弃）。
     *
     * @param resultSet 结果集名称
     * @return Builder
     * @deprecated Use {@link #resultSets}
     */
    @Deprecated
    public Builder resulSets(String resultSet) {
      mappedStatement.resultSets = delimitedStringToArray(resultSet);
      return this;
    }

    /**
     * 构建 MappedStatement 对象。
     * 会进行必要的断言检查，并将 resultMaps 设置为不可修改的列表。
     *
     * @return MappedStatement 对象
     */
    public MappedStatement build() {
      assert mappedStatement.configuration != null;
      assert mappedStatement.id != null;
      assert mappedStatement.sqlSource != null;
      assert mappedStatement.lang != null;
      // 将结果映射列表设置为不可修改
      mappedStatement.resultMaps = Collections.unmodifiableList(mappedStatement.resultMaps);
      return mappedStatement;
    }
  }

  /**
   * 获取主键生成器。
   *
   * @return 主键生成器
   */
  public KeyGenerator getKeyGenerator() {
    return keyGenerator;
  }

  /**
   * 获取 SQL 命令类型。
   *
   * @return SQL 命令类型
   */
  public SqlCommandType getSqlCommandType() {
    return sqlCommandType;
  }

  /**
   * 获取资源文件路径。
   *
   * @return 资源文件路径
   */
  public String getResource() {
    return resource;
  }

  /**
   * 获取配置对象。
   *
   * @return 配置对象
   */
  public Configuration getConfiguration() {
    return configuration;
  }

  /**
   * 获取语句 ID。
   *
   * @return 语句 ID
   */
  public String getId() {
    return id;
  }

  /**
   * 是否包含嵌套的结果映射。
   *
   * @return 是否包含嵌套的结果映射
   */
  public boolean hasNestedResultMaps() {
    return hasNestedResultMaps;
  }

  /**
   * 获取 fetchSize。
   *
   * @return fetchSize
   */
  public Integer getFetchSize() {
    return fetchSize;
  }

  /**
   * 获取超时时间。
   *
   * @return 超时时间（秒）
   */
  public Integer getTimeout() {
    return timeout;
  }

  /**
   * 获取 Statement 类型。
   *
   * @return Statement 类型
   */
  public StatementType getStatementType() {
    return statementType;
  }

  /**
   * 获取 ResultSet 类型。
   *
   * @return ResultSet 类型
   */
  public ResultSetType getResultSetType() {
    return resultSetType;
  }

  /**
   * 获取 SQL 源。
   *
   * @return SQL 源
   */
  public SqlSource getSqlSource() {
    return sqlSource;
  }

  /**
   * 获取参数映射。
   *
   * @return 参数映射
   */
  public ParameterMap getParameterMap() {
    return parameterMap;
  }

  /**
   * 获取结果映射列表。
   *
   * @return 结果映射列表
   */
  public List<ResultMap> getResultMaps() {
    return resultMaps;
  }

  /**
   * 获取二级缓存。
   *
   * @return 缓存对象
   */
  public Cache getCache() {
    return cache;
  }

  /**
   * 是否需要在执行前清空缓存。
   *
   * @return 是否需要清空缓存
   */
  public boolean isFlushCacheRequired() {
    return flushCacheRequired;
  }

  /**
   * 是否使用二级缓存。
   *
   * @return 是否使用二级缓存
   */
  public boolean isUseCache() {
    return useCache;
  }

  /**
   * 结果是否需要排序。
   *
   * @return 结果是否需要排序
   */
  public boolean isResultOrdered() {
    return resultOrdered;
  }

  /**
   * 获取数据库厂商标识。
   *
   * @return 数据库厂商标识
   */
  public String getDatabaseId() {
    return databaseId;
  }

  /**
   * 获取主键属性名数组。
   *
   * @return 主键属性名数组
   */
  public String[] getKeyProperties() {
    return keyProperties;
  }

  /**
   * 获取主键列名数组。
   *
   * @return 主键列名数组
   */
  public String[] getKeyColumns() {
    return keyColumns;
  }

  /**
   * 获取语句日志对象。
   *
   * @return 日志对象
   */
  public Log getStatementLog() {
    return statementLog;
  }

  /**
   * 获取语言驱动。
   *
   * @return 语言驱动
   */
  public LanguageDriver getLang() {
    return lang;
  }

  /**
   * 获取多结果集名称数组。
   *
   * @return 结果集名称数组
   */
  public String[] getResultSets() {
    return resultSets;
  }

  /**
   * 是否是脏查询。
   * 脏查询是指即使是 SELECT 语句也会修改数据，此时应该清空缓存。
   *
   * @return 是否是脏查询
   */
  public boolean isDirtySelect() {
    return dirtySelect;
  }

  /**
   * 获取多结果集名称数组（拼写错误的版本，已废弃）。
   *
   * @return 结果集名称数组
   * @deprecated Use {@link #getResultSets()}
   */
  @Deprecated
  public String[] getResulSets() {
    return resultSets;
  }

  /**
   * 获取 BoundSql 对象。
   * BoundSql 包含了实际执行的 SQL 语句和参数映射信息。
   *
   * @param parameterObject 参数对象
   * @return BoundSql 对象
   */
  public BoundSql getBoundSql(Object parameterObject) {
    // 从 SqlSource 获取 BoundSql
    BoundSql boundSql = sqlSource.getBoundSql(parameterObject);
    // 如果 BoundSql 中没有参数映射，使用默认的 parameterMap
    List<ParameterMapping> parameterMappings = boundSql.getParameterMappings();
    if (parameterMappings == null || parameterMappings.isEmpty()) {
      boundSql = new BoundSql(configuration, boundSql.getSql(), parameterMap.getParameterMappings(), parameterObject);
    }

    // 检查参数映射中的嵌套结果映射（issue #30）
    for (ParameterMapping pm : boundSql.getParameterMappings()) {
      String rmId = pm.getResultMapId();
      if (rmId != null) {
        ResultMap rm = configuration.getResultMap(rmId);
        if (rm != null) {
          // 如果参数引用的 ResultMap 包含嵌套映射，则标记此 MappedStatement 也包含嵌套映射
          hasNestedResultMaps |= rm.hasNestedResultMaps();
        }
      }
    }

    return boundSql;
  }

  /**
   * 将逗号分隔的字符串转换为数组。
   *
   * @param in 逗号分隔的字符串
   * @return 字符串数组，如果输入为空返回 null
   */
  private static String[] delimitedStringToArray(String in) {
    if (in == null || in.trim().length() == 0) {
      return null;
    }
    return in.split(",");
  }

}
