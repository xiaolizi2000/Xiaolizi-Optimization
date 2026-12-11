# 更新记录

## 2026-12-12 · NeoForge 26.3 / 1.4.1

- 修复非简体中文界面标题区溢出：标题、副标题先翻译再按像素宽度量算，副标题最多折两行，右侧信息限宽并截断。
- 在线音乐页把“正在解析 / 搜索状态”移到页脚，避免与标题、副标题重叠；页脚结果数改为本地化文本（英文显示 `0 Results`）。
- 全局页脚提示与右侧信息统一限宽，超长外文自动省略，不再穿出面板。
- 模组元数据反馈地址与源码地址指向本仓库：
  - 反馈：https://github.com/xiaolizi2000/Xiaolizi-Optimization/issues
  - 源码：https://github.com/xiaolizi2000/Xiaolizi-Optimization/tree/main/Companion
- 标题屏音乐扁平条音量按钮、0.6 秒暂停/播放淡化、Sodium 设置入口、10 种语言资源和 128×128 新图标沿用上一版。
- 本轮构建：`xiaolizi-companion-1.4.1-mc26.3.jar`，Java 25 / NeoForge 26.3.0.103，窗口化 1280×720 实机验证通过。

### 已知事项

- 地图导出仍待改为 Minecraft 原版地图像素，当前未纳入本轮构建。
- 其余 Minecraft 版本的源码已同步新图标、音量 UI、仓库链接和标题折行，但对应旧 jar 尚未全部重建。