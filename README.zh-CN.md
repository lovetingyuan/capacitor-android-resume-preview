# capacitor-android-resume-preview

[English](./README.md)

消除 Capacitor Android 应用从后台切回前台时的短暂白屏 / 空白闪烁，重点解决低端机以及在后台停留 1 分钟以上后的恢复闪屏问题。

**默认零配置开箱即用。** 安装并执行 `npx cap sync android` 即可生效，无需修改 `MainActivity.java`，也无需编写前端初始化代码；仅在需要控制隐私页面、手动主题切换或主动预抓帧时，按需调用额外 API。

## 为什么会白屏闪烁

在 Android 上，WebView 的页面状态（DOM / 滚动位置）与 GPU 绘制资源是分开回收的：

1. 窗口隐藏约 10 秒后，Chromium `AwContents` 会回收硬件绘制 functor（`AwDrawFn`）。
2. 在后台停留较久（通常 ≥ 1 分钟）或切换到其他应用引发内存压力时，系统派发 `TRIM_MEMORY_BACKGROUND`，Chromium 的 `AwContents::TrimMemory` 会清空全部瓦片与 GPU 纹理；同时 Android Cached Apps Freezer / zram 可能冻结或换出沙箱渲染进程。
3. 切回前台时，Activity 窗口会立刻显示，但 WebView 需要重新解冻渲染进程、重建硬件 functor 并重新光栅化瓦片。这段空档期里（低端机可达数百毫秒），窗口只能露出纯色底色，在浅色主题下就会形成刺眼的白屏闪烁。

## 核心实现原理

1. **轻量内存快照（不落盘）**：在窗口失焦与 `onPause()` 时通过 `PixelCopy` 抓取缩小快照并转为 `RGB_565`（常见手机仅约 550–830 KB），在系统派发 `onTrimMemory(TRIM_MEMORY_BACKGROUND)` 时**不误删快照**，反而记录后台内存回收标记，确保 WebView 瓦片被清空后必定触发保护。
2. **首帧无缝覆盖 + 不阻塞底层渲染**：在 `onRestart()`（窗口可见前）覆盖 `alpha = 0.995f` 的快照层——视觉上与完全不透明一致，同时避免 Android HWUI 遮挡剔除跳过底层 `WebView.onDraw()`；恢复期间临时开启 `setOffscreenPreRaster(true)` 加速瓦片预光栅化，完成后自动还原。
3. **多阶段绘制就绪屏障**：不依赖固定延时，也不盲信过早触发的 `VisualStateCallback`，而是依次确认：
   - 窗口真正 `VISIBLE` 并完成首次 `onDraw()`（硬件 functor 已重建、瓦片内存配额已恢复）；
   - 通过 Capacitor 桥自动在 WebView 内完成两次可见 `requestAnimationFrame`（无需业务注册任何 JS 监听，确保渲染进程已彻底解冻且恢复期逻辑已执行）；
   - 完成 `WebView.postVisualStateCallback()`；
   - 完成 3 次真实 HWUI 硬件帧提交（API 29+ 使用 `registerFrameCommitCallback`，API 26–28 使用 `postOnAnimation`）。
4. **即时恢复点击 + 安全兜底**：开始淡出时立即放开触摸拦截（不吞点击），120ms 平滑淡出后释放快照内存；带 `2500ms` 超时保护，妥善处理锁屏中途唤醒、屏幕旋转和系统深浅色切换，始终不拦截系统返回键。

## 环境要求

- Capacitor `>= 8.0.0`（已在 Capacitor 9 验证）
- Android API `26+`（Android 8.0+）支持 `PixelCopy` 窗口抓帧；更低版本自动安全降级
- Web 与 iOS 内置安全空实现（no-op），业务代码无需自行判断平台

## 安装（零配置接入）

```bash
npm install capacitor-android-resume-preview
npx cap sync android
```

完成上述两步即可工作：Capacitor 会在 Android 启动时自动发现并加载 `ResumePreviewPlugin`，无需改动 `MainActivity.java`，也无需在前端引入任何代码。

## 可选配置（`capacitor.config.ts`）

全部配置均为可选，不写即使用以下默认值：

```ts
import type { CapacitorConfig } from '@capacitor/cli';
import 'capacitor-android-resume-preview';

const config: CapacitorConfig = {
  appId: 'com.example.app',
  appName: 'MyApp',
  webDir: 'dist',
  plugins: {
    ResumePreview: {
      enabled: true,
      minBackgroundMs: 5000,
      maxVisibleMs: 2500,
      maxDrawWaitMs: 250,
      fadeDurationMs: 120,
      maxEdge: 960,
      commitFrames: 3,
      offscreenPreRaster: true,
      blockTouchDuringPreview: true,
    },
  },
};

export default config;
```

