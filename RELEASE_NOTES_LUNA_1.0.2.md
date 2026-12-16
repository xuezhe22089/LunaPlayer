# Luna Player 1.0.2

基于 [Aura Player](https://github.com/ColdP/AuraPlayer) 1.0.2 的修改版，按 AGPL-3.0-or-later 分发。
应用名、包名与图标均为 Luna Player，可与 Aura Player 共存安装。

## 相对上游的主要改动

- **波点音乐**：扫码登录、首页推荐、今日精选与每日推荐（本地快照按账号隔离，换账号不串数据）、
  歌单收藏与移除、按账号实际可用音质降级下载。
- **歌词**：车载蓝牙歌词、状态栏歌词胶囊、官方灵动岛歌词与多源搜索切换、平板双栏歌词、
  横屏播放页三行布局与自动展开。
- **界面**：酒红图标与 Luna 品牌图片、官方材质阴影移植、视觉统一。
- **构建**：`release` 开启 R8 压缩与资源裁剪；版本号改为 `yymmddNN` 规则，新增 `bumpVersion` 任务。

完整改动见 [MODIFICATIONS.md](MODIFICATIONS.md)，逐条对应提交可用 `git log --stat` 复查。

## 安装包说明

- 文件名：`LunaPlayer-1.0.2.apk`
- 变体：`-PlunaNoSource=true`，**不含内置音源脚本**，启动不注册任何音源
- 包名：`btm.m.auraplayer.luna`
- 最低系统：Android 13（API 33），仅 `arm64-v8a`
- `versionCode`：`26121602`（`versionName`：`1.0.2-luna-nosrc`）

### 校验

```
SHA256  4856BA3A15A120CDF7CADC277A1F2832B73FAA8D2C45CC47F7016FF753FFF5A1
大小    16,856,392 字节
```

## 源码与许可

- 源码：本仓库 `master` 分支（`09a149b`），`versionCodeBase` 已对齐为 `26121601`，
  `-PlunaNoSource=true` 构建即可得到与上面一致的版本号。
- 许可：AGPL-3.0-or-later。原作版权归 ColdP 及 Aura Player 贡献者；本仓库的修改部分版权归本仓库维护者。
- 原作的 `LICENSE`、`NOTICE.md` 与应用内 `assets/NOTICE` 均原样保留。
