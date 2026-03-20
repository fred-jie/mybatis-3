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

import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.builder.BuilderException;
import org.apache.ibatis.logging.Log;
import org.apache.ibatis.logging.LogFactory;
import org.apache.ibatis.reflection.ParamNameUtil;
import org.apache.ibatis.session.Configuration;

/**
 * 结果映射，定义数据库结果集如何映射到 Java 对象。
 *
 * ResultMap 是 MyBatis 中最强大的特性之一，对应 XML 中的 &lt;resultMap&gt; 标签。
 * 它定义了如何将 JDBC ResultSet 中的列映射到 Java 对象的属性。
 *
 * 主要功能：
 * 1. 简单的列到属性映射
 * 2. 复杂的关联映射（一对一、一对多）
 * 3. 嵌套查询（N+1 查询）
 * 4. 嵌套结果映射（JOIN 查询后分解）
 * 5. 鉴别器（Discriminator）- 继承关系映射
 * 6. 构造器注入
 * 7. 自动映射
 *
 * @author Clinton Begin
 */
public class ResultMap {
  private Configuration configuration;

  /** ResultMap 的唯一标识符 */
  private String id;
  /** 映射的目标 Java 类型 */
  private Class<?> type;
  /** 所有的结果映射列表 */
  private List<ResultMapping> resultMappings;
  /** ID 列的结果映射列表（用于区分不同对象） */
  private List<ResultMapping> idResultMappings;
  /** 构造器参数的结果映射列表 */
  private List<ResultMapping> constructorResultMappings;
  /** 属性的结果映射列表（非构造器） */
  private List<ResultMapping> propertyResultMappings;
  /** 所有映射的列名集合（大写） */
  private Set<String> mappedColumns;
  /** 所有映射的属性名集合 */
  private Set<String> mappedProperties;
  /** 鉴别器（用于处理继承关系） */
  private Discriminator discriminator;
  /** 是否包含嵌套的 ResultMap */
  private boolean hasNestedResultMaps;
  /** 是否包含嵌套的查询 */
  private boolean hasNestedQueries;
  /** 是否启用自动映射 */
  private Boolean autoMapping;

  /**
   * 私有构造函数，禁用直接实例化。
   * 必须使用 Builder 来创建 ResultMap。
   */
  private ResultMap() {
  }

  /**
   * ResultMap 构建器，使用建造者模式创建不可变的 ResultMap。
   */
  public static class Builder {
    private static final Log log = LogFactory.getLog(Builder.class);

    /** 要构建的 ResultMap 实例 */
    private final ResultMap resultMap = new ResultMap();

    /**
     * 构造函数，初始化 ResultMap 的必填字段。
     *
     * @param configuration MyBatis 配置对象
     * @param id ResultMap 的唯一标识符
     * @param type 映射的目标 Java 类型
     * @param resultMappings 结果映射列表
     */
    public Builder(Configuration configuration, String id, Class<?> type, List<ResultMapping> resultMappings) {
      this(configuration, id, type, resultMappings, null);
    }

    /**
     * 构造函数，初始化 ResultMap 的必填字段和自动映射配置。
     *
     * @param configuration MyBatis 配置对象
     * @param id ResultMap 的唯一标识符
     * @param type 映射的目标 Java 类型
     * @param resultMappings 结果映射列表
     * @param autoMapping 是否启用自动映射
     */
    public Builder(Configuration configuration, String id, Class<?> type, List<ResultMapping> resultMappings,
        Boolean autoMapping) {
      resultMap.configuration = configuration;
      resultMap.id = id;
      resultMap.type = type;
      resultMap.resultMappings = resultMappings;
      resultMap.autoMapping = autoMapping;
    }

    /**
     * 设置鉴别器。
     *
     * @param discriminator 鉴别器
     * @return Builder
     */
    public Builder discriminator(Discriminator discriminator) {
      resultMap.discriminator = discriminator;
      return this;
    }

    /**
     * 获取映射的目标 Java 类型。
     *
     * @return 目标 Java 类型
     */
    public Class<?> type() {
      return resultMap.type;
    }

