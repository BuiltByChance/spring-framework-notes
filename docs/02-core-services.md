# 02 · 容器事件、资源与输入处理

订单创建后，如何通知同一应用中的其它组件并展示本地化文案？面对表单中的字符串，如何得到可用的业务对象并解释失败原因？本章的六个实验可以单独运行。

## 1. 发布订单事件后，审计记录何时可见

发布者提交一个 `OrderPlaced` 对象，带 `@EventListener` 的方法按参数类型接收它。默认的事件广播器在发布线程同步调用监听器，因此监听器耗时也会计入 `publishEvent` 的耗时。实验使用默认配置，审计记录保存在内存列表中。[官方文档 · 应用事件和监听器](https://docs.spring.io/spring-framework/reference/7.1/core/beans/context-introduction.html#context-functionality-events)

**复现**　发布订单号 `ORD-42`，紧接着读取监听器记录。列表中已有 `ORD-42`，处理线程与测试线程是同一对象。[测试方法](../src/test/java/study/spring/core/CoreServicesTest.java#L39)

```shell
mvn "-Dtest=CoreServicesTest#eventListenerRunsBeforePublishReturns" test
```

## 2. 从类路径读取同一份资源

`ResourceLoader` 把位置字符串解析成 `Resource`，读取内容时再打开流。使用 `classpath:` 可明确指定从类路径取资源。打入 JAR 后，某些条目没有独立的文件系统路径，`getInputStream()` 仍适合读取内容。调用方负责关闭流，并按约定的字符集解码。[官方文档 · Resources](https://docs.spring.io/spring-framework/reference/7.1/core/resources.html)

**复现**　读取 `classpath:core/notice.txt`，按 UTF-8 解码，去掉文件末尾换行后得到 `拣货完成`。Maven 会把输入文件复制到测试类路径。[输入文件](../src/test/resources/core/notice.txt) · [测试方法](../src/test/java/study/spring/core/CoreServicesTest.java#L49)

```shell
mvn "-Dtest=CoreServicesTest#classpathResourceCanBeReadAsStream" test
```

## 3. 用同一消息键生成中英文回执

`MessageSource` 把消息键、参数和 `Locale` 解析成文案。用 `ResourceBundleMessageSource` 将基名设为 `core.messages`，可以把默认资源放在 `core/messages.properties`，简体中文变体放在 `core/messages_zh_CN.properties`。两份模板共用 `{0}` 参数。测试关闭系统语言回退，因此更改操作系统显示语言也能复现结果。[官方文档 · MessageSource 国际化](https://docs.spring.io/spring-framework/reference/7.1/core/beans/context-introduction.html#context-functionality-messagesource)

**复现**　保持键 `order.ready`、参数 `ORD-42` 相同。`Locale.ENGLISH` 使用默认文案 `Order ORD-42 is ready`，`Locale.SIMPLIFIED_CHINESE` 得到 `订单 ORD-42 已就绪`。[默认文案](../src/test/resources/core/messages.properties) · [中文文案](../src/test/resources/core/messages_zh_CN.properties) · [测试方法](../src/test/java/study/spring/core/CoreServicesTest.java#L57)

```shell
mvn "-Dtest=CoreServicesTest#messageSourceResolvesLocaleAndArguments" test
```

## 4. 绑定请求字段并完成类型转换

`DataBinder` 把外部字段写入目标对象。做属性绑定时，`setAllowedFields` 可列出允许写入的字段，`ConversionService` 按源类型和目标类型选用转换器。示例给 `StockRequest` 注册一个 `String → Sku` 转换器，负责去空格并按固定区域规则转大写。字符串到整数使用 Spring 内置转换。[官方文档 · 数据绑定](https://docs.spring.io/spring-framework/reference/7.1/core/validation/data-binding.html) · [类型转换](https://docs.spring.io/spring-framework/reference/7.1/core/validation/convert.html)

**复现**　一次提交 `sku=" box-4 "`、`quantity="2"`、`approved="true"`。目标对象得到 `Sku("BOX-4")` 和整数 `2`，`approved` 保持 `false`。`getSuppressedFields()` 包含 `approved`，此时 `hasErrors()` 为 `false`。如果应用需要把被抑制字段当作错误，须显式处理这一结果。[测试方法](../src/test/java/study/spring/core/CoreServicesTest.java#L109)

```shell
mvn "-Dtest=CoreServicesTest#bindingConvertsAllowedFieldsAndReportsSuppressedOnes" test
```

## 5. 区分字段格式错误和业务校验失败

`bind` 负责字段写入和转换。绑定成功后，`validate` 调用登记的 `Validator`。它通过 `supports` 声明支持的对象类型，通过 `Errors.rejectValue` 报告字段规则错误。两步都可在 `BindingResult` 中留下 `FieldError`。检查 `isBindingFailure()` 和错误码，就可以告诉调用方应该修改输入格式还是业务取值。[官方文档 · Validator 与 Errors](https://docs.spring.io/spring-framework/reference/7.1/core/validation/validator.html) · [数据绑定](https://docs.spring.io/spring-framework/reference/7.1/core/validation/data-binding.html)

| 输入 | 哪一步出现错误 | `quantity` 的错误码 | `isBindingFailure()` |
| --- | --- | --- | --- |
| `"two"` | `bind` 无法生成整数 | `typeMismatch` | `true` |
| `"0"` | `bind` 得到整数零，`validate` 检出数量必须为正 | `quantity.positive` | `false` |

**复现**　同一测试分别创建两份表单，核对表中两行。对于 `"0"` 还断言调用 `validate` 之前没有错误。[测试方法](../src/test/java/study/spring/core/CoreServicesTest.java#L135)

```shell
mvn "-Dtest=CoreServicesTest#bindingAndValidationReportDifferentErrors" test
```

## 6. 用 SpEL 计算批量拣货条件

规则 `quantity >= #limit` 读取根对象的 `quantity` 属性和求值上下文中的 `limit` 变量。规则文本由应用固定，输入值放在对象或变量中。`SpelExpressionParser` 先解析文本，之后可以用同一个 `Expression` 多次求值。这里只要读取数据，因此选用 `SimpleEvaluationContext.forReadOnlyDataBinding()`。[官方文档 · SpEL 求值与上下文](https://docs.spring.io/spring-framework/reference/7.1/core/expressions/evaluation.html)

**复现**　把 `limit` 固定为 `10`。先将表单数量设为 `9`，结果为 `false`。改成边界值 `10`，结果变为 `true`。两次计算使用同一个表达式和求值上下文。[测试方法](../src/test/java/study/spring/core/CoreServicesTest.java#L155)

```shell
mvn "-Dtest=CoreServicesTest#spelReadsRootPropertyAndThresholdVariable" test
```

## 合上笔记后回答

| 问题 | 核对答案 |
| --- | --- |
| 默认配置下，耗时的审计监听器会拖慢谁？ | 调用 `publishEvent` 的线程会等待监听器处理完毕。 |
| 文案在 IDE 中可读，打包成 JAR 后却找不到磁盘文件，怎样读取？ | 用 `classpath:` 定位资源，打开 `InputStream`，按约定编码解码。 |
| 哪种输入错误适合提示“请输入一个整数”，哪种适合提示“数量必须大于零”？ | 转换失败的 `typeMismatch` 对应前者，业务规则 `quantity.positive` 对应后者。 |
| SpEL 里的 `quantity` 和 `#limit` 分别从哪里取得？ | 前者读取当前根对象的属性，后者从求值上下文的变量表取得。 |
