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
package org.apache.ibatis.binding;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.ibatis.annotations.Flush;
import org.apache.ibatis.annotations.MapKey;
import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.mapping.StatementType;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.ParamNameResolver;
import org.apache.ibatis.reflection.TypeParameterResolver;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.session.SqlSession;

/**
 * Mapper 方法的封装类，负责执行 Mapper 接口方法对应的 SQL 操作。
 *
 * MapperMethod 是连接 Mapper 接口方法和 SqlSession 的桥梁。
 * 它解析 Mapper 接口方法的信息，然后根据方法签名调用 SqlSession 的相应方法。
 *
 * 主要职责：
 * 1. 解析 SQL 命令类型（INSERT/UPDATE/DELETE/SELECT）
 * 2. 解析方法签名（返回类型、参数类型等）
 * 3. 根据命令类型和返回类型选择合适的执行方式
 * 4. 转换参数和结果类型
 *
 * @author Clinton Begin
 * @author Eduardo Macarron
 * @author Lasse Voss
 * @author Kazuki Shimizu
 */
public class MapperMethod {

  /** SQL 命令对象，包含 SQL 语句的名称和类型 */
  private final SqlCommand command;
  /** 方法签名对象，包含方法的返回类型、参数信息等 */
  private final MethodSignature method;

  /**
   * 构造函数。
   *
   * @param mapperInterface Mapper 接口的 Class 对象
   * @param method Mapper 接口中的方法
   * @param config MyBatis 配置对象
   */
  public MapperMethod(Class<?> mapperInterface, Method method, Configuration config) {
    this.command = new SqlCommand(config, mapperInterface, method);
    this.method = new MethodSignature(config, mapperInterface, method);
  }

  /**
   * 执行 Mapper 方法。
   * 根据 SQL 命令类型和方法返回类型，调用 SqlSession 的相应方法。
   *
   * @param sqlSession SqlSession 对象
   * @param args 方法参数
   * @return 执行结果
   */
  public Object execute(SqlSession sqlSession, Object[] args) {
    Object result;
    // 根据 SQL 命令类型执行不同的操作
    switch (command.getType()) {
      case INSERT: {
        // 插入操作：转换参数，调用 SqlSession.insert()
        Object param = method.convertArgsToSqlCommandParam(args);
        result = rowCountResult(sqlSession.insert(command.getName(), param));
        break;
      }
      case UPDATE: {
        // 更新操作：转换参数，调用 SqlSession.update()
        Object param = method.convertArgsToSqlCommandParam(args);
        result = rowCountResult(sqlSession.update(command.getName(), param));
        break;
      }
      case DELETE: {
        // 删除操作：转换参数，调用 SqlSession.delete()
        Object param = method.convertArgsToSqlCommandParam(args);
        result = rowCountResult(sqlSession.delete(command.getName(), param));
        break;
      }
      case SELECT:
        // 查询操作：根据返回类型选择不同的执行方式
        if (method.returnsVoid() && method.hasResultHandler()) {
          // 返回 void 且有 ResultHandler 参数：使用 ResultHandler 处理结果
          executeWithResultHandler(sqlSession, args);
          result = null;
        } else if (method.returnsMany()) {
          // 返回集合或数组：调用 selectList
          result = executeForMany(sqlSession, args);
        } else if (method.returnsMap()) {
          // 返回 Map：调用 selectMap
          result = executeForMap(sqlSession, args);
        } else if (method.returnsCursor()) {
          // 返回 Cursor：调用 selectCursor
          result = executeForCursor(sqlSession, args);
        } else {
          // 返回单个对象：调用 selectOne
          Object param = method.convertArgsToSqlCommandParam(args);
          result = sqlSession.selectOne(command.getName(), param);
          // 如果返回类型是 Optional，包装为 Optional
          if (method.returnsOptional() && (result == null || !method.getReturnType().equals(result.getClass()))) {
            result = Optional.ofNullable(result);
          }
        }
        break;
      case FLUSH:
        // 刷新批处理语句
        result = sqlSession.flushStatements();
        break;
      default:
        throw new BindingException("Unknown execution method for: " + command.getName());
    }
    // 如果原始类型返回 null，抛出异常（原始类型不能为 null）
    if (result == null && method.getReturnType().isPrimitive() && !method.returnsVoid()) {
      throw new BindingException("Mapper method '" + command.getName()
          + "' attempted to return null from a method with a primitive return type (" + method.getReturnType() + ").");
    }
    return result;
  }

