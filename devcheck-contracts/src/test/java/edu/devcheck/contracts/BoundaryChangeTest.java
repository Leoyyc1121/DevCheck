package edu.devcheck.contracts;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

class BoundaryChangeTest {
    private static BoundaryChange.Source source(String side, String code) {
        return new BoundaryChange.Source(side+"-id","Shipping.java",1,code,side);
    }

    private static Optional<BoundaryChange> delta(String before, String after) {
        return BoundaryChange.detect("MODIFIED","Shipping.java",null,
                List.of(source("WORKTREE",after),source("BASELINE",before)));
    }

    @Test void keepsTheRecordedDirectionForBothUpperAndLowerBounds() {
        for (String symbol : List.of(">", "<")) {
            String a="if (total "+symbol+"= 5000) {";
            String b="if (total "+symbol+" 5000) {";
            var strict=delta(a,b).orElseThrow();
            assertFalse(strict.includesEquality());
            assertEquals("total "+symbol+"= 5000",strict.baseline());
            assertEquals("total "+symbol+" 5000",strict.worktree());
            assertTrue(delta(b,a).orElseThrow().includesEquality());
        }
        assertTrue(delta("return -1 < price;","return -1 <= price;").orElseThrow().includesEquality());
        assertTrue(delta("if (数量 < 库存) return;","if (数量 <= 库存) return;").isPresent());
    }

    @Test void requiresTwoKnownCompleteSidesAndOneChangedComparison() {
        String old="if (total >= 5000) {", now="if (total > 5000) {";
        var base=source("BASELINE",old);
        var disk=source("WORKTREE",now);
        var renamed=new BoundaryChange.Source("moved","Free.java",1,now,"WORKTREE");
        assertTrue(BoundaryChange.detect("RENAMED","Free.java","Shipping.java",List.of(base,renamed)).isPresent());
        for(var pair:List.of(List.of(base), List.of(base,base), List.of(base,source(null,now)),
                List.of(base,renamed), List.of(base,disk,disk),
                List.of(base,new BoundaryChange.Source("partial","Shipping.java",4,now,"WORKTREE"))))
            assertTrue(BoundaryChange.detect("MODIFIED","Shipping.java",null,pair).isEmpty());
        for (String changed : List.of(old, "if (total > 5001) {", "if (sum > 5000) {", "if (total < 5000) {",
                "if (total > 5000 && vip) {", now+"\nreturn 42;"))
            assertTrue(delta(old,changed).isEmpty());
        for (String prefix : List.of("/*\n", "String text = \"\"\"\n", "... [TRUNCATED: missing]\n",
                "// ", "if (other && "))
            assertTrue(delta(prefix+old,prefix+now).isEmpty());
        assertTrue(delta(old+"\nreturn 1;",now+"\nreturn 2;").isEmpty());
    }
}
