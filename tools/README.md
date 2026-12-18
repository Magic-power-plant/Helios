# 便携性能分析工具

本目录保存项目本地安装的便携工具。二进制和下载缓存已加入 `.gitignore`，版本、入口和 SHA-256 记录在 [tool-manifest.json](tool-manifest.json)。

## 已安装工具

| 工具 | 版本 | 入口 | 用途 |
|---|---:|---|---|
| PresentMon Console | 2.6.1 | `tools/presentmon/PresentMon.exe` | Windows 实际呈现帧时间、GPU busy、显示延迟 |
| RenderDoc | 1.47 | `tools/renderdoc/RenderDoc_1.47_64/renderdoccmd.exe` | Vulkan/OpenGL 单帧捕获、pass/draw/状态/像素检查 |
| AMD Radeon Developer Tool Suite | 2026-10-02-1872 / RGP 2.7.1 | `tools/RadeonDeveloperToolSuite-2026-10-02-1872/RadeonGPUProfiler.exe` | AMD Radeon GPU 硬件级分析 |
| Tracy Profiler | 0.15.0 | `tools/tracy/tracy-profiler.exe` | 可选的统一 CPU/GPU 时间线 |
| async-profiler | 4.6 | `tools/async-profiler/async-profiler.jar` | Java agent/集成入口；Linux x64 二进制位于 `tools/async-profiler/linux-x64/` |

async-profiler 4.6 官方发布包没有 Windows 原生归档。Windows 客户端继续使用 JFR；需要 async-profiler 时可在 WSL/Linux 中使用已安装的 Linux x64 版本。

## 重新安装或更新

```powershell
pwsh -NoProfile -File tools/install-portable-tools.ps1 -Force
```

脚本会下载官方发布包、校验 SHA-256 并解压到本目录。RenderDoc 使用官方 ZIP，不需要系统安装。

## PresentMon 基线采集

```powershell
./tests/helios-baseline/run.ps1 -Run helios-present-20261218 -Repeats 3 -FrameLimit 260 -PresentMon
./tests/embeddium-baseline/run.ps1 -Run embeddium-present-20261218 -Repeats 3 -FrameLimit 260 -PresentMon
```

采集逻辑位于 [tests/performance/presentmon.ps1](../tests/performance/presentmon.ps1)。脚本按游戏 PID 启动 PresentMon，并用探针写入的 QPC 标记裁到正式采样窗口。ETW 会话通常需要管理员 PowerShell。

## Windows GPU 调度跟踪

`wpr.exe` 已存在于系统 PATH，但 GPUView/WPA 未安装。可先使用本目录脚本采集 DxgKrnl ETL：

```powershell
pwsh -NoProfile -File tools/wpr-gpu-trace.ps1 -OutputPath run/gpu-trace.etl -DurationSeconds 30 -ProcessId <game-pid>
```

该脚本需要管理员权限。安装 Windows ADK 的 Windows Performance Toolkit 后，可用 GPUView 打开 ETL，结合 PerformanceProbe 的 `clockStart`、`clockEnd`、`processId` 和 QPC 频率对齐 CPU/GPU 时间线。

## 常用命令

```powershell
tools/presentmon/PresentMon.exe --help
tools/renderdoc/RenderDoc_1.47_64/renderdoccmd.exe --version
tools/tracy/tracy-profiler.exe --help
tools/RadeonDeveloperToolSuite-2026-10-02-1872/RadeonDeveloperServiceCLI.exe --help
```
