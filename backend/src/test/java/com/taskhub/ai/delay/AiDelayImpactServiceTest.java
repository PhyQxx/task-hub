package com.taskhub.ai.delay;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;

import static com.taskhub.ai.delay.AiDelayImpactService.*;
import static org.assertj.core.api.Assertions.*;

class AiDelayImpactServiceTest {
    @Test void anchorsSourceAndUsesInclusiveFsAcrossWeekendAndDownstream() {
        var report = simulate("P","A",2,
                List.of(task("A","2026-12-15","2026-12-18"),task("B","2026-12-21","2026-12-23"),
                        task("C","2026-12-24","2026-12-28"),task("slack","2026-12-24","2026-12-24")),
                List.of(edge("A","B","FS"),edge("B","C","FS"),edge("A","slack","FS")));
        assertThat(report.source().projectedStart()).isEqualTo(date("2026-12-15"));
        assertThat(report.source().projectedEnd()).isEqualTo(date("2026-12-22"));
        assertThat(report.affected()).extracting(Affected::taskId).containsExactly("B","C");
        assertThat(report.affected()).extracting(Affected::delayWorkdays).containsExactly(2,2);
        assertThat(report.affected().get(0).projectedStart()).isEqualTo(date("2026-12-23"));
        assertThat(report.affected().get(1).projectedEnd()).isEqualTo(date("2026-12-30"));
        assertThat(report.affected().get(1).viaTaskIds()).containsExactly("B");
    }

    @Test void sourceStartDoesNotChangeSsOrSfButDownstreamShiftDoes() {
        var report = simulate("P","A",2,
                List.of(task("A","2026-12-15","2026-12-18"),task("B","2026-12-16","2026-12-18"),
                        task("C","2026-12-16","2026-12-17"),task("D","2026-12-15","2026-12-16"),
                        task("E","2026-12-15","2026-12-15"),task("F","2026-12-15","2026-12-15")),
                List.of(edge("A","B","FF"),edge("B","C","SS"),edge("B","D","SF"),edge("A","E","SS"),edge("A","F","SF")));
        assertThat(report.affected()).extracting(Affected::taskId).containsExactly("B","C","D");
        assertThat(report.affected()).extracting(Affected::delayWorkdays).containsExactly(2,2,2);
        assertThat(report.affected().get(2).projectedEnd()).isEqualTo(date("2026-12-18"));
    }

    @Test void maxOfAllPredecessorsBeforeAndAfterPreservesSlackAndDoesNotFixOldViolation() {
        var report = simulate("P","A",2,
                List.of(task("A","2026-12-15","2026-12-18"),task("B","2026-12-15","2026-12-25"),
                        task("C","2026-12-10","2026-12-11"),task("D","2026-12-10","2026-12-11")),
                List.of(edge("A","C","FS"),edge("B","C","FS"),edge("A","D","FS")));
        assertThat(report.affected()).extracting(Affected::taskId).containsExactly("D");
        assertThat(report.affected().get(0).delayWorkdays()).isEqualTo(2);
        assertThat(report.affected().get(0).projectedStart()).isEqualTo(date("2026-12-14"));
    }

    @Test void reportsTiedDrivingParentsInDeterministicOrder() {
        var report = simulate("P","A",2,
                List.of(task("A","2026-12-15","2026-12-18"),task("Z","2026-12-21","2026-12-21"),
                        task("B","2026-12-21","2026-12-21"),task("C","2026-12-22","2026-12-22")),
                List.of(edge("A","Z","FS"),edge("A","B","FS"),edge("Z","C","FS"),edge("B","C","FS")));
        assertThat(report.affected()).extracting(Affected::taskId).containsExactly("B","Z","C");
        assertThat(report.affected().get(2).viaTaskIds()).containsExactly("B","Z");
    }

    @Test void incompletePathsAreVisibleAndDoNotMoveCompletedOrUndatedTasks() {
        var root = new Task("A","A","BLOCKED",null,date("2026-12-18"),false,null);
        var done = new Task("B","B","DONE",date("2026-12-21"),date("2026-12-21"),false,null);
        var undated = new Task("G","G","TODO",date("2026-12-21"),null,false,null);
        var weekend = task("H","2026-12-19","2026-12-20");
        var report = simulate("P","A",1,List.of(root,done,undated,weekend,task("C","2026-12-22","2026-12-22"),
                        task("D","2026-12-21","2026-12-21"),task("E","2026-12-21","2026-12-21")),
                List.of(edge("A","B","FS"),edge("B","C","FS"),edge("A","D","XX"),edge("A","E","SS"),
                        edge("A","G","FS"),edge("A","H","FS")));
        assertThat(report.affected()).isEmpty();
        assertThat(report.source().originalStart()).isNull();
        assertThat(report.warnings()).anyMatch(w->w.contains("已完成")).anyMatch(w->w.contains("不支持"))
                .anyMatch(w->w.contains("缺少依赖所需日期")).anyMatch(w->w.contains("缺少有效的工作日起止"))
                .anyMatch(w->w.contains("已阻塞"));
    }

    @Test void keepsMilestoneTargetAndReportsBreachAgainstIt() {
        var root = new Task("A","A","IN_PROGRESS",date("2026-12-15"),date("2026-12-18"),true,date("2026-12-18"));
        var milestone = new Task("B","B","TODO",date("2026-12-21"),date("2026-12-21"),true,date("2026-12-22"));
        var notBreached = new Task("C","C","TODO",date("2026-12-21"),date("2026-12-21"),true,date("2026-12-23"));
        var report = simulate("P","A",2,List.of(root,milestone,notBreached),List.of(edge("A","B","FS"),edge("A","C","FS")));
        assertThat(report.milestones()).containsExactly(
                new Milestone("A","A",date("2026-12-18"),date("2026-12-22"),2),
                new Milestone("B","B",date("2026-12-22"),date("2026-12-23"),1));
    }

    @Test void rejectsReachableCycleButDoesNotCareAboutUnrelatedCycle() {
        List<Task> tasks = List.of(task("A","2026-12-18","2026-12-18"),task("B","2026-12-21","2026-12-21"),
                task("C","2026-12-21","2026-12-21"));
        List<Edge> cycle = List.of(edge("B","C","FS"),edge("C","B","SS"));
        assertThat(simulate("P","A",1,tasks,cycle).affected()).isEmpty();
        assertThatThrownBy(() -> simulate("P","A",1,tasks,List.of(cycle.get(0),cycle.get(1),edge("A","B","FS"))))
                .isInstanceOfSatisfying(Rejected.class, e -> { assertThat(e.code).isEqualTo(422); assertThat(e).hasMessageContaining("循环依赖"); });
    }

    private static LocalDate date(String raw) {return LocalDate.parse(raw);}
    private static Task task(String id,String a,String b) {return new Task(id,id,"TODO",date(a),date(b),false,null);}
    private static Edge edge(String a,String b,String type) {return new Edge(a,b,type);}
}