  /**
   * 处理插入/更新/删除操作的返回结果（受影响的行数）。
   * 根据方法返回类型将行数转换为相应的类型。
   *
   * @param rowCount 受影响的行数
   * @return 转换后的结果
   */
  private Object rowCountResult(int rowCount) {
    final Object result;
    if (method.returnsVoid()) {
      // 返回 void：返回 null
      result = null;
    } else if (Integer.class.equals(method.getReturnType()) || Integer.TYPE.equals(method.getReturnType())) {
      // 返回 Integer 或 int：直接返回行数
      result = rowCount;
    } else if (Long.class.equals(method.getReturnType()) || Long.TYPE.equals(method.getReturnType())) {
      // 返回 Long 或 long：转换为 long
      result = (long) rowCount;
    } else if (Boolean.class.equals(method.getReturnType()) || Boolean.TYPE.equals(method.getReturnType())) {
      // 返回 Boolean 或 boolean：行数 > 0 返回 true
      result = rowCount > 0;
    } else {
      throw new BindingException(
          "Mapper method '" + command.getName() + "' has an unsupported return type: " + method.getReturnType());
    }
    return result;
  }

  /**
   * 使用 ResultHandler 执行查询。
   * 适用于需要自定义处理结果集的场景。
   *
   * @param sqlSession SqlSession 对象
   * @param args 方法参数
   */
  private void executeWithResultHandler(SqlSession sqlSession, Object[] args) {
    MappedStatement ms = sqlSession.getConfiguration().getMappedStatement(command.getName());
    // 验证：非存储过程必须有 resultType 或 resultMap
    if (!StatementType.CALLABLE.equals(ms.getStatementType())
        && void.class.equals(ms.getResultMaps().get(0).getType())) {
      throw new BindingException(
          "method " + command.getName() + " needs either a @ResultMap annotation, a @ResultType annotation,"
              + " or a resultType attribute in XML so a ResultHandler can be used as a parameter.");
    }
    Object param = method.convertArgsToSqlCommandParam(args);
    if (method.hasRowBounds()) {
      // 有分页参数：带 RowBounds 调用
      RowBounds rowBounds = method.extractRowBounds(args);
      sqlSession.select(command.getName(), param, rowBounds, method.extractResultHandler(args));
    } else {
      // 无分页参数：直接调用
      sqlSession.select(command.getName(), param, method.extractResultHandler(args));
    }
  }

  /**
   * 执行返回多个结果的查询（集合或数组）。
   *
   * @param sqlSession SqlSession 对象
   * @param args 方法参数
   * @param <E> 结果元素的类型
   * @return 查询结果
   */
  private <E> Object executeForMany(SqlSession sqlSession, Object[] args) {
    List<E> result;
    Object param = method.convertArgsToSqlCommandParam(args);
    if (method.hasRowBounds()) {
      // 有分页参数
      RowBounds rowBounds = method.extractRowBounds(args);
      result = sqlSession.selectList(command.getName(), param, rowBounds);
    } else {
      // 无分页参数
      result = sqlSession.selectList(command.getName(), param);
    }
    // issue #510：支持集合和数组返回类型
    if (!method.getReturnType().isAssignableFrom(result.getClass())) {
      if (method.getReturnType().isArray()) {
        // 返回类型是数组：转换为数组
        return convertToArray(result);
      }
      // 返回类型是集合：转换为声明的集合类型
      return convertToDeclaredCollection(sqlSession.getConfiguration(), result);
    }
    return result;
  }

