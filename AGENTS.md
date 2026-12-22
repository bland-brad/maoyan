# maoyan 学习约定

在这个目录里逐步实现自己的电影票务系统。目标是能讲清楚一次请求如何从页面到达数据库，以及每一步为什么这样设计。

## 工作区

- `_references/Maoyan-Movie-System/` 是 [原项目](https://github.com/Lanthanesthai/Maoyan-Movie-System) 的本地源码快照。基于 `e7b83df`，保留了上次演示时对 `ScheduleService.getAvailableDates` 的编译修复（删除重复声明的 `dates`）。
- 默认只读参考代码。需要运行原版时，优先使用已有依赖的 `~/dev/favorites/Maoyan-Movie-System/`。学习项目应能独立构建和运行。
- 按需在根目录下创建 `backend/`、`frontend/` 和 `docs/`，分别放自己的后端、前端和学习笔记。

## 协作方式

- 用中文讲解。用户问原理时，结合具体文件和方法追踪数据流，区分原项目的做法、当前实现和改进建议。
- 用户要动手实现时，每次聚焦一个可验证的功能。先说明输入、输出和关键设计，再写代码，最后给出验证步骤和预期结果。避免整块照搬原项目。
- 本地练习优先用 H2 内存数据库，重启后数据会重置。讲解并发购票时，区分数据库事务和唯一约束的作用，以及启用 Redis、RocketMQ 后才有的行为。

## 建议从「正在热映」入手

带着一个问题读源码：为什么后端最多返回 10 部热映电影，首页却最多展示 8 部？

1. 在 `frontend/src/components/HomeTab.tsx` 找到 `api.getMovieOnInfoList()`，查看页面如何处理 `movieList`。
2. 在 `frontend/src/lib/api.ts` 确认请求路径 `GET /ajax/movieOnInfoList`。
3. 在后端依次看 `MovieController.getHotMovies`、`MovieListBiz.getHotMovieListData` 和 `MovieService`，追踪首批电影和全部电影 ID 的来源。

读通这条查询后，再沿着电影详情、影院排片、选座锁座、下单、积分支付和取消订单学习。用两个用户争抢同一场次的同一座位，验证锁座与取消后的释放行为。
