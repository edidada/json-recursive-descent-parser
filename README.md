# json-recursive-descent-parser

用 ANTLR 4 重写一个手写递归下降解析器：解析自定义 JSON 表达式（JEX），构建统一 AST 并求值。
仓库同时保留原手写实现，作为差分测试的基准实现（oracle）。

项目背景：鼎捷 ERP 社招笔试题——自定义复杂表达式解析，要求用 ANTLR 替代手写递归下降，Maven 多模块，CI 通过。

## 模块结构

| 模块 | 职责 |
| --- | --- |
| `expr-core` | AST（sealed interface + record）、值模型、求值器、内置函数库、错误模型、解析器 SPI |
| `expr-parser-antlr` | `Expr.g4` 语法文件，`antlr4-maven-plugin` 在构建期生成词法/语法分析器，`AstBuilder` 把解析树映射为 AST |
| `expr-parser-recursive` | 原手写词法器与递归下降解析器，仅用于差分测试，不进入运行时依赖 |
| `expr-document` | 按文件后缀加载 JSON / XML / TOML / YAML 文档，统一转换为 JEX 值模型 |
| `expr-cli` | 命令行入口（shade 打成可执行 jar）、差分测试与端到端测试 |
| `expr-benchmark` | OpenJDK JMH 基准：解析、求值、完整链路三层分别测量 |

依赖方向严格单向：`expr-core` 不依赖任何解析器，两个前端只依赖 `expr-core`，`expr-document` 依赖 `expr-core` 与 `expr-parser-antlr`，CLI 与基准模块依赖全部。

## 快速开始

```bash
mvn -B verify
```

```bash
java -jar expr-cli/target/expr-cli-1.0.0.jar \
  -e 'let total = $.items[0].price * 2; {name: $.name, total: total, vip: $.level >= 3}' \
  -d '{"name":"ACME","level":4,"items":[{"price":100}]}'
```

```json
{"name":"ACME","total":200,"vip":true}
```

命令行参数：

| 参数 | 说明 |
| --- | --- |
| `-p, --parser <antlr\|recursive>` | 选择前端，默认 `antlr` |
| `-e, --expr <text>` | 表达式 |
| `-f, --expr-file <path>` | 从文件读取表达式 |
| `-d, --doc <json>` | 内联 JSON/JEX 文档，绑定到 `$` |
| `-D, --doc-file <path>` | 从文件读取文档，按后缀选择解析器（`.xml` `.toml` `.yml` `.yaml`，其余走 JSON/JEX） |
| `--ast` | 打印 AST 而非结果 |
| `--pretty` | 美化输出 |
| `-h, --help` | 帮助 |

## 文档格式（按文件后缀）

`-D/--doc-file` 根据文件后缀选择解析器，不额外提供格式参数：

| 后缀 | 解析器 | 说明 |
| --- | --- | --- |
| `.xml` | JDK StAX（禁用 DTD 与外部实体） | 元素 / 属性 / 文本映射为对象与字符串 |
| `.toml` | tomlj 2.2.0（内置重定位的 ANTLR 运行时） | 表、数组、内联表、日期时间 |
| `.yml` / `.yaml` | SnakeYAML 2.3（`SafeConstructor`） | 映射、序列、锚点别名、多文档 |
| `.json` 及其他后缀 | JEX/ANTLR JSON 前端 | 保持兼容：`.txt` 与无后缀文件仍按 JSON/JEX 解析 |

所有文件按 UTF-8 读取（非法字节序列报 `E_DOC_PARSE`，自动去掉开头的 BOM），读取字节数和解析结果都受 `Limits.DOCUMENT` 约束。

```bash
# XML：根元素包在自己的标签名下，属性用 @name，重复兄弟节点合并为数组
java -jar expr-cli/target/expr-cli-1.0.0.jar \
  -e '[$.order["@id"], $.order.lines.line[0].sku]' -D order.xml

# TOML：数字为 BigDecimal，日期时间转为 ISO-8601 字符串
java -jar expr-cli/target/expr-cli-1.0.0.jar \
  -e '$.server.port * 2' -D config.toml

# YAML：锚点与别名会展开为普通值
java -jar expr-cli/target/expr-cli-1.0.0.jar \
  -e '$.service.name' -D config.yml
```

**XML 映射规则**

