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
| `expr-cli` | 命令行入口（shade 打成可执行 jar）、差分测试与端到端测试 |

依赖方向严格单向：`expr-core` 不依赖任何解析器，两个前端只依赖 `expr-core`，CLI 依赖全部。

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
| `-d, --doc <json>` | 绑定到 `$` 的文档 |
| `-D, --doc-file <path>` | 从文件读取文档 |
| `--ast` | 打印 AST 而非结果 |
| `--pretty` | 美化输出 |
| `-h, --help` | 帮助 |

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
- 数字统一用 `BigDecimal`，避免 `0.1 + 0.2` 和金额运算的浮点误差。
- 导航到 `null` 返回 `null`（`$.missing.deep` 不报错）；导航到错误类型报错，避免静默吞掉字段名拼写错误。
- 内置函数：`len` `upper` `lower` `trim` `abs` `ceil` `floor` `round` `sum` `avg` `min` `max` `keys` `values` `contains` `startsWith` `endsWith` `split` `join` `replace` `type` `toNumber` `toString`。

## 设计要点

**AST 与前端解耦。** `Node` 是 sealed interface，节点是 record，`equals` 完全结构化。生成式解析器和手写解析器产出同一种树，求值器与 CLI 看不到任何 ANTLR 类型。ANTLR 的 API 只出现在 `AstBuilder` 和 `AntlrExpressionParser` 两个类里。

**位置信息放旁表。** 源码位置存在 `Parsed` 的 `IdentityHashMap<Node, Span>` 中，不进入 record 字段。好处是：结构相同的节点仍可 `equals`（差分测试成立），而同一子表达式出现两次时又能分别定位到各自列号。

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

结论：语法一旦进入“运算符多、优先级层次深、还要精确报错”的区间，手写方案的可维护性下降很快；ANTLR 把语法从命令式代码变成声明式规范，代价是一个构建期插件和一个运行期依赖。

## 测试策略

`mvn verify` 共 235 个测试：

| 模块 | 数量 | 内容 |
| --- | --- | --- |
| `expr-core` | 11 | 值模型、结构相等、JSON 输出、字面量转义 |
| `expr-parser-antlr` | 17 | 优先级、结合性、AST 形状、错误位置 |
| `expr-parser-recursive` | 13 | 同上，针对手写实现 |
| `expr-cli` | 195 | 求值语义、CLI 行为，以及 82 条语料 × 2 的差分测试 |

差分测试（`ConformanceTest`）是这次替换的验收标准：对同一批语料，两个前端必须构建出相等的 AST；语料能求值时，两边结果必须结构相等；语料非法时，两边必须同时拒绝，求值错误的错误码必须一致。这样语法重构才有安全网。

## CI

`.github/workflows/ci.yml`：

- `push` / `pull_request` / 手动触发。
- JDK 17 与 21 矩阵，`mvn -B -ntp verify`（含 ANTLR 代码生成、编译、全部测试）。
- 上传 surefire 报告。
- 独立 `package` job 打 shaded jar，并用一条真实表达式做冒烟测试，产物上传为 artifact。

## 目录

```
expr-core/              AST、求值器、函数库、错误模型
expr-parser-antlr/
  src/main/antlr4/io/github/edidada/expr/antlr/Expr.g4
  src/main/java/.../AstBuilder.java
  src/main/java/.../AntlrExpressionParser.java
expr-parser-recursive/
  src/main/java/.../Lexer.java
  src/main/java/.../RecursiveDescentExpressionParser.java
expr-cli/
  src/main/java/.../Main.java
  src/test/java/.../ConformanceTest.java
.github/workflows/ci.yml
```
