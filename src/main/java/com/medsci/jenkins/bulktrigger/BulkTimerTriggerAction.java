package com.medsci.jenkins.bulktrigger;

import hudson.Extension;
import hudson.model.AbstractProject;
import hudson.model.RootAction;
import hudson.scheduler.CronTabList;
import hudson.triggers.TimerTrigger;
import hudson.triggers.Trigger;
import hudson.triggers.TriggerDescriptor;
import hudson.util.VersionNumber;
import jenkins.model.Jenkins;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;
import org.kohsuke.stapler.verb.POST;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Jenkins 批量定时构建设置插件
 *
 * 访问地址: {JENKINS_URL}/bulk-timer-trigger
 *
 * 功能：
 *   1. 输入关键字模糊匹配 Job（支持多个关键字，包含匹配，关键字可在名称任意位置），默认全选匹配的 Job
 *   2. 定时时间默认当天晚上 21:00，允许修改，验证格式并给出错误提示
 *   3. 预览确认：展示哪些 Job 将在何时（年月日小时分钟）被执行
 *
 * 适配：Jenkins 2.555.2 (Jakarta EE) / OpenJDK 21 / parent POM 5.x
 */
@Extension
public class BulkTimerTriggerAction implements RootAction {

    private static final Logger LOGGER = Logger.getLogger(BulkTimerTriggerAction.class.getName());

    private static final DateTimeFormatter INPUT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("yyyy年MM月dd日 HH时mm分");
    private static final String KEYWORD_SPLIT_REGEX = "[,，;；、|\\s]+";
    private static final long RELOAD_DELAY_MS = 2000L;

    @Override
    public String getIconFileName() {
        return "clock";
    }

    @Override
    public String getDisplayName() {
        return "Bulk Timer Trigger";
    }

    @Override
    public String getUrlName() {
        return "bulk-timer-trigger";
    }