```xml
<order id="100" xmlns="urn:erp">
  <customer>ACME</customer>
  <lines>
    <line><sku>A</sku><qty>2</qty></line>
    <line><sku>B</sku><qty>1</qty></line>
  </lines>
  <memo>rush</memo>
</order>
```

```json
{"order":{"@id":"100","customer":"ACME","lines":{"line":[{"sku":"A","qty":"2"},{"sku":"B","qty":"1"}]},"memo":"rush"}}
```

- 根元素包在自身标签名对应的对象里；元素名用 local name（忽略命名空间前缀），属性名保留前缀，键为 `@name`。
- 同名兄弟元素自动合并为数组；只有文本的元素映射为字符串；空元素为 `""`。
- 同时存在属性或子元素与文本时，文本放在 `#text`；纯空白文本忽略。
- XML 没有类型信息，所有标量保持字符串，数值查询用 `toNumber(...)` 转换。
- `DOCTYPE` 与实体引用被拒绝（`E_DOC_PARSE`），不会解析外部文件。

**TOML / YAML 映射规则**

- 表/映射转为对象，数组/序列转为数组；整数、浮点数统一为 `BigDecimal`，`inf` / `nan` 被拒绝。
- TOML 的日期、时间、日期时间转为 ISO-8601 字符串；YAML 的 timestamp 转为 UTC ISO-8601 字符串，`!!binary` 转为 Base64 字符串。
- YAML 使用 `SafeConstructor`，不会实例化任意 Java 类型；重复键报错；多文档输入（`---` 分隔）合并为数组，单文档直接返回该值，空文档返回 `null`。
- YAML 允许锚点别名（最多 50 个集合别名），展开后仍是普通值；递归别名与循环结构被拒绝。
- YAML 的非字符串标量键（数字、布尔、`null`）转为字符串键，复杂键（数组/对象）报 `E_DOC_TYPE`。

新增错误码：`E_DOC_PARSE`（文档语法错误或非法 UTF-8）、`E_DOC_TYPE`（不支持的值类型或键类型）；长度、嵌套深度、节点数超限仍为 `E_LIMIT`，数字有效位/标度超限为 `E_NUMBER_RANGE`。

## 表达式语言

JSON 是语言子集：对象、数组、字符串、数字、布尔、`null` 都可以直接写。在此之上提供路径导航、运算符、函数和控制结构。

优先级从高到低（与 `Expr.g4` 中备选顺序一一对应）：

| 优先级 | 语法 | 说明 |
| --- | --- | --- |
| 1 | `.field` `[index]` `is [not] null` | 后缀，绑定最紧 |
| 2 | `!x` `-x` | 一元 |
| 3 | `*` `/` `%` | |
| 4 | `+` `-` | 数字相加；任一侧为字符串时拼接 |
| 5 | `<` `<=` `>` `>=` | 仅同类型（数字或字符串）可比较 |
| 6 | `==` `!=` | 结构相等，`1 == 1.0` 成立 |
| 7 | `=~` `!~` | 正则包含匹配 |
| 8 | `in` | 数组元素、字符串子串、对象键 |
| 9 | `&&` | 短路，操作数必须是布尔 |
| 10 | `\|\|` | 短路，操作数必须是布尔 |
| 11 | `??` | null 合并 |
| 12 | `? :` | 条件表达式，右结合 |
| 13 | `let x = e; body` | 变量绑定，可嵌套、可遮蔽 |

其他规则：

- 注释支持 `//`、`#`（行注释）和 `/* */`（块注释）。
- `?:` 右结合，`??` 左结合。
- `let x = e; body` 是**语句形式**：它吞掉其后的整个表达式，因此只能出现在顶层、条件分支、下标、函数实参、数组/对象元素这些位置；`1 + let x = 1; x` 是语法错误，两个前端行为一致。
- 数字统一用 `BigDecimal`，避免 `0.1 + 0.2` 和金额运算的浮点误差。
- 导航到 `null` 返回 `null`（`$.missing.deep` 不报错）；导航到错误类型报错，避免静默吞掉字段名拼写错误。
- 内置函数：`len` `upper` `lower` `trim` `abs` `ceil` `floor` `round` `sum` `avg` `min` `max` `keys` `values` `contains` `startsWith` `endsWith` `split` `join` `replace` `type` `toNumber` `toString`。