  /**
   * 执行返回 Cursor 的查询。
   * Cursor 支持惰性遍历大数据集。
   *
   * @param sqlSession SqlSession 对象
   * @param args 方法参数
   * @param <T> Cursor 元素的类型
   * @return Cursor 对象
   */
  private <T> Cursor<T> executeForCursor(SqlSession sqlSession, Object[] args) {
    Cursor<T> result;
    Object param = method.convertArgsToSqlCommandParam(args);
    if (method.hasRowBounds()) {
      RowBounds rowBounds = method.extractRowBounds(args);
      result = sqlSession.selectCursor(command.getName(), param, rowBounds);
    } else {
      result = sqlSession.selectCursor(command.getName(), param);
    }
    return result;
  }

  /**
   * 将 List 转换为声明的集合类型。
   * 使用 ObjectFactory 创建目标集合实例。
   *
   * @param config MyBatis 配置对象
   * @param list 源 List
   * @param <E> 元素类型
   * @return 目标集合对象
   */
  private <E> Object convertToDeclaredCollection(Configuration config, List<E> list) {
    // 使用 ObjectFactory 创建目标集合实例
    Object collection = config.getObjectFactory().create(method.getReturnType());
    MetaObject metaObject = config.newMetaObject(collection);
    // 将所有元素添加到目标集合
    metaObject.addAll(list);
    return collection;
  }

  /**
   * 将 List 转换为数组。
   *
   * @param list 源 List
   * @param <E> 元素类型
   * @return 数组对象
   */
  @SuppressWarnings("unchecked")
  private <E> Object convertToArray(List<E> list) {
    Class<?> arrayComponentType = method.getReturnType().getComponentType();
    Object array = Array.newInstance(arrayComponentType, list.size());
    if (!arrayComponentType.isPrimitive()) {
      // 非原始类型数组：直接使用 toArray
      return list.toArray((E[]) array);
    }
    // 原始类型数组：逐个设置元素
    for (int i = 0; i < list.size(); i++) {
      Array.set(array, i, list.get(i));
    }
    return array;
  }

  /**
   * 执行返回 Map 的查询。
   *
   * @param sqlSession SqlSession 对象
   * @param args 方法参数
   * @param <K> Map 键的类型
   * @param <V> Map 值的类型
   * @return Map 对象
   */
  private <K, V> Map<K, V> executeForMap(SqlSession sqlSession, Object[] args) {
    Map<K, V> result;
    Object param = method.convertArgsToSqlCommandParam(args);
    if (method.hasRowBounds()) {
      RowBounds rowBounds = method.extractRowBounds(args);
      result = sqlSession.selectMap(command.getName(), param, method.getMapKey(), rowBounds);
    } else {
      result = sqlSession.selectMap(command.getName(), param, method.getMapKey());
    }
    return result;
  }

  /**
   * 参数 Map，严格的 Map 实现。
   * 当获取不存在的键时，会抛出 BindingException 而不是返回 null。
   */
  public static class ParamMap<V> extends HashMap<String, V> {

    private static final long serialVersionUID = -2212268410512043556L;

    @Override
    public V get(Object key) {
      if (!super.containsKey(key)) {
        throw new BindingException("Parameter '" + key + "' not found. Available parameters are " + keySet());
      }
      return super.get(key);
    }

  }

  /**
   * SQL 命令信息。
   * 封装了 SQL 语句的名称（statement ID）和类型（INSERT/UPDATE/DELETE/SELECT）。
   */
  public static class SqlCommand {

    /** MappedStatement 的 ID（namespace + id） */
    private final String name;
    /** SQL 命令类型（INSERT/UPDATE/DELETE/SELECT/FLUSH） */
    private final SqlCommandType type;

    /**
     * 构造函数，解析 SQL 命令信息。
     *
     * @param configuration MyBatis 配置对象
     * @param mapperInterface Mapper 接口的 Class 对象
     * @param method Mapper 接口中的方法
     */
    public SqlCommand(Configuration configuration, Class<?> mapperInterface, Method method) {
      final String methodName = method.getName();
      final Class<?> declaringClass = method.getDeclaringClass();
      // 解析 MappedStatement
      MappedStatement ms = resolveMappedStatement(mapperInterface, methodName, declaringClass, configuration);
      if (ms == null) {
        // 找不到 MappedStatement，检查是否是 @Flush 方法
        if (method.getAnnotation(Flush.class) == null) {
          throw new BindingException(
              "Invalid bound statement (not found): " + mapperInterface.getName() + "." + methodName);
        }
        // @Flush 方法：类型为 FLUSH
        name = null;
        type = SqlCommandType.FLUSH;
      } else {
        // 找到 MappedStatement：获取 ID 和类型
        name = ms.getId();
        type = ms.getSqlCommandType();
        if (type == SqlCommandType.UNKNOWN) {
          throw new BindingException("Unknown execution method for: " + name);
        }
      }
    }

