# 全网影视热榜 TV（Vidda 发现X65 专用 · 海量热榜版）

专为 **海信 Vidda 发现X65** 定制的 Android TV 工程，内置 **37 部 2026 精选离线兜底片单**，接入定时采集服务后每次自动拉取 **180～300+ 部** 最新电影、电视剧、动漫（支持大屏分页翻页、遥控器方向键导航与 WorkManager 后台每 6 小时自动更新）。

## 一、如何一键编译出 `.apk` 安装包
1. 将本压缩包解压后上传到你的 GitHub 仓库 `main` 分支。
2. 进入仓库顶部 **Actions → Build Vidda TV APK → Run workflow**，约 2 分钟后在页面底部 **Artifacts** 下载 `app-debug.apk`。
3. 拷进 U 盘插入 Vidda 发现X65 侧边 USB 口，通过电视「媒体中心」安装即可（需在电视 `设置 → 安全与限制` 开启允许安装未知来源应用）。

## 二、如何开启「几百部内容每 6 小时自动更新」（任选其一）
### 方案 A：零服务器（GitHub Actions + Cloudflare Pages）
1. 仓库内置 `.github/workflows/update-data.yml`，每 6 小时自动运行 `scripts/fetch_ranking.py`（免 Key 自动抓 B站番剧/国创 Top 100 + 豆瓣热门电影/剧集/动漫 100+ 部；若在仓库 Secrets 填入免费 `TMDB_API_KEY`，还会再叠加 150+ 部高清中文海报与简介）。
2. 把该 GitHub 仓库免费绑定到 Cloudflare Pages，即可获得国内电视高速直连的 `https://<你的域名>/data/ranking.json`。
3. 打开电视 App 右上角 **更新设置**，粘贴该链接保存，App 会每 6 小时自动同步并缓存。

### 方案 B：家里 NAS / 软路由 / 电脑 Docker 一键运行
在解压后的目录运行：
```bash
docker compose up -d
```
启动后会自动每 6 小时更新 `data/ranking.json`，并在局域网暴露 `http://<你的NAS或电脑IP>:8787/ranking.json` 供电视直接访问。
