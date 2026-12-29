# CK-PLM

> An Open-Source PLM Platform from China

[中文](README.md) | **English**

![License](https://img.shields.io/badge/License-Apache%202.0-blue)
![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-brightgreen)
![Vue](https://img.shields.io/badge/Vue-3.4-4FC08D)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-14+-336791)
![Flowable](https://img.shields.io/badge/Flowable-7.2.0-lightgrey)

CK-PLM is a PLM platform initiated and open-sourced by **Shenzhen Chengkai Technology Co., Ltd.**

Our team brings over a decade of implementation and architecture experience with mainstream international PLM platforms, and has **led a team through the full 0-to-1 cycle of a domestic PLM replacement — from first successful release to production cut-over at OEM sites**. Having seen too many PLM projects with a complete feature checklist that still failed in the field, we did not clone another product's feature list — we redesigned the object model so that **version control, lifecycle and engineering data actually mesh**.

Built for discrete manufacturing, it covers **product data** (version control, BOM, lifecycle, soft type extension, classification, engineering documents, universal resource library), **engineering collaboration** (change management, workflow engine, task center) and **design integration** (mechanical CAD, ECAD schematics and PCB layouts, 2D drawings) — all flowing through one object system and one approval chain.

> ✅ **Project Status**: v0.7.0 — core features are implemented in code and **ready for production use**. You are welcome to clone, try it out, contribute, or use it directly.
>
> Latest release: [v0.7.0](CHANGELOG.md) (2026-12-28) — the last piece of GA: container-based permissions on product series / models. Grants are role-based on a container, per object type, and resolve to four fixed profiles, inherited along the container tree. The per-tenant gray-release switch is off by default.

> 🌐 **Live Demo**: <http://plm.ckai-tech.group/>
>
> Try CK-PLM directly in your browser — no installation required. Data is periodically reset; do not enter real business data.

## Table of Contents

- [Core Architecture](#core-architecture)
- [Key Features](#key-features)
- [Tech Stack](#tech-stack)
- [Quick Start](#quick-start)
- [Documentation](#documentation)
- [Known Limitations](#known-limitations)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)
- [Contact](#contact)

## Core Architecture

PLM is not a pile of CRUD pages. Its essence is the organic combination of **version control engine + lifecycle state machine + soft type extension + engineering data model + workflow engine**.

- **Version Control Engine**: Master → View → Iteration → BOM four-layer version model, providing a unified version management foundation for business scenarios
- **Lifecycle State Machine**: Stage-based process control with configurable state transitions, supporting **automatic approval workflow triggering on state changes**
- **Soft Type Extension**: Soft Type + IBA dynamic attribute system, type definitions benchmarked against the SoftType mechanism of mainstream international PLM, supporting page layouts and type instance registration
- **Engineering Data Model**: Three core object types — Part, EngineeringDocument, and Functional — uniformly managed under versioning and lifecycle
- **Workflow Engine**: Flowable 7.2.0 as runtime kernel + **in-house visual flow designer** (recently replaced Activiti Modeler), enabling approval flow orchestration without writing expressions or configuring listeners
- **Universal Resource Library**: ResourceLibrary / ResourceContainer generalized model承载ing component libraries, package symbol libraries, classified resources, and other multi-form data
- **Functional Architecture**: Connects "what the product should do" with "what the product is", with Stage model for full-chain traceability — the core capability supporting **automotive early planning BOM** and **military configuration management** (GJB 3206 baseline system)

## Key Features

### Product Data

| Feature | Description |
|---------|-------------|
| 🔄 Version Control Engine | Master → View → Iteration → BOM four-layer model; revision (A.B.C) + iteration (1.2.3); checkout/checkin collaboration and unified revision entry |
| ⏳ Lifecycle Management | Configurable lifecycle templates; state-machine-driven transitions; "state → workflow" auto-triggered approvals |
| 🧩 Soft Type & Dynamic Attributes | SoftType + IBA dynamic attributes; bindable to lifecycle / numbering / version rules / classification; configurable page layouts |
| 📂 Classification System | Multi-level classification tree; classification-bound IBA attribute sets; classification-specific page layouts |
| 🏗️ Product Structure | Product line → product model → stage hierarchy; team & member management; folder organization |
| 📦 Parts & Engineering Documents | Parts / documents / engineering documents under unified version control; engineering documents support member / reference / dependency links with a **visual structure tree**; PartDocLink builds evidence chains for drawings, specs and test reports |
| 🧮 BOM Management | Usage links (BomLinks), multi-view BOM, **version diff** (BomDiff), snapshots (BomSnapshot), rolled-up cost calculation and reports |
| 🔁 Alternate Parts & MPN | PartAlternateLink models localization substitution / discontinued replacement / temporary alternates; Manufacturer & Supplier + AML / AVL lists |

### Engineering Collaboration

| Feature | Description |
|---------|-------------|
| 🛠️ Change Management | ECR / ECN / change task / technical review / component qualification full workflow, with countersign, branch termination and add-signer; separate pre-change and post-change tables, **revision executed automatically by workflow nodes** (idempotent) |
| 🔔 Workflow & Tasks | Flowable 7.2.0 kernel + **in-house visual workflow designer**; process templates / categories / form templates; automated service tasks; instance monitoring, task center and timeline |
| 📋 Methodology Template System | Six template types — Gate / Deliverable / Review / Rule / Metric / Dashboard — auto-instantiated as snapshots when creating products, customizable or deactivatable in Business Config; gate / technical review **deadlines** auto-roll up to deliverable due dates with overdue highlighting; deliverable owners show the assigned team members first |

### Design Integration

| Feature | Description |
|---------|-------------|
| 📐 3D Model Lightweighting | Integrates with CK-CADForge: STEP → GLB for direct browser rendering, assembly structure tree linked to 3D models; three-tab model detail (assembly tree / details / revision history) |
| 📄 2D Drawing Lightweighting | Integrates with CK-DrawingForge: DWG / DXF conversion (LibreDWG kernel, separate process, disabled by default) |
| ⚡ ECAD Electronic Design | Component semantics, package symbols and package library; **Cadence OrCAD schematics (.DSN) under version control, unified checkout and engineering-document identity** (bindable to deliverables and change objects); checkout auto-syncs **PCBA assemblies** (same-name PCBA + BOM + auto-created components); **online page-by-page schematic viewing**; **Allegro PCB layouts (.brd) under version control with online board viewing** (outline / copper / drills / components / nets) |
| 🧰 Tool Integration Config | Grouped by mechanical (3D / 2D), hardware (schematic / PCBA) and semiconductor; Creo 5.0 and OrCAD 17.x supported now; auto-BOM switch + configurable **CAD attribute → Part attribute mapping** |
| 🗃️ Universal Resource Library | ResourceLibrary / ResourceContainer layered containers for component libraries, package symbol libraries and classified resources; multi-storage backends for files and media |

### Platform Capabilities

| Feature | Description |
|---------|-------------|
| 🔐 IAM & Multi-Tenancy | Multi-tenant data isolation; organization / user / role system; token authentication; notification center with configurable channels |
| 🛡️ Container Permissions | Role-based grants on containers (container × role × object type → four fixed profiles: Viewer / Reviewer / Contributor / Admin); inheritance along the container tree; unified API enforcement and read-side filtering; per-tenant gray-release switch, off by default |
| 🧾 Business Activity Log | Automatic tracking of create / update / rename / move / delete / state transitions across 15 object types; visible in the workspace's Recent Activity and the operation log page |
| 🔎 Global Search | Unified search entry across business objects |
| 🔢 Numbering Rule Engine | Configurable number segments; constant / date / serial / classification-value / separator value providers |
| 🔌 External System Integration | Target system registration and outbound call governance, with URL whitelist protection |
| 🏠 Workspace | Recent objects, my todos, my recent activities and other homepage aggregated data |
| 🤖 AI Assistant | AI chat entry, configurable to connect your own model service |
| 🔑 License Management | Tenant license issuance, inspection and status management; ships with the issuance tool (private key never committed) |
| 📦 Industry Pack Framework | industry-packs system; platform-base open-source with the repo; automotive APQP / electronics core / military GJB / smart hardware IPD / traditional stage-gate packs |

## Tech Stack

| Layer | Technology |
|-------|------------|
| Backend | Spring Boot 3.5.16 + Java 17 |
| Persistence | MyBatis 3.0.4 + PostgreSQL 14+ |
| API Docs | Springdoc OpenAPI 2.8.0 (Swagger UI) |
| Workflow Engine | Flowable 7.2.0 (BPMN, integrated) |
| Frontend | Vue 3.4 + Vite 5.2 + Ant Design Vue 4.2 + TypeScript 5.4 |
| State Management | Pinia 3 + Vue Router 4 + Axios |
| Flow Designer | In-house `frontend/src/flow-designer` (replaced Activiti Modeler) |

## Quick Start

### Option 1: Docker One-Click (Recommended for First Look)

With Docker installed, no need to prepare JDK / Maven / PostgreSQL / Node locally:

```bash
cp .env.example .env      # Optional: change DB password and exposed ports
docker compose up -d
```

- Frontend: <http://localhost:8080>
- Backend API: <http://localhost:8082>
- First build pulls Maven and npm dependencies (slower); subsequent builds use image cache

Common operations:

```bash
docker compose logs -f backend     # View backend startup logs
docker compose down                # Stop (data volumes preserved)
docker compose down -v             # Stop and wipe DB (re-imports schema.sql on next start)
```

> ⚠️ `schema.sql` is imported **only on first start when the data volume is empty**. For subsequent schema changes, either execute incremental SQL inside the container, or `docker compose down -v` to rebuild.

### Option 2: Local Manual Setup

### Prerequisites

- JDK 17+
- Maven 3.8+
- PostgreSQL 14+
- Node.js 18+

### 1. Initialize Database

```bash
# Create database
psql -U postgres -c "CREATE DATABASE ck_plm;"

# The app auto-executes schema.sql on startup (sql.init.mode: always),
# schema.sql is idempotent (CREATE TABLE IF NOT EXISTS), safe to re-run.
# To import manually:
psql -U postgres -d ck_plm -f src/main/resources/schema.sql
```

> 📌 The single source of truth for schema is `src/main/resources/schema.sql`. Auto-executed on app startup (`spring.sql.init.mode: always`), fully idempotent. No Flyway/Liquibase integrated; cross-version upgrades require manual incremental SQL per release notes.

### 2. Start Backend

```bash
# Configure DB connection (copy template and fill in credentials)
cp src/main/resources/application-template.yml src/main/resources/application-local.yml

# Start (default port 8082)
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

After startup:
- Swagger API docs: http://localhost:8082/swagger-ui.html
- OpenAPI JSON: http://localhost:8082/v3/api-docs

### 3. Start Frontend

```bash
cd frontend
npm install
npm run dev
```

Default access: http://localhost:5173

## Documentation

| Resource | Description |
|----------|-------------|
| [CHANGELOG.md](CHANGELOG.md) | Version update records |
| [CK-PLM Developer Onboarding Guide](http://ckai-tech.group/docs/ck-plm-install.html) | Set up your dev environment from scratch: prerequisites, code download, database init, backend/frontend startup, login and core feature walkthrough |
| [Architecture & Domain Articles](http://ckai-tech.group/blog/) | Deep-dive articles on version control, alternate parts, ECAD domain model, flow designer |
| [Community Wiki](https://github.com/kiweenhu/ck-plm/wiki) | Design notes and FAQ |

## Known Limitations

- Minor releases may still adjust APIs and data models; please read [CHANGELOG.md](CHANGELOG.md) and release notes before upgrading
- **Internationalization (i18n)** not yet supported; UI and messages are Chinese-only
- BOM multi-view complete semantics (inter-view transition, effectivity management) still being refined
- Cross-version upgrades require manual incremental SQL (no auto-migration framework); `schema.sql` only describes the complete structure of the current version
- CAD visualization depends on independently deployed CK-CADForge service (license boundary: Apache-2.0 vs LGPL-3.0), not distributed with this repo

## Roadmap

- BOM effectivity and view transition
- MCAD / ECAD deep tool integration
- Requirements management and traceability matrix enhancement
- Internationalization (Chinese + English)
- Database auto-migration framework integration

## Contributing

Welcome to contribute in the following ways:

1. **Star / Fork** the repo to help more people discover CK-PLM
2. **Open Issues**: report bugs, request features, discuss design
3. **Submit PRs**: follow existing code style, include change description
4. **Share**: share your experience on Zhihu, CSDN, OSChina and other platforms

## License

CK-PLM is open-sourced under the [Apache License 2.0](LICENSE). Free to use, modify, and distribute commercially, with copyright notice retained.

## Contact

- **Community**: http://ckai-tech.group
- **GitHub**: https://github.com/kiweenhu/ck-plm
- **Gitee**: https://gitee.com/ck-plm/ck-plm
- **Company**: Shenzhen Chengkai Technology Co., Ltd.
- **Email**: 459024003@qq.com

---

CK-PLM is open-sourced by Shenzhen Chengkai Technology Co., Ltd. We believe that domestic PLM needs an open core to gather industry strength. Welcome to join us in building it.