    /**
     * 获取 SQL 语句的名称（MappedStatement ID）。
     *
     * @return SQL 语句名称
     */
    public String getName() {
      return name;
    }

    /**
     * 获取 SQL 命令类型。
     *
     * @return SQL 命令类型
     */
    public SqlCommandType getType() {
      return type;
    }

    /**
     * 解析 MappedStatement。
     * 支持从接口继承层次中查找。
     *
     * @param mapperInterface Mapper 接口的 Class 对象
     * @param methodName 方法名
     * @param declaringClass 方法声明的类
     * @param configuration MyBatis 配置对象
     * @return MappedStatement 对象，如果找不到返回 null
     */
    private MappedStatement resolveMappedStatement(Class<?> mapperInterface, String methodName, Class<?> declaringClass,
        Configuration configuration) {
      // 首先尝试直接用接口名 + 方法名查找
      String statementId = mapperInterface.getName() + "." + methodName;
      if (configuration.hasStatement(statementId)) {
        return configuration.getMappedStatement(statementId);
      }
      // 已经到了声明方法的接口，不再继续查找
      if (mapperInterface.equals(declaringClass)) {
        return null;
      }
      // 递归查找父接口
      for (Class<?> superInterface : mapperInterface.getInterfaces()) {
        if (declaringClass.isAssignableFrom(superInterface)) {
          MappedStatement ms = resolveMappedStatement(superInterface, methodName, declaringClass, configuration);
          if (ms != null) {
            return ms;
          }
        }
      }
      return null;
    }
  }

  /**
   * 方法签名信息。
   * 封装了 Mapper 方法的返回类型、参数类型等信息。
   */
  public static class MethodSignature {

    /** 是否返回集合或数组 */
    private final boolean returnsMany;
    /** 是否返回 Map */
    private final boolean returnsMap;
    /** 是否返回 void */
    private final boolean returnsVoid;
    /** 是否返回 Cursor */
    private final boolean returnsCursor;
    /** 是否返回 Optional */
    private final boolean returnsOptional;
    /** 返回类型 */
    private final Class<?> returnType;
    /** Map 的键（@MapKey 注解的值） */
    private final String mapKey;
    /** ResultHandler 参数的索引位置 */
    private final Integer resultHandlerIndex;
    /** RowBounds 参数的索引位置 */
    private final Integer rowBoundsIndex;
    /** 参数名解析器 */
    private final ParamNameResolver paramNameResolver;

    /**
     * 构造函数，解析方法签名信息。
     *
     * @param configuration MyBatis 配置对象
     * @param mapperInterface Mapper 接口的 Class 对象
     * @param method Mapper 接口中的方法
     */
    public MethodSignature(Configuration configuration, Class<?> mapperInterface, Method method) {
      // 解析返回类型（处理泛型）
      Type resolvedReturnType = TypeParameterResolver.resolveReturnType(method, mapperInterface);
      if (resolvedReturnType instanceof Class<?>) {
        this.returnType = (Class<?>) resolvedReturnType;
      } else if (resolvedReturnType instanceof ParameterizedType) {
        this.returnType = (Class<?>) ((ParameterizedType) resolvedReturnType).getRawType();
      } else {
        this.returnType = method.getReturnType();
      }
      // 解析各种返回类型标记
      this.returnsVoid = void.class.equals(this.returnType);
      this.returnsMany = configuration.getObjectFactory().isCollection(this.returnType) || this.returnType.isArray();
      this.returnsCursor = Cursor.class.equals(this.returnType);
      this.returnsOptional = Optional.class.equals(this.returnType);
      // 解析 @MapKey 注解
      this.mapKey = getMapKey(method);
      this.returnsMap = this.mapKey != null;
      // 查找特殊参数（RowBounds 和 ResultHandler）的位置
      this.rowBoundsIndex = getUniqueParamIndex(method, RowBounds.class);
      this.resultHandlerIndex = getUniqueParamIndex(method, ResultHandler.class);
      // 创建参数名解析器
      this.paramNameResolver = new ParamNameResolver(configuration, method);
    }

