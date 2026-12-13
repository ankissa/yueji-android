# 月记 · Android

一款按自然月管理收支的离线记账应用。支持 Android 8.0 及以上，建议更新系统 WebView。无需登录、后台服务或 MATLAB。

[下载最新正式版和校验文件](https://github.com/ankissa/yueji-android/releases/latest) · [历史版本](https://github.com/ankissa/yueji-android/releases)

## 安装与更新

如果还在使用 v1.0.0 或 v1.1.0，请先从上方链接下载最新 APK，直接覆盖安装。建议提前在「我的」导出 JSON 备份，切勿卸载旧版。

从 v1.2.0 起，每天首次启动时自动检查一次更新。发现新版后，明细页上方会出现「下载更新」。也可随时在「我的」点「检查更新」。点击下载后由浏览器打开 GitHub 上的安装包，下载完成后打开 APK 并按系统提示确认安装。

<img src="docs/home.png" width="30%" alt="明细"> <img src="docs/editor.png" width="30%" alt="记一笔"> <img src="docs/stats.png" width="30%" alt="统计">

以上为移动视口中的模拟数据预览。首次安装时账本为空。

## 从第一笔开始

1. 点中间的加号，选择收入或支出和类别。用内置键盘输入金额，可连续加减，例如输入 `12.5 + 3.25 − 1`，点「完成」记入 14.75 元。点日历键修改日期，点铅笔旁的类别名自定义类别。编辑已有明细时，直接按数字可重填金额，按加减号可接着原金额计算。
2. 点顶部箭头按月翻页，点年月跳转，点「本月」回到当前月份。默认跟随自然月，查看历史月份时保留所选月份。
3. 在「统计」中查看分类占比、每日支出和近六个月的支出。收入单独计算，月结余为当月收入减去当月支出。
4. 在「预算」中为各月分别设置额度。预算余额不自动结转。日均法按截至当天的日均消费推算全月，线性拟合法使用每日累计支出进行最小二乘拟合。试算只临时叠加一笔支出，不修改明细。

## 数据与备份

应用的联网权限仅用于向 GitHub 查询公开的最新正式版信息，不上传账目、备注、预算或备份。GitHub 会收到常规网络请求信息。检查失败不影响离线记账，当天可手动重试。

账目以整数分计算，保存在本机应用私有目录的 JSON 文件中。单个账本上限为 8 MiB，没有额外的应用层加密。卸载或清除应用数据会移除本机账本。

在「我的」中导出完整 JSON 备份，存放在应用外的安全位置。恢复前请先备份现有数据，确认恢复会替换整本账及各月预算。CSV 仅用于查看明细。备份和 CSV 都是明文，选择云盘作为保存位置时文件将交由相应服务处理。

## 构建与验证

原生 Java Activity 通过 Android WebView 加载安装包内的 HTML、CSS 和 JavaScript。文件读写由 AtomicFile 和系统文档选择器处理。

Windows 下安装 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0，设置 JAVA_HOME 和 ANDROID_HOME。在仓库根目录用 PowerShell 7 执行以下命令。模型测试使用 Node.js 18 或更高版本。

```powershell
node tests/model.test.js
./build.ps1
```

本地测试包输出至 `out/Yueji-debug.apk`。正式签名时在环境变量 `YUEJI_STORE_PASS` 中提供口令，运行 `./build.ps1 -Keystore <仓库外的密钥库路径> -Alias <别名>`。自行编译的签名与发布版不同，切换前请导出备份。

安装 Chrome 和 playwright-core 后可运行 `node tests/updates.test.js` 检查版本提示与交互。v1.2.0 已通过模型测试、Chrome 移动视口交互检查和 APK 签名、对齐校验。浏览器检查使用模拟原生接口，尚未完成 Android 真机安装、浏览器下载交接及系统文件选择器验证。