    /**
     * 构建 ResultMap 对象。
     * 会进行各种初始化和验证：
     * 1. 初始化 mappedColumns 和 mappedProperties 集合
     * 2. 分类 resultMappings 到不同的列表（id/constructor/property）
     * 3. 查找并验证构造器参数
     * 4. 将所有集合设置为不可修改
     *
     * @return ResultMap 对象
     */
    public ResultMap build() {
      if (resultMap.id == null) {
        throw new IllegalArgumentException("ResultMaps must have an id");
      }
      // 初始化集合
      resultMap.mappedColumns = new HashSet<>();
      resultMap.mappedProperties = new HashSet<>();
      resultMap.idResultMappings = new ArrayList<>();
      resultMap.constructorResultMappings = new ArrayList<>();
      resultMap.propertyResultMappings = new ArrayList<>();
      final List<String> constructorArgNames = new ArrayList<>();

      // 遍历所有结果映射，进行分类
      for (ResultMapping resultMapping : resultMap.resultMappings) {
        // 检查是否包含嵌套查询
        resultMap.hasNestedQueries = resultMap.hasNestedQueries || resultMapping.getNestedQueryId() != null;
        // 检查是否包含嵌套 ResultMap（且没有指定 resultSet）
        resultMap.hasNestedResultMaps = resultMap.hasNestedResultMaps
            || resultMapping.getNestedResultMapId() != null && resultMapping.getResultSet() == null;
        // 收集列名
        final String column = resultMapping.getColumn();
        if (column != null) {
          resultMap.mappedColumns.add(column.toUpperCase(Locale.ENGLISH));
        } else if (resultMapping.isCompositeResult()) {
          // 如果是复合结果，收集复合结果中的列名
          for (ResultMapping compositeResultMapping : resultMapping.getComposites()) {
            final String compositeColumn = compositeResultMapping.getColumn();
            if (compositeColumn != null) {
              resultMap.mappedColumns.add(compositeColumn.toUpperCase(Locale.ENGLISH));
            }
          }
        }
        // 收集属性名
        final String property = resultMapping.getProperty();
        if (property != null) {
          resultMap.mappedProperties.add(property);
        }
        // 分类到构造器参数或属性
        if (resultMapping.getFlags().contains(ResultFlag.CONSTRUCTOR)) {
          resultMap.constructorResultMappings.add(resultMapping);
          if (resultMapping.getProperty() != null) {
            constructorArgNames.add(resultMapping.getProperty());
          }
        } else {
          resultMap.propertyResultMappings.add(resultMapping);
        }
        // 收集 ID 列映射
        if (resultMapping.getFlags().contains(ResultFlag.ID)) {
          resultMap.idResultMappings.add(resultMapping);
        }
      }

      // 如果没有显式标记 ID 列，则使用所有列作为 ID
      if (resultMap.idResultMappings.isEmpty()) {
        resultMap.idResultMappings.addAll(resultMap.resultMappings);
      }

      // 处理构造器参数：查找匹配的构造器
      if (!constructorArgNames.isEmpty()) {
        final List<String> actualArgNames = argNamesOfMatchingConstructor(constructorArgNames);
        if (actualArgNames == null) {
          throw new BuilderException("Error in result map '" + resultMap.id + "'. Failed to find a constructor in '"
              + resultMap.getType().getName() + "' with arg names " + constructorArgNames
              + ". Note that 'javaType' is required when there is no writable property with the same name ('name' is optional, BTW). There might be more info in debug log.");
        }
        // 按照构造器参数顺序对构造器结果映射进行排序
        resultMap.constructorResultMappings.sort((o1, o2) -> {
          int paramIdx1 = actualArgNames.indexOf(o1.getProperty());
          int paramIdx2 = actualArgNames.indexOf(o2.getProperty());
          return paramIdx1 - paramIdx2;
        });
      }

      // 将所有集合设置为不可修改，保证线程安全
      resultMap.resultMappings = Collections.unmodifiableList(resultMap.resultMappings);
      resultMap.idResultMappings = Collections.unmodifiableList(resultMap.idResultMappings);
      resultMap.constructorResultMappings = Collections.unmodifiableList(resultMap.constructorResultMappings);
      resultMap.propertyResultMappings = Collections.unmodifiableList(resultMap.propertyResultMappings);
      resultMap.mappedColumns = Collections.unmodifiableSet(resultMap.mappedColumns);
      return resultMap;
    }

    /**
     * 查找匹配的构造器，参数名必须匹配。
     *
     * @param constructorArgNames 构造器参数名列表
     * @return 实际的构造器参数名列表，如果找不到匹配的构造器返回 null
     */
    private List<String> argNamesOfMatchingConstructor(List<String> constructorArgNames) {
      Constructor<?>[] constructors = resultMap.type.getDeclaredConstructors();
      for (Constructor<?> constructor : constructors) {
        Class<?>[] paramTypes = constructor.getParameterTypes();
        // 参数数量必须匹配
        if (constructorArgNames.size() == paramTypes.length) {
          List<String> paramNames = getArgNames(constructor);
          // 参数名必须全部包含且类型匹配
          if (constructorArgNames.containsAll(paramNames)
              && argTypesMatch(constructorArgNames, paramTypes, paramNames)) {
            return paramNames;
          }
        }
      }
      return null;
    }

