# 06 · HTTP 客户端与 WebFlux

订单服务向库存服务查询 `PEN` 的可用数量。沿着这次调用，可以观察同步客户端在何时得到结果、响应式端点怎样表达空结果，以及订阅方怎样控制数据流。所有请求都在测试进程内完成，从仓库根目录即可重现。

## 1. 用 RestClient 验证下游 HTTP 契约

同步方法 `find("PEN")` 构造 GET 请求，展开 URI 模板，然后通过 `retrieve().body(Stock.class)` 发起调用并将 JSON 解码为库存记录。调用方在方法返回时即可读取数量。`MockRestServiceServer` 绑定到客户端使用的同一个 builder，能检查实际构造出的地址和 HTTP 方法，并提供预设的响应。最后的 `verify()` 会确认预期的调用确实发生。[RestClient](https://docs.spring.io/spring-framework/reference/7.1/integration/rest-clients.html#rest-restclient) · [MockRestServiceServer API](https://docs.spring.io/spring-framework/docs/7.1.0/javadoc-api/org/springframework/test/web/client/MockRestServiceServer.html)

| 下游输入 | 调用方可观察到的结果 | 对应测试 |
| --- | --- | --- |
| `GET /stock/PEN` 返回 200 与 `{"sku":"PEN","available":6}` | 方法返回 `Stock("PEN", 6)`，预期的 GET 请求已被消费 | [URI 展开与 JSON 解码](../src/test/java/study/spring/web/RestClientStockTest.java#L30) |
| 同一请求返回 503 | 读取响应时抛出 `HttpServerErrorException`，异常保留 503 状态码 | [下游服务不可用](../src/test/java/study/spring/web/RestClientStockTest.java#L42) |

```shell
mvn "-Dtest=RestClientStockTest#expandsUriAndReadsStockFromJson" test
mvn "-Dtest=RestClientStockTest#unavailableUpstreamRaisesStatusException" test
```

## 2. WebFlux 函数式路由与空结果

`RouterFunction` 把满足路径与方法条件的请求交给处理函数。处理函数返回 `Mono<ServerResponse>`。对这个库存表，`Mono.justOrEmpty` 将一次查询表达为零个或一个结果。`flatMap` 取有值的分支生成成功响应，`switchIfEmpty` 将空完成映射为 HTTP 404。这里的查询来自内存，代码中没有等待网络或数据库的操作。[函数式端点](https://docs.spring.io/spring-framework/reference/7.1/web/webflux-functional.html)

```java
return Mono.justOrEmpty(inventory.get(request.pathVariable("sku")))
        .flatMap(stock -> ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).bodyValue(stock))
        .switchIfEmpty(ServerResponse.notFound().build());
```

**动手验证。** 用 `WebTestClient.bindToRouterFunction` 发出两个请求。预期 `GET /stock/PEN` 返回 200、JSON 与数量 6，`GET /stock/UNKNOWN` 返回 404 和空响应体。此测试可验证路由、状态、编码与解码。连接真实服务器时，可使用 `bindToServer` 验证网络传输。[路由测试](../src/test/java/study/spring/web/ReactiveStockTest.java#L40) · [WebTestClient 绑定方式](https://docs.spring.io/spring-framework/reference/7.1/testing/webtestclient.html)

```shell
mvn "-Dtest=ReactiveStockTest#routerMapsStockAndEmptyResultToHttp" test
```

## 3. WebClient 的订阅时机与错误信号

用 `WebClient` 声明 `retrieve().bodyToMono(Stock.class)`，调用方得到一个 `Mono<Stock>`。订阅时才开始交换请求与响应。正常响应通过数据和完成信号传递。默认情况下，4xx 或 5xx 响应在消费时产生 `WebClientResponseException` 错误信号。[WebClient 读取响应](https://docs.spring.io/spring-framework/reference/7.1/web/webflux-webclient/client-retrieve.html)

**动手验证。** 测试将客户端直接连到上节的函数式路由，在客户端过滤器中记录调用次数。构造 `pending` 后次数为 0。用 `StepVerifier` 订阅后，收到 `Stock("PEN", 6)` 并完成，次数变为 1。订阅缺失 SKU 的请求时，预期终止信号为 `WebClientResponseException.NotFound`。一次 404 在服务端表现为 HTTP 状态，在这个客户端表现为错误信号，两端可以分别断言。[订阅与错误信号测试](../src/test/java/study/spring/web/ReactiveStockTest.java#L53)

```shell
mvn "-Dtest=ReactiveStockTest#webClientStartsOnSubscriptionAndSignalsHttpErrors" test
```

## 4. Flux 的背压与计时

`Flux` 可表示零到多个值。背压通过订阅者的 `request(n)` 传递需求，发布者在已获需求范围内发送数据。时间触发是另一个维度，定时发布者可以在调度器上安排信号。下面两个实验分别改变需求量和时钟，让它们的作用可以单独观察。[WebFlux 的响应式模型](https://docs.spring.io/spring-framework/reference/7.1/web/webflux/new-framework.html) · [Reactor 测试与虚拟时间](https://projectreactor.io/docs/core/release/reference/testing.html)

| 实验 | 输入与期望 | 对应测试 |
| --- | --- | --- |
| 逐批请求库存变化 | 初始需求 0。先请求 1 项，收到 6。再请求 2 项，依次收到 4、3 并完成。源端记录的累计请求量为 3 | [按需发送](../src/test/java/study/spring/web/ReactiveStockTest.java#L74) |
| 定时刷新 | 每 2 秒触发一次，取前两次。虚拟时钟推进到 1 秒时无数据，2 秒收到序号 0，4 秒收到序号 1 并完成 | [虚拟时间](../src/test/java/study/spring/web/ReactiveStockTest.java#L89) |

```shell
mvn "-Dtest=ReactiveStockTest#subscriberControlsHowManyChangesItRequests" test
mvn "-Dtest=ReactiveStockTest#periodicRefreshUsesVirtualTime" test
```

计时测试把 `Flux.interval(...)` 的创建放在传给 `withVirtualTime` 的 lambda 中。这样测试先安装虚拟调度器，再创建计时序列。测试里的四秒钟由断言推进，运行时无需等待四秒。[虚拟时间的设置顺序](https://projectreactor.io/docs/core/release/reference/testing.html#manipulating-time)

## 合上笔记自测

1. 已经构造出一个 `Mono<Stock>`，观察到的请求次数仍为 0，哪一步会改变它？
2. 同一个不存在的库存，在本例的查询、HTTP 响应和 WebClient 订阅端分别表现为什么？
3. 库存源已有三次变化，订阅者当前只请求一项。等两秒能否替代再请求两项？

<details>
<summary>展开核对</summary>

1. 订阅会驱动请求。测试中的 `StepVerifier` 完成订阅并检查数据和终止信号。
2. 查询得到空 `Mono`。路由将它映射为 404。WebClient 的默认状态处理再把 404 变为 `NotFound` 错误信号。
3. 不能。这个按需发布的内存序列需要新的需求量才能发送剩余两项。推进时间影响定时任务，增加需求量需要调用 `request(n)`。

</details>
