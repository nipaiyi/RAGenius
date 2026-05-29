# RAGenius

![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)
![Java](https://img.shields.io/badge/Java-17-ff7f2a.svg)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.x-6db33f.svg)
![Milvus](https://img.shields.io/badge/Milvus-2.6.x-00b3ff.svg)
![React](https://img.shields.io/badge/React-18-61dafb.svg)

> RAGenius 是我基于 [原开源项目](https://github.com/nageoffer/ragent) 拉取、部署和二次开发的个人学习项目，用于记录 Agentic RAG 系统的工程实践、功能调试和后续改造。

原项目是一套覆盖检索、意图识别、模型路由、MCP 工具调用、知识库管理和链路追踪的 Agentic RAG 系统。本仓库保留核心技术说明，并以个人学习、部署验证和二次开发为主要用途。

## 项目介绍

如果你想系统补上 RAG / Agent / MCP 这块知识，或者想做一个真正能跑起来、能继续扩展的 AI 项目，RAGenius 提供的不是一个简单 Demo，而是一套更接近真实工程落地的完整实践。

- **当前仓库**：[RAGenius](https://github.com/nipaiyi/RAGenius)
- **原开源项目**：[GitHub 仓库](https://github.com/nageoffer/ragent)
- **官方文档**：[项目讲解与快速启动](https://nageoffer.com/ragent)

问答页面预览图：

![](assets/qa-home.png)

具体来说，RAGenius 包含以下核心能力：

- **多路检索引擎**：意图定向检索 + 全局向量检索并行执行，结果经去重、重排序后处理，兼顾精准度与召回率。
- **意图识别与引导**：树形多级意图分类，置信度不足时主动引导澄清，而非硬猜答案。
- **问题重写与拆分**：多轮对话自动补全上下文，复杂问题拆为子问题分别检索。
- **会话记忆管理**：保留近 `N` 轮对话，超限自动摘要压缩，控制 `Token` 成本且不丢上下文。
- **模型路由与容错**：多模型优先级调度、首包探测、健康检查、自动降级，单模型故障不影响服务。
- **MCP 工具集成**：意图非知识检索时自动提参调用业务工具，检索与工具调用无缝融合。
- **文档入库 ETL**：节点编排 `Pipeline`，从抓取、解析、增强、分块、向量化到写入 `Milvus`，灵活配置可扩展。
- **全链路追踪**：重写、意图、检索、生成每个环节均有 `Trace` 记录，排查与调优有据可依。
- **管理后台**：`React` 管理界面，覆盖知识库管理、意图树编辑、入库监控、链路追踪、系统设置。

## 什么是 RAGenius？

RAGenius 是一个企业级 RAG 智能体平台，基于 Java 17 + Spring Boot 3 + React 18 构建。

它不是一个跑通 Demo 就收工的玩具项目，而是覆盖了 RAG 系统从文档入库到智能问答全链路的完整工程实现。企业里做 RAG 会遇到的问题，包括文档解析、分块策略、多路检索、意图识别、问题重写、会话记忆、模型容错、MCP 工具调用和链路追踪，在 RAGenius 中都有对应的工程实践。

![](assets/ragent-architecture.svg)

## RAGenius 核心设计

### 1. RAG 核心流程

#### 1.1 RAGenius 链路

一次用户提问，在 RAGenius 中经过的完整链路如下：

![](assets/ragent-chain.png)

#### 1.2 多路检索架构

检索是 RAG 系统的核心，RAGenius 的检索引擎采用多通道并行 + 后处理流水线的架构：

![](assets/multi-channel-retrieval.png)

每个通道独立执行、互不影响，通过线程池并行调度。后处理器按顺序串联，像流水线一样逐步精炼检索结果。

#### 1.3 模型路由与容错

生产环境不可能只依赖一个模型供应商，RAGenius 的模型路由机制解决的就是这个问题：

![](assets/model-routing-failover.png)

关键设计：首包探测阶段会缓冲所有事件，确保模型切换时用户端不会收到半截的脏数据。

### 2. 文档入库流水线

文档从上传到可检索，经过一条基于节点编排的 Pipeline：

<img src="assets/ingestion-pipeline.png" width="25%" />

每个节点的配置存储在数据库中，支持条件执行和输出链式传递。每个任务和节点都有独立的执行日志，出了问题能精确定位到哪一步。

### 3. 环境变量配置

RAGenius 采用环境变量管理敏感配置，**请勿将包含真实密码/API Key 的配置文件提交到代码仓库**。

```bash
# 1. 复制环境变量模板
cp .env.example .env

# 2. 编辑 .env 文件，填写你的实际配置
# 必填项：数据库密码、Redis 密码、AI 模型 API Keys
vim .env

# 3. 启动项目，配置文件会自动读取环境变量
```

> **安全提示**：`.env` 文件已加入 `.gitignore`，不会被提交到 Git。项目使用 `.env.example` 作为配置模板。
