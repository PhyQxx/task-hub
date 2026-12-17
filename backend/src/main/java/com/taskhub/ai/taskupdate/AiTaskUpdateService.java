package com.taskhub.ai.taskupdate;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskhub.entity.Task;
import com.taskhub.mapper.TaskMapper;
import com.taskhub.service.TaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AiTaskUpdateService {
    private static final int SCAN_LIMIT = 500;
    private static final int CANDIDATE_LIMIT = 8;
    private static final int INPUT_LIMIT = 500;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final TaskMapper taskMapper;
    private final TaskService taskService;

    public record Candidate(String taskId, String title) {}
    public record Change(String field, Object before, Object after) {}
    public record Preview(List<Candidate> candidates, String draftId, Instant expiresAt, Candidate task, List<Change> changes) {}
    public record Receipt(String draftId, String taskId, String projectId) {}
    private record Stored(String project, String actor, String task, String fingerprint, Instant expiry, String changes, String receipt) {}
    private record Match(List<Task> tasks, String matchedPart, boolean allowSingle) {}

    public static class Rejected extends RuntimeException {
        final int code;
        Rejected(int code, String message) { super(message); this.code = code; }
    }

    public Preview preview(String project, String text, String chosenId, String actor, boolean admin) {
        if (!validId(project) || (chosenId != null && !validId(chosenId)) || text == null || text.isBlank() || text.length() > INPUT_LIMIT)
            throw new Rejected(400, "请选择项目并填写最多 500 字的更新说明");
        projectPermission(project, actor, admin, false);
        String input = text.strip();
        Task task;
        if (chosenId != null) {
            task = scopedTask(project, chosenId, false);
            if (task == null) throw new Rejected(404, "当前项目内没有这个任务");
            input = stripMatch(input, task.getTaskId());
            input = stripMatch(input, task.getTitle());
            // The UI resends the original instruction when a user picks an ambiguous candidate.
            input = stripMatch(input, matchingFragment(input, task.getTitle()));
        } else {
            Match match = match(project, input);
            if (match.tasks().isEmpty()) throw new Rejected(400, "没找到任务：请使用任务编号、完整名称，或从任务详情打开");
            if (match.tasks().size() > 1 || !match.allowSingle()) {
                var candidates = match.tasks().stream().limit(CANDIDATE_LIMIT).map(AiTaskUpdateService::candidate).toList();
                return new Preview(candidates, null, null, null, List.of());
            }
            task = match.tasks().get(0);
            input = stripMatch(input, match.matchedPart());
        }

        var patch = ProgressUpdateRules.parse(input);
        String finalStatus = patch.status() == null ? task.getStatus() : patch.status();
        Integer finalProgress = patch.progress() == null ? task.getProgress() : patch.progress();
        // Avoid inventing progress for a status-only instruction. Explicitly handle inconsistent completed tasks.
        if (("DONE".equals(finalStatus) && finalProgress != null && finalProgress != 100
                && (patch.status() != null || patch.progress() != null))
                || ("BLOCKED".equals(finalStatus) && Integer.valueOf(100).equals(finalProgress)
                && (patch.status() != null || patch.progress() != null))
                || ("TODO".equals(patch.status()) && finalProgress != null && finalProgress != 0))
            throw new Rejected(400, "所填状态与进度不一致，请同时明确状态和进度");

        var changes = new ArrayList<Change>();
        if (patch.progress() != null && !Objects.equals(task.getProgress(), patch.progress()))
            changes.add(new Change("progress", task.getProgress(), patch.progress()));
        if (patch.status() != null && !Objects.equals(task.getStatus(), patch.status()))
            changes.add(new Change("status", task.getStatus(), patch.status()));
        if (patch.reasonSet() && !Objects.equals(blankToNull(task.getBlockedReason()), patch.blockedReason()))
            changes.add(new Change("blockedReason", task.getBlockedReason(), patch.blockedReason()));
        if (changes.isEmpty()) throw new Rejected(400, "任务已经是这个值，没有需要保存的变更");

        String id = UUID.randomUUID().toString();
        Instant expires = Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(15, ChronoUnit.MINUTES);
        db.update("""
            INSERT INTO ai_task_update_drafts
              (draft_id, project_id, actor_id, task_id, task_fingerprint, expires_at, changes_json)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """, id, project, actor, task.getTaskId(), fingerprint(task), Timestamp.from(expires), encode(changes));
        return new Preview(List.of(), id, expires, candidate(task), List.copyOf(changes));
    }

    @Transactional
    public Receipt commit(String draftId, String actor, boolean admin) {
        if (draftId == null || !draftId.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw notFound();
        Stored draft = db.query("""
             SELECT project_id, actor_id, task_id, task_fingerprint, expires_at, changes_json, receipt_json
             FROM ai_task_update_drafts WHERE draft_id = ? FOR UPDATE
             """, (rs, row) -> new Stored(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                     rs.getTimestamp(5).toInstant(), rs.getString(6), rs.getString(7)), draftId)
                .stream().findFirst().orElseThrow(AiTaskUpdateService::notFound);
        if (!Objects.equals(draft.actor(), actor)) throw notFound();
        projectPermission(draft.project(), actor, admin, true);
        if (draft.receipt() != null) return decode(draft.receipt(), new TypeReference<Receipt>() {});
        if (!draft.expiry().isAfter(Instant.now())) throw new Rejected(410, "预览已过期，请重新预览");

        Task task = scopedTask(draft.project(), draft.task(), true);
        if (task == null || !fingerprint(task).equals(draft.fingerprint()))
            throw new Rejected(409, "任务已变更或移出当前项目，请重新预览");
        List<Change> changes = decode(draft.changes(), new TypeReference<List<Change>>() {});
        var update = new UpdateWrapper<Task>().eq("id", task.getId()).eq("project_id", draft.project());
        var fields = new LinkedHashMap<String, Object>();
        update.set("updated_at", LocalDateTime.now());
        for (Change change : changes) {
            switch (change.field()) {
                case "progress" -> update.set("progress", change.after());
                case "status" -> update.set("status", change.after());
                case "blockedReason" -> update.set("blocked_reason", change.after());
                default -> throw new IllegalStateException("Unknown task update field");
            }
            fields.put(change.field(), change.after());
        }
        if (taskMapper.update(null, update) != 1) throw new Rejected(409, "任务已变更，请重新预览");
        taskService.saveHistory(task.getTaskId(), actor, "ai_update", encode(Map.of("draftId", draftId, "changes", changes)));
        var receipt = new Receipt(draftId, task.getTaskId(), draft.project());
        if (db.update("UPDATE ai_task_update_drafts SET receipt_json=? WHERE draft_id=?", encode(receipt), draftId) != 1)
            throw new IllegalStateException("Task update receipt was not recorded");
        taskService.broadcastUpdateAfterCommit(draft.project(), task.getTaskId(), fields, actor);
        return receipt;
    }

    private Task scopedTask(String project, String taskId, boolean lock) {
        var q = new QueryWrapper<Task>().eq("project_id", project).eq("task_id", taskId);
        if (lock) q.last("FOR UPDATE");
        return taskMapper.selectOne(q);
    }

    private void projectPermission(String project, String actor, boolean admin, boolean lock) {
        if (actor == null || actor.isBlank()) throw new Rejected(401, "请先登录");
        String locking = lock ? " FOR UPDATE" : "";
        if (!admin) {
            // Check role without returning the project's existence to outsiders. Acquire
            // admin/project-mutation locks in the same order as other AI commit services.
            boolean maybeAllowed = db.query("SELECT role FROM project_members WHERE project_id=? AND member_id=?",
                    (rs, row) -> rs.getString(1), project, actor).stream().anyMatch(AiTaskUpdateService::canEditRole);
            if (!maybeAllowed) throw new Rejected(403, "无权编辑该项目的任务");
        }
        var state = db.query("SELECT status FROM projects WHERE project_id=?" + locking,
                (rs, row) -> Objects.toString(rs.getString(1), ""), project);
        if (state.isEmpty()) throw new Rejected(404, "项目不可用");
        if ("ARCHIVED".equalsIgnoreCase(state.get(0))) throw new Rejected(409, "项目已归档");
        if (lock && !admin && db.query("SELECT role FROM project_members WHERE project_id=? AND member_id=? FOR UPDATE",
                (rs, row) -> rs.getString(1), project, actor).stream().noneMatch(AiTaskUpdateService::canEditRole))
            throw new Rejected(403, "无权编辑该项目的任务");
    }

    private Match match(String project, String input) {
        // A supplied exact task code also works in large projects; all lookups stay scoped.
        var tokenMatcher = Pattern.compile("[A-Za-z0-9_-]{2,64}").matcher(input);
        var exactIds = new ArrayList<Task>();
        var visited = new HashSet<String>();
        while (tokenMatcher.find() && visited.size() < 20) {
            String token = tokenMatcher.group();
            if (visited.add(token)) {
                Task t = scopedTask(project, token, false);
                if (t != null) exactIds.add(t);
            }
        }
        if (!exactIds.isEmpty()) return new Match(exactIds, exactIds.get(0).getTaskId(), true);
        var listed = taskMapper.selectList(new QueryWrapper<Task>()
                .select("task_id", "title").eq("project_id", project).orderByAsc("task_id").last("LIMIT " + (SCAN_LIMIT + 1)));
        if (listed.size() > SCAN_LIMIT)
            throw new Rejected(400, "项目任务较多，请使用任务编号，或从任务详情打开");
        var exact = listed.stream().filter(t -> t.getTitle() != null && t.getTitle().strip().length() >= 2
                && containsLiteral(input, t.getTitle().strip())).toList();
        // Exact nesting (e.g. "导出" plus "导出测试") is deliberately a choice, never a guess.
        if (!exact.isEmpty()) {
            var task = exact.get(0);
            if (exact.size() > 1) return new Match(exact, null, false);
            Task selected = scopedTask(project, task.getTaskId(), false);
            if (selected == null || !Objects.equals(task.getTitle(), selected.getTitle()))
                throw new Rejected(409, "匹配的任务已变更，请重新预览");
            return new Match(List.of(selected), task.getTitle().strip(), true);
        }
        String fragment = fragment(input);
        if (fragment == null) return new Match(List.of(), null, false);
        String key = fragment.toLowerCase(Locale.ROOT);
        var partial = listed.stream().filter(t -> t.getTitle() != null && t.getTitle().toLowerCase(Locale.ROOT).contains(key)).toList();
        return new Match(partial, fragment, false);
    }

    private static String fragment(String input) {
        var m = ProgressUpdateRules.TASK_COMMAND.matcher(input);
        int stop = m.find() ? m.start() : 0;
        int delimiter = input.indexOf('，');
        if (delimiter >= 0 && delimiter < stop) stop = delimiter;
        String key = input.substring(0, stop).strip().replaceFirst("的$", "").strip().replaceFirst("^(?:请|帮我|把|将|任务|[【「《：:\\s])+", "")
                .replaceFirst("[】」》：:，,\\s]+$", "").strip();
        return key.length() >= 2 && key.length() <= 100 ? key : null;
    }

    private static String matchingFragment(String text, String title) {
        String f = fragment(text);
        return f != null && title != null && title.toLowerCase(Locale.ROOT).contains(f.toLowerCase(Locale.ROOT)) ? f : null;
    }

    private static Pattern literal(String value) {
        // Prevent matching short ASCII titles inside larger words/identifiers.
        String left = value.matches("^[A-Za-z0-9_-].*") ? "(?<![A-Za-z0-9_-])" : "";
        String right = value.matches(".*[A-Za-z0-9_-]$") ? "(?![A-Za-z0-9_-])" : "";
        return Pattern.compile(left + Pattern.quote(value) + right, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
    private static boolean containsLiteral(String text, String value) { return literal(value).matcher(text).find(); }
    private static String stripMatch(String text, String value) {
        return value == null || value.isBlank() ? text : literal(value.strip()).matcher(text).replaceFirst("");
    }
    private String fingerprint(Task task) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encode(task).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static Candidate candidate(Task task) { return new Candidate(task.getTaskId(), Objects.toString(task.getTitle(), "")); }
    private static boolean validId(String value) { return value != null && ID.matcher(value).matches(); }
    private static boolean canEditRole(String role) { return "owner".equals(role) || "member".equals(role); }
    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }
    private static Rejected notFound() { return new Rejected(404, "预览不可用"); }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("Cannot encode task update", e); }
    }
    private <T> T decode(String value, TypeReference<T> type) {
        try { return json.readValue(value, type); }
        catch (Exception e) { throw new IllegalStateException("Cannot decode task update", e); }
    }
}
