package io.github.edidada.expr.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceGuardTest {

    @Test
    void countsBracketNesting() {
        assertEquals(3, SourceGuard.nestingDepth("[[[1]]]", 100));
        assertEquals(2, SourceGuard.nestingDepth("([1])", 100));
        assertEquals(2, SourceGuard.nestingDepth("{a: [1]}", 100));
    }

    @Test
    void ignoresBracketsInsideStringsAndComments() {
        assertEquals(0, SourceGuard.nestingDepth("\"(((((\" + 1", 100));
        assertEquals(0, SourceGuard.nestingDepth("'[[[[' + 1", 100));
        assertEquals(0, SourceGuard.nestingDepth("1 /* ((((( */ + 2", 100));
        assertEquals(0, SourceGuard.nestingDepth("# (((((\n1 + 2", 100));
    }

    @Test
    void stopsScanningOnceTheLimitIsPassed() {
        String deep = "(".repeat(1000);
        assertEquals(11, SourceGuard.nestingDepth(deep, 10));
    }

    @Test
    void longSourceIsRejectedWithALocatedError() {
        Limits limits = Limits.EXPRESSION.withMaxSourceLength(32);
        ExprException error = assertThrows(ExprException.class,
                () -> SourceGuard.check("x".repeat(33), limits));
        assertEquals("E_LIMIT", error.errorCode());
        assertEquals(ExprException.Phase.PARSE, error.phase());
    }

    @Test
    void nestingBeyondTheBudgetIsRejected() {
        Limits limits = Limits.EXPRESSION.withMaxNestingDepth(4);
        ExprException error = assertThrows(ExprException.class,
                () -> SourceGuard.check("[[[[[1]]]]]", limits));
        assertEquals("E_LIMIT", error.errorCode());
        assertTrue(error.getMessage().contains("nested"), error.getMessage());
    }

    @Test
    void reasonableInputPasses() {
        assertDoesNotThrow(() -> SourceGuard.check("let x = [1, {a: 2}]; x", Limits.EXPRESSION));
    }
}
