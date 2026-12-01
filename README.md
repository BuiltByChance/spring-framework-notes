# Spring Framework 后端复习笔记

这套笔记适合写过 Java 后端、想把 Spring 的运行机制串起来的开发者。全书 9 章、44 个可单独运行的实验，固定使用 **Spring Framework 7.1.0、Java 17**。示例直接配置 Spring 容器、事务管理器和 Web 组件，主要依据 Spring Framework 参考手册，响应式流部分补充 Reactor 官方文档。每个知识点都给出输入、预期结果、测试源码和单独运行的命令。[Spring 官方参考手册](https://docs.spring.io/spring-framework/reference/7.1/index.html) · [项目依赖版本](pom.xml)

## 先跑一个例子

安装 JDK 17，设置 `JAVA_HOME` 后从仓库根目录运行。仓库内的 Maven Wrapper 会下载 Maven 3.9.14 和项目依赖。数据库使用 H2 内存实例，HTTP 实验使用进程内的服务端或客户端测试设施。

```shell
git clone https://github.com/BuiltByChance/spring-framework-notes.git
cd spring-framework-notes
```

| 目的 | Windows PowerShell | macOS / Linux |
| --- | --- | --- |
| 先看库存不足时的回滚 | `.\mvnw.cmd "-Dtest=ReservationFlowTest#shortageRollsBackReservation" test` | `./mvnw "-Dtest=ReservationFlowTest#shortageRollsBackReservation" test` |
| 验证整套笔记 | `.\mvnw.cmd verify` | `./mvnw verify` |

第一个测试发送预留 4 件茶的请求，初始库存只有 3 件。它同时检查 **HTTP 409、剩余库存 3、预留记录 0 条**。全量运行应得到 `Tests run: 44, Failures: 0, Errors: 0, Skipped: 0`。章节命令简写为 `mvn`，可以使用本机 Maven，或替换为上表对应的 Wrapper 命令。[库存不足的测试](src/test/java/study/spring/casebook/ReservationFlowTest.java#L124)

## 复习路线

| 章 | 要能独立回答的问题 | 实验数 |
| --- | --- | ---: |
| [01　IoC 容器与依赖注入](docs/01-container.md) | Bean 从哪里来？两个候选如何选择？为什么单例会一直用同一个原型？ | 6 |
| [02　容器事件、资源与输入处理](docs/02-core-services.md) | 事件在哪个线程处理？输入何时被转换，绑定错误和业务校验错误如何区分？ | 6 |
| [03　Spring AOP](docs/03-aop.md) | 代理实际拦截了哪次调用？同一个对象内调用两次，通知会运行几次？ | 3 |
| [04　JDBC 与事务](docs/04-data-transactions.md) | 订单、库存和审计记录分别在哪个事务里？异常离开后还剩哪些行？ | 9 |
| [05　Spring MVC 与错误响应](docs/05-mvc.md) | 请求在路由、类型转换、JSON 读取和业务处理的哪一步失败？ | 5 |
| [06　HTTP 客户端与 WebFlux](docs/06-http-reactive.md) | 调用上游何时发送请求？订阅、背压和 HTTP 错误如何在测试中观察？ | 6 |
| [07　Spring TestContext](docs/07-testing.md) | 测试类何时共享容器？如何看到测试事务结束后的数据库状态？ | 3 |
| [08　缓存、异步与调度](docs/08-integration.md) | 怎样证明缓存命中、取得任务异常、验证下次定时触发？ | 3 |
| [09　综合实验：库存预留](docs/09-reservation-lab.md) | 从 HTTP 201、409、400 分别倒推到控制器、事务边界与两张表的状态。 | 3 |

**第一遍**依次读 01–06 章。运行每个方法前先预测结果，结果不同就打开测试链接，看断言检查的是对象身份、代理调用、HTTP 响应还是数据库状态。**第二遍**用 07–08 章复习测试边界与后台任务，再用 09 章把控制器、服务与数据库连起来。

**最后自测**：能否只改一行服务代码，让客户端仍收到正确的 409、数据库却多出一条预留记录？先在本地试验，再打开综合实验末尾的推演。[综合实验](docs/09-reservation-lab.md)
