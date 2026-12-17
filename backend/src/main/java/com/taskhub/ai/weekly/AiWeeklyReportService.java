package com.taskhub.ai.weekly;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;

@Service
public class AiWeeklyReportService {
    static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final LocalDate EARLIEST_WEEK = LocalDate.of(2000, 1, 10);
    private static final int HISTORY_LIMIT = 2_000;
    private static final int TASK_LIMIT = 1_000;
    private static final int SECTION_LIMIT = 25;
    private final JdbcTemplate db;
    private final ObjectReader historyReader;
    private final ZoneId historyZone;

    public AiWeeklyReportService(JdbcTemplate db, ObjectMapper mapper,
            @Value("${taskhub.ai.weekly-report-history-zone:${TASKHUB_AI_WEEKLY_REPORT_HISTORY_ZONE:Asia/Shanghai}}") String historyZone) {
        this.db = db;
        this.historyReader = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        this.historyZone = ZoneId.of(historyZone);
    }

    public record Item(String taskId, String title, String detail) {}
    public record Section(String key, String title, List<Item> items) {}
    public record Comparison(int delivered, int previousDelivered) {}
    public record Report(String projectId, String projectName, LocalDate weekStart, LocalDate weekEnd,
                         LocalDate previousWeekStart, String audience, String markdown, List<Section> sections,
                         List<String> warnings, Comparison comparison) {}

    private record Event(String taskId, String title, String action, String detail, LocalDateTime localTime) {}
    private record Completed(List<Item> items, boolean limited, boolean malformed) {}
    private record CurrentTask(String taskId, String title, String status, LocalDate due, String reason) {}

    static final class Rejected extends RuntimeException {
        final int code;
        Rejected(int code, String message) { super(message); this.code = code; }
    }

    @Transactional(readOnly = true)
    public Report preview(String projectId, String weekStart, String audience, String actor, boolean admin) {
        return reportAt(projectId, weekStart, audience, actor, admin, Instant.now());
    }

