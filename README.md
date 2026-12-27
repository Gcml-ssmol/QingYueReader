# 晴阅

| 工程 | 版本 | 从源码恢复 |
| --- | --- | --- |
| [Android](QingYuePDF/README.md) | 1.21.0（43） | 准备 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0，运行下方命令。 |
| [iOS 和 iPadOS](QingYueIOS/README.md) | 0.1.0 | 在 `QingYueIOS` 中用 Node.js 22 或更新版本运行 `pnpm install --frozen-lockfile`、`pnpm run sync`、`pnpm test`。编译原生应用需要 macOS 和 Xcode。 |
| [网页版](QingYueWeb/README.md) | 0.2.1 | 将 `QingYueWeb/dist/` 作为静态站点根目录。详见[部署和资料迁移](QingYueWeb/deployment/国内访问与迁移.md)。 |

## 查看或恢复旧版

在[版本标签](https://github.com/Gcml-ssmol/QingYueReader/tags)中选择版本。以下命令将 1.20.1 的源码放进一个新目录，当前工作区保持不变。旧版本的 PDF 样本和许可证依赖原始字节，检出时请关闭自动换行转换。

```sh
git -c core.autocrlf=false clone --depth 1 --branch v1.20.1 https://github.com/Gcml-ssmol/QingYueReader.git QingYue-1.20.1
cd QingYue-1.20.1
git switch -c restore-1.20.1
```

历史版本中的部分标签只包含 Android 工程。需要找回笔记或 PDF 时，请使用应用导出的备份。安装旧版前先导出资料，避免因版本或格式不兼容丢失数据。

## 构建 Android

在 PowerShell 中设置 `ANDROID_SDK_ROOT` 后，从仓库根目录执行以下命令。

```powershell
.\QingYuePDF\build-apk.ps1 -SdkRoot $env:ANDROID_SDK_ROOT
.\QingYuePDF\tests\run-regression.ps1
```

默认构建会生成本地测试密钥。要覆盖更新已安装的正式版，请通过 `-SigningKey` 指定原签名密钥。密钥需要单独保管，Git 仓库不包含私钥。

仓库保留离线依赖、字体、识别模型、许可证和测试样本。iOS 的 `source-web/` 是经校验的固定快照，网页版的 `dist/` 是可直接部署的代码。iOS 的 `www/` 和 Xcode 的 `public/` 则由 `pnpm run sync` 生成。
