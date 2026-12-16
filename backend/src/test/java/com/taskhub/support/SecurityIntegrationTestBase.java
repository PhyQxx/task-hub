package com.taskhub.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.taskhub.entity.Member;
import com.taskhub.entity.Project;
import com.taskhub.entity.ProjectMember;
import com.taskhub.entity.Task;
import com.taskhub.mapper.MemberMapper;
import com.taskhub.mapper.ProjectMapper;
import com.taskhub.mapper.ProjectMemberMapper;
import com.taskhub.mapper.TaskMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 权限集成测试公共基类：H2 内存库（MODE=MySQL）+ 幂等种子数据 + 登录辅助。
 * 种子账号均为合成数据（手机号 1380000000x，密码 Test1234!）。
 */
public abstract class SecurityIntegrationTestBase {

    /**
     * H2 内存库（MODE=MySQL）测试上下文属性。
     * 注意：注解属性只接受常量表达式，两个测试类需内联同一份字面量
     * （jdbc:h2:mem:taskhub-sec + DB_CLOSE_DELAY=-1，保证跨上下文共享同一份数据）。
     */
    public static final String H2_URL =
            "jdbc:h2:mem:taskhub-sec;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1";

    public static final String ADMIN_PHONE = "13800000001";
    public static final String USER_PHONE = "13800000002";
    public static final String OWNER_PHONE = "13800000003";
    public static final String VIEWER_PHONE = "13800000004";
    public static final String OUTSIDER_PHONE = "13800000005";
    public static final String DISABLED_PHONE = "13800000007";
    public static final String TEST_PASSWORD = "Test1234!";
    public static final String ADMIN_MEMBER_ID = "t-admin-001";
    public static final String USER_MEMBER_ID = "t-user-002";
    public static final String OWNER_MEMBER_ID = "t-owner-003";
    public static final String VIEWER_MEMBER_ID = "t-viewer-004";
    public static final String OUTSIDER_MEMBER_ID = "t-outsider-005";
    public static final String DISABLED_MEMBER_ID = "t-disabled-007";
    public static final String PROJECT_ID = "PRJ-T0001";
    public static final String PROJECT_ID_2 = "PRJ-T0002";
    public static final String TASK_ID = "TT-T0001";

    @Autowired
    protected MemberMapper memberMapper;
    @Autowired
    protected ProjectMapper projectMapper;
    @Autowired
    protected ProjectMemberMapper projectMemberMapper;
    @Autowired
    protected TaskMapper taskMapper;
    @Autowired
    protected PasswordEncoder passwordEncoder;

