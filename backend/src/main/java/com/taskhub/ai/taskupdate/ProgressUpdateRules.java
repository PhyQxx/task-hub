package com.taskhub.ai.taskupdate;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A deliberately small, local grammar. Unknown or conflicting text never becomes a write. */
final class ProgressUpdateRules {
    private static final Pattern PROGRESS = Pattern.compile("^(?:进度\\s*(?:从\\s*\\d{1,3}\\s*%\\s*(?:改)?到|已到|调整到|调整为|更新到|更新为|改到|改为|设为|达到|提到|调到|为|是|到|[:：=])?\\s*|(?:已)?完成\\s*)?([0-9]{1,3})\\s*[%％]$");
    private static final Pattern REASON = Pattern.compile("^(?:目前|当前|现在|还)?\\s*(?:阻塞原因|阻塞说明|被卡在|卡在|阻塞在|(?:因)?受阻于|卡点)\\s*[:：=]?\\s*(.+)$");
    private static final Pattern CLEAR = Pattern.compile("^(?:清除|清空|删除)\\s*(?:阻塞原因|阻塞说明)$");
    private static final Pattern LEADING = Pattern.compile("^(?:(?:请|帮我|把|将|的|然后|并且|并将|其中|目前|当前|现在|更新|调整|改成|改为|[【】「」《》“”]|[:：，,\\s])+)");
    private static final Pattern JOINERS = Pattern.compile("[，,；;。！？\\r\\n]+|\\s+和\\s+");
    private static final Pattern STATUS_PREFIX = Pattern.compile("^(?:状态\\s*(?:设为|切换为|改成|改为|变为|更新为|为|是|[:：=])?\\s*)");
    static final Pattern TASK_COMMAND = Pattern.compile("(?:进度|状态|阻塞原因|阻塞说明|目前卡在|卡在|已完成|已交付|已阻塞|待处理|进行中|未开始|还卡在|\\d{1,3}\\s*[%％])");

    static Patch parse(String text) {
        Integer progress = null;
        String status = null;
        String reason = null;
        boolean reasonSet = false;
        boolean impliesBlocked = false;
        int meaningful = 0;
        for (String token : JOINERS.split(text)) {
            String clause = LEADING.matcher(token.strip()).replaceFirst("").strip();
            if (clause.isEmpty()) continue;
            Matcher percentage = PROGRESS.matcher(clause);
            Matcher blocked = REASON.matcher(clause);
            if (percentage.matches()) {
                int number = Integer.parseInt(percentage.group(1));
                if (number > 100) throw invalid("进度必须是 0 至 100 的整数百分比");
                if (progress != null && !progress.equals(number)) throw conflict();
                progress = number;
            } else if (CLEAR.matcher(clause).matches()) {
                if (reasonSet && reason != null) throw conflict();
                reason = null;
                reasonSet = true;
            } else if (blocked.matches()) {
                String value = blocked.group(1).strip();
                if (value.length() > 250 || value.isBlank() || value.chars().anyMatch(Character::isISOControl))
                    throw invalid("阻塞说明须为 1 至 250 个字符");
                if (reasonSet && !value.equals(reason)) throw conflict();
                reason = value;
                reasonSet = true;
                impliesBlocked = true;
            } else {
                String next = switch (STATUS_PREFIX.matcher(clause).replaceFirst("").strip().toUpperCase(Locale.ROOT)) {
                    case "待处理", "待办", "未开始", "TODO" -> "TODO";
                    case "进行中", "正在进行", "已开工", "恢复进行", "恢复进行中", "IN_PROGRESS" -> "IN_PROGRESS";
                    case "阻塞", "已阻塞", "被阻塞", "BLOCKED" -> "BLOCKED";
                    case "完成", "已完成", "已交付", "做完了", "DONE" -> "DONE";
                    default -> throw invalid("没能识别这段更新。请用逗号分开明确的进度、状态或阻塞说明");
                };
                if (status != null && !status.equals(next)) throw conflict();
                status = next;
            }
            meaningful++;
        }
        if (meaningful == 0) throw invalid("请明确填写进度、状态或阻塞说明");
        if (impliesBlocked) {
            if (status != null && !"BLOCKED".equals(status)) throw conflict();
            status = "BLOCKED";
        }
        if (progress != null && (("DONE".equals(status) && progress != 100)
                || ("BLOCKED".equals(status) && progress == 100)
                || ("TODO".equals(status) && progress != 0))) throw conflict();
        return new Patch(progress, status, reasonSet, reason);
    }

    record Patch(Integer progress, String status, boolean reasonSet, String blockedReason) {}
    private static AiTaskUpdateService.Rejected invalid(String message) { return new AiTaskUpdateService.Rejected(400, message); }
    private static AiTaskUpdateService.Rejected conflict() { return invalid("输入包含互相冲突的更新，请先确认实际进度、状态或阻塞说明"); }
    private ProgressUpdateRules() {}
}
