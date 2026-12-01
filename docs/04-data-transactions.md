# 04 · JDBC 与事务：订单失败后，哪些行还在？

下单会先插入订单，再扣减库存。只剩 1 支笔时来了一个买 2 支的请求：插入订单的 SQL 能成功，扣减库存却更新了 0 行。服务应当如何让两步一起撤销？如果这次尝试还写了审计记录，审计又应当跟着哪一次事务提交？

每个用例都会新建独立的 H2 内存数据库。初始商品 `pen` 库存为 `3`，订单表和审计表均为空。测试在服务返回或抛出后重新查询数据库，断言的是数据库最终状态。可以单独复制本章的任意一条命令运行。[建表和初始数据](../src/test/resources/data/orders.sql) · [数据源、事务管理器与服务实现](../src/test/java/study/spring/data/OrderConfig.java)

## 1. SQL 参数、行映射与查询结果数量

`JdbcTemplate` 负责获取连接、执行语句和释放 JDBC 资源。应用提供 SQL 和参数，在查询时选择如何把行转换为业务对象。`JdbcClient` 为常见查询和更新提供链式调用，`:sku` 与 `param("sku", value)` 对应。`RowMapper` 每次读取当前行。调用 `optional()` 表达查询契约为零行或一行。[官方文档 · JDBC 核心类](https://docs.spring.io/spring-framework/reference/7.1/data-access/jdbc/core.html)

**实验。** 插入商品 `artist's pen`，库存为 `7`。按占位符绑定带单引号的名称，更新行数为 `1`。按名称查询后，行映射得到 `Optional[Stock[sku=artist's pen, available=7]]`。同一查询换成 `missing` 得到 `Optional.empty()`。[查看参数与映射实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L43)

```shell
mvn "-Dtest=DataTransactionsTest#boundParametersAndRowMapping" test
```

## 2. 两种查询失败能否用同一种方式处理？

Spring 把驱动抛出的 SQL 异常转换为 `DataAccessException` 体系中的异常，业务层可以针对重复键等原因分别处理。另一个常见失败来自 API 契约：`queryForObject` 要求恰好一行，即使 SQL 顺利执行，查询零行也会抛 `EmptyResultDataAccessException`。若“查无此商品”是正常分支，上一个实验中的 `optional()` 可以直接表示它。[官方文档 · JDBC 核心类及异常转换](https://docs.spring.io/spring-framework/reference/7.1/data-access/jdbc/core.html)

**实验。** 再次插入主键 `pen`，捕获 `DuplicateKeyException`，原库存仍为 `3`。随后用 `queryForObject` 查询 `missing`，捕获 `EmptyResultDataAccessException`。[查看两种异常的断言](../src/test/java/study/spring/data/DataTransactionsTest.java#L57)

```shell
mvn "-Dtest=DataTransactionsTest#translatesDuplicateKeyAndMissingRow" test
```

## 3. 用服务方法划定提交边界

`@EnableTransactionManagement` 启用事务拦截。外部代码调用代理的 `place` 时，拦截器按 `@Transactional` 的属性调用事务管理器。本例的 `JdbcTransactionManager` 针对一个 `DataSource` 管理事务连接。使用同一数据源的 `JdbcTemplate` 在当前线程加入该事务，订单插入与扣库因此可以一起提交或回滚。[官方文档 · 注解事务](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/declarative/annotations.html) · [官方文档 · JDBC 连接与本地事务](https://docs.spring.io/spring-framework/reference/7.1/data-access/jdbc/connections.html)

**实验。** 订单 `10` 买 2 支，扣库成功，提交后订单列表为 `[10]`，库存为 `1`。订单 `11` 也买 2 支，条件更新 `WHERE available >= ?` 影响 0 行。服务抛出 `IllegalStateException`，第二次调用先前插入的订单行一并回滚。最终订单仍为 `[10]`，库存仍为 `1`。[查看订单与库存的双重断言](../src/test/java/study/spring/data/DataTransactionsTest.java#L66)

```shell
mvn "-Dtest=DataTransactionsTest#commitAndRuntimeRollback" test
```

## 4. 异常越过事务代理后按什么规则处理？

默认配置中，`RuntimeException` 及 `Error` 触发回滚，普通受检异常按提交处理。可用 `rollbackFor` 明确某类受检异常也要回滚。判断时要把“调用者收到了异常”和“数据库已经回滚”分开验证。[官方文档 · 声明式回滚规则](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/declarative/rolling-back.html)

**实验。** 两次下单都写入一行，然后抛出相同的受检异常 `ReviewRequired`。订单 `20` 使用默认规则，订单 `21` 声明 `rollbackFor = ReviewRequired.class`。调用者两次都收到异常，最后只查到订单 `20`。[查看受检异常对照实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L76)

```shell
mvn "-Dtest=DataTransactionsTest#checkedExceptionRequiresExplicitRollbackRule" test
```

## 5. 传播行为决定谁与谁一起提交

订单服务通过容器注入的审计服务代理进行调用。分别预测订单和审计能否保留，再读下表。实验中的审计表允许记录一次失败的下单尝试，因此没有引用订单表的外键。[官方文档 · 事务传播](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/declarative/tx-propagation.html)

| 内层传播行为 | 两个服务如何使用数据库事务 | 实验输入与事务边界上的结果 | 最终订单 / 审计 |
| --- | --- | --- | --- |
| `REQUIRED` | 内外层各有逻辑边界，共用同一物理事务 | 审计写入后抛出运行时异常，内层拦截器把共享事务标记为只可回滚。外层捕获业务异常并尝试提交，收到 `UnexpectedRollbackException` | `[]` / `[]` |
| `REQUIRES_NEW` | 挂起外层，内层另取连接并独立提交 | 审计正常返回，随后订单服务抛出异常，外层回滚 | `[]` / `[31]` |
| `NESTED` | 使用同一物理事务，在 JDBC 连接上建立保存点 | 审计失败后回退到保存点，外层捕获异常并成功提交 | `[32]` / `[]` |

三个实验各自可运行。第一条观察外层提交时抛出的异常，第二条观察独立提交的审计，第三条观察保存点之前写入的订单。[共享事务实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L83) · [独立事务实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L90) · [保存点实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L97)

```shell
mvn "-Dtest=DataTransactionsTest#requiredInnerFailureMarksSharedTransaction" test
mvn "-Dtest=DataTransactionsTest#requiresNewAuditSurvivesOuterRollback" test
mvn "-Dtest=DataTransactionsTest#nestedFailureRollsBackToSavepoint" test
```

在连接池上使用 `REQUIRES_NEW` 时，外层持有的连接仍然占用池容量，内层还需要一条连接。`NESTED` 的保存点方案依赖事务管理器与数据库驱动支持，保存点范围内的成功写入最终仍受外层提交结果约束。[官方文档 · 传播与资源约束](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/declarative/tx-propagation.html)

## 6. 正常返回也能主动回滚吗？

同步流程可以用 `TransactionTemplate.execute` 把事务边界缩到一个回调。业务代码通过 `TransactionStatus.setRollbackOnly()` 请求回滚，同时可以把一个正常的业务值返回给调用者。这适合“试算后要求复核”这类有明确回滚分支的操作。[官方文档 · 编程式事务](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/programmatic.html)

**实验。** 回调插入订单 `40`、标记回滚、返回 `"needs review"`。`execute` 的返回值仍为该字符串，回调结束后的订单列表为空。[查看主动回滚实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L104)

```shell
mvn "-Dtest=DataTransactionsTest#templateCanReturnAfterMarkingRollbackOnly" test
```

## 7. 隔离级别决定另一个事务能读到什么

传播行为解决调用间如何共享事务。隔离级别描述一个事务能看到其他事务的哪些修改。`READ_COMMITTED` 屏蔽脏读。本例用 `REQUIRES_NEW` 安排另一个物理事务执行读取，显式将读事务的隔离级别设为 `READ_COMMITTED`。这样在同一线程里就能控制两个连接的执行顺序。[官方 API · TransactionDefinition](https://docs.spring.io/spring-framework/docs/7.1.0/javadoc-api/org/springframework/transaction/TransactionDefinition.html)

**实验。** 写事务插入订单 `50`，自己查询得到 `[50]`。提交以前切到读事务，得到 `[]`。等写事务正常退出，再开读事务，得到 `[50]`。三次查询相同，差别来自事务身份和提交时间。[查看隔离级别实验](../src/test/java/study/spring/data/DataTransactionsTest.java#L116)

```shell
mvn "-Dtest=DataTransactionsTest#readCommittedHidesUncommittedRows" test
```

## 合上笔记自测

1. 扣库更新了 0 行。如果 `place` 忽略更新行数并正常返回，数据库会多出什么？
2. 审计方法的运行时异常被订单服务捕获。为什么 `REQUIRED` 的实验最后仍然向调用者抛异常？
3. 你希望“即使订单失败，也能查到这次尝试”。上表中哪种传播行为符合这个需求？保存点适合哪个相反方向的需求？

<details>
<summary>核对答案</summary>

1. 订单 `11` 会提交，库存仍为 `1`。SQL 的更新行数属于业务判断，事务管理器只按方法退出方式和事务状态决定提交结果。
2. 异常穿过了审计服务的代理，共享事务已被标记为只可回滚。订单服务捕获的是业务异常，外层拦截器在尝试提交时才报告 `UnexpectedRollbackException`。
3. 独立提交审计可用 `REQUIRES_NEW`。如果期望审计失败时只撤销审计这一步、订单仍可提交，支持保存点的本地 JDBC 事务可以采用 `NESTED`。

</details>

[上一章 · Spring AOP](03-aop.md) · [返回复习目录](../README.md)