    Report reportAt(String projectId, String weekStart, String audience, String actor, boolean admin, Instant now) {
        if (projectId == null || projectId.isBlank() || projectId.length() > 64)
            throw new Rejected(400, "请选择有效项目");
        if (!"team".equals(audience) && !"leadership".equals(audience))
            throw new Rejected(400, "请选择有效的周报受众");
        if (actor == null || actor.isBlank()) throw new Rejected(401, "请先登录");
        var projects = db.query("""
            SELECT p.name FROM projects p WHERE p.project_id=? AND EXISTS (
                SELECT 1 FROM members m WHERE m.member_id=? AND m.is_active=1 AND (
                    (?=1 AND LOWER(TRIM(m.role))='admin') OR EXISTS (
                        SELECT 1 FROM project_members pm WHERE pm.project_id=p.project_id
                        AND pm.member_id=m.member_id AND pm.role IN ('owner','member','viewer')
                    )
                )
            )
            """, (rs, i) -> Objects.toString(rs.getString(1), "未命名项目"), projectId, actor, admin ? 1 : 0);
        if (projects.isEmpty()) throw new Rejected(403, "无权限查看该项目周报");

        LocalDate today = now.atZone(SHANGHAI).toLocalDate();
        LocalDate currentMonday = today.with(DayOfWeek.MONDAY);
        LocalDate start = parseWeek(weekStart, currentMonday);
        LocalDate next = start.plusWeeks(1);
        boolean current = start.equals(currentMonday);
        boolean team = "team".equals(audience);
        var warnings = new ArrayList<String>();
        warnings.add("完成数只统计当前仍属本项目的任务及其可核实状态记录，使用当前任务标题；日志不含当时所属项目，无法区分迁入前的记录。已删除、已迁出或缺少历史的任务不计入。");
        if (current) warnings.add("本周尚未结束：本周统计截至生成时，上周统计范围为完整自然周，不宜直接计算增减。");
        else warnings.add("历史周只展示当前项目任务的完成记录，不代表当时的项目交付范围；不以当前数据推测当时的逾期、阻塞或下周安排。");

        var delivered = completed(projectId, bound(start), current ? now.atZone(historyZone).toLocalDateTime() : bound(next));
        var previous = completed(projectId, bound(start.minusWeeks(1)), bound(start));
        if (delivered.limited() || previous.limited()) warnings.add("至少一周的完成记录超过扫描上限；对应完成数是已核实的下限。");
        if (delivered.malformed() || previous.malformed()) warnings.add("部分状态日志缺失或格式无法核实，已跳过，完成数可能偏低。");

        List<Item> overdue = List.of(), blocked = List.of(), nextWeek = List.of();
        if (current) {
            List<CurrentTask> tasks = db.query("""
                SELECT t.task_id,t.title,t.status,t.end_date,
                       CASE WHEN ?=1 THEN t.blocked_reason ELSE NULL END AS reason
                FROM tasks t JOIN projects p ON p.project_id=t.project_id
                WHERE p.project_id=? AND t.task_id IS NOT NULL
                    AND t.status IN ('TODO','PENDING','IN_PROGRESS','BLOCKED')
                ORDER BY t.end_date ASC,t.task_id ASC LIMIT ?
                """, (rs, i) -> new CurrentTask(rs.getString(1), label(rs.getString(2)), rs.getString(3),
                    rs.getObject(4, LocalDate.class), rs.getString(5)), team ? 1 : 0, projectId, TASK_LIMIT + 1);
            if (tasks.size() > TASK_LIMIT) warnings.add("未完成任务超过扫描上限；逾期、阻塞及下周到期清单可能不完整。");
            tasks = tasks.subList(0, Math.min(tasks.size(), TASK_LIMIT));
            overdue = tasks.stream().filter(t -> t.due() != null && t.due().isBefore(today))
                    .map(t -> new Item(t.taskId(), t.title(), "截止于 " + t.due())).toList();
            blocked = tasks.stream().filter(t -> "BLOCKED".equals(t.status()))
                    .map(t -> new Item(t.taskId(), t.title(), team && t.reason() != null && !t.reason().isBlank()
                            ? "阻塞原因：" + t.reason().strip() : "当前状态为已阻塞")).toList();
            nextWeek = tasks.stream().filter(t -> t.due() != null && !t.due().isBefore(next) && t.due().isBefore(next.plusWeeks(1)))
                    .map(t -> new Item(t.taskId(), t.title(), "计划到期 " + t.due())).toList();
            warnings.add("逾期、阻塞和下周到期按当前任务状态整理，不是历史快照或新增排期。");
        }
        List<Section> sections = List.of(section("delivered", "本周完成", delivered.items(), warnings),
                section("overdue", "当前逾期", overdue, warnings), section("blocked", "当前阻塞", blocked, warnings),
                section("nextWeek", "下周到期", nextWeek, warnings));
        var comparison = new Comparison(delivered.items().size(), previous.items().size());
        String projectName = projects.get(0);
        return new Report(projectId, projectName, start, next.minusDays(1), start.minusWeeks(1), audience,
                markdown(projectName, start, next.minusDays(1), team, current, sections, warnings, comparison),
                sections, List.copyOf(warnings), comparison);
    }

    private LocalDateTime bound(LocalDate date) {
        return date.atStartOfDay(SHANGHAI).withZoneSameInstant(historyZone).toLocalDateTime();
    }

    private Completed completed(String project, LocalDateTime lower, LocalDateTime upper) {
        List<Event> evidence = db.query("""
            SELECT h.task_id,t.title,h.action,h.detail,h.created_at
            FROM task_history h JOIN tasks t ON t.task_id=h.task_id
            WHERE t.project_id=? AND h.created_at>=? AND h.created_at<?
                AND h.action IN ('status_change','ai_update')
            ORDER BY h.created_at ASC,h.id ASC LIMIT ?
            """, (rs, i) -> new Event(rs.getString(1), label(rs.getString(2)), rs.getString(3),
                    rs.getString(4), rs.getObject(5, LocalDateTime.class)), project, lower, upper, HISTORY_LIMIT + 1);
        var items = new LinkedHashMap<String, Item>();
        boolean malformed = false;
        for (Event event : evidence.subList(0, Math.min(evidence.size(), HISTORY_LIMIT))) {
            try {
                if (isCompletion(event)) items.putIfAbsent(event.taskId(), new Item(event.taskId(), event.title(),
                        "完成记录：" + event.localTime().atZone(historyZone).withZoneSameInstant(SHANGHAI).toLocalDate()));
            } catch (IllegalArgumentException invalid) {
                malformed = true;
            }
        }
        return new Completed(List.copyOf(items.values()), evidence.size() > HISTORY_LIMIT, malformed);
    }

