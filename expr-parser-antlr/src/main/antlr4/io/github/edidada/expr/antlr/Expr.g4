/*
 * JEX (JSON EXpression) grammar.
 *
 * Precedence, highest first, is the order in which the alternatives of the
 * left-recursive `expression` rule are listed; ANTLR 4 rewrites the recursion and
 * derives the precedence numbers from that order.
 *
 *   postfix      x is null / x is not null
 *   unary        !x   -x
 *   multiplicative
 *   additive
 *   relational
 *   equality
 *   regex        =~  !~
 *   membership   in
 *   logical and  &&
 *   logical or   ||
 *   coalesce     ??
 *   conditional  ? :   (right associative)
 *   let ... in ...
 *
 * `let` is listed here to keep the rule set flat. Routing it through a separate
 * `expressionOrLet` helper (so that it could be excluded from operand positions at the
 * grammar level) made `expression` reachable from itself through that helper, which
 * degrades ANTLR's SLL prediction on every expression: parsing a 21-character formula
 * went from 4.7 us to 42 us. The restriction is therefore enforced on the produced AST
 * instead, see `AstGuard.checkLetPlacement`, which is both cheaper and easier to keep in
 * sync with the hand-written parser.
 *
 * Tokens are declared keywords-first so that `is`, `in`, `let`, ... win over
 * IDENTIFIER on equal-length matches.
 */
grammar Expr;

program
    : expression EOF
    ;

expression
    : expression IS NOT? NULL_LIT                                   # nullCheckExpr
    | (BANG | MINUS) expression                                     # unaryExpr
    | expression (STAR | SLASH | PERCENT) expression                 # multiplicativeExpr
    | expression (PLUS | MINUS) expression                          # additiveExpr
    | expression (LT | LE | GT | GE) expression                      # relationalExpr
    | expression (EQ | NE) expression                               # equalityExpr
    | expression (MATCH | NOT_MATCH) expression                      # regexExpr
    | expression IN expression                                       # membershipExpr
    | expression AND_OP expression                                   # logicalAndExpr
    | expression OR_OP expression                                    # logicalOrExpr
    | expression COALESCE expression                                 # coalesceExpr
    | <assoc=right> expression QUESTION expression COLON expression  # conditionalExpr
    | LET ID ASSIGN expression SEMI expression                       # letExpr
    | primary                                                        # primaryExpression
    ;

primary
    : primary DOT ID                                                 # fieldPrimary
    | primary LBRACKET expression RBRACKET                            # indexPrimary
    | literal                                                         # literalPrimary
    | ID LPAREN arguments? RPAREN                                     # callPrimary
    | ID                                                              # identifierPrimary
    | ROOT                                                            # rootPrimary
    | LPAREN expression RPAREN                                        # parenPrimary
    | arrayLiteral                                                    # arrayPrimary
    | objectLiteral                                                   # objectPrimary
    ;

literal
    : STRING
    | NUMBER
    | TRUE
    | FALSE
    | NULL_LIT
    ;

arrayLiteral
    : LBRACKET (expression (COMMA expression)*)? RBRACKET
    ;

objectLiteral
    : LBRACE (pair (COMMA pair)*)? RBRACE
    ;

pair
    : (STRING | ID) COLON expression
    ;

arguments
    : expression (COMMA expression)*
    ;

// ---------------------------------------------------------------- keywords ---

LET       : 'let' ;
IN        : 'in' ;
IS        : 'is' ;
NOT       : 'not' ;
NULL_LIT  : 'null' ;
TRUE      : 'true' ;
FALSE     : 'false' ;

// --------------------------------------------------------------- operators ---

EQ        : '==' ;
NE        : '!=' ;
LE        : '<=' ;
GE        : '>=' ;
LT        : '<' ;
GT        : '>' ;
MATCH     : '=~' ;
NOT_MATCH : '!~' ;
AND_OP    : '&&' ;
OR_OP     : '||' ;
COALESCE  : '??' ;
ASSIGN    : '=' ;
QUESTION  : '?' ;
COLON     : ':' ;
PLUS      : '+' ;
MINUS     : '-' ;
STAR      : '*' ;
SLASH     : '/' ;
PERCENT   : '%' ;
BANG      : '!' ;
LPAREN    : '(' ;
RPAREN    : ')' ;
LBRACKET  : '[' ;
RBRACKET  : ']' ;
LBRACE    : '{' ;
RBRACE    : '}' ;
COMMA     : ',' ;
DOT       : '.' ;
SEMI      : ';' ;
ROOT      : '$' ;

// ---------------------------------------------------------------- literals ---

NUMBER
    : DIGIT+ ('.' DIGIT+)? ([eE] [+-]? DIGIT+)?
    ;

STRING
    : '"' ( '\\' . | ~["\\\r\n] )* '"'
    | '\'' ( '\\' . | ~['\\\r\n] )* '\''
    ;

ID
    : [a-zA-Z_] [a-zA-Z_0-9]*
    ;

// ------------------------------------------------------------ trivia --------

WS
    : [ \t\r\n\u000B\u000C]+ -> skip
    ;

LINE_COMMENT
    : ('//' | '#') ~[\r\n]* -> skip
    ;

BLOCK_COMMENT
    : '/*' .*? '*/' -> skip
    ;

fragment DIGIT : [0-9] ;
