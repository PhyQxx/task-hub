package com.taskhub.ai.schedule;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class AiScheduleRulesTest {
    static final LocalDate MONDAY=LocalDate.of(2026,12,14);
    private AiScheduleService.Job job(String id,String assignee,float hours) {
        return new AiScheduleService.Job(id,id,"TODO",assignee,MONDAY,MONDAY.plusDays(4),hours,null);
    }
    private AiScheduleService.Candidate candidate(String id, float capacity) {
        return new AiScheduleService.Candidate(id,id,capacity,null);
    }

    @Test
    void sameBatchReservesCapacityAndRejectsSemanticPickWhenFull() {
        var a=candidate("a",40);var b=candidate("b",40);
        var state=new AiScheduleService.Snapshot(List.of(job("1",null,30),job("2",null,30),job("3",null,25)),List.of(a,b));
        var result=AiScheduleService.plan(state,List.of("1","2","3"),Map.of("2",List.of("a")),MONDAY);
        assertThat(result.items().get(0).assigneeId()).isEqualTo("a");
        assertThat(result.items().get(1).assigneeId()).isEqualTo("b");
        assertThat(result.items().get(2).assigneeId()).isNull();
        assertThat(result.modelUsed()).isFalse();
    }

    @Test
    void assignedActiveWorkCountsAndMissingEstimateDoesNotBecomeZero() {
        var dated=job("booked","a",25);
        var undated=new AiScheduleService.Job("unknown","unknown","TODO","b",null,null,null,null);
        var state=new AiScheduleService.Snapshot(List.of(dated,undated,job("selected",null,20)),
                List.of(candidate("a",40),candidate("b",40)));
        assertThat(AiScheduleService.plan(state,List.of("selected"),Map.of(),MONDAY).items().get(0).assigneeId()).isNull();
    }

    @Test
    void weekendIsExcludedAndPastDaysAreNotDoubleCounted() {
        var task=new AiScheduleService.Job("a","a","TODO",null,MONDAY,MONDAY.plusDays(6),25f,null);
        assertThat(AiScheduleService.demand(task,MONDAY.plusDays(3))).containsExactlyEntriesOf(Map.of(MONDAY,10d));
    }
}
