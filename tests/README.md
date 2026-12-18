# 测试入口

双击 [运行测试.bat](../运行测试.bat)，或运行 `python -X utf8 scripts/project.py test`。脚本依次执行两个 Gradle 工程，不安装应用。

| 范围 | 源码 | 报告位置 |
| --- | --- | --- |
| 月份汇总、识别、查询与诊断 | [安卓单元测试](../miaoji/app/src/test/) | `miaoji/app/build/reports/tests/testDebugUnitTest/index.html` |
| 记账、查找、编辑、分类和滚动 | [本地界面测试](native/src/test/) | `tests/native/build/reports/tests/testDebugUnitTest/index.html` |

[native](native/) 直接编译主工程的 Kotlin、Manifest 和资源，使用 Robolectric 模拟 Android API 35。调整主工程依赖后也检查 [测试构建配置](native/build.gradle.kts)。[真机测试](../miaoji/app/src/androidTest/) 单独保留，使用专用测试设备和虚构账本。

## 人工回归

- 明细页检查同日合并、跨日分卡，月卡和预算随账单滚动，「全部明细」只显示一次。统计页检查图表和汇总卡圆角保持固定，切换分类后更新汇总，页内不出现逐笔账单。小屏可滚动到单日最高。
- 跨月选择账本、进入空月份，再返回有记录的月份。核对日期、预算和收支汇总。
- 切换统计分类并取消。隐藏金额后检查月卡、统计和记录列表。
- 用长金额、大字体、窄屏、横屏及深色模式检查操作入口。
