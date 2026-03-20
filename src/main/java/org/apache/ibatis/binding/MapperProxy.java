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

import java.io.Serializable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodHandles.Lookup;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;

import org.apache.ibatis.reflection.ExceptionUtil;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.util.MapUtil;

/**
 * Mapper 接口的动态代理调用处理器。
 *
 * MapperProxy 是 MyBatis 动态代理机制的核心类。
 * 当你调用 sqlSession.getMapper(UserMapper.class) 时，
 * MyBatis 会创建一个实现了 UserMapper 接口的动态代理对象，
 * 而这个代理对象的调用处理器就是 MapperProxy。
 *
 * 工作原理：
 * 1. 当调用 Mapper 接口的方法时，实际调用的是 MapperProxy.invoke()
 * 2. MapperProxy 找到对应的 MapperMethod
 * 3. MapperMethod 执行 SQL 并返回结果
 *
 * @author Clinton Begin
 * @author Eduardo Macarron
 */
public class MapperProxy<T> implements InvocationHandler, Serializable {

  private static final long serialVersionUID = -4724728412955527868L;
  /** 允许的访问修饰符（private/protected/package/public） */
  private static final int ALLOWED_MODES = MethodHandles.Lookup.PRIVATE | MethodHandles.Lookup.PROTECTED
      | MethodHandles.Lookup.PACKAGE | MethodHandles.Lookup.PUBLIC;
  /** Lookup 构造器，用于 Java 8 支持 */
  private static final Constructor<Lookup> lookupConstructor;
  /** privateLookupIn 方法，用于 Java 9+ 支持 */
  private static final Method privateLookupInMethod;
  /** SqlSession 对象，实际执行 SQL 的对象 */
  private final SqlSession sqlSession;
  /** Mapper 接口的 Class 对象 */
  private final Class<T> mapperInterface;
  /** 方法缓存，缓存 Method 到 MapperMethodInvoker 的映射，提高性能 */
  private final Map<Method, MapperMethodInvoker> methodCache;

  /**
   * 构造函数。
   *
   * @param sqlSession SqlSession 对象
   * @param mapperInterface Mapper 接口的 Class 对象
   * @param methodCache 方法缓存
   */
  public MapperProxy(SqlSession sqlSession, Class<T> mapperInterface, Map<Method, MapperMethodInvoker> methodCache) {
    this.sqlSession = sqlSession;
    this.mapperInterface = mapperInterface;
    this.methodCache = methodCache;
  }

  /**
   * 静态初始化块，用于初始化 Java 8 和 Java 9+ 不同的 MethodHandle 支持。
   * 这是为了兼容不同版本的 JDK。
   */
  static {
    Method privateLookupIn;
    try {
      // 尝试获取 Java 9+ 的 privateLookupIn 方法
      privateLookupIn = MethodHandles.class.getMethod("privateLookupIn", Class.class, MethodHandles.Lookup.class);
    } catch (NoSuchMethodException e) {
      // Java 8 中没有这个方法
      privateLookupIn = null;
    }
    privateLookupInMethod = privateLookupIn;

    Constructor<Lookup> lookup = null;
    if (privateLookupInMethod == null) {
      // JDK 1.8，使用 Lookup 的私有构造器
      try {
        lookup = MethodHandles.Lookup.class.getDeclaredConstructor(Class.class, int.class);
        lookup.setAccessible(true);
      } catch (NoSuchMethodException e) {
        throw new IllegalStateException(
            "There is neither 'privateLookupIn(Class, Lookup)' nor 'Lookup(Class, int)' method in java.lang.invoke.MethodHandles.",
            e);
      } catch (Exception e) {
        lookup = null;
      }
    }
    lookupConstructor = lookup;
  }

