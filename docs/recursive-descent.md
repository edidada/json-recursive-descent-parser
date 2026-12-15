# 手写递归下降解析器

`expr-parser-recursive` 模块里的实现，是整个项目的参照物：ANTLR 前端读语法文件生成代码，这里则是纯手写——一个扫描器加一组方法，每个方法对应优先级阶梯上的一层。它不进入运行时依赖，只在差分测试里作为 oracle 使用，同时也用来回答"生成式解析器到底贵在哪"。

本文说明它怎么工作、为什么这么写、以及改它的时候容易踩什么。

| 文件 | 职责 |
| --- | --- |
| `Lexer.java` | 单遍扫描，产出扁平 token 列表，带行列号 |
| `Token.java` / `TokenType.java` | 词素 + 位置；枚举覆盖所有终结符 |
| `RecursiveDescentExpressionParser.java` | 外壳（无状态）+ 内部类 `Session`（一次解析的全部状态） |

## 一次 parse 的完整路径

```
source
  │
  ├─ SourceGuard.check(text, limits)      括号嵌套预扫描，O(n)，跳过字符串与注释
  │
  ├─ new Session(text, limits)            每次解析新建，不复用
  │     ├─ Lexer.tokenize()               → List<Token>，末尾补 EOF
  │     ├─ let()                          → Node（AST 根）
  │     ├─ 检查尾部 token 是不是 EOF        → 多余内容报 E_SYNTAX
  │     └─ AstGuard.check(...)            节点数/深度/let 位置
  │
  └─ new Parsed(node, source, "recursive", spans)
```

`parse` 外面套了一层 `catch (StackOverflowError)`，转成 `E_DEPTH`。这是最后一道兜底：正常情况下 `SourceGuard` 的嵌套检查会先拦住，但 JVM 栈大小与表达式形状的组合无法完全事先预测。

## 词法层

手写扫描器的规则简单，但有几处必须显式处理，否则和 ANTLR 的词法分析器对不上：

**最长匹配。** 两字符运算符先于单字符前缀匹配。`=~` 必须整体识别成 `MATCH`，否则 `=` 和 `~` 会拆开；`??` 与 `?` 同理（这直接决定了 `a ?? b ? c : d` 能被正确切分）。代码里先查一个 `switch` 得到"可能的双字符 token"，命中就吃两个字符，否则退到单字符表。

**关键字先于标识符。** `let`、`in`、`is`、`not`、`null`、`true`、`false` 扫描完整标识符后查表，命中就换类型。等价于语法里把关键字规则写在 `ID` 之前。因此 `letter` 仍是标识符，`in` 不能当字段名——除非在 `.` 之后，那里 `expect(IDENT)` 只接受 `IDENT`，所以 `$.in` 这种写法是不允许的。

**数字。** 整数部分必选，小数部分只在 `.` 后紧跟数字时吞入（所以 `1.foo` 是 `1 . foo` 三个 token，而不是坏数字），指数部分只有在 `e/E` 后确实跟着数字时才吞入（`1e` 是 `1` 和标识符 `e`）。这与 ANTLR 里 `INT ('.' INT)? (('e'|'E') ('+'|'-')? INT)?` 的备选顺序一致。

**字符串。** 单双引号都支持，反斜杠转义跳过下一个字符（不在词法层解释转义，交给 `Literals.string`），不允许裸换行——遇到换行即报 `E_LEX`。

**注释。** `#` 到行尾、`//` 到行尾、`/* */` 块注释。块注释未闭合报 `E_LEX`。

**位置。** 每个 token 记录 1 基的行列号和原始字符偏移。`advance()` 逐字符推进并维护行列，所以扫描器是 O(n) 单遍，没有回退。

词法错误直接抛 `ExprException.parse("E_LEX", ...)`，带 span，而不是返回一个"错误 token"让语法层再判断——手写实现没有错误恢复的需求，早失败更简单。

## 语法层：一条优先级阶梯

每一层一个方法，方法体只有两种形态：**左结合层用 `while` 循环**，**右结合层递归调用自己**。从低到高：