    /**
     * 将方法参数转换为 SQL 命令参数。
     *
     * @param args 方法参数
     * @return SQL 命令参数
     */
    public Object convertArgsToSqlCommandParam(Object[] args) {
      return paramNameResolver.getNamedParams(args);
    }

    /**
     * 是否有 RowBounds 参数。
     *
     * @return 是否有 RowBounds 参数
     */
    public boolean hasRowBounds() {
      return rowBoundsIndex != null;
    }

    /**
     * 从参数数组中提取 RowBounds。
     *
     * @param args 方法参数
     * @return RowBounds 对象
     */
    public RowBounds extractRowBounds(Object[] args) {
      return hasRowBounds() ? (RowBounds) args[rowBoundsIndex] : null;
    }

    /**
     * 是否有 ResultHandler 参数。
     *
     * @return 是否有 ResultHandler 参数
     */
    public boolean hasResultHandler() {
      return resultHandlerIndex != null;
    }

    /**
     * 从参数数组中提取 ResultHandler。
     *
     * @param args 方法参数
     * @return ResultHandler 对象
     */
    public ResultHandler extractResultHandler(Object[] args) {
      return hasResultHandler() ? (ResultHandler) args[resultHandlerIndex] : null;
    }

    /**
     * 获取返回类型。
     *
     * @return 返回类型
     */
    public Class<?> getReturnType() {
      return returnType;
    }

    /**
     * 是否返回集合或数组。
     *
     * @return 是否返回集合或数组
     */
    public boolean returnsMany() {
      return returnsMany;
    }

    /**
     * 是否返回 Map。
     *
     * @return 是否返回 Map
     */
    public boolean returnsMap() {
      return returnsMap;
    }

    /**
     * 是否返回 void。
     *
     * @return 是否返回 void
     */
    public boolean returnsVoid() {
      return returnsVoid;
    }

    /**
     * 是否返回 Cursor。
     *
     * @return 是否返回 Cursor
     */
    public boolean returnsCursor() {
      return returnsCursor;
    }

    /**
     * 返回类型是否是 {@code java.util.Optional}。
     *
     * @return 如果返回类型是 {@code java.util.Optional} 返回 {@code true}
     *
     * @since 3.5.0
     */
    public boolean returnsOptional() {
      return returnsOptional;
    }

    /**
     * 获取指定类型的唯一参数索引。
     * 如果有多个同类型参数，抛出异常。
     *
     * @param method 方法对象
     * @param paramType 参数类型
     * @return 参数索引，如果没有返回 null
     */
    private Integer getUniqueParamIndex(Method method, Class<?> paramType) {
      Integer index = null;
      final Class<?>[] argTypes = method.getParameterTypes();
      for (int i = 0; i < argTypes.length; i++) {
        if (paramType.isAssignableFrom(argTypes[i])) {
          if (index != null) {
            throw new BindingException(
                method.getName() + " cannot have multiple " + paramType.getSimpleName() + " parameters");
          }
          index = i;
        }
      }
      return index;
    }

    /**
     * 获取 Map 的键（@MapKey 注解的值）。
     *
     * @return Map 的键
     */
    public String getMapKey() {
      return mapKey;
    }

    /**
     * 从方法的 @MapKey 注解中获取 Map 的键。
     *
     * @param method 方法对象
     * @return Map 的键，如果没有 @MapKey 注解返回 null
     */
    private String getMapKey(Method method) {
      String mapKey = null;
      if (Map.class.isAssignableFrom(method.getReturnType())) {
        final MapKey mapKeyAnnotation = method.getAnnotation(MapKey.class);
        if (mapKeyAnnotation != null) {
          mapKey = mapKeyAnnotation.value();
        }
      }
      return mapKey;
    }
  }

}