  /**
   * 动态代理的核心方法。
   * 当调用 Mapper 接口的任何方法时，都会先经过这个方法。
   *
   * @param proxy 代理对象
   * @param method 被调用的方法
   * @param args 方法参数
   * @return 方法执行结果
   * @throws Throwable 异常
   */
  @Override
  public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
    try {
      // 如果是 Object 类的方法（如 equals、hashCode、toString），直接调用
      if (Object.class.equals(method.getDeclaringClass())) {
        return method.invoke(this, args);
      }
      // 否则，获取缓存的方法调用器并执行
      return cachedInvoker(method).invoke(proxy, method, args, sqlSession);
    } catch (Throwable t) {
      // 解包异常，去掉代理层的包装
      throw ExceptionUtil.unwrapThrowable(t);
    }
  }

  /**
   * 获取缓存的方法调用器。
   * 如果缓存中没有，则创建一个新的并放入缓存。
   *
   * @param method 方法对象
   * @return 方法调用器
   * @throws Throwable 异常
   */
  private MapperMethodInvoker cachedInvoker(Method method) throws Throwable {
    try {
      // 使用 MapUtil.computeIfAbsent 保证线程安全
      return MapUtil.computeIfAbsent(methodCache, method, m -> {
        // 如果不是默认方法（default method），创建普通方法调用器
        if (!m.isDefault()) {
          return new PlainMethodInvoker(new MapperMethod(mapperInterface, method, sqlSession.getConfiguration()));
        }
        // 如果是接口默认方法，需要特殊处理
        try {
          if (privateLookupInMethod == null) {
            // Java 8 的方式
            return new DefaultMethodInvoker(getMethodHandleJava8(method));
          }
          // Java 9+ 的方式
          return new DefaultMethodInvoker(getMethodHandleJava9(method));
        } catch (IllegalAccessException | InstantiationException | InvocationTargetException
            | NoSuchMethodException e) {
          throw new RuntimeException(e);
        }
      });
    } catch (RuntimeException re) {
      Throwable cause = re.getCause();
      throw cause == null ? re : cause;
    }
  }

  /**
   * Java 9+ 方式获取 MethodHandle，用于调用接口默认方法。
   *
   * @param method 方法对象
   * @return MethodHandle 对象
   */
  private MethodHandle getMethodHandleJava9(Method method)
      throws NoSuchMethodException, IllegalAccessException, InvocationTargetException {
    final Class<?> declaringClass = method.getDeclaringClass();
    return ((Lookup) privateLookupInMethod.invoke(null, declaringClass, MethodHandles.lookup())).findSpecial(
        declaringClass, method.getName(), MethodType.methodType(method.getReturnType(), method.getParameterTypes()),
        declaringClass);
  }

  /**
   * Java 8 方式获取 MethodHandle，用于调用接口默认方法。
   *
   * @param method 方法对象
   * @return MethodHandle 对象
   */
  private MethodHandle getMethodHandleJava8(Method method)
      throws IllegalAccessException, InstantiationException, InvocationTargetException {
    final Class<?> declaringClass = method.getDeclaringClass();
    return lookupConstructor.newInstance(declaringClass, ALLOWED_MODES).unreflectSpecial(method, declaringClass);
  }

  /**
   * 方法调用器接口。
   * 用于抽象不同类型方法的调用方式。
   */
  interface MapperMethodInvoker {
    /**
     * 执行方法调用。
     *
     * @param proxy 代理对象
     * @param method 被调用的方法
     * @param args 方法参数
     * @param sqlSession SqlSession 对象
     * @return 执行结果
     * @throws Throwable 异常
     */
    Object invoke(Object proxy, Method method, Object[] args, SqlSession sqlSession) throws Throwable;
  }

  /**
   * 普通方法调用器。
   * 用于调用 Mapper 接口中定义的数据库操作方法。
   */
  private static class PlainMethodInvoker implements MapperMethodInvoker {
    /** MapperMethod 对象，封装了 SQL 执行逻辑 */
    private final MapperMethod mapperMethod;

    /**
     * 构造函数。
     *
     * @param mapperMethod MapperMethod 对象
     */
    public PlainMethodInvoker(MapperMethod mapperMethod) {
      this.mapperMethod = mapperMethod;
    }

    /**
     * 执行方法调用。
     * 委托给 MapperMethod.execute() 执行实际的 SQL 操作。
     *
     * @param proxy 代理对象
     * @param method 被调用的方法
     * @param args 方法参数
     * @param sqlSession SqlSession 对象
     * @return 执行结果
     * @throws Throwable 异常
     */
    @Override
    public Object invoke(Object proxy, Method method, Object[] args, SqlSession sqlSession) throws Throwable {
      return mapperMethod.execute(sqlSession, args);
    }
  }

  /**
   * 默认方法调用器。
   * 用于调用 Java 8+ 接口中的默认方法（default method）。
   */
  private static class DefaultMethodInvoker implements MapperMethodInvoker {
    /** MethodHandle 对象，用于调用默认方法 */
    private final MethodHandle methodHandle;

    /**
     * 构造函数。
     *
     * @param methodHandle MethodHandle 对象
     */
    public DefaultMethodInvoker(MethodHandle methodHandle) {
      this.methodHandle = methodHandle;
    }

    /**
     * 执行默认方法调用。
     * 使用 MethodHandle 直接调用接口的默认方法。
     *
     * @param proxy 代理对象
     * @param method 被调用的方法
     * @param args 方法参数
     * @param sqlSession SqlSession 对象（未使用）
     * @return 执行结果
     * @throws Throwable 异常
     */
    @Override
    public Object invoke(Object proxy, Method method, Object[] args, SqlSession sqlSession) throws Throwable {
      return methodHandle.bindTo(proxy).invokeWithArguments(args);
    }
  }
}