    private boolean isCompletion(Event event) {
        JsonNode data;
        try {
            if (event.detail() == null || event.detail().length() > 8_192) throw new IllegalArgumentException();
            data = historyReader.readTree(event.detail());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
        if (data == null || !data.isObject()) throw new IllegalArgumentException();
        if ("status_change".equals(event.action())) return transitioned(data.get("from"), data.get("to"));
        JsonNode changes = data.path("changes");
        if (!changes.isArray() || changes.isEmpty() || changes.size() > 3) throw new IllegalArgumentException();
        boolean found = false, completed = false;
        for (JsonNode change : changes) {
            if (!change.isObject() || !change.path("field").isTextual()) throw new IllegalArgumentException();
            if (!"status".equals(change.path("field").asText())) continue;
            if (found) throw new IllegalArgumentException();
            found = true;
            completed = transitioned(change.get("before"), change.get("after"));
        }
        return completed;
    }

    private static boolean transitioned(JsonNode before, JsonNode after) {
        if (before == null || after == null || !before.isTextual() || !after.isTextual()
                || !Set.of("TODO", "PENDING", "IN_PROGRESS", "BLOCKED", "DONE").contains(before.asText())
                || !Set.of("TODO", "PENDING", "IN_PROGRESS", "BLOCKED", "DONE").contains(after.asText()))
            throw new IllegalArgumentException();
        return !"DONE".equals(before.asText()) && "DONE".equals(after.asText());
    }

    private static LocalDate parseWeek(String raw, LocalDate currentMonday) {
        if (raw == null) return currentMonday;
        if (!raw.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new Rejected(400, "周起始日必须是 YYYY-MM-DD 格式的周一");
        try {
            LocalDate date = LocalDate.parse(raw);
            if (date.getDayOfWeek() != DayOfWeek.MONDAY || date.isBefore(EARLIEST_WEEK) || date.isAfter(currentMonday))
                throw new Rejected(400, "请选择 2000 年 1 月 10 日起、不晚于本周的周一");
            return date;
        } catch (DateTimeParseException e) {
            throw new Rejected(400, "周起始日不是有效日期");
        }
    }

    private static Section section(String key, String title, List<Item> items, List<String> warnings) {
        if (items.size() > SECTION_LIMIT) warnings.add("「" + title + "」只展示前 " + SECTION_LIMIT + " 项。");
        return new Section(key, title, List.copyOf(items.subList(0, Math.min(items.size(), SECTION_LIMIT))));
    }

    private static String label(String raw) {
        return raw == null || raw.isBlank() ? "未命名任务" : raw.strip();
    }

    private static String markdown(String project, LocalDate start, LocalDate end, boolean team, boolean current,
                                   List<Section> sections, List<String> warnings, Comparison comparison) {
        StringBuilder output = new StringBuilder("# ").append(escape(project))
                .append(team ? " · 团队周报\n\n" : " · 管理周报\n\n")
                .append(start).append(" 至 ").append(end).append("（上海时间）\n\n")
                .append("已核实完成任务：本周 ").append(comparison.delivered()).append(" 项，上周 ")
                .append(comparison.previousDelivered()).append(" 项。\n");
        for (Section section : sections) {
            output.append("\n## ").append(section.title()).append('\n');
            if (section.items().isEmpty()) output.append(!current && !"delivered".equals(section.key())
                    ? "未提供历史快照。\n" : "暂无可核实记录。\n");
            for (Item item : section.items()) output.append("- ").append(escape(item.title())).append("：")
                    .append(escape(item.detail())).append('\n');
        }
        output.append("\n## 口径与限制\n");
        for (String warning : warnings) output.append("- ").append(warning).append('\n');
        return output.toString();
    }

    private static String escape(String raw) {
        StringBuilder result = new StringBuilder();
        raw.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").codePoints().forEach(c -> {
            if ("\\`*_{}[]()#+-.!~>|<:&@".indexOf(c) >= 0) result.append('\\');
            result.appendCodePoint(c);
        });
        return result.toString();
    }
}
