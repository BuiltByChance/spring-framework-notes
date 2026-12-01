# 03 · Spring AOP：一次库存预留会被记录几次？

库存服务从 10 件商品开始，`reserve(n)` 扣减库存并返回余量。我们想记录每次预留的结果，同时保持库存计算独立。Spring 可以在调用者和库存 Bean 之间放入代理，由代理决定哪些方法执行记录逻辑。读这一章时，先画出调用路径，再预测记录条数。

## 代理对象能赋给什么类型？

`@EnableAspectJAutoProxy` 启用自动代理，配置类将 `Stock` 和标有 `@Aspect` 的 `ReservationTrace` 都注册为 Bean。在本例的默认配置下，`Stock` 实现了 `Inventory`，容器暴露 JDK 动态代理，调用者按 `Inventory` 接口取 Bean。切换为 `proxyTargetClass = true` 后，容器生成 `Stock` 的子类，调用者也可以按实现类取 Bean。子类代理依赖方法覆写，设计这类服务时需留意 `final` 类以及 `final`、`private` 方法的限制。[官方文档 · 代理机制](https://docs.spring.io/spring-framework/reference/7.1/core/aop/proxying.html)

**实验。** 相同的 `reserve(1)` 放进两个全新容器，均返回 `9`。第一个代理通过 `isJdkDynamicProxy` 检查，`instanceof Stock` 为 `false`。第二个代理通过 `isCglibProxy` 检查，并可按 `Stock.class` 取出。[查看两组配置和类型断言](../src/test/java/study/spring/data/AopTest.java#L79)

```shell
mvn "-Dtest=AopTest#proxyTypeFollowsConfiguration" test
```

## 哪个方法触发切面，通知能观察到什么？

切点选择要拦截的执行位置，通知定义匹配后执行的逻辑。本例切点 `execution(* study.spring.data..*.reserve(..))` 选择指定包及子包中名为 `reserve` 的方法，返回类型与参数列表均可匹配。环绕通知在 `proceed()` 前记下入口，在调用返回后读取余量。若目标抛出异常，就记录异常类型并原样抛给调用者。这里需要同时观察结果和异常，因此用一次环绕通知保留完整的调用过程。[官方文档 · 切点](https://docs.spring.io/spring-framework/reference/7.1/core/aop/ataspectj/pointcuts.html) · [官方文档 · 通知](https://docs.spring.io/spring-framework/reference/7.1/core/aop/ataspectj/advice.html)

**实验。** 先预留 2 件，再预留 9 件。第一次返回 `8`，第二次因余量不足抛出 `IllegalArgumentException`。断言检查完整顺序 `[enter, remaining=8, enter, failed=IllegalArgumentException]`，可以同时发现通知漏调目标、遗漏结果以及吞掉异常的问题。[查看环绕通知实验](../src/test/java/study/spring/data/AopTest.java#L94)

```shell
mvn "-Dtest=AopTest#aroundAdviceObservesReturnAndFailure" test
```

## 同类调用为什么漏记？

`reserveTwice(2)` 在实现类内部连续调用两次 `reserve(2)`。外部请求经过代理时，入口方法 `reserveTwice` 没有命中切点。目标对象随后以 `this` 为接收者执行两次预留，这两次调用直接到达目标方法。若两次预留都需要独立记录，可以把编排和单次预留拆成两个 Bean，由编排者通过注入的 `Inventory` 发起调用。[官方文档 · 调用代理与自调用](https://docs.spring.io/spring-framework/reference/7.1/core/aop/proxying.html)

**实验。** `reserveTwice(2)` 后余量为 `6`，记录有 0 条。紧接着从测试直接调用代理的 `reserve(1)`，余量变为 `5`，记录增加为 `[enter, remaining=5]`。这对结果把“业务方法执行了”与“代理观察到了调用”区分开来。[查看自调用实验](../src/test/java/study/spring/data/AopTest.java#L105)

```shell
mvn "-Dtest=AopTest#selfInvocationSkipsAdvice" test
```

## 合上笔记自测

1. 把切点方法名从 `reserve` 改为 `reserveTwice`。一次外部 `reserveTwice(2)` 将生成几组记录？每组对应哪个方法？
2. 保留原切点，把 `reserveTwice` 挪到另一个 Bean，让它通过注入的 `Inventory` 连续预留两次，记录中的两个余量分别是多少？
3. 一个事务注解写在同类内部被调用的方法上。排查注解是否生效时，你先看什么？

<details>
<summary>核对答案</summary>

1. 一组。外部进入 `reserveTwice` 时记录入口与最终余量 `6`。
2. `8` 和 `6`。每次调用都从注入的代理进入。
3. 顺着实际入口画调用路径，确认事务功能已开启、对象来自容器，以及调用是否从外部穿过匹配的代理方法。下一章用落库结果验证这条边界。

</details>

[返回复习目录](../README.md) · [下一章 · JDBC 与事务](04-data-transactions.md)
