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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.property.PropertyTokenizer;
import org.apache.ibatis.session.Configuration;

/**
 * 绑定的 SQL，包含实际可执行的 SQL 和参数映射信息。
 *
 * BoundSql 是从 SqlSource 处理完所有动态内容后得到的实际 SQL 字符串。
 * 它是 MyBatis 中最终传给 JDBC 的 SQL 的封装。
 *
 * 主要包含：
 * 1. SQL 语句 - 可能包含 "?" 占位符
 * 2. 参数映射列表 - 有序的参数映射，包含每个参数的详细信息
 * 3. 参数对象 - 用户传入的原始参数对象
 * 4. 附加参数 - 动态 SQL（如 foreach、bind）生成的额外参数
 *
 * @author Clinton Begin
 */
public class BoundSql {

  /** 实际的 SQL 语句，可能包含 ? 占位符 */
  private final String sql;
  /** 参数映射列表，按 SQL 中 ? 的顺序排列 */
  private final List<ParameterMapping> parameterMappings;
  /** 用户传入的原始参数对象 */
  private final Object parameterObject;
  /** 附加参数（动态 SQL 生成的，如 foreach 中的 item、index） */
  private final Map<String, Object> additionalParameters;
  /** 附加参数的元对象，用于方便地访问附加参数 */
  private final MetaObject metaParameters;

  /**
   * 构造函数。
   *
   * @param configuration MyBatis 配置对象
   * @param sql SQL 语句
   * @param parameterMappings 参数映射列表
   * @param parameterObject 参数对象
   */
  public BoundSql(Configuration configuration, String sql, List<ParameterMapping> parameterMappings,
      Object parameterObject) {
    this.sql = sql;
    this.parameterMappings = parameterMappings;
    this.parameterObject = parameterObject;
    this.additionalParameters = new HashMap<>();
    // 创建附加参数的元对象
    this.metaParameters = configuration.newMetaObject(additionalParameters);
  }

  /**
   * 获取 SQL 语句。
   *
   * @return SQL 语句
   */
  public String getSql() {
    return sql;
  }

  /**
   * 获取参数映射列表。
   *
   * @return 参数映射列表
   */
  public List<ParameterMapping> getParameterMappings() {
    return parameterMappings;
  }

  /**
   * 获取参数对象。
   *
   * @return 参数对象
   */
  public Object getParameterObject() {
    return parameterObject;
  }

  /**
   * 判断是否存在指定名称的附加参数。
   *
   * @param name 参数名
   * @return 是否存在该附加参数
   */
  public boolean hasAdditionalParameter(String name) {
    // 使用 PropertyTokenizer 处理属性名（如 "item.id"）
    String paramName = new PropertyTokenizer(name).getName();
    return additionalParameters.containsKey(paramName);
  }

  /**
   * 设置附加参数。
   * 通常由动态 SQL 标签（如 &lt;foreach&gt;、&lt;bind&gt;）调用。
   *
   * @param name 参数名
   * @param value 参数值
   */
  public void setAdditionalParameter(String name, Object value) {
    // 通过元对象设置参数，支持嵌套属性
    metaParameters.setValue(name, value);
  }

  /**
   * 获取附加参数。
   *
   * @param name 参数名
   * @return 参数值
   */
  public Object getAdditionalParameter(String name) {
    // 通过元对象获取参数，支持嵌套属性
    return metaParameters.getValue(name);
  }

  /**
   * 获取所有附加参数。
   *
   * @return 附加参数 Map
   */
  public Map<String, Object> getAdditionalParameters() {
    return additionalParameters;
  }
}
