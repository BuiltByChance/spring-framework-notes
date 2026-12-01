# 05 · Spring MVC 与 HTTP 错误响应

给订单 API 增加一个断点，发出请求，发现控制器方法从未执行。故障可能出现在路由匹配、媒体类型匹配或参数解析。用一个内存订单表就可以逐层定位。每个测试从同一组数据开始，订单 7 有两件 PEN，订单 8 有一件 BOOK。所有命令均从仓库根目录运行。[订单接口源码](../src/test/java/study/spring/web/OrdersApi.java)

## 1. DispatcherServlet 怎样找到控制器方法

`DispatcherServlet` 接收请求后，向 `HandlerMapping` 查找处理器，再交给相应的 `HandlerAdapter` 执行。对注解控制器，适配器负责解析方法参数、调用方法并处理返回值。`@RestController` 的普通对象返回值会经消息转换器写入响应体。以下是读取一笔订单时的路径。[请求处理流程](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-servlet/sequence.html) · [请求映射](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-controller/ann-requestmapping.html)

```mermaid
sequenceDiagram
    participant D as DispatcherServlet
    participant M as HandlerMapping
    participant A as HandlerAdapter
    participant C as OrdersApi
    D->>M: GET /orders/7
    M-->>D: 匹配 find 方法
    D->>A: 执行匹配的处理器
    A->>C: find(7)
    C-->>A: Order(7, PEN, 2)
    A-->>D: 已写入 JSON 响应
```

**动手验证。** 测试用 `standaloneSetup` 注册订单控制器和异常处理器。MockMvc 通过模拟的 Servlet 请求运行实际分派流程，因此测试既能检查匹配的 Java 方法，也能检查 HTTP 结果。`GET /orders/7` 命中 `find` 并返回订单 7。将请求改为 `PUT`，路径存在，但没有对应的 HTTP 方法，状态变为 405。[分派测试](../src/test/java/study/spring/web/MvcOrdersTest.java#L30) · [MockMvc 配置方式](https://docs.spring.io/spring-framework/reference/7.1/testing/mockmvc/setup-options.html)

```shell
mvn "-Dtest=MvcOrdersTest#dispatchSelectsHandlerByPathAndMethod" test
```

## 2. 路径变量、查询参数与类型转换

`@PathVariable("id") long id` 从已匹配的路径段取值。`@RequestParam` 读取请求参数，再按 Java 形参类型转换。订单列表接收 `minUnits`，缺省值为 `"1"`。对比三个请求，可以区分控制器的筛选逻辑和框架的参数解析。[请求参数](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-controller/ann-methods/requestparam.html)

| 请求 | 预期结果 |
| --- | --- |
| `GET /orders` | 200，得到订单 7 和 8 |
| `GET /orders?minUnits=2` | 200，得到订单 7 |
| `GET /orders?minUnits=two` | 400，参数解析阶段无法构造整数 |

测试先将响应解码成订单数组，再断言数量、内容和排序。[参数测试](../src/test/java/study/spring/web/MvcOrdersTest.java#L43)

```shell
mvn "-Dtest=MvcOrdersTest#queryParametersUseDefaultsAndConversion" test
```

## 3. JSON 请求体、响应体与资源地址

`@RequestBody NewOrder` 让消息转换器把请求体还原成 Java 对象。`@PostMapping(consumes = "application/json")` 声明可接受的请求格式。`ResponseEntity.created(uri).body(order)` 同时表达创建成功的状态码、资源地址和返回内容。[请求体转换](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-controller/ann-methods/requestbody.html) · [ResponseEntity](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-controller/ann-methods/responseentity.html)

**动手验证。** 向 `POST /orders` 发送 `{"sku":"PAD","units":4}`，声明 `Content-Type: application/json`。期望 201、`Location: /orders/9`，响应体包含新订单。测试随后访问这个 Location，再次读到相同的订单。[创建与回读测试](../src/test/java/study/spring/web/MvcOrdersTest.java#L57)

```shell
mvn "-Dtest=MvcOrdersTest#jsonRequestCreatesAnOrder" test
```

**错误对照。** 用 `application/json` 发送单个左花括号，路由接受该格式，读取 JSON 时失败，得到 400。用 `text/plain` 发送 `PAD 4`，请求的类型与路由的 `consumes` 条件不匹配，得到 415。排查客户端问题时，把请求头和原始请求体一起保存，便可重放这两种情况。[格式错误测试](../src/test/java/study/spring/web/MvcOrdersTest.java#L74) · [媒体类型匹配](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-controller/ann-requestmapping.html#mvc-ann-requestmapping-consumes)

```shell
mvn "-Dtest=MvcOrdersTest#unreadableJsonAndUnsupportedMediaTypeHaveDifferentStatuses" test
```

## 4. 把领域异常映射为 ProblemDetail

路径中的 `999` 是合法的订单编号。成功进入 `find` 后，控制器发现订单不存在，抛出 `OrderMissing`。MVC 的异常解析机制查找匹配的 `@ExceptionHandler`。本例用限于订单控制器的 `@RestControllerAdvice` 将它转换成 RFC 9457 的 `ProblemDetail`，统一指定状态和可读说明。[异常处理器](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-controller/ann-exceptionhandler.html) · [错误响应](https://docs.spring.io/spring-framework/reference/7.1/web/webmvc/mvc-ann-rest-exceptions.html)

**动手验证。** 请求 `GET /orders/999`，断言 HTTP 状态为 404，响应类型兼容 `application/problem+json`。正文中的 `status` 为 404，`detail` 为 `Order 999 was not found`。[异常映射源码](../src/test/java/study/spring/web/OrdersApi.java#L67) · [缺失订单测试](../src/test/java/study/spring/web/MvcOrdersTest.java#L82)

```shell
mvn "-Dtest=MvcOrdersTest#domainExceptionProducesProblemDetail" test
```

## 合上笔记自测

1. 路径完全相同，为什么查订单能返回 200，把请求方法换成 PUT 却得到 405？
2. 客户端向创建接口发来了无法解析的数据。哪个请求头可以帮你先区分 400 和 415 的原因？
3. 直接调用 `new OrdersApi().find(999)` 和通过 MockMvc 访问同一订单，分别能观察到什么？

<details>
<summary>展开核对</summary>

1. 映射条件包含请求方法。示例只为该路径注册了 GET 处理器，PUT 不满足条件。
2. 查 `Content-Type`。本例只接受 JSON。类型匹配后解码损坏的 JSON 会产生 400。发送纯文本时，媒体类型匹配阶段就会产生 415。
3. Java 调用会抛出 `OrderMissing`。MockMvc 还经过异常解析和消息转换，可以验证 404、媒体类型与错误正文。

</details>