    /** 幂等写入种子数据：管理员 + 普通成员（项目成员）+ 项目 + 任务 */
    protected void seedBaseData() {
        if (memberMapper.findByPhone(ADMIN_PHONE) == null) {
            Member admin = new Member();
            admin.setMemberId(ADMIN_MEMBER_ID);
            admin.setPhone(ADMIN_PHONE);
            admin.setPassword(passwordEncoder.encode(TEST_PASSWORD));
            admin.setNickname("测试管理员");
            admin.setRole("admin");
            admin.setIsActive(1);
            admin.setWeeklyCapacity(40f);
            memberMapper.insert(admin);
        }
        if (memberMapper.findByPhone(USER_PHONE) == null) {
            Member user = new Member();
            user.setMemberId(USER_MEMBER_ID);
            user.setPhone(USER_PHONE);
            user.setPassword(passwordEncoder.encode(TEST_PASSWORD));
            user.setNickname("测试成员");
            user.setRole("user");
            user.setIsActive(1);
            user.setWeeklyCapacity(40f);
            memberMapper.insert(user);
        }
        if (memberMapper.findByPhone(OWNER_PHONE) == null) {
            Member owner = new Member();
            owner.setMemberId(OWNER_MEMBER_ID);
            owner.setPhone(OWNER_PHONE);
            owner.setPassword(passwordEncoder.encode(TEST_PASSWORD));
            owner.setNickname("测试项目负责人");
            owner.setRole("user");
            owner.setIsActive(1);
            owner.setWeeklyCapacity(40f);
            memberMapper.insert(owner);
        }
        if (memberMapper.findByPhone(VIEWER_PHONE) == null) {
            Member viewer = new Member();
            viewer.setMemberId(VIEWER_MEMBER_ID);
            viewer.setPhone(VIEWER_PHONE);
            viewer.setPassword(passwordEncoder.encode(TEST_PASSWORD));
            viewer.setNickname("测试只读成员");
            viewer.setRole("user");
            viewer.setIsActive(1);
            viewer.setWeeklyCapacity(40f);
            memberMapper.insert(viewer);
        }
        if (memberMapper.findByPhone(OUTSIDER_PHONE) == null) {
            Member outsider = new Member();
            outsider.setMemberId(OUTSIDER_MEMBER_ID);
            outsider.setPhone(OUTSIDER_PHONE);
            outsider.setPassword(passwordEncoder.encode(TEST_PASSWORD));
            outsider.setNickname("非项目成员");
            outsider.setRole("user");
            outsider.setIsActive(1);
            outsider.setWeeklyCapacity(40f);
            memberMapper.insert(outsider);
        }
        if (memberMapper.findByPhone(DISABLED_PHONE) == null) {
            Member disabled = new Member();
            disabled.setMemberId(DISABLED_MEMBER_ID);
            disabled.setPhone(DISABLED_PHONE);
            disabled.setPassword(passwordEncoder.encode(TEST_PASSWORD));
            disabled.setNickname("停用测试成员");
            disabled.setRole("user");
            disabled.setIsActive(0);
            disabled.setWeeklyCapacity(40f);
            memberMapper.insert(disabled);
        }
        if (projectMapper.selectCount(new QueryWrapper<Project>().eq("project_id", PROJECT_ID)) == 0) {
            Project project = new Project();
            project.setProjectId(PROJECT_ID);
            project.setName("权限测试项目");
            project.setOwnerId(ADMIN_MEMBER_ID);
            project.setStatus("active");
            projectMapper.insert(project);
        }
        if (projectMemberMapper.selectCount(new QueryWrapper<ProjectMember>()
                .eq("project_id", PROJECT_ID).eq("member_id", USER_MEMBER_ID)) == 0) {
            ProjectMember pm = new ProjectMember();
            pm.setProjectId(PROJECT_ID);
            pm.setMemberId(USER_MEMBER_ID);
            pm.setRole("member");
            projectMemberMapper.insert(pm);
        }
        if (projectMemberMapper.selectCount(new QueryWrapper<ProjectMember>()
                .eq("project_id", PROJECT_ID).eq("member_id", OWNER_MEMBER_ID)) == 0) {
            ProjectMember pm = new ProjectMember();
            pm.setProjectId(PROJECT_ID);
            pm.setMemberId(OWNER_MEMBER_ID);
            pm.setRole("owner");
            projectMemberMapper.insert(pm);
        }
        if (projectMapper.selectCount(new QueryWrapper<Project>().eq("project_id", PROJECT_ID_2)) == 0) {
            Project project2 = new Project();
            project2.setProjectId(PROJECT_ID_2);
            project2.setName("隔离目标项目");
            project2.setOwnerId(ADMIN_MEMBER_ID);
            project2.setStatus("active");
            projectMapper.insert(project2);
        }
        if (projectMemberMapper.selectCount(new QueryWrapper<ProjectMember>()
                .eq("project_id", PROJECT_ID).eq("member_id", VIEWER_MEMBER_ID)) == 0) {
            ProjectMember pm = new ProjectMember();
            pm.setProjectId(PROJECT_ID);
            pm.setMemberId(VIEWER_MEMBER_ID);
            pm.setRole("viewer");
            projectMemberMapper.insert(pm);
        }
        if (taskMapper.selectCount(new QueryWrapper<Task>().eq("task_id", TASK_ID)) == 0) {
            Task task = new Task();
            task.setTaskId(TASK_ID);
            task.setTitle("权限测试任务");
            task.setProjectId(PROJECT_ID);
            task.setAssigneeId(USER_MEMBER_ID);
            task.setStatus("TODO");
            task.setProgress(0);
            taskMapper.insert(task);
        }
    }
}
