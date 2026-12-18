# 随风天气 · Suifeng Weather

[简体中文](README.md) | [English](README.en.md)

一款原生 Android 天气 App：Kotlin + Jetpack Compose，Liquid Glass 视觉
（基于 [Glasmio](https://github.com/neoruaa/Glasmio)），动效弹簧参数借自
mochi-compose。国内数据优先、零付费 API、零密钥。


<p align="center">
  <img src="docs/screenshots/home-beijing-clear.jpg" width="220" alt="北京 · 晴" />
  <img src="docs/screenshots/home-shanghai-rain.jpg" width="220" alt="上海 · 小雨" />
  <img src="docs/screenshots/city-management.jpg" width="220" alt="城市管理" />
  <img src="docs/screenshots/home-guangzhou-rain.jpg" width="220" alt="广州 · 中雨与寒冷预警" />
</p>

## 功能

- **主页**：城市名 + 大温度、一句话出门建议、降水倒计时、逐小时预报、
  未来 7 天（可展开 15 天，温度条统一坐标轴）、指标瓷砖网格
- **预警翻译器**：官方预警公文压成最多 3 条行动项（如“今晚别去山区”），
  点开查看官方原文；同类预警去重、多条折叠，不占满屏
- **晾衣窗口**：用湿度 / 风速 / 云量 / 降水算今日最佳晾晒时段与收衣时间，
  无合适窗口时整卡隐藏
- **生活指数**：穿衣（具体到衣物）、紫外线（估算并标注）、洗车、运动最佳时段
- **家人关怀**：收藏城市可加备注名（如“妈家”），可选晨间合并提醒
- **实时天气视觉引擎**：真实天气数据驱动的完整场景系统——晴（阳光 / 浮尘 /
  时段色温）、少云 / 多云 / 阴（多层体积云流）、雨 / 暴雨（多深度雨滴、阵风、
  飞溅涟漪、雨幕、玻璃水痕）、雷暴（随机闪电）、雪（旋转飘落）、雾 / 霾 /
  沙尘、彩虹；场景间参数插值平滑过渡，对象池 + 帧率自适应降质，
  设置内可逐场景预览
- **指标详情**：体感、湿度、风（含随手机朝向转动的罗盘）、气压、降水、
  能见度、日出日落、云量、空气质量各自整页详情，图表为真实数据单调插值
- **城市管理**：国内区县级搜索（单结果）、点击先预览再添加、长按拖动排序、
  左滑备注 / 删除；定位城市置顶；主页左右滑切城市
- **自定义**：首页卡片与瓷砖长按拖动排序、删除（带动画）、添加、恢复默认
- **桌面小组件**（Glance）、预警通知（WorkManager）、平板大屏布局、°C/°F 切换
- 缓存秒开 + 静默刷新；位置只在本机用于匹配城市，无需登录，不上传个人数据

## 数据源与致谢

本项目不使用任何付费 API，也不内置任何密钥：

| 用途 | 来源 |
| --- | --- |
| 国内实况 / 逐小时 / 预警 / 指标 | [中央气象台](https://weather.cma.cn) 公开接口 |
| 国内第 8–15 天预报、AQI / PM2.5 | 中国天气网（经 sojson 镜像接口） |
| 全球城市 | [Open-Meteo](https://open-meteo.com) |

设置页可选数据源：国内混合（默认）/ 仅中央气象台 / 仅中国天气网；
全球城市固定 Open-Meteo。某站预报停更或缺失时静默切换兜底数据，
界面不强调来源。降水倒计时按逐 3 小时预报估算，不伪造分钟级精度；
露点、日出日落为本地计算。

**免责声明**：天气数据版权归各数据提供方所有，本项目仅供学习交流，
不保证数据的准确性、完整性与时效性；预警行动项为通用防范提示，
不替代官方预警原文，重要决策请以官方发布为准。使用本软件产生的
任何后果由使用者自行承担。

## 构建

需要 JDK 21 与 Android SDK（compileSdk 37.1，minSdk 31，targetSdk 37）。

```sh
./gradlew :app:assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

未配置签名时自动回退 debug 签名，clone 下来可直接构建安装；
正式签名请自备 keystore 并放在 `signing/`（已被 .gitignore 排除，
切勿提交）。依赖经 google() / mavenCentral() 拉取；仓库内的
`.local-maven` 仅为离线构建缓存，不在源码包内。

数据层自检：`python3 verify_data.py`

## 设计原则

- 做减法，不堆功能；二级页面整页推入，不用底部弹出菜单
- 卡片与顶部按钮同一套真 Liquid Glass 材质；背景为天气 × 昼夜渐变，
  不用摄影贴图、不画卡通天气
- 图表真实：单调插值、真实时间轴、带单位刻度，不编造峰值

## 许可证

[MIT](LICENSE) © 2026 winset (WinSAT573)