| 配置项 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `enabled` | `boolean` | `true` | 启动时是否默认启用。若应用首屏可能是登录/隐私页，可设为 `false`，进入主页面后再调用 `setEnabled({ enabled: true })`。 |
| `minBackgroundMs` | `number` | `5000` | 后台停留超过该时长（ms）才展示过渡快照。若后台收到系统内存回收信号（`onTrimMemory`），即使短于该时长也会展示。 |
| `maxVisibleMs` | `number` | `2500` | 快照遮罩最长显示时间（ms）安全兜底，正常情况下 WebView 一画完就会立刻撤下。 |
| `maxDrawWaitMs` | `number` | `250` | 无可用快照时短暂延后首帧绘制的上限（ms）；设为 `0` 关闭该兜底。 |
| `fadeDurationMs` | `number` | `120` | 真实画面就绪后的淡出时长（ms）；设为 `0` 立即移除。 |
| `maxEdge` | `number` | `960` | 快照长边像素上限（同时不超过视图尺寸的 `0.5x`，以 `RGB_565` 存放于内存）。 |
| `commitFrames` | `number` | `3` | `VisualStateCallback` 完成后再等待的 HWUI 硬件帧提交次数。 |
| `offscreenPreRaster` | `boolean` | `true` | 恢复期间临时开启 `setOffscreenPreRaster(true)`（若宿主应用原本就开启了则不会覆盖关闭）。 |
| `blockTouchDuringPreview` | `boolean` | `true` | 静态快照展示期间吸收点击防误触；开始淡出时立即放开，始终不拦截系统返回。 |

## 额外 API（用于无法零配置自动感知的场景）

插件无法自动知晓业务路由、账号切换、应用内独立主题开关或主动最小化时机，因此提供以下 4 个跨端方法（Web / iOS 自动安全 no-op）：

### 1. 隐私页面 / 弹窗控制与账号切换

```ts
import { ResumePreview } from 'capacitor-android-resume-preview';

// 进入登录页、支付页或敏感弹窗时关闭（立即清空已有快照）
await ResumePreview.setEnabled({ enabled: false });

// 回到普通页面时重新开启
await ResumePreview.setEnabled({ enabled: true });

// 切换账号时强制清空上一账号的快照
await ResumePreview.setEnabled({ enabled: true, reset: true });
```

### 2. 应用内手动切换主题后主动失效快照

系统级深浅色（`uiMode`）变化插件会自动监听并清空旧图。如果应用支持**独立于系统的应用内主题切换**，切换时调用一次 `invalidate()`：

```ts
import { ResumePreview } from 'capacitor-android-resume-preview';

await ResumePreview.invalidate();
```

### 3. 调用 `App.minimizeApp()` 前主动预抓帧

如果应用在根页面监听返回键并调用 `App.minimizeApp()`（底层为 `moveTaskToBack`），先 `await ResumePreview.capture()` 可确保在窗口退后台前完成清晰抓帧，无需修改 `MainActivity`：

```ts
import { App } from '@capacitor/app';
import { ResumePreview } from 'capacitor-android-resume-preview';

await ResumePreview.capture();
await App.minimizeApp();
```

### 4. 查询当前运行状态

```ts
import { ResumePreview } from 'capacitor-android-resume-preview';

const state = await ResumePreview.getState();
// { supported: true, enabled: true, hasSnapshot: false, showing: false }
```

### 可选的 Android 原生辅助方法（进阶）

Capacitor 的 `Plugin` 基类未转发 `Activity.onUserLeaveHint()` 与 `Activity.moveTaskToBack(boolean)`。绝大多数应用依靠插件内置的 `OnWindowFocusChangeListener` + `handleOnPause()`（以及最小化前调用 JS `capture()`）即可覆盖；若项目本身已自定义 `MainActivity.java`，也可选调用静态辅助方法：

```java
import com.tingyuan.capacitor.resumepreview.ResumePreviewPlugin;

@Override
protected void onUserLeaveHint() {
    ResumePreviewPlugin.capture(getBridge());
    super.onUserLeaveHint();
}

@Override
public boolean moveTaskToBack(boolean nonRoot) {
    ResumePreviewPlugin.capture(getBridge());
    return super.moveTaskToBack(nonRoot);
}

// 在自定义原生主题切换（背景色变更）时清空旧快照：
ResumePreviewPlugin.invalidate(getBridge());
```

## 隐私与取舍说明

- **纯内存、不落盘**：快照仅存于进程内存（约 550–830 KB `RGB_565`），真实画面恢复或快速切回后即释放。
- **尊重 `FLAG_SECURE`**：若窗口设置了 `WindowManager.LayoutParams.FLAG_SECURE`，插件会自动跳过截图。
- **后台内容更新**：若应用在后台更新了状态（例如音乐应用在后台自动切到了下一首），切回前台时会先短暂显示离开时的画面（通常约百毫秒级），随后平滑过渡到最新真实画面。
- **进程被杀后的冷启动**：本插件解决“Activity 与网页状态仍在，但 WebView 绘制资源被回收”导致的温恢复白闪；若系统杀死了整个应用进程，切回仍走正常 SplashScreen 冷启动流程。

## 开发与校验

```bash
npm install
npm run verify:web      # lint + typecheck + build + JS 单测
npm run verify:android  # Gradle assembleDebug + assembleRelease + JUnit 单测
npm run pack:check      # 检查 npm 发布的包内容清单
```

## License

[MIT](./LICENSE)