## 运行时边界（不可信输入）

JEX 的典型输入是"别人给的"：请求参数里的表达式、租户上传的规则文本、外部系统推来的单据。所以解析和求值都带预算，预算对象是 `Limits`，默认分两档：

| 预算 | `EXPRESSION`（规则） | `DOCUMENT`（数据） |
| --- | --- | --- |
| 源码长度 | 8 KiB | 4 MiB |
| 括号嵌套深度 | 128 | 256 |
| AST 深度 | 512 | 1 024 |
| AST 节点数 | 20 000 | 1 000 000 |
| 求值步数 | 500 000 | 5 000 000 |
| 数字有效位 / 标度 | 512 / ±512 | 512 / ±512 |
| 正则长度 | 512 | 512 |
| 正则单次匹配读取字符数 | 200 000 | 1 000 000 |

超限的输入得到的是带位置的 `ExprException`，不是 `StackOverflowError`，也不是 OOM：

| 错误码 | 触发条件 |
| --- | --- |
| `E_LIMIT` | 源码过长、嵌套过深、AST 过大或过深、求值步数用尽、正则过长 |
| `E_REGEX_BUDGET` | 单次正则匹配读取字符数超预算（灾难性回溯） |
| `E_NUMBER_RANGE` | 数字有效位或标度超预算（`1e999999999`、`1e-300 * 1e-300`） |
| `E_DOC_PARSE` | XML/TOML/YAML 语法错误、非法 UTF-8、YAML 重复键或不安全标签 |
| `E_DOC_TYPE` | 文档中含无法映射到 JEX 值模型的类型或键 |
| `E_DEPTH` | 兜底的栈深度保护：`StackOverflowError` 被转换成正常错误 |

三层防线，各自拦不同的东西：

1. **解析前**（`SourceGuard`）：扫源码长度与括号嵌套，跳过字符串和注释。这是唯一能在栈溢出之前拦住 `"(" × 50000` 的位置——等解析器下去 4 万帧，`StackOverflowError` 已经逃出抽象了。
2. **解析后**（`AstGuard`）：用数组栈迭代统计节点数与深度（`1 + 1 + ...` 这种零括号但 800 节点的链只有它能看见），并校验 `let` 只出现在语句位置。
3. **求值期**（`Evaluator` / `Patterns`）：计步、约束正则读取量、约束数字量级。正则匹配把主题包进带预算的 `CharSequence`，回溯每读一个字符记一次账，指数级回溯几毫秒内就撞上预算，正常线性匹配连零头都用不到。

并发模型很简单，但必须显式：`ExpressionParser` 实现无状态（手写解析器原来把 token 流和 span 表挂在字段上，共享实例会串值），`Parsed` 构造后不可变，`Evaluator` 每次调用新建。`Program` 把"编译一次、求值多次"固定成一个对象：

```java
Program rule = Program.compile(new AntlrExpressionParser(), "$.amount > 500");
Object hit = rule.evaluate(document);   // 同一实例可被任意线程并发调用
```

## 设计要点

**AST 与前端解耦。** `Node` 是 sealed interface，节点是 record，`equals` 完全结构化。生成式解析器和手写解析器产出同一种树，求值器与 CLI 看不到任何 ANTLR 类型。ANTLR 的 API 只出现在 `AstBuilder` 和 `AntlrExpressionParser` 两个类里。

**位置信息放旁表。** 源码位置存在 `Parsed` 的 `IdentityHashMap<Node, Span>` 中，不进入 record 字段。好处是：结构相同的节点仍可 `equals`（差分测试成立），而同一子表达式出现两次时又能分别定位到各自列号。span 记录的是**整个子表达式**的范围，两个前端给出同一个值；`Parsed` 构造时复制、对外只读，所以可以安全缓存和跨线程共享。

**统一错误模型。** `ExprException` 区分 `PARSE` / `EVAL` 两个阶段，携带错误码、行列、原文，并能渲染成带 `^` 的编辑器风格诊断：

```
PARSE E_SYNTAX: mismatched input '<EOF>' expecting {...} (line 1, column 4)
1 +
   ^
```

**求值语义严格。** 算术、逻辑、比较都校验操作数类型；`&&` / `||` 短路且要求布尔；除零、数组越界、非法正则、未知函数、参数个数不符都有独立错误码。

