# 01 · 从第九部电影认识项目

[全书目录](README.md) · [下一章](02-http.md)

**本章结果**　能在源码中指出两处不同的数量限制，画出一条请求的往返路径。今天先用编辑器读原项目，第二章再写自己的程序。

## 先猜一次

打开 [data.sql](../_references/Maoyan-Movie-System/backend/provider/src/main/resources/data.sql)，找到第 9 部《最后的守护》和第 11 部《迷雾森林》。假设首页的两次请求都成功，你在首页、接口响应和数据库中分别能找到哪一部？把预测写在纸上，再开始找证据。

## 准备三个终端

下面使用 macOS 的 zsh。仓库根目录的 [mise.toml](../mise.toml) 固定了 JDK、Maven 和 Node.js 的版本，npm 随 Node.js 提供。如果还没安装 mise，可用 Homebrew 执行 `brew install mise`。首次使用时，在一个终端安装项目所需的工具。

```bash
cd ~/dev/maoyan
mise install
```

A 跑后端，B 跑前端，C 用来发请求。若 zsh 尚未启用 mise，在每个终端先执行一次 `eval "$(mise activate zsh)"`。三个终端都从仓库根目录开始，后续各章括号里的 `cd` 只在那条命令里生效。

```bash
cd ~/dev/maoyan
java -version
mvn -version
node -v
npm -v
```

检查 `java -version` 和 `mvn -version` 里的 Java 版本，两处都应为 21。Maven 应为 3.9.16，Node.js 为 24.23.0，npm 为 11.x。首次构建时，Maven 和 npm 还需要下载项目依赖。

如果 Maven 仍使用其他 JDK，运行 `mise exec -- mvn -version` 对照检查。使用 IDE 时，项目 SDK 和 Maven 运行用的 JDK 都选 21，可用 `mise where java` 查看路径。

原项目在 `_references/Maoyan-Movie-System/`，本书链接指向本地快照。保留它原来的样子。若想观察已经跑起来的原版，优先用已有依赖的 `~/dev/favorites/Maoyan-Movie-System/`，本书练习不依赖那个目录。

## 跟着一个字段找代码

1. 在 [HomeTab.tsx](../_references/Maoyan-Movie-System/frontend/src/components/HomeTab.tsx) 搜 `api.getMovieOnInfoList()`。`Promise.all` 同时等热映和即将上映。找到 `hotRes.movieList?.slice(0, 8)`。下标从 0 开始，结束位置 8 不包含在内。继续找 `hotMovies.map`，确认渲染用的就是截取后的数组。
2. 在 [api.ts](../_references/Maoyan-Movie-System/frontend/src/lib/api.ts) 找 `baseURL` 和 `getMovieOnInfoList`。二者合成 `GET /ajax/movieOnInfoList`。[next.config.mjs](../_references/Maoyan-Movie-System/frontend/next.config.mjs) 把这个路径转给后端。浏览器 Network 面板能看到请求路径、状态和返回内容。
3. 在 [MovieController.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/controller/MovieController.java) 找类和方法上的路径注解。`getHotMovies` 把工作交给 [MovieListBiz.java](../_references/Maoyan-Movie-System/backend/biz/src/main/java/com/maoyan/biz/movie/MovieListBiz.java) 的 `getHotMovieListData`。注意注释里也有前端显示数量的说法，实际渲染以第一步源码为准。
4. 在 [MovieService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/MovieService.java) 区分 `getHotMovies` 和 `getHotMovieIds`。缓存没命中时，前者用查询条件读出电影再转成展示对象，后者经过 [MovieMapper.java](../_references/Maoyan-Movie-System/backend/dao/src/main/java/com/maoyan/dao/mapper/MovieMapper.java) 单独查 ID。两者都按排序号、ID 排序。最后回到 Biz 的 `subList` 和 [CommonConstants.java](../_references/Maoyan-Movie-System/backend/common/src/main/java/com/maoyan/common/constants/CommonConstants.java) 的 `MOVIE_BATCH_SIZE`。

```text
点击首页 → HomeTab → api.ts → Next.js 转发 → MovieController
                                              ↓
                                MovieListBiz 等两路数据
                                ├─ 电影详情 ← 缓存或电影表
                                └─ 电影 ID  ← 缓存或电影表
                                              ↓
首页取前 8 张 ← JSON 响应 ← movieList 取前 10 条，movieIds 保留全部
```

## 对答案

按快照的默认种子数据推算，共有 25 部热映电影。下表中的“有详情”指热映列表接口带有这部电影的对象。

| 电影 | 表里有记录 | movieIds 含编号 | movieList 有详情 | 首页有卡片 |
|---|---|---|---|---|
| 第 8 部《风暴前线》 | 有 | 有 | 有 | 有 |
| 第 9 部《最后的守护》 | 有 | 有 | 有 | 无 |
| 第 11 部《迷雾森林》 | 有 | 有 | 无 | 无 |

原项目有六个 Maven 模块，见 [pom.xml](../_references/Maoyan-Movie-System/backend/pom.xml)。读这条请求时，`provider` 接收 HTTP，`biz` 组合响应，`service` 处理业务，`dao` 访问数据库，`domain` 存放数据对象，`common` 提供常量等共享代码。我们先用一个 Maven 模块，把职责拆到不同的类，减少初次构建的干扰。

**常见卡点**　热映接口成功但页面空白时，再查即将上映请求。原版的 `Promise.all` 中一个失败就不会进入成功分支，空的 `catch` 还会隐藏错误。第二次刷新看不到 SQL 时，检查本地缓存。

**练习**　如果库里只剩 6 部热映电影，三个数字会是多少？记住，截取上限不会补齐数据。请在第 5 章用自己的实现验证。

<details>
<summary>做完再看 · 自测提示</summary>

把两个限制都想成取较小的值。先取 min(6, 10)，再取 min(6, 8)，结果是 6 个 ID、6 条详情、6 张卡片。第 11 部的 ID 能出现在默认结果里，因为取 ID 的那一路没有截断。

</details>

---

下一章 · [让浏览器调用一个 Java 方法](02-http.md)
