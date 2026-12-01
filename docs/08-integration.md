# 08 · 缓存、异步执行与定时任务

一次库存查询可能被缓存，一个导出任务可能被移交给执行器，一条排班规则可能直到周一才触发。这三个场景需要观察的量分别是业务方法的执行次数、执行线程与下一次触发时刻。

## 缓存命中与按键失效

`@EnableCaching` 注册缓存拦截器，`CacheManager` 提供缓存。在此单参数方法上，默认键就是该参数。代理处理 `price("tea")` 时先查找 `prices` 缓存，缺失才执行读价方法并保存返回值。改价方法上的 `@CacheEvict("prices")` 在方法成功后清除对应商品，另一个商品的条目仍可命中。实验使用进程内的 `ConcurrentMapCacheManager`，每次用全新容器起步。[官方文档 · 声明式缓存](https://docs.spring.io/spring-framework/reference/7.1/integration/cache/annotations.html)

```shell
mvn "-Dtest=IntegrationTest#cachesBySkuAndEvictsOneKey" test
```

**预期**　先查两次茶、一次米，三次调用共执行两次读价。茶从 12 元涨到 13 元后，米仍返回 8 元，读茶才会再次执行方法，最终读价次数为 3。[测试源码](../src/test/java/study/spring/integration/IntegrationTest.java#L63)

## 从 Future 找到异步任务的结果或异常

`@EnableAsync` 开启异步方法处理。外部调用容器提供的 `Exporter` 时，`@Async("exportPool")` 指定执行器，调用者取得 `CompletableFuture`。业务代码可以继续处理其它工作；需要结果时再等待。测试使用有上限的 `get`，同时验证成功与失败两条路径。[官方文档 · 异步方法与执行器](https://docs.spring.io/spring-framework/reference/7.1/integration/scheduling.html)

```shell
mvn "-Dtest=IntegrationTest#asyncResultCarriesWorkerAndFailure" test
```

**预期**　导出 1 行时，返回的线程名以 `export-worker-` 开头，和调用线程不同。导出 0 行时，调用方在 `get` 处收到 `ExecutionException`，其原因是业务代码抛出的 `IllegalArgumentException`。[测试源码](../src/test/java/study/spring/integration/IntegrationTest.java#L105)

## 验证定时规则可以跳过周末

`@EnableScheduling` 启用定时方法扫描。`@Scheduled(cron = "0 0 9 * * MON-FRI", zone = "Asia/Shanghai")` 描述上海时间工作日上午 9 点。Spring 的 cron 有六个字段，最左侧是秒。把固定的星期五 9 点代入同一表达式的 `next`，可以马上验证下一次触发，无须让测试休眠到周一。[官方文档 · 定时任务与 cron](https://docs.spring.io/spring-framework/reference/7.1/integration/scheduling.html)

```shell
mvn "-Dtest=IntegrationTest#registersScheduleAndSkipsWeekend" test
```

**预期**　容器中登记 1 个定时任务。以当地时间 `2026-11-27 09:00` 为已发生的触发点，下一次为 `2026-11-30 09:00`。两个断言分别覆盖任务登记与表达式计算。[测试源码](../src/test/java/study/spring/integration/IntegrationTest.java#L139)

### 合上笔记后回答

| 问题 | 核对答案 |
| --- | --- |
| 连续两次查询价格都相同，足以证明第二次命中缓存吗？ | 还要检查底层方法的执行次数。即使每次都访问底层，也可能返回相同的值。 |
| 用哪个观测点区分导出任务提交和导出任务失败？ | 调用代理会取得 Future；测试从 Future 的异常完成结果读取失败原因。 |
| 怎样分别定位“定时任务没登记”和“跳过了预期日期”？ | 检查容器登记的任务集合，再以固定日期调用 cron 表达式的 `next`。 |
