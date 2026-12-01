# 09 · 综合实验：一次库存预留何时提交

仓库有 3 件茶，接口接受 `POST /reservations`。预留成功时要留下预留记录并扣减现货。库存不足时客户端应收到冲突响应，两张表也必须保持一致。先预测下面三个请求的结果，再到数据库断言处核对。[接口、服务与测试](../src/test/java/study/spring/casebook/ReservationFlowTest.java) · [两张表的定义](../src/test/resources/casebook/stock.sql)

| 每次从 3 件重新开始 | HTTP | 剩余库存 | 预留行数 |
| --- | --- | ---: | ---: |
| `{"sku":"tea","quantity":2}` | 201 Created | 1 | 1 |
| `{"sku":"tea","quantity":4}` | 409 Conflict | 3 | 0 |
| `{"sku":"tea","quantity":0}` | 400 Bad Request | 3 | 0 |

## 沿着一次真实的 Spring 调用走

1. `MockMvc` 把模拟 HTTP 请求交给测试用的 `DispatcherServlet`。它从 `WebApplicationContext` 找到实际控制器，MVC 将 JSON 绑定到 `Request`。数量为零时，控制器直接交给异常处理方法生成 400。[官方文档 · MockMvc 的执行范围](https://docs.spring.io/spring-framework/reference/testing/mockmvc/overview.html)
2. 正数请求从控制器跨 Bean 调用 `Reservations.reserve`。事务代理在进入方法前开启事务，服务先插入预留记录，再执行带余量条件的扣减。把 `qty >= ?` 和扣减放进同一条 SQL，更新行数就是数据库对本次扣减的判断。[官方文档 · 声明式事务](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/declarative/tx-decl-explained.html)
3. 更新一行时业务方法正常返回，事务提交，接口返回 201。若更新零行，服务抛出 `OutOfStock`。它继承 `RuntimeException`，事务代理在异常离开服务时回滚，随后 MVC 才将异常映射成 409。**决定回滚的是跨越事务边界的异常；409 是控制器层给客户端的结果。** [官方文档 · 回滚规则](https://docs.spring.io/spring-framework/reference/7.1/data-access/transaction/declarative/rolling-back.html)

## 分别复现三条路径

从仓库根目录选择一条命令执行。每个测试都重建初始库存；请求返回后，它在业务事务外用 JDBC 查询两张表。

```shell
mvn "-Dtest=ReservationFlowTest#commitsReservationAndDeductsStock" test
mvn "-Dtest=ReservationFlowTest#shortageRollsBackReservation" test
mvn "-Dtest=ReservationFlowTest#rejectsZeroBeforeWriting" test
```

用 2 件观察提交，用 4 件观察已经执行的插入能否撤销，用 0 件观察参数校验是否能阻止写入。每个测试同时断言响应码、库存与行数。[成功测试](../src/test/java/study/spring/casebook/ReservationFlowTest.java#L118) · [库存不足测试](../src/test/java/study/spring/casebook/ReservationFlowTest.java#L124) · [非法数量测试](../src/test/java/study/spring/casebook/ReservationFlowTest.java#L130)

## 改一行验证你的判断

在本地副本暂时移去 `reserve` 上的 `@Transactional`，只重跑库存不足测试。推测哪个断言会先失败，再核对原因。完成后恢复注解并重跑该方法。

<details>
<summary>查看推演</summary>

HTTP 仍为 409，余量也仍是 3。没有业务事务把两次写入放在一起，H2 的默认自动提交使第一条插入留在表中，最后的预留行数断言将看到 1。只检查 HTTP 状态会漏掉这次数据不一致。

</details>