| 层 | 运算符 | 结合性 | 方法 |
| --- | --- | --- | --- |
| 1 | `let x = e; body` | 前缀，body 延伸到底 | `let()` |
| 2 | `c ? a : b` | 右 | `conditional()` |
| 3 | `??` | 左 | `coalesce()` |
| 4 | `\|\|` | 左 | `or()` |
| 5 | `&&` | 左 | `and()` |
| 6 | `in` | 左 | `membership()` |
| 7 | `=~` `!~` | 左 | `regex()` |
| 8 | `==` `!=` | 左 | `equality()` |
| 9 | `<` `<=` `>` `>=` | 左 | `relational()` |
| 10 | `+` `-` | 左 | `additive()` |
| 11 | `*` `/` `%` | 左 | `multiplicative()` |
| 12 | `!` `-`（前缀） | 右 | `unary()` |
| 13 | `.` `[]` `is [not] null` | 左 | `postfix()` |
| 14 | 字面量、`$`、标识符、调用、`()`、`[]`、`{}` | — | `primary()` |

左结合层的形状是固定的，`additive()` 就是模板：

```java
private Node additive() {
    Token start = peek();
    Node left = multiplicative();
    while (true) {
        Node.BinaryOp op;
        if (match(TokenType.PLUS))  op = Node.BinaryOp.ADD;
        else if (match(TokenType.MINUS)) op = Node.BinaryOp.SUB;
        else return left;
        left = node(new Node.Binary(op, left, multiplicative()), start);
    }
}
```

三层含义值得点出来：

- **`while` 循环 = 左结合。** 每转一圈就把已有结果包成左子树，`1 - 2 - 3` 得到 `(1-2)-3`。
- **递归调用自己 = 右结合。** `conditional()` 的两个分支调 `let()`，所以 `a ? b : c ? d : e` 自然成为 `a ? b : (c ? d : e)`，不需要额外代码。
- **`start` 在下降之前取。** 它是这一整个子表达式的起点 token，用于最后算 span。

`unary()` 里 `-` 同时是前缀和二元运算符，靠层级区分：`additive()` 只在**两个** `multiplicative()` 之间吃 `-`，出现在操作数位置的 `-` 一定会落到 `unary()`。

`postfix()` 用同一个 `while` 支持链式后缀：`$.items[0].price is not null` 是四次后缀循环，每个都在同一个 `start` 上重算 span，于是最外层 span 覆盖整条链——和 ANTLR 侧一致。

**全程 LL(1)，没有回溯。** 每个决策点最多看一个 token，`peek()` 只读不消费。这也是它能跑到 47 MB/s 的原因之一：ANTLR 的 ALL(*) 在面对左递归时需要做 ATN 模拟，而这里没有这种开销。

## 无状态：`Session` 模式

最初的版本把 token 列表、游标、span 表和 `last` token 挂在解析器字段上。类被当成无状态组件到处共享（`Workloads`、CLI），并发时就会串值——一次解析的 span 被另一次覆盖，AST 还是对的，只是诊断指向随机位置。这种 bug 极难复现。

现在公有对象只有 `NAME` 一个常量，`parse` 里 `new Session(text, limits)`，一次解析的全部状态都在这个对象里，方法结束时随之丢弃。改动本身很小，但它是"这个类可以安全共享"这个前提从注释变成事实的地方。

```java
@Override
public Parsed parse(String source, Limits limits) {
    String text = source == null ? "" : source;
    try {
        SourceGuard.check(text, limits);
        return new Session(text, limits).parse();
    } catch (StackOverflowError error) {
        throw ExprException.parse("E_DEPTH", "expression is too deeply nested to parse", Span.NONE, text);
    }
}
```

## span 是怎么算出来的

AST 节点不携带位置（`Node` 是纯结构 record，`equals` 只看结构），位置存在 `Parsed` 的旁表 `IdentityHashMap<Node, Span>` 里。写旁表的只有一处：

```java
private <T extends Node> T node(T node, Token start) {
    int from = start.offset();
    int to = last == null ? from : last.offset() + last.text().length();
    spans.put(node, Span.of(start.line(), start.column(), Math.max(to - from, 1)));
    return node;
}
```

这里依赖两个约定：

