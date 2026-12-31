# 晴阅

| 工程 | 版本 | 从源码恢复 |
| --- | --- | --- |
| [Android](QingYuePDF/README.md) | [1.22.0（44）下载 APK](https://github.com/Gcml-ssmol/QingYueReader/releases/download/v1.22.0/qingyue-pdf-1.22.0.apk) | 准备 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0，运行下方命令。 |
| [iOS 和 iPadOS](QingYueIOS/README.md) | 0.1.0 | 在 `QingYueIOS` 中用 Node.js 22 或更新版本运行 `pnpm install --frozen-lockfile`、`pnpm run sync`、`pnpm test`。编译原生应用需要 macOS 和 Xcode。 |
| [网页版](QingYueWeb/README.md) | 0.2.1 | 将 `QingYueWeb/dist/` 作为静态站点根目录。详见[部署和资料迁移](QingYueWeb/deployment/国内访问与迁移.md)。 |

## 查看或恢复旧版

在[版本标签](https://github.com/Gcml-ssmol/QingYueReader/tags)中选择版本。只需要最新版时，用浅克隆可以省去旧构建、交付资料和历史对象占用的空间。

```sh
git clone --depth 1 https://github.com/Gcml-ssmol/QingYueReader.git
```

要恢复旧版，可按下面的例子把 1.20.1 放进一个新目录，当前工作区保持不变。旧版本的 PDF 样本和许可证依赖原始字节，检出时请关闭自动换行转换。

```sh
git -c core.autocrlf=false clone --depth 1 --branch v1.20.1 https://github.com/Gcml-ssmol/QingYueReader.git QingYue-1.20.1
cd QingYue-1.20.1
git switch -c restore-1.20.1
```

| 标签 | 内容 |
| --- | --- |
| [v1.21.0](https://github.com/Gcml-ssmol/QingYueReader/tree/v1.21.0) | Android、iOS 和网页版的共同恢复点。 |
| [v1.20.1](https://github.com/Gcml-ssmol/QingYueReader/tree/v1.20.1)、[v1.20.0](https://github.com/Gcml-ssmol/QingYueReader/tree/v1.20.0) | 仅含 Android 工程的交付源码。 |
| `v1.19.0` | 沿用原标签，包含当时仓库的全部目录。 |
| `v1.7.0` 至 `v1.18.1` | 归档的 Android 工程。`v1.17.1-test` 至 `v1.17.4` 依据构建清单恢复，只含程序和构建必需文件，未收录完整的历史测试。 |

1.17.6 的正式版为 `v1.17.6`（38），较早的版本为 `v1.17.6-r36`（36）。`v1.17.6-tablet` 是平板适配基线。`v1.18.0-studio` 是使用独立包名的批注工作台。

这些标签用于恢复源码。需要找回笔记或 PDF 时，请使用应用导出的备份。安装旧版前先导出资料，避免因版本或格式不兼容丢失数据。

## 构建 Android

在 PowerShell 中设置 `ANDROID_SDK_ROOT` 后，从仓库根目录执行以下命令。

```powershell
.\QingYuePDF\build-apk.ps1 -SdkRoot $env:ANDROID_SDK_ROOT
.\QingYuePDF\tests\run-regression.ps1
```

默认构建会生成本地测试密钥。要覆盖更新已安装的正式版，请通过 `-SigningKey` 指定原签名密钥。密钥需要单独保管，Git 仓库不包含私钥。

仓库保留离线依赖、字体、识别模型、许可证和测试样本。iOS 的 `source-web/` 是经校验的固定快照，网页版的 `dist/` 是可直接部署的代码。iOS 的 `www/` 和 Xcode 的 `public/` 则由 `pnpm run sync` 生成。