## 为什么用 ANTLR 替代手写递归下降

| 维度 | 手写递归下降 | ANTLR 4 |
| --- | --- | --- |
| 规模 | 280 行词法器 + 13 个优先级层级方法 | 约 130 行 `.g4` + 一个 visitor |
| 新增运算符 | 改层级链、调用关系、结合性，容易漏改 | 在 `expression` 里加一个带 label 的备选，优先级就是书写顺序 |
| 错误信息 | 手写 `expected X but found Y`，信息有限 | 自带 `mismatched input ... expecting {...}`，位置精确到 token |
| 错误恢复 | 无，首个错误即终止 | 内建同步与恢复，一次报多个错误 |
| 语法文档 | 代码即实现，需读方法链 | `.g4` 本身就是可读的语法规范 |
| 调试 | 打断点、打印 token 流 | `-diagnostics`、parse tree 可视化、`grun` 交互 |
| 依赖 | 零依赖 | 构建期代码生成 + 运行期 `antlr4-runtime` |
| 左递归 | 需手工消除或用优先级爬升 | 直接写左递归，工具自动消除并赋优先级 |

结论：语法一旦进入“运算符多、优先级层次深、还要精确报错”的区间，手写方案的可维护性下降很快；ANTLR 把语法从命令式代码变成声明式规范，代价是一个构建期插件和一个运行期依赖。这个代价在运行时值不值，用下面的基准回答。

## 性能基准

用 OpenJDK JMH 把三层拆开测量，避免“整体跑一次”这种把三者混在一起的数字：

- **解析**（`ParseBenchmark`）：源码文本到 AST，不含求值、不含文档。
- **求值**（`EvaluateBenchmark`）：`@Setup` 里解析一次，基准里只跑求值。这是规则引擎上线后的真实形态——规则编译一次、对成千上万条单据反复执行。
- **完整链路**（`PipelineBenchmark`）：解析 + 求值，即 CLI 的调用路径。
- 另加一个基线（`DocumentBenchmark`）：整份 JSON 文档的解析吞吐，因为同一套语法在集成里既读规则也读单据。

跑法：

```bash
mvn -B -pl expr-benchmark -am -DskipTests package
java -jar expr-benchmark/target/benchmarks.jar                    # 全量
java -jar expr-benchmark/target/benchmarks.jar ParseBenchmark     # 单层
java -jar expr-benchmark/target/benchmarks.jar -l                 # 只列出用例
```

### 实测数据

环境：Windows 11 / JDK 17.0.12 / 单线程 / `-f 1 -wi 3 -i 5 -w 700ms -r 700ms`，单位 µs/op（越小越好）。绝对值随机器变化，结论看比例。

**解析层**（表达式 21–155 字符）

| 表达式 | 字符数 | ANTLR | 手写递归下降 | 倍数 |
| --- | --- | --- | --- | --- |
| arithmetic | 21 | 4.74 | 1.02 | 4.6× |
| navigation | 83 | 9.23 | 2.47 | 3.7× |
| functions | 122 | 13.08 | 3.40 | 3.8× |
| conditional | 155 | 15.84 | 3.86 | 4.1× |

**求值层**（AST 已预先解析，两者共用同一棵树）

| 表达式 | 耗时 |
| --- | --- |
| arithmetic | 0.90 |
| navigation | 0.12 |
| functions | 0.26 |
| conditional | 0.13 |

**完整链路**

| 表达式 | ANTLR 解析+求值 | 手写解析+求值 | 求值占比（ANTLR） |
| --- | --- | --- | --- |
| arithmetic | 5.86 | 1.81 | 15% |
| navigation | 9.99 | 2.63 | 1% |
| functions | 13.31 | 4.14 | 2% |
| conditional | 15.77 | 4.95 | 1% |

**文档解析基线**

| 规模 | 字符数 | ANTLR | 手写 |
| --- | --- | --- | --- |
| 2 单 × 2 行 | 350 | 21.2 | 6.6 |
| 20 单 × 5 行 | 5 828 | 357.5 | 113.1 |
| 200 单 × 10 行 | 102 953 | 8 059 | 2 258 |

### 怎么读这组数

