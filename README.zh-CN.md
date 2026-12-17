<div align="center">
<img src="docs/taskhub-mark.svg" width="56" alt="任务舱标志" />

# 任务舱

在一个团队工作台管理项目排期、任务分工和每日进展。

[English](README.md) · 简体中文 · [图文功能手册](docs/FEATURES.md) · [部署与验收](docs/SETUP.md)

![Vue 3](https://img.shields.io/badge/Vue-3-42b883) ![Java 17](https://img.shields.io/badge/Java-17-e76f00) ![Spring Boot 3](https://img.shields.io/badge/Spring_Boot-3-6db33f)

</div>

[![使用演示数据运行的任务舱甘特图](docs/screenshots/workspace.png)](docs/FEATURES.md#gantt)

## 项目概览

- 从顶部切换视图和项目。用甘特图安排日期和依赖，用看板或「项目 × 状态」泳道追踪任务状态，再切换「成员时间线」查看排期和任务归属。
- 查看项目里程碑、成员负载，记录每日进展、计划和阻碍。
- 系统管理员可管理所有项目、任务、成员，并查看全站进度；日常写入还受项目权限约束。

## 目录与技术栈

| 路径 | 内容 |
| --- | --- |
| `frontend/` | Vue 3、Vite、Element Plus、Pinia、dhtmlxGantt |
| `backend/` | Spring Boot 3.2、Java 17、MyBatis-Plus、MySQL、Redis、WebSocket/STOMP |
| [docs/](docs/FEATURES.md) | 界面截图、权限边界与操作手册 |

## 从源码运行

先看[部署与验收](docs/SETUP.md)的依赖和空库限制。后端配置完成后运行 `cd frontend && npm ci && npm run dev`。

## 许可

当前检出的仓库未发现仓库级许可证文件；依赖适用各自许可。
