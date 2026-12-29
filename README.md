# CK-PLM

**中文** | [English](README.en.md)

> 国产开源的产品生命周期管理（PLM）平台
> An Open-Source PLM Platform from China
>
> 致力于开源 PLM 项目构建，把经验还给行业
> Building open-source PLM — giving hard-won experience back to the industry

![License](https://img.shields.io/badge/License-Apache%202.0-blue)
![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-brightgreen)
![Vue](https://img.shields.io/badge/Vue-3.4-4FC08D)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-14+-336791)
![Flowable](https://img.shields.io/badge/Flowable-7.2.0-lightgrey)

CK-PLM 是由**深圳乘恺科技有限公司**发起并开源的国产 PLM 平台。

团队有十余年国际主流 PLM 的实施与架构经验，并**带团队从 0 到 1 完成过国产替代 PLM 产品的成功发布，以及在整机厂的替换上线**。见过不少"功能清单很齐、现场却用不起来"的项目 —— 所以这一版没有复刻国外产品的功能表，而是从头设计对象模型，让**版本控制、生命周期与工程数据真正咬合**。

面向离散制造业，覆盖 **产品数据**（版本控制、BOM 管理、生命周期、软类型扩展、分类体系、工程文档、通用资源库）、**工程协同**（变更管理、流程引擎、任务中心）与 **设计集成**（机械 CAD、ECAD 原理图与 PCB 布局图、二维图纸），全部在同一套对象体系与审批链路里流转。

> ✅ **项目状态**：「v0.7.0」核心功能已落地为代码，**可直接用于生产环境**；欢迎克隆体验、参与共建，或直接使用。
> 最近一次发版：[v0.7.0](CHANGELOG.md)（2026-12-28），补齐 GA 的最后一块 —— 基于系列 / 型号的容器权限管理：按「容器 × 角色 × 对象类型 → 四档权限集」授权，沿容器树继承，租户级灰度开关默认关闭。

> 🌐 **在线体验**：<http://plm.ckai-tech.group/>
>
> 无需安装，直接在浏览器中体验 CK-PLM 的完整功能。数据定期重置，请勿录入真实业务数据。

## 目录

- [核心架构](#核心架构)
- [关键特性](#关键特性)
- [技术栈](#技术栈)
- [快速开始](#快速开始)
- [项目文档](#项目文档)
- [已知限制](#已知限制)
- [后续规划](#后续规划)
- [贡献指南](#贡献指南)
- [开源协议](#开源协议)
- [联系我们](#联系我们)

## 核心架构

PLM 的本质不是一堆 CRUD 页面，而是**版本控制引擎 + 生命周期状态机 + 软类型扩展 + 工程数据模型 + 流程引擎**的有机组合。

- **版本控制引擎**：Master → View → Iteration → BOM 四层版本模型，为上层业务场景提供统一的版本管理底座
- **生命周期状态机**：阶段化流程管控，状态流转可配置，并支持**状态流转自动拉起审批流程**
- **软类型扩展**：Soft Type + IBA 动态属性体系，类型定义对标国际主流 PLM 的 SoftType 机制，支持页面布局与类型实例注册
- **工程数据模型**：部件（Part）、工程文档（EngineeringDocument）、功能架构（Functional）三类核心对象统一纳入版本与生命周期管理
- **流程引擎**：Flowable 7.2.0 作为运行时内核 + **自研可视化流程设计器**（已于近期替换 Activiti Modeler），不写表达式、不配监听器即可编排审批流
- **通用资源库**：以 ResourceLibrary / ResourceContainer 泛化模型承载元器件库、封装符号库、分类资源等多形态数据
- **功能架构能力**：Functional Architecture 连接"产品要做什么"与"产品是什么"，阶段（Stage）模型全链路可追溯——这是支撑**汽车早期规划 BOM** 与**军工构型管理**（GJB 3206 基线体系）的核心能力

## 关键特性

### 产品数据

| 特性 | 说明 |
|------|------|
| 🔄 版本控制引擎 | Master → View → Iteration → BOM 四层模型；修订版本（A.B.C）+ 迭代版本（1.2.3）；检出/检入协作与统一修订入口 |
| ⏳ 生命周期管理 | 可配置生命周期模板；状态机驱动流转；支持「状态 → 流程」自动拉起审批 |
| 🧩 软类型与动态属性 | SoftType + IBA 动态属性；可绑定生命周期 / 编号规则 / 版本规则 / 分类；页面布局可配置 |
| 📂 分类体系 | 多级分类树；分类绑定 IBA 属性集；分类专属页面布局 |
| 🏗️ 产品结构管理 | 产品线 → 产品型号 → 阶段层级；团队与成员管理；文件夹组织结构 |
| 📦 部件与工程文档 | 部件 / 文档 / 工程文档三类对象统一版本控制；工程文档支持成员 / 引用 / 依赖三类链接与**可视化结构树**；PartDocLink 建立图纸、规范、测试报告的证据链 |
| 🧮 BOM 管理 | 用量链接（BomLinks）、多视图 BOM、**版本差异比较**（BomDiff）、快照（BomSnapshot）、逐层成本汇总与成本报表 |
| 🔁 替代料与 MPN | PartAlternateLink 建模国产化替代 / 停产件替换 / 临时替代；制造商与供应商 + AML / AVL 认可清单 |

### 工程协同

| 特性 | 说明 |
|------|------|
| 🛠️ 变更管理 | ECR / ECN / 变更任务 / 技术评审 / 组件认证全流程，含会签、分支终止、加签；变更前与变更后分表，流程节点办完即**自动执行修订**（幂等） |
| 🔔 流程与任务 | Flowable 7.2.0 内核 + **自研可视化流程设计器**；流程模板 / 分类 / 表单模板；自动化服务任务；实例监控、任务中心与流转时间线 |
| 📋 方法论模板体系 | 阶段门 / 交付件 / 评审 / 检查规则 / 指标 / 驾驶舱六类模板，创建产品时自动实例化为快照，可在「业务配置 → 模板管理」中裁剪或停用；阶段门 / 技术评审可设**截止日期**，同阶段交付件日期自动推算、超期标红；责任人优先显示团队角色成员 |

### 设计集成

| 特性 | 说明 |
|------|------|
| 📐 三维数模轻量化 | 与 CK-CADForge 对接，STEP → GLB 浏览器直渲，装配结构树与三维模型联动；数模详情三页签（装配树 / 详情 / 修改历史） |
| 📄 二维图纸轻量化 | 与 CK-DrawingForge 对接，DWG / DXF 转换（LibreDWG 内核、独立进程、默认关闭） |
| ⚡ ECAD 电子设计 | 元器件语义、封装符号与封装库管理；**Cadence OrCAD 原理图（.DSN）纳入版本控制、统一检出与工程数据身份体系**（可绑定交付件、参与变更）；检入自动同步 **PCBA 装配**（同名 PCBA + BOM + 元器件库自动建件）；**原理图在线分页浏览**；**Allegro PCB 布局图（.brd）纳入版本库，浏览器在线看板图**（板框 / 铜层 / 钻孔 / 器件 / 网络） |
| 🧰 工具集成配置 | 按机械设计（三维 / 二维）、硬件设计（原理图 / PCBA）、半导体分组；当期支持 Creo 5.0 与 OrCAD 17.x；自动构建 BOM 开关 + **CAD 属性 → Part 属性映射**可配置 |
| 🗃️ 通用资源库 | ResourceLibrary / ResourceContainer 分层容器，承载元器件库、封装符号库、分类资源等多形态数据；文件与媒体多存储后端 |

### 平台能力

| 特性 | 说明 |
|------|------|
| 🔐 IAM 与多租户 | 多租户数据隔离；组织 / 用户 / 角色体系；Token 认证；通知中心与可配置通知渠道 |
| 🛡️ 容器权限管理 | 按「容器 × 角色 × 对象类型 → 四档权限集」授权（只读 / 评审 / 编辑 / 管理）；沿容器树继承；接口层统一校验与读侧过滤；租户级灰度开关，默认关闭 |
| 🧾 业务操作日志 | 15 类业务对象的创建 / 更新 / 重命名 / 移动 / 删除 / 状态流转自动留痕；首页「最近操作」与操作日志页可查 |
| 🔎 全局检索 | 跨业务对象的统一检索入口 |
| 🔢 编号规则引擎 | 可配置编号段；常量 / 日期 / 序列 / 分类值 / 分隔符多种值提供器 |
| 🔌 外部系统集成 | 目标系统（TargetSystem）登记与出站调用治理，含 URL 白名单防护 |
| 🏠 工作台 | 最近访问对象、我的待办任务、我的近期对象等首页聚合数据 |
| 🤖 AI 助手 | AI 对话入口，可配置接入自有模型服务 |
| 🔑 License 授权管理 | 租户 License 签发、查看与状态管理；配套签发工具（私钥不入库） |
| 📦 行业包框架 | industry-packs 体系，platform-base 开源随仓库分发；汽车 APQP / 电子核心 / 军工 GJB / 智能硬件 IPD / 传统阶段门多行业交付包 |

## 技术栈

| 层 | 技术 |
|----|------|
| 后端框架 | Spring Boot 3.5.16 + Java 17 |
| 持久层 | MyBatis 3.0.4 + PostgreSQL 14+ |
| API 文档 | Springdoc OpenAPI 2.8.0（Swagger UI） |
| 工作流内核 | Flowable 7.2.0（BPMN，已集成） |
| 前端框架 | Vue 3.4 + Vite 5.2 + Ant Design Vue 4.2 + TypeScript 5.4 |
| 状态管理 | Pinia 3 + Vue Router 4 + Axios |
| 流程设计器 | 自研 `frontend/src/flow-designer`（已替代 Activiti Modeler） |

## 快速开始

### 方式一：Docker 一键启动（推荐先看效果）

只要装了 Docker，不需要在本机准备 JDK / Maven / PostgreSQL / Node：

```bash
cp .env.example .env      # 可选：改数据库口令与对外端口
docker compose up -d
```

- 前端：<http://localhost:8080>
- 后端接口：<http://localhost:8082>
- 首次构建要拉 Maven 与 npm 依赖，会慢一些；之后走镜像缓存

常用操作：

```bash
docker compose logs -f backend     # 看后端启动日志
docker compose down                # 停掉（数据卷保留）
docker compose down -v             # 停掉并清库（下次启动重新导入 schema.sql）
```

> ⚠️ `schema.sql` 只在**数据卷为空的首次启动**导入一次。之后如果库结构有变更，
> 需要自己进容器执行增量 SQL，或者 `docker compose down -v` 重建。

### 方式二：本地手动搭建

### 环境要求

- JDK 17+
- Maven 3.8+
- PostgreSQL 14+
- Node.js 18+

### 1. 初始化数据库

```bash
# 创建数据库
psql -U postgres -c "CREATE DATABASE ck_plm;"

# 应用启动时会自动执行 schema.sql 建表（sql.init.mode: always），
# schema.sql 全幂等（CREATE TABLE IF NOT EXISTS），重跑无副作用。
# 如需手动导入：
psql -U postgres -d ck_plm -f src/main/resources/schema.sql

# 注：schema.sql 是 UTF-8（无 BOM），且首行已自行 SET client_encoding='UTF8' ——
#     中文 Windows 的 GBK 控制台下也能直接 psql -f 导入，不必改代码页；
#     请勿把该文件另存为 GBK，否则带中文注释的语句会整条失败、建表缺一大半。
```

> 📌 库结构的唯一真相是 `src/main/resources/schema.sql`。应用启动时自动执行（`spring.sql.init.mode: always`），脚本全幂等可重跑。项目未集成 Flyway/Liquibase，跨版本升级请按发布说明里的增量 SQL 手工执行。

### 2. 启动后端

```bash
# 配置数据库连接（复制模板并填入账号密码）
cp src/main/resources/application-template.yml src/main/resources/application-local.yml

# 启动（默认端口 8082）
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

启动后访问：
- Swagger API 文档：http://localhost:8082/swagger-ui.html
- OpenAPI JSON：http://localhost:8082/v3/api-docs

### 3. 启动前端

```bash
cd frontend
npm install
npm run dev
```

默认访问 http://localhost:5173

## 项目文档

| 资源 | 说明 |
|------|------|
| [CHANGELOG.md](CHANGELOG.md) | 版本更新记录 |
| [CK-PLM 开发者上手指南](http://ckai-tech.group/docs/ck-plm-install.html) | 从零搭建开发环境：环境要求、代码下载、数据库初始化、前后端启动、登录与核心功能体验路径 |
| [架构与领域文章](http://ckai-tech.group/blog/) | 版本控制、替代料、ECAD 领域模型、流程设计器等深度文章 |
| [社区 Wiki](https://github.com/kiweenhu/ck-plm/wiki) | 设计说明与常见问题 |

## 已知限制

- 后续小版本仍可能调整接口与数据模型，升级前请阅读 [CHANGELOG.md](CHANGELOG.md) 与发布说明
- **国际化（多语言）**尚未支持，界面与提示目前仅中文
- BOM 多视图的完整语义（视图间转换、有效性管理）仍在打磨
- 跨版本库升级需手工执行增量 SQL（未接入自动迁移框架），`schema.sql` 只描述当前版本的完整结构
- CAD 可视化依赖独立部署的 CK-CADForge 服务（许可证边界：Apache-2.0 vs LGPL-3.0），不随本仓库分发

## 后续规划

- BOM 有效性（Effectivity）与视图转换
- MCAD / ECAD 深度工具集成
- 需求管理与追溯矩阵增强
- 国际化（中英双语）
- 数据库自动迁移框架接入

## 贡献指南

欢迎通过以下方式参与共建：

1. **Star / Fork** 仓库，让更多人看到 CK-PLM
2. **提 Issue**：报告 Bug、反馈需求、讨论设计
3. **提 PR**：代码贡献请遵循现有代码风格，附上修改说明
4. **分享**：在知乎、CSDN、开源中国等平台分享你的使用体验

## 开源协议

CK-PLM 采用 [Apache License 2.0](LICENSE) 开源协议，可自由使用、修改与商用，需保留版权声明。

## 联系我们

- **开源社区**：http://ckai-tech.group
- **GitHub**：https://github.com/kiweenhu/ck-plm
- **Gitee**：https://gitee.com/ck-plm/ck-plm
- **公司**：深圳乘恺科技有限公司
- **邮箱**：459024003@qq.com

---

CK-PLM 由深圳乘恺科技有限公司开源。我们相信，国产 PLM 需要一个开放的核心来凝聚行业力量，欢迎参与共建。
