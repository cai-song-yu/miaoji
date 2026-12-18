<p align="center">
  <img src="miaoji/app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp" width="88" alt="喵计">
</p>

# 喵计 · Miaoji

[English](README.md) · **简体中文**

喵计是一款用 Kotlin 和 Jetpack Compose 开发的 Android 记账应用。付款后可以用浮标随手记一笔，打开账本就能查看本月还剩多少预算。以前的微信账单也能批量导入，账本数据保存在手机本地。

应用界面目前使用简体中文，支持 Android 7.0（API 24）及以上版本。

## 主要功能

- **分账本记录**。日常开销和旅行费用可以分开记，支持按分类搜索、补填备注。
- **查看支出**。按日、周、月、年汇总支出，筛选分类后还能查看日均支出和单日最高支出。
- **快捷记账**。可手动录入收支，也可开启自动记账，从支持的支付页面和通知中识别交易。
- **导入旧账**。支持预览 CSV 和 XLSX 表格。喵计会跳过重复和疑似重复的记录，短时间内有多笔同额交易时，建议核对跳过的记录。
- **换机恢复**。创建带密码的 `.miaoji` 加密备份，在新设备上预览后合并到账本。

## 隐私与权限

手动记账无需开启通知使用权、无障碍服务或悬浮窗。自动记账可通过通知内容和屏幕上的付款信息识别交易。使用浮标需要允许应用显示在其他应用上层。

**隐藏金额只影响界面显示。** 导出的 CSV 和 Excel 表格未经加密，包含所有账本的已入账明细。换机建议使用加密备份，密码丢失后无法找回。

## 从源码运行

1. 安装 Android Studio、Android SDK Platform 37 和 Build Tools 36.0.0。项目开发环境使用 Android Studio 自带的 JBR 25。
2. 用 Android Studio 打开 [miaoji](miaoji/) 目录，等待 Gradle 同步完成。
3. 选择 `app` 运行配置，在模拟器或测试设备上运行。

在仓库根目录打开 PowerShell，使用项目自带的 Gradle Wrapper 运行 Android 单元测试。

```powershell
cd .\miaoji
.\gradlew.bat :app:testDebugUnitTest
```

## Windows 开发快捷方式

用 VS Code 或 Codex 开发时打开整个仓库。工作区脚本需要 Python 3.11 或更高版本。测试脚本默认使用离线缓存，首次下载依赖请按[开发指南](docs/开发指南.md)设置 `MIAOJI_ONLINE=1`。

| 双击文件 | 用途 |
| --- | --- |
| [启动调试.bat](启动调试.bat) | 在本机预览使用示例账单的[网页原型](web/index.html)，修改后刷新。关闭服务窗口即可停止。 |
| [备份项目.bat](备份项目.bat) | 生成带版本号和时间的 ZIP 并逐文件校验。源码备份不包含手机账本。 |
| [运行测试.bat](运行测试.bat) | 运行 Android 单元测试和 Robolectric 界面测试，无需连接手机。 |
| [打包APK.bat](打包APK.bat) | 备份源码、运行单元测试、构建并核验本地调试签名，导出到 `output/喵计-苹果风格/`，不会安装到手机。 |

## 相关文档

- [账单导入和备份](docs/账单导入和备份.md) · [版本记录](CHANGELOG.md)
- [原生界面](miaoji/app/src/main/java/com/example/miaoji/ui/) · [记账逻辑](miaoji/app/src/main/java/com/example/miaoji/ledger/) · [主题](miaoji/app/src/main/java/com/example/miaoji/ui/theme/)
- [界面约定](design/README.md) · [回归测试](tests/README.md)
- [源码备份及恢复](backups/README.md)