    /**
     * 验证构造器参数类型是否匹配。
     *
     * @param constructorArgNames 构造器参数名列表
     * @param paramTypes 构造器参数类型数组
     * @param paramNames 构造器参数名列表
     * @return 类型是否匹配
     */
    private boolean argTypesMatch(final List<String> constructorArgNames, Class<?>[] paramTypes,
        List<String> paramNames) {
      for (int i = 0; i < constructorArgNames.size(); i++) {
        Class<?> actualType = paramTypes[paramNames.indexOf(constructorArgNames.get(i))];
        Class<?> specifiedType = resultMap.constructorResultMappings.get(i).getJavaType();
        if (!actualType.equals(specifiedType)) {
          if (log.isDebugEnabled()) {
            log.debug("While building result map '" + resultMap.id + "', found a constructor with arg names "
                + constructorArgNames + ", but the type of '" + constructorArgNames.get(i)
                + "' did not match. Specified: [" + specifiedType.getName() + "] Declared: [" + actualType.getName()
                + "]");
          }
          return false;
        }
      }
      return true;
    }

    /**
     * 获取构造器的参数名列表。
     * 优先使用 @Param 注解，其次使用实际参数名（如果启用）。
     *
     * @param constructor 构造器
     * @return 参数名列表
     */
    private List<String> getArgNames(Constructor<?> constructor) {
      List<String> paramNames = new ArrayList<>();
      List<String> actualParamNames = null;
      final Annotation[][] paramAnnotations = constructor.getParameterAnnotations();
      int paramCount = paramAnnotations.length;
      for (int paramIndex = 0; paramIndex < paramCount; paramIndex++) {
        String name = null;
        // 优先使用 @Param 注解
        for (Annotation annotation : paramAnnotations[paramIndex]) {
          if (annotation instanceof Param) {
            name = ((Param) annotation).value();
            break;
          }
        }
        // 其次尝试使用实际参数名
        if (name == null && resultMap.configuration.isUseActualParamName()) {
          if (actualParamNames == null) {
            actualParamNames = ParamNameUtil.getParamNames(constructor);
          }
          if (actualParamNames.size() > paramIndex) {
            name = actualParamNames.get(paramIndex);
          }
        }
        // 最后使用默认名称 arg0, arg1, ...
        paramNames.add(name != null ? name : "arg" + paramIndex);
      }
      return paramNames;
    }
  }

  /**
   * 获取 ResultMap 的唯一标识符。
   *
   * @return ResultMap ID
   */
  public String getId() {
    return id;
  }

  /**
   * 是否包含嵌套的 ResultMap。
   *
   * @return 是否包含嵌套的 ResultMap
   */
  public boolean hasNestedResultMaps() {
    return hasNestedResultMaps;
  }

  /**
   * 是否包含嵌套的查询。
   *
   * @return 是否包含嵌套的查询
   */
  public boolean hasNestedQueries() {
    return hasNestedQueries;
  }

  /**
   * 获取映射的目标 Java 类型。
   *
   * @return 目标 Java 类型
   */
  public Class<?> getType() {
    return type;
  }

  /**
   * 获取所有结果映射列表。
   *
   * @return 结果映射列表
   */
  public List<ResultMapping> getResultMappings() {
    return resultMappings;
  }

  /**
   * 获取构造器参数的结果映射列表。
   *
   * @return 构造器参数的结果映射列表
   */
  public List<ResultMapping> getConstructorResultMappings() {
    return constructorResultMappings;
  }

  /**
   * 获取属性的结果映射列表（非构造器）。
   *
   * @return 属性的结果映射列表
   */
  public List<ResultMapping> getPropertyResultMappings() {
    return propertyResultMappings;
  }

  /**
   * 获取 ID 列的结果映射列表。
   *
   * @return ID 列的结果映射列表
   */
  public List<ResultMapping> getIdResultMappings() {
    return idResultMappings;
  }

  /**
   * 获取所有映射的列名集合（大写）。
   *
   * @return 映射的列名集合
   */
  public Set<String> getMappedColumns() {
    return mappedColumns;
  }

  /**
   * 获取所有映射的属性名集合。
   *
   * @return 映射的属性名集合
   */
  public Set<String> getMappedProperties() {
    return mappedProperties;
  }

  /**
   * 获取鉴别器。
   *
   * @return 鉴别器
   */
  public Discriminator getDiscriminator() {
    return discriminator;
  }

  /**
   * 强制标记为包含嵌套 ResultMap。
   * 用于某些特殊情况需要显式标记。
   */
  public void forceNestedResultMaps() {
    hasNestedResultMaps = true;
  }

  /**
   * 获取是否启用自动映射。
   *
   * @return 是否启用自动映射
   */
  public Boolean getAutoMapping() {
    return autoMapping;
  }

}
