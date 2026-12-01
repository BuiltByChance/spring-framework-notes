# 01 · IoC 容器与依赖注入

公告服务按固定时钟生成日期，通知服务要从两条渠道中选择一条，取号台每次都要发一张新票。这三个场景分别检验你能否找到 Bean 的定义、解释依赖的选择，并判断实例的复用时机。

`AnnotationConfigApplicationContext` 接受配置类。刷新容器时，Spring 读取定义、解析依赖，并创建需要提前初始化的单例。业务对象只要在构造器中写明自己需要什么，就可以独立于容器实现业务逻辑。[官方文档 · 基于 Java 配置启动容器](https://docs.spring.io/spring-framework/reference/7.1/core/beans/java/instantiating-container.html)

## 1. 让扫描到的服务使用自定义时钟

`BulletinService` 要计算公告日期。把 `Clock` 写进唯一构造器，便能在测试中固定日期。`@Service` 使它成为扫描候选，`@ComponentScan(basePackageClasses = BulletinService.class)` 指定扫描起点，`@Bean` 工厂方法提供 JDK 类型 `Clock` 的实例。Spring 将这两个来源的定义放入同一个容器，创建服务时按类型注入时钟。单构造器可省略 `@Autowired`。[官方文档 · 组件扫描](https://docs.spring.io/spring-framework/reference/7.1/core/beans/classpath-scanning.html) · [工厂方法](https://docs.spring.io/spring-framework/reference/7.1/core/beans/java/bean-annotation.html) · [构造器注入](https://docs.spring.io/spring-framework/reference/7.1/core/beans/annotation-config/autowired.html)

**复现**　输入固定时刻 `2025-05-01T09:00:00Z` 和 UTC 时区。通过容器取得服务并调用 `issueDate()`，断言日期恒为 `2025-05-01`。[服务源码](../src/test/java/study/spring/core/scan/BulletinService.java) · [测试方法](../src/test/java/study/spring/core/ContainerTest.java#L40)

```shell
mvn "-Dtest=ContainerTest#scanAndFactoryMethodSupplyConstructorDependency" test
```

## 2. 在两条通知渠道中选默认、指定或全部

注入点的类型先限定候选范围。单值依赖有多个候选时，一个 `@Primary` 可指定默认项。`@Qualifier("fast")` 把相应注入点缩小到带有该限定符的候选。对于 `List<Channel>`，容器会收集全部匹配的实现，包括首选项。[官方文档 · 首选 Bean](https://docs.spring.io/spring-framework/reference/7.1/core/beans/annotation-config/autowired-primary.html) · [限定符](https://docs.spring.io/spring-framework/reference/7.1/core/beans/annotation-config/autowired-qualifiers.html)

**复现**　`mail` 标记为首选，`sms` 带限定符 `fast`。同一个工厂方法声明三个参数，分别收到 `mail`、`sms`、同时包含两者的列表。断言在比较列表内容前排序，避免把注册顺序当作业务契约。[测试方法](../src/test/java/study/spring/core/ContainerTest.java#L71)

```shell
mvn "-Dtest=ContainerTest#primaryQualifierAndCollectionSelectDifferentCandidates" test
```

## 3. 从启动失败定位歧义的依赖

容器需要为 `Sender(Channel destination)` 找出一个确定的渠道。若两个候选都符合类型，首选项、限定符和参数名也未消除歧义，创建 `Sender` 就会失败。阅读异常链时，外层指出哪个对象没能装配，内层指出哪个类型匹配了多个候选。[官方文档 · 按注入点选择候选项](https://docs.spring.io/spring-framework/reference/7.1/core/beans/annotation-config/autowired-qualifiers.html)

**复现**　只注册 `mail`、`sms` 和 `Sender`。调用 `refresh()` 时，预期外层是 `UnsatisfiedDependencyException`，根因是 `NoUniqueBeanDefinitionException`。测试专门断言这个失败场景。[测试方法](../src/test/java/study/spring/core/ContainerTest.java#L84)

```shell
mvn "-Dtest=ContainerTest#ambiguousDependencyPreventsRefresh" test
```

## 4. 单例怎样在每次调用时取一个新的原型

默认的 `singleton` 以容器中的 Bean 定义为单位复用实例。`prototype` 在每次向容器请求它时创建新实例。直接注入的 `Ticket` 仅在构造单例 `Desk` 时解析一次。注入 `ObjectProvider<Ticket>` 后，每次调用 `getObject()` 都会再次请求原型。[官方文档 · Bean 作用域与跨作用域依赖](https://docs.spring.io/spring-framework/reference/7.1/core/beans/factory-scopes.html)

**复现**　连续取两次 `Desk`，二者引用相同，其中保存的 `assigned` 也相同。再连续调用两次 `tickets().getObject()`，两张票的引用不同。实验用 `assertSame` 和 `assertNotSame` 检查对象身份。[测试方法](../src/test/java/study/spring/core/ContainerTest.java#L112)

```shell
mvn "-Dtest=ContainerTest#providerObtainsFreshPrototypeInsideSingleton" test
```

## 5. 容器何时初始化和释放单例

资源型 Bean 可以在 `@Bean` 上声明 `initMethod` 和 `destroyMethod`。本例的构造器先记录对象创建，初始化回调随后记录队列已打开。关闭上下文时，容器调用单例的销毁方法。用 `try` 管理上下文可以在测试退出时稳定触发关闭。[官方文档 · 生命周期回调](https://docs.spring.io/spring-framework/reference/7.1/core/beans/factory-nature.html)

**复现**　在打开的容器内观察队列轨迹为 `[constructed, opened]`，离开 `try` 后，轨迹变成 `[constructed, opened, stopped]`。[测试方法](../src/test/java/study/spring/core/ContainerTest.java#L143)

```shell
mvn "-Dtest=ContainerTest#closeTriggersSingletonDestruction" test
```

## 6. 用 Profile 选择实现，用属性源决定批量大小

`Environment` 同时提供活动 Profile 和有顺序的属性源。`@Profile` 决定某个定义是否参与注册。读取属性时，Spring 按优先级查找第一个提供该键的属性源，并可将值转换为指定类型。实验在 `refresh()` 前完成这两项设置，使配置类按预期环境生效。[官方文档 · Environment、Profile 与 PropertySource](https://docs.spring.io/spring-framework/reference/7.1/core/beans/environment.html)

**复现**　启用 `review`，依次用 `addFirst` 放入默认值 `"50"`、本地值 `"12"`。得到的策略为 `DispatchPolicy("simulated", 12)`，批量大小已转为整数。`live` 对应的 Bean 定义未进入容器。[测试方法](../src/test/java/study/spring/core/ContainerTest.java#L170)

```shell
mvn "-Dtest=ContainerTest#profileSelectsDefinitionAndFirstPropertySourceWins" test
```

## 合上笔记后回答

| 问题 | 核对答案 |
| --- | --- |
| 公告日期为什么不受运行机器日期影响？ | 容器向服务注入固定 UTC 时钟，服务通过这个时钟读取日期。 |
| 增加一个非首选通知渠道后，`Routes` 的哪项会变化？ | 无限定符的渠道集合会增加元素，原来的唯一首选项仍会注入单值参数。 |
| 给 `Ticket` 加了 `prototype`，为什么同一张票还会被反复使用？ | 单例持有的是创建时注入的那一张票。需要新票时要重新向容器请求。 |
| 为何 `local` 可以覆盖 `defaults`？ | 两次都用 `addFirst`，后加入的 `local` 排在最前，查到该键后即返回。 |