    public void doIndex(StaplerRequest2 req, StaplerResponse2 rsp) throws Exception {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);
        req.getView(this, "index").forward(req, rsp);
    }

    public void doHealth(StaplerRequest2 req, StaplerResponse2 rsp) throws Exception {
        rsp.setContentType("application/json;charset=UTF-8");
        rsp.setStatus(200);

        Jenkins jenkins = Jenkins.get();
        boolean permissionOk = jenkins.hasPermission(Jenkins.ADMINISTER);
        boolean jobAccessible = false;
        boolean triggerAvailable = false;
        String message = "healthy";

        try {
            jenkins.getAllItems(AbstractProject.class);
            jobAccessible = true;
        } catch (Exception e) {
            message = "unable to access jobs: " + e.getMessage();
        }

        try {
            CronTabList.create("0 0 * * *");
            triggerAvailable = true;
        } catch (Exception e) {
            message = "timer trigger unavailable: " + e.getMessage();
        }

        String version;
        try {
            VersionNumber vn = jenkins.getVersion();
            version = (vn != null) ? vn.toString() : "unknown";
        } catch (Exception e) {
            version = "unknown";
        }

        String json = "{" +
            "\"status\":\"ok\"," +
            "\"jenkins_version\":\"" + escapeJson(version) + "\"," +
            "\"permission_ok\":" + permissionOk + "," +
            "\"job_accessible\":" + jobAccessible + "," +
            "\"trigger_available\":" + triggerAvailable + "," +
            "\"message\":\"" + escapeJson(message) + "\"" +
            "}";
        rsp.getWriter().print(json);
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    /**
     * 获取默认执行时间（当天晚上 21:00）
     */
    public String getDefaultScheduleTime() {
        return LocalDate.now() + " 21:00";
    }

    /**
     * 搜索匹配的 Job（供 Jelly 页面展示），按名称排序保证结果稳定。
     *
     * 模糊匹配规则：输入按分隔符（英文/中文逗号、分号、顿号、竖线、空白）拆成多个关键字，
     * Job 全名包含任一关键字即命中（不区分大小写，关键字可出现在名称任意位置，不限于开头）。
     * 输入为空时匹配全部 Job。
     */
    public List<JobMatch> searchJobs(String pattern) {
        List<JobMatch> result = new ArrayList<>();
        List<String> keywords = parseKeywords(pattern);
        for (AbstractProject<?, ?> job : Jenkins.get().getAllItems(AbstractProject.class)) {
            if (matchesKeywords(job.getFullName(), keywords)) {
                result.add(new JobMatch(job.getFullName(), getCurrentCron(job)));
            }
        }
        result.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName()));
        return result;
    }

    private static String getCurrentCron(AbstractProject<?, ?> job) {
        for (Trigger<?> trigger : job.getTriggers().values()) {
            if (trigger instanceof TimerTrigger timerTrigger) {
                return timerTrigger.getSpec();
            }
        }
        return "";
    }

    private static List<String> parseKeywords(String pattern) {
        List<String> keywords = new ArrayList<>();
        if (pattern == null) {
            return keywords;
        }
        for (String token : pattern.split(KEYWORD_SPLIT_REGEX)) {
            String kw = token.trim().toLowerCase(Locale.ROOT);
            if (!kw.isEmpty()) {
                keywords.add(kw);
            }
        }
        return keywords;
    }

    private static boolean matchesKeywords(String fullName, List<String> keywords) {
        if (keywords.isEmpty()) {
            return true;
        }
        String lowerName = fullName.toLowerCase(Locale.ROOT);
        for (String kw : keywords) {
            if (lowerName.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    @POST
    public void doPreview(StaplerRequest2 req, StaplerResponse2 rsp) throws Exception {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);

        String timeStr = req.getParameter("scheduleTime");
        String[] selectedJobs = req.getParameterValues("selectedJobs");
        String pattern = req.getParameter("pattern");

        if (selectedJobs == null || selectedJobs.length == 0) {
            rsp.sendRedirect(buildRedirectUrl("no_jobs_selected", timeStr, pattern));
            return;
        }

        LocalDateTime scheduleTime;
        String normalizedTime = timeStr != null ? timeStr.trim().replace('T', ' ') : "";
        try {
            if (normalizedTime.isEmpty()) {
                throw new DateTimeParseException("Empty time", "", 0);
            }
            scheduleTime = LocalDateTime.parse(normalizedTime, INPUT_FMT);
        } catch (DateTimeParseException e) {
            rsp.sendRedirect(buildRedirectUrl("invalid_time", timeStr, pattern));
            return;
        }

        boolean adjusted = false;
        LocalDateTime now = LocalDateTime.now();
        if (scheduleTime.isBefore(now)) {
            if (scheduleTime.getYear() == now.getYear()
                    && scheduleTime.getMonthValue() == now.getMonthValue()) {
                scheduleTime = scheduleTime.plusDays(1);
            } else {
                scheduleTime = now.withHour(21).withMinute(0).withSecond(0).withNano(0);
                if (scheduleTime.isBefore(now)) {
                    scheduleTime = scheduleTime.plusDays(1);
                }
            }
            adjusted = true;
        }

        String cron = String.format(Locale.ROOT, "%d %d %d %d *",
            scheduleTime.getMinute(),
            scheduleTime.getHour(),
            scheduleTime.getDayOfMonth(),
            scheduleTime.getMonthValue());

        req.setAttribute("scheduleTime", scheduleTime.format(DISPLAY_FMT));
        req.setAttribute("cron", cron);
        req.setAttribute("adjusted", adjusted);
        req.setAttribute("selectedJobs", selectedJobs);
        req.setAttribute("originalTime", normalizedTime);
        req.setAttribute("jobCount", selectedJobs.length);
        req.setAttribute("reloadParam", req.getParameter("reload"));

        req.getView(this, "preview").forward(req, rsp);
    }

    @POST
    public void doApply(StaplerRequest2 req, StaplerResponse2 rsp) throws Exception {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);

        String cron = req.getParameter("cron");
        String[] selectedJobs = req.getParameterValues("selectedJobs");
        boolean doReload = "on".equals(req.getParameter("reload"));

        if (cron == null || cron.trim().isEmpty() || selectedJobs == null || selectedJobs.length == 0) {
            rsp.sendRedirect(".");
            return;
        }

        cron = cron.trim();
        try {
            CronTabList.create(cron);
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Invalid cron expression rejected: " + cron, e);
            rsp.sendRedirect(buildRedirectUrl("invalid_cron", null, null));
            return;
        }

        Jenkins jenkins = Jenkins.get();
        List<String> successJobs = new ArrayList<>();
        List<String> failJobs = new ArrayList<>();

        for (String jobName : selectedJobs) {
            AbstractProject<?, ?> job = jenkins.getItemByFullName(jobName, AbstractProject.class);
            if (job == null) {
                failJobs.add(jobName);
                continue;
            }
            try {
                removeTimerTriggers(job);
                job.addTrigger(new TimerTrigger(cron));
                job.save();
                successJobs.add(jobName);
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Failed to set trigger for " + jobName, e);
                failJobs.add(jobName);
            }
        }

        String nextExecutionTime = formatPlannedTime(cron);

        req.setAttribute("cron", cron);
        req.setAttribute("scheduleTime", nextExecutionTime);
        req.setAttribute("successJobs", successJobs);
        req.setAttribute("failJobs", failJobs);
        req.setAttribute("jobCount", successJobs.size());
        boolean reloadScheduled = !successJobs.isEmpty() && doReload;
        req.setAttribute("reloadScheduled", reloadScheduled);

        req.getView(this, "result").forward(req, rsp);

        if (reloadScheduled) {
            scheduleReload(jenkins);
        }
    }

    /**
     * 清空匹配 Job 的定时构建设置
     */
    @POST
    public void doClearAll(StaplerRequest2 req, StaplerResponse2 rsp) throws Exception {
        Jenkins.get().checkPermission(Jenkins.ADMINISTER);

        String pattern = req.getParameter("pattern");
        boolean doReload = "on".equals(req.getParameter("reload"));

        Jenkins jenkins = Jenkins.get();
        int success = 0;
        int fail = 0;
        List<String> keywords = parseKeywords(pattern);

        for (AbstractProject<?, ?> job : jenkins.getAllItems(AbstractProject.class)) {
            if (!matchesKeywords(job.getFullName(), keywords)) {
                continue;
            }
            try {
                if (removeTimerTriggers(job)) {
                    job.save();
                    success++;
                }
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Failed to clear trigger for " + job.getFullName(), e);
                fail++;
            }
        }

        rsp.sendRedirect(".?result=done&success=" + success + "&fail=" + fail);

        if (success > 0 && doReload) {
            scheduleReload(jenkins);
        }
    }

    /**
     * 移除 Job 下所有 TimerTrigger；返回是否有移除（仅在有移除时调用方才需要 save）。
     */
    private static boolean removeTimerTriggers(AbstractProject<?, ?> job) throws Exception {
        List<TriggerDescriptor> toRemove = new ArrayList<>();
        for (Map.Entry<TriggerDescriptor, Trigger<?>> entry : job.getTriggers().entrySet()) {
            if (entry.getValue() instanceof TimerTrigger) {
                toRemove.add(entry.getKey());
            }
        }
        for (TriggerDescriptor td : toRemove) {
            job.removeTrigger(td);
        }
        return !toRemove.isEmpty();
    }

    private static String formatPlannedTime(String cron) {
        String[] parts = cron.split("\\s+");
        if (parts.length == 5) {
            try {
                int minute = Integer.parseInt(parts[0]);
                int hour = Integer.parseInt(parts[1]);
                int day = Integer.parseInt(parts[2]);
                int month = Integer.parseInt(parts[3]);
                LocalDateTime next = LocalDateTime.of(
                    LocalDate.of(LocalDate.now().getYear(), month, day),
                    LocalTime.of(hour, minute));
                if (!next.isAfter(LocalDateTime.now())) {
                    next = next.plusYears(1);
                }
                return next.format(DISPLAY_FMT);
            } catch (DateTimeException | NumberFormatException ignored) {
                // 非固定数值字段时回退显示 Cron 表达式
            }
        }
        return cron;
    }

    private static void scheduleReload(Jenkins jenkins) {
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(RELOAD_DELAY_MS);
                jenkins.reload();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Background reload failed", e);
            }
        }, "bulk-timer-trigger-reload");
        thread.setDaemon(true);
        thread.start();
    }

    private String buildRedirectUrl(String error, String timeStr, String pattern) {
        StringBuilder sb = new StringBuilder(".?error=").append(error);
        if (timeStr != null) {
            sb.append("&time=").append(URLEncoder.encode(timeStr, StandardCharsets.UTF_8));
        }
        if (pattern != null) {
            sb.append("&pattern=").append(URLEncoder.encode(pattern, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    /**
     * Job 匹配结果的数据对象
     */
    public static class JobMatch {
        private final String name;
        private final String currentCron;

        public JobMatch(String name, String currentCron) {
            this.name = name;
            this.currentCron = currentCron;
        }

        public String getName() {
            return name;
        }

        public String getCurrentCron() {
            return currentCron;
        }

        public boolean hasTrigger() {
            return currentCron != null && !currentCron.isEmpty();
        }
    }
}