- `last` 永远是**最近消费掉的那个非 EOF token**。`advance()` 遇到 EOF 不推进，避免死循环，也避免 `last` 被 EOF 污染。
- 建节点的时机是"这个子表达式的最后一个 token 已经吃完"之后，所以 `last` 的末尾就是子表达式的右边界。左边界由调用方在下降前用 `start = peek()` 捕获传进来。

两个后果：

1. **span 覆盖整个子表达式，不只是首 token。** 早期版本记的是 `Span.of(start.line(), start.column())`，宽度恒为 1，于是诊断的 caret 只有一个字符宽，而 ANTLR 侧给的是整段宽度——同一个错误在 `-p antlr` 和 `-p recursive` 下画出来的下划线长度不同。现在两侧统一，`ConformanceTest` 有一条断言逐节点比对 span。
2. **括号不贡献 span。** `primary()` 遇到 `(` 时解析内部表达式、匹配 `)`，然后**原样返回内部节点**，不给它重新打 span。所以 `(1+2)*3` 里 `1+2` 这个节点指向 `1+2` 而不是 `(1+2)`。这是刻意的：括号是语法噪音，不是表达式的一部分，ANTLR 侧也做同样处理。

## `let` 是语句，不是操作数

`let x = e; body` 会吞掉后面所有内容，所以它只能出现在**边界位置**：整个表达式的最外层、条件分支、下标、函数实参、数组/对象元素。

手写实现里这个约束是**结构性的**：整条优先级阶梯只在几个边界位置调 `let()`（根、条件分支、下标、函数实参、括号内、数组/对象元素），其余地方一律从 `conditional()` 或更低一层继续下降。`1 + let x = 2; x` 里 `+` 的右操作数会一路降到 `primary()`，那里没有 `LET` 分支，于是报 `unexpected token 'let'`。

括号是个例外，值得单独说：`primary()` 遇到 `(` 时仍然调 `let()`，所以 `(let x = 1; x)` 在手写解析器里是能过的。但括号不产生节点，这个 `Let` 的父节点仍然是外层表达式，`AstGuard` 会按父节点的位置判定——`1 + (let x = 2; x)` 两侧都拒绝，`(let x = 2; x)` 单独成立时两侧都接受。约束最终在 AST 上收敛，而不是在语法形状上。

这一层有个隐含的好处：没有语句序列。`let x = 1; x; x` 的 body 只是一个表达式，第二个 `;` 会作为多余 token 报错。作用域规则因此可以一句话说完——`let` 绑定的作用域就是后面那一个表达式。

ANTLR 的语法做不到这种"结构性约束"，因为 `expression` 是左递归规则，`let` 一旦作为它的一个备选，就会在每个操作数位置都被接受。把 `let` 挪到辅助规则 `expressionOrLet` 里可以让语法重新变严格，代价是 `expression` 经辅助规则回指自身，ANTLR 的 SLL 预测退化：21 字符的算术表达式解析从 7 µs 涨到 42 µs。

最终的选择是让语法保持扁平，把约束放到 AST 上校验（`AstGuard`）——它本来就要遍历一遍统计节点数和深度，"这个 `let` 处在语句位置吗"只是同一遍遍历里多带一个布尔。两侧接受/拒绝的集合因此完全一致，代价是一次本来就要付的遍历。

## 错误与诊断

所有语法错误都是 `E_SYNTAX`，消息形如 `expected ';' but found '}'`，span 指向出问题的 token（不是上一个）。渲染出来是编辑器风格的诊断：

```
PARSE E_SYNTAX: expected ';' but found '}' (line 2, column 12)
let x = 1
           ^
```

caret 宽度取 `span.length()`，所以指向整个子表达式的错误（例如 `let` 位置错误）会画出整段下划线，指向单个 token 的错误只画一个字符。

`ExprException.Phase` 把解析期和求值期区分开，CLI 用同一套渲染。这个设计的目的很实际：写规则的人不关心错误来自哪一层，只关心位置和原因。

## 与预算的接合点

手写前端在三处接入资源限制，位置和 ANTLR 前端完全对应：

