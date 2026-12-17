package com.taskhub.ai.worklog;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Optional formatter, deliberately cannot execute tools, write logs or resolve user/task IDs. */
public interface WorkLogDraftFormatter {
    Optional<String> formatToday(LocalDate logDate, List<String> evidenceLabels);
}