**解析：ANTLR 慢 3.7–4.6 倍，但慢在固定开销上。** 对解析耗时和字符数做线性拟合，ANTLR 的斜率约 0.083 µs/字符（≈12 MB/s），截距约 3 µs；手写实现斜率 0.021 µs/字符（≈47 MB/s），截距 0.6 µs。也就是说 ANTLR 的差距主要是“每次解析固定多花 2–3 µs”（构造 lexer/parser、ATN 模拟、再把解析树 visitor 成 AST，解析树本来是可以省的中间产物），而不是逐字符的吞吐差 4 倍。文档基线印证了同一个斜率：103 KB 的输入上差距是 3.6 倍，和表达式的 3.7–4.6 倍同量级。

**求值：与前端无关，且比解析快一到两个数量级。** 两个解析器产出同一种 `Node`，求值器看不到它是谁解析的，所以只有一组数字。`arithmetic` 反而最慢（0.90 µs），因为它每次都要做 BigDecimal 除法与取模；纯取字段的 `navigation` 只要 0.12 µs。

**完整链路：解析占绝对主导。** 求值只占 ANTLR 链路 1%–2%（算术表达式因 BigDecimal 运算才到 15%）。

**所以结论是分场景的，不是一个“谁快谁慢”：**

- 规则引擎的典型形态——规则编译一次、对每张单据执行——`Parsed` 是不可变对象、求值器无状态，把规则缓存起来后单次成本降到 0.1–0.9 µs，解析的 3–4 倍差距完全被摊薄。这类场景选 ANTLR，用可维护性换一次性的编译开销。
- 高并发下“每条请求都重新解析表达式文本”的形态（例如表达式来自请求参数、无法缓存），解析成本就是主要成本，3–4 倍会被放大。此时要么加一层 `Parsed` 缓存，要么在热路径上退回手写实现——这也正是本仓库把两个前端都保留在同一套 AST 与 SPI 下的原因，切换只改一行。
- 若把整份单据也交给这套语法解析（`DocumentBenchmark` 的场景），100 KB 级别的载荷需要 8 ms，这个量级在批量导入时才是瓶颈，应该换成流式 JSON 解析器，而不是优化表达式解析。

### 加固后的复测

上表是初版数据。加入运行时预算后在同一台机器上重跑（`-f 2 -wi 3 -i 5 -w 300ms -r 300ms`，µs/op）：

| 用例 | 求值（改前） | 求值（改后） | 链路 ANTLR（改前） | 链路 ANTLR（改后） | 链路 手写（改前） | 链路 手写（改后） |
| --- | --- | --- | --- | --- | --- | --- |
| arithmetic | 0.851 | 0.917 | 5.16 | 5.81 | 1.59 | 1.78 |
| navigation | 0.104 | 0.122 | 8.43 | 9.14 | 2.32 | 2.80 |
| functions | 0.242 | 0.236 | 11.69 | 13.15 | 3.41 | 4.30 |
| conditional | 0.112 | 0.105 | 13.59 | 16.66 | 3.80 | 4.79 |

怎么读：

- **求值基本持平**。导航用例多出的约 18 ns 是每个节点一次的计步检查和绑定链查找换来的；`let` 不再复制整张 map、正则不再每次重编译，这两项在这四个用例里权重很小，收益要在大规则、热匹配上才显形。
- **解析多了一遍 AST 校验**（节点数/深度/`let` 位置），深度越大的表达式越贵，最深的 conditional 约 +3 µs。这是实现 P0 预算的固定代价，而且只付一次——规则编译一次、对成千上万单据求值的场景里，摊薄后为 0。
- 这里还有个反例值得记下来：一开始把 `let` 从语法层面排除（`expressionOrLet` 包一层），21 字符的算术表达式解析从 7 µs 涨到 42 µs——包一层就让 ANTLR 的 SLL 预测失效。最后改成在 AST 上校验，语法保持扁平。**语法结构对 ANTLR 的影响不亚于语义本身。**
- 单机噪声约 ±1 µs，小数位不要当真，看量级。

## 测试策略

`mvn verify` 共 404 个测试：