1. **解析前**：`SourceGuard.check` 检查源码长度和括号嵌套层数。它自带一个短路——源码短于 `maxNestingDepth` 时直接跳过扫描，普通规则不受影响。
2. **解析中**：数字字面量过 `Numbers.literal`，超精度/标度立刻报 `E_NUMBER_RANGE`，而不是等到求值才发现。
3. **解析后**：`AstGuard.check` 统计节点数与 AST 深度，顺带校验 `let` 位置。

这里有个容易搞混的区别：**源码嵌套深度 ≠ AST 深度**。`1+1+1+...` 一个括号都没有，却会产生左深的树，求值器递归走它照样能爆栈。所以两个数字分开管：`SourceGuard` 管括号，`AstGuard` 管树。

## 复杂度与性能

- 词法：O(n) 单遍，每个字符常数次比较。
- 语法：O(tokens)，每个 token 被消费一次；`spans` 用 `IdentityHashMap`，每个节点一次写入。
- 内存：token 列表 + AST + span 表，都是 O(n)；没有解析树中间产物（ANTLR 会额外造一棵 ParseTree 再访问成 AST，这是它固定多花 2–3 µs 的主要来源之一）。

实测（本机，µs）：21 字符的算术表达式约 1.2 µs，83 字符约 2.5 µs，斜率约 0.021 µs/字符（≈47 MB/s），截距 0.6 µs。加固后相比加固前每字符成本基本不变，多的是每节点一次 span 写入和守卫检查——都是一次性开销。

## 加一个运算符要改几处

以加一个二元比较 `~=`（近似等于）为例，清单固定为 6 步：

1. `TokenType` 加枚举值，`Lexer.operatorOrPunctuation` 里加双字符匹配（注意顺序：先双后单）。
2. `Node.BinaryOp` 加枚举值；若是新节点类型，还要在 `Node.children` 里补一条——打印器、守卫、测试都从这里取子节点，漏了会导致 `AstGuard` 少算节点。
3. 在合适的优先级层加分支（模板就是 `additive()` 的 `while`）。
4. `Expr.g4` 加对应备选，注意放在正确的优先级位置，且左递归备选要 `<assoc=left>`。
5. `AstBuilder` 加 visit 方法，`sign`/`span` 的取法和同层其他运算符保持一致。
6. `ConformanceTest` 加语料：至少一条正向、一条优先级相关的（验证它和邻居的先后），会自动跑三条断言（AST 一致、值一致、span 一致）。

第 6 步不能省。差分测试只能证明"两侧一致"，两侧一起错是测不出来的。

## 已知取舍

- **`is not null` 是贪婪匹配。** `match(IS)` 之后只要看到 `NOT` 就吃掉，然后强制要求 `null`。所以 `a is not b` 会报 `expected 'null' after 'is'`，而不是"未知运算符"。这个取舍让实现简单，错误信息略绕。
- **`.` 之后只接受 `IDENT`。** `$.items` 可以，`$.[0]` 不行，`$.true` 也不行。语法侧相同。
- **没有尾调用优化。** 极深但合法的表达式（例如没有括号的 10 万个 `1+1`）会构造出左深的树，靠 `maxAstDepth` 拦住，而不是靠迭代化求值。要支持那种规模得把求值器改成显式栈，属于另一个量级的改动。
- **错误只报第一个。** ANTLR 能靠错误恢复一次报多个语法错误，这里遇到第一个就抛。对 CLI 是合理取舍，做 IDE 集成时应该换回来。

## 怎么验证它没坏

三道验证，按成本从低到高：

1. `ConformanceTest`（`expr-cli` 模块）：88 条语料 × 3 条断言——两个前端产出的 AST 相等、求值结果（或错误码）相等、逐节点 span 相等。
2. `FuzzDifferentialTest`：固定种子生成 2000 条语法合法的表达式，再对种子做 1500 次字符级变异（增/删/改），要求两侧对每条输入给出相同的接受/拒绝、相同的 AST、相同的值或错误码。这条测试第一天就抓到了 `let` 位置的差异。
3. 手工探针（`D:\develops\git\github\ai_agent_scripts\parse-probe` 下的 `ParseProbe*.java`）：交替解析两套实现的同一份语料，输出耗时。改语法结构时先跑它——ANTLR 的性能退化往往不是渐进的，而是某个规则形状一变就整段垮掉（7 µs → 42 µs 那次就是）。
