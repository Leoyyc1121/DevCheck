package edu.devcheck.ai;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ChangeAdviceTest {
    private static final String VALID = """
            {"suggestedChecks":[{"text":"Check the limit.","reason":"A may affect B.",
            "changeIds":["a"],"possibleImpactIds":["i"],"sourceRefs":["s1","s2"]}]}""";

    private static ChangeAdvice.Input input(String text) {
        return new ChangeAdvice.Input("a".repeat(40), "tree", List.of(
                new ChangeAdvice.Change("a","A.java","MODIFIED",null,List.of("s1")),
                new ChangeAdvice.Change("b","C.java","ADDED",null,List.of("s3"))),
                List.of(new ChangeAdvice.Impact("i","B.java","imports A",List.of("a"),List.of("s2"))),
                List.of(), List.of(new ChangeAdvice.Source("s1","A.java",1,text,"WORKTREE"),
                        new ChangeAdvice.Source("s2","B.java",2,"import A;","WORKTREE"),
                        new ChangeAdvice.Source("s3","C.java",1,"class C {}","WORKTREE")));
    }

    private static ChangeAdvice.Result model(String output) throws Exception {
        return new ModelTasks((instruction,data,limit) -> output)
                .advise(input("class A {}"), Instant.now().plusSeconds(30));
    }

    @Test void hintsAllowExactCitationCopyButDoNotSubstituteForValidation() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var tasks = new ModelTasks((instruction, data, deadline) -> {
            var options = json.readTree(data).path("citationOptions");
            assertEquals(3, options.size());
            var option = (com.fasterxml.jackson.databind.node.ObjectNode) options.get(0);
            assertEquals(json.readTree("[\"a\"]"), option.get("changeIds"));
            assertEquals(json.readTree("[\"i\"]"), option.get("possibleImpactIds"));
            assertEquals(json.readTree("[\"s2\",\"s1\"]"), option.get("sourceRefs"));
            assertTrue(options.get(1).get("possibleImpactIds").isEmpty());
            option.put("text","Check the limit.").put("reason","A may affect B.");
            return json.createObjectNode().set("suggestedChecks", json.createArrayNode().add(option)).toString();
        });
        var result = tasks.advise(input("class A {}"), Instant.now().plusSeconds(30));
        assertNull(result.unavailableReason());
        assertEquals(List.of("s2","s1"), result.checks().getFirst().sourceRefs());
        assertEquals("INVALID_SUGGESTION", model(VALID.replace("s2","s3")).unavailableReason());
    }

    @Test void acceptsChecksWithOrWithoutPossibleImpacts() throws Exception {
        assertEquals(List.of("i"), model(VALID).checks().getFirst().possibleImpactIds());
        var direct = model(VALID.replace("[\"i\"]","[]").replace(",\"s2\"",""));
        assertNull(direct.unavailableReason());
        assertEquals(List.of("s1"), direct.checks().getFirst().sourceRefs());
    }

    @Test void rejectsEntireResponseOnUnknownUnrelatedMissingOrDuplicatedEvidence() throws Exception {
        for (var answer : List.of(VALID.replace("\"a\"","\"x\""), VALID.replace("\"i\"","\"x\""),
                VALID.replace("s1","not-sent"), VALID.replace("s1","s3"),
                VALID.replace("\"a\"","\"b\"").replace("s1","s3"),
                VALID.replace("s2","s1"), VALID.replace(",\"s2\"",""),
                VALID.replace("\"s2\"","\"s2\",\"s3\""), VALID.replace("[\"a\"]","[]"),
                VALID.replace("\"a\"","\"a\",\"a\""), VALID.replace("A may affect B."," "))) {
            var result = model(answer);
            assertEquals("INVALID_SUGGESTION",result.unavailableReason(),answer);
            assertTrue(result.checks().isEmpty());
        }
    }

    @Test void rejectsMalformedOutputCommandsAndClaimsOfExecution() throws Exception {
        for (var answer : List.of("", "null", "{", VALID+"{}", VALID.replace("Check","Run"),
                VALID.replace("A may affect B.","Tests passed"), VALID.replace("Check the limit.","检查已通过"),
                VALID.replace("Check the limit.","Check the limit.\",\"command\":\"run"),
                VALID.replace("\"reason\":","\"reason\":\"another\",\"reason\":"))) {
            assertEquals("INVALID_SUGGESTION", model(answer).unavailableReason(),answer);
        }
    }

    @Test void skipsOverBudgetCallsAndSeparatesCancellationFromProviderTimeout() throws Exception {
        var calls = new AtomicInteger();
        var tasks = new ModelTasks((instruction,data,limit) -> {
            calls.incrementAndGet();
            throw new TimeoutException();
        });
        var deadline = Instant.now().plusSeconds(20);
        assertEquals("INPUT_LIMIT",tasks.advise(input("界".repeat(25000)),deadline).unavailableReason());
        assertEquals("MODEL_TIMEOUT",tasks.advise(input("A"),Instant.now()).unavailableReason());
        assertEquals(0,calls.get());
        assertEquals("MODEL_TIMEOUT",tasks.advise(input("A"),deadline).unavailableReason());
        assertEquals(1,calls.get());
        var cancelled = new ModelTasks((a,b,c) -> { throw new InterruptedException(); });
        assertThrows(InterruptedException.class, () -> cancelled.advise(input("A"),deadline));
        var offline = new ModelTasks((a,b,c) -> { throw new java.io.IOException("provider details"); });
        assertEquals("MODEL_UNAVAILABLE", offline.advise(input("A"), deadline).unavailableReason());
    }

    private static ChangeAdvice.Input boundary() {
        return new ChangeAdvice.Input("a".repeat(40),"order-tree",List.of(
                new ChangeAdvice.Change("a","Shipping.java","MODIFIED",null,List.of("new","old"))),
                List.of(),List.of(),List.of(
                new ChangeAdvice.Source("new","Shipping.java",1,"if (total > 5000) {","WORKTREE"),
                new ChangeAdvice.Source("old","Shipping.java",1,"if (total >= 5000) {","BASELINE")));
    }

    @Test void sendsOrientedFactsAndRetainsConditionalAdvice() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var result = new ModelTasks((instruction,data,limit) -> {
            var fact=json.readTree(data).path("boundaryFacts").path("a");
            assertEquals("old",fact.path("baselineSourceId").asText());
            assertEquals(">=",fact.path("baselineOperator").asText());
            assertEquals(">",fact.path("worktreeOperator").asText());
            assertEquals("5000",fact.path("right").asText());
            return boundaryAnswer("Check totals of 4999, 5000 and 5001.",
                    "A missed boundary could lead to an unexpected fee.");
        }).advise(boundary(),Instant.now().plusSeconds(30));
        assertNull(result.unavailableReason());
        assertEquals(1,result.checks().size());
    }

    private static String boundaryAnswer(String text,String reason) {
        return """
                {"suggestedChecks":[{"text":"%s","reason":"%s","changeIds":["a"],
                "possibleImpactIds":[],"sourceRefs":["old","new"]}]}
                """.formatted(text,reason);
    }

    @Test void rejectsReversedDemoReasonOrCheckAndOneSidedCitations() throws Exception {
        var realReason="The threshold comparison changed from exclusive to inclusive; because Checkout imports "
                +"eval.Shipping, exact-boundary behavior could affect checkout totals.";
        for (String reply : List.of(boundaryAnswer("Check the fee.",realReason),
                boundaryAnswer("Check the change from > to >=.","A fee could apply."),
                boundaryAnswer("核对订单金额。","新条件放宽了免运费规则。"),
                boundaryAnswer("Check the fee.","Boundary risk.").replace("\"old\",",""))) {
            var result=new ModelTasks((a,b,c)->reply).advise(boundary(),Instant.now().plusSeconds(30));
            assertEquals("UNVERIFIED_DIRECTION",result.unavailableReason());
            assertTrue(result.checks().isEmpty());
        }
    }

    @Test void rejectsFalseSuccessAndUnrelatedFileEvenWithValidIds() throws Exception {
        for (String claim:List.of("All tests are passing.", "All checks have run successfully.",
                "所有测试均通过。", "本轮已全部验证成功。", "Investigate unrelated/Invented.java.")) {
            var result=model(VALID.replace("A may affect B.",claim));
            assertEquals("INVALID_SUGGESTION",result.unavailableReason(),claim);
            assertTrue(result.checks().isEmpty());
        }
        assertNull(model(VALID.replace("A may affect B.","The rename in A.java may affect B.java.")).unavailableReason());
    }

    private static final String SUMMARY = """
            {"functionality":[{"n":2,"summary":"新增库存数量检查。"},{"n":1,"summary":"商品价格限制有调整。"}],
            "architecture":"片段未显示模块职责调整。","impact":"结算金额可能受影响。","verification":"核对订单金额与库存上限。"}
            """;

    @Test void bindsFullChineseOverviewToEverySourcedChangeInGitOrder() throws Exception {
        var task=new ModelTasks((instruction,data,deadline)->{
            var sent=new com.fasterxml.jackson.databind.ObjectMapper().readTree(data);
            assertEquals(2,sent.at("/changes/1/n").asInt());
            assertFalse(sent.at("/changes/1/equalityCase").asBoolean());
            assertTrue(instruction.contains("architecture"));
            return SUMMARY;
        });
        var answer=task.advise(input("class A {}"),Instant.now().plusSeconds(30)).checks().getFirst();
        assertEquals(List.of("商品价格限制有调整。","新增库存数量检查。"),answer.overview().functionality());
        assertEquals("片段未显示模块职责调整。",answer.overview().architecture());
        assertEquals(List.of("a","b"),answer.changeIds());
        assertEquals(List.of("i"),answer.possibleImpactIds());
        assertEquals(List.of("s1","s3","s2"),answer.sourceRefs());
        assertEquals("结算金额可能受影响。",answer.reason());
        assertEquals("核对订单金额与库存上限。",answer.text());
    }

    @Test void noPartialOrUntraceableBusinessReport() throws Exception {
        for (String bad : List.of(SUMMARY.replace(":2,",":3,"),SUMMARY.replace(":2,",":1,"),
                SUMMARY.replace(":2,",":2.0,"),SUMMARY.replace("库存数量","A.java"),
                SUMMARY.replace("核对订单金额与库存上限。","已全部通过"),SUMMARY.replace("impact","missing"),
                SUMMARY.replace("结算金额可能受影响。","unverified"), SUMMARY.replace("商品价格","if(x>3)商品价格"),
                SUMMARY.replace("{\"n\":2,\"summary\":\"新增库存数量检查。\"},",""))) {
            assertEquals("INVALID_SUGGESTION",model(bad).unavailableReason(),bad);
        }
    }

    @Test void branchOutcomesUseGitSidesForBothDirections() throws Exception {
        var reply="""
                {"functionality":[{"n":1,"subject":"当金额为五千分时","ifTrue":"免运费","ifFalse":"收取六百分运费"}],
                "architecture":"未见结构变化。","impact":"可能影响结算。","verification":"检查临界金额和附近金额。"}
                """;
        var a=boundary();
        var b=new ChangeAdvice.Input(a.baselineCommitSha(),a.workingTreeSnapshotId(),a.changes(),List.of(),List.of(),
                a.sources().stream().map(s->new ChangeAdvice.Source(s.sourceId(),s.path(),1,s.text(),
                        "BASELINE".equals(s.side())?"WORKTREE":"BASELINE")).toList());
        var model=new ModelTasks((instruction,d,t)->reply);
        var limit=Instant.now().plusSeconds(30);
        assertEquals("当金额为五千分时，基准版本免运费，当前版本收取六百分运费。",model.advise(a,limit).checks().getFirst().overview().functionality().getFirst());
        assertEquals("当金额为五千分时，基准版本收取六百分运费，当前版本免运费。",model.advise(b,limit).checks().getFirst().overview().functionality().getFirst());
        var mixed=reply.replace("未见结构变化。","结算从直接计算总金额改为委托明细组件处理。")
                .replace("检查临界金额和附近金额。","从四千九百九十九分到五千零一分分别验证运费。");
        assertEquals(1,new ModelTasks((x,y,z)->mixed).advise(a,limit).checks().size());
        assertEquals("UNVERIFIED_DIRECTION",new ModelTasks((x,y,z)->reply.replace("可能影响结算","原本不含等号"))
                .advise(a,limit).unavailableReason());
    }
}