| 模块 | 数量 | 内容 |
| --- | --- | --- |
| `expr-core` | 20 | 值模型、结构相等、JSON 输出、字面量转义、span 表不可变、源码守卫 |
| `expr-parser-antlr` | 19 | 优先级、结合性、AST 形状、错误位置、`let` 位置约束 |
| `expr-parser-recursive` | 15 | 同上，针对手写实现 |
| `expr-document` | 28 | XML/TOML/YAML 映射、后缀分发、安全限制（XXE、递归别名、重复键）、预算 |
| `expr-cli` | 322 | 求值语义、CLI 行为（含三种文档后缀）、88 条语料 × 3 的差分测试、生成式与变异模糊测试、安全边界 |

差分测试（`ConformanceTest`）是这次替换的验收标准：对同一批语料，两个前端必须构建出相等的 AST；语料能求值时，两边结果必须结构相等；语料非法时，两边必须同时拒绝，求值错误的错误码必须一致；两个前端对同一个节点报告的位置也必须相同（否则诊断的 caret 宽度会随 `-p` 变化）。这样语法重构才有安全网。

语料是手工枚举的，覆盖"作者想得到的写法"。为了覆盖想不到的，`FuzzDifferentialTest` 用固定种子（失败可复现）生成 2000 条语法合法的表达式，再对 10 个种子串做 1500 次字符级变异（增/删/改），两侧必须对每条输入给出相同的接受/拒绝、相同的 AST、相同的值或错误码。写这个测试的当天它就抓到一个真实差异：ANTLR 允许 `let` 出现在任意操作数位置，而手写解析器只允许在语句位置——现在两侧统一。

安全边界（`SafetyTest`）逐条对应上面的预算表：5 万层括号、5 万字符源、800 节点链、`(.*a){20}a` 的灾难性回溯、`1e999999999`、`1e-300 * 1e-300`、单实例并发解析 3200 次、共享 `Program` 并发求值。

基准模块没有单元测试——它的产物是数字，不是断言。

## CI

`.github/workflows/ci.yml`：

- `push` / `pull_request` / 手动触发。
- JDK 17、21、25 矩阵，`mvn -B -ntp verify`（含 ANTLR 代码生成、编译、全部测试），JDK 21 顺带生成覆盖率报告。
- 上传 surefire 报告与 jacoco 报告。
- 独立 `package` job 打 shaded jar，冒烟运行表达式、输入预算与 XML/TOML/YAML 文件查询，产物上传为 artifact。
- 独立 `benchmark` job：`-l` 校验 7 个基准方法都已注册（参数展开后共 26 个用例），再以短模式跑一遍 JMH，结果 JSON 与 `benchmarks.jar` 上传为 artifact。**CI 上的数字只证明基准能跑通，不作为性能结论**——共享 runner 的噪声比被测差异还大，要结论就在固定机器上跑上面那条命令。

## 目录

```
expr-core/              AST、求值器、函数库、错误模型、预算（Limits/SourceGuard/AstGuard/Patterns/Numbers）、Program 门面
expr-parser-antlr/
  src/main/antlr4/io/github/edidada/expr/antlr/Expr.g4
  src/main/java/.../AstBuilder.java
  src/main/java/.../AntlrExpressionParser.java
expr-parser-recursive/
  src/main/java/.../Lexer.java
  src/main/java/.../RecursiveDescentExpressionParser.java
expr-document/
  src/main/java/.../Documents.java         按后缀分发与限额读取
  src/main/java/.../XmlReader.java         StAX XML 映射（禁用 DTD）
  src/main/java/.../TomlDocuments.java     tomlj 映射
  src/main/java/.../YamlDocuments.java     SnakeYAML SafeConstructor 映射
expr-cli/
  src/main/java/.../Main.java
  src/test/java/.../ConformanceTest.java
  src/test/java/.../FuzzDifferentialTest.java
  src/test/java/.../SafetyTest.java
  src/test/java/.../DocumentCliTest.java
expr-benchmark/
  src/main/java/.../Workloads.java          共用语料：4 种表达式 + 3 档文档
  src/main/java/.../ParseBenchmark.java     第 1 层
  src/main/java/.../EvaluateBenchmark.java  第 2 层
  src/main/java/.../PipelineBenchmark.java  第 3 层
  src/main/java/.../DocumentBenchmark.java  文档解析基线
docs/recursive-descent.md                  手写递归下降实现说明
docs/review-2026-12-15.md                 代码评审与逐项优化记录
.github/workflows/ci.yml
```
