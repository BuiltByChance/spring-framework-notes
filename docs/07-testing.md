# 07 · 用 TestContext 验证配置与事务边界

假设库存告警规则是“余量低于阈值时提醒”。直接构造对象可以验证大小比较；若要确认部署时选用的属性值、实际注入的 Bean 或事务结束后的数据，就需要相应的 Spring 上下文。本章分别观察注入的值、上下文的对象身份和数据库里的行数。[官方文档 · 集成测试](https://docs.spring.io/spring-framework/reference/testing/integration.html)

## 测试属性怎样进入业务对象

`@SpringJUnitConfig` 将 JUnit Jupiter 的 Spring 扩展与上下文配置合在一起。配置方法通过 `@Value("${stock.alert-threshold:2}")` 取得阈值并构造 `StockAlert`。测试类用 `@TestPropertySource` 提供值 `4`，再通过 `@Autowired` 取出容器实际创建的对象。在阈值两侧各选一个输入，才能同时检查属性注入与比较边界。[Java 配置](https://docs.spring.io/spring-framework/reference/testing/testcontext-framework/ctx-management/javaconfig.html) · [测试属性源](https://docs.spring.io/spring-framework/reference/testing/testcontext-framework/ctx-management/property-sources.html)

```shell
mvn "-Dtest=TestContextTest#injectsConfiguredThreshold" test
```

**预期**　注入阈值为 `4`。剩余 `3` 件触发告警，剩余 `4` 件时告警关闭。[测试源码](../src/test/java/study/spring/testing/TestContextTest.java#L57)

## 两个测试类什么时候复用同一容器

TestContext 在同一个 JVM 中按合并后的配置缓存上下文。配置类、活动 Profile、测试属性等都参与确定缓存键。示例用两个不同的测试类引用相同配置，再与覆盖阈值的测试类比较，因此你可以单独运行该实验，无须依赖其它测试先执行。[官方文档 · 上下文缓存与缓存键](https://docs.spring.io/spring-framework/reference/testing/testcontext-framework/ctx-management/caching.html)

```shell
mvn "-Dtest=TestContextTest#sharesContextForMatchingConfiguration" test
```

**预期**　前两个上下文满足 `assertSame`，告警阈值取默认值 `2`。添加测试属性的上下文有独立身份，其中的 `StockAlert` 与当前测试注入的对象相同。这也解释了为什么在单例 Bean 中保留可变数据可能影响其它测试。[测试源码](../src/test/java/study/spring/testing/TestContextTest.java#L70)

## 怎样观察到测试事务已经回滚

测试方法上的 `@Transactional` 由测试执行监听器处理。测试上下文提供事务管理器，本例的 `@Sql` 数据准备和方法体内的 JDBC 写入都加入同一测试事务。直接在事务中查询只能看到当下的状态；调用 `TestTransaction.end()` 可先按当前回滚标志结束事务，再发起一次查询核对结果。[测试事务](https://docs.spring.io/spring-framework/reference/testing/testcontext-framework/tx.html) · [执行 SQL 脚本与语句](https://docs.spring.io/spring-framework/reference/testing/testcontext-framework/executing-sql.html)

```shell
mvn "-Dtest=TestContextTest#rollsBackFixtureAndWrite" test
```

**预期**　`@Sql` 插入编号 7，方法体再插入 8，行数依次为 `1 → 2`。测试断言默认回滚标志为真，主动结束事务后行数为 `0`。[表结构](../src/test/resources/testing/schema.sql) · [测试源码](../src/test/java/study/spring/testing/TestContextTest.java#L87)

### 合上笔记后回答

| 问题 | 核对答案 |
| --- | --- |
| 测试期望阈值为 4，怎样验证配置真的生效？ | 从上下文取得业务 Bean，读取阈值，再用 3 和 4 验证边界。 |
| 测试类不同，为什么会看到同一份单例状态？ | 相同的上下文配置可以命中同一个 JVM 内的缓存条目。 |
| 怎样验证服务自己提交了写入？ | 让测试处于业务事务之外，待服务返回后查询数据库。第 09 章使用这种方式。 |
