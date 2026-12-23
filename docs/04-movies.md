# 04 · 返回 10 部详情和全部 ID

[全书目录](README.md) · [上一章](03-h2.md) · [下一章](05-home.md)

**本章结果**　发出一次 `GET /ajax/movieOnInfoList`，得到两个数组。启动时应已能读出第 3 章的 27 行数据。

## 给接口定一个约定

| 字段 | 类型 | 学习版约定 |
|---|---|---|
| `movieList` | 电影卡片数组 | 最多 10 个对象，每个只有 `id`、`nm` |
| `movieIds` | 数字数组 | 同一筛选和排序下的全部热映 ID |
| 空结果 | 两个空数组 | 仍然返回 200，页面可以直接取长度 |

原版 [MovieListBiz.java](../_references/Maoyan-Movie-System/backend/biz/src/main/java/com/maoyan/biz/movie/MovieListBiz.java) 用 `CompletableFuture` 并行调用两个方法，等待两者完成后才组装响应。[MovieService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/MovieService.java) 会先尝试读缓存。缓存未命中时，详情查询把全部符合条件的电影转成展示对象，Biz 才取前 10 条。**这条链路的 10 来自 Java 截取**，不能据此断定 SQL 写了 `LIMIT 10`。

学习版只读一次有序列表，再把它变成两个数组。这样可以在调试器里盯住同一批数据。代价是会把全部命中行加载到内存中。真正的大表可以把详情分页下推到数据库，并重新考虑是否必须返回全部 ID。

## 1. 给业务层一个方法

**新建** `backend/src/main/java/lab/ticket/MovieService.java`

```java
package lab.ticket;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class MovieService {
    private final MovieMapper movies;
    public MovieService(MovieMapper movies) { this.movies = movies; }

    public record Card(long id, String nm) {}
    public record Hot(List<Card> movieList, List<Long> movieIds) {}

    public Hot hot() {
        var filter = new QueryWrapper<Movie>()
            .eq("movie_status", 1).eq("deleted", 0)
            .orderByAsc("sort_order", "id");
        List<Movie> rows = movies.selectList(filter);
        var cards = rows.stream().limit(10)
            .map(m -> new Card(m.id, m.nm)).toList();
        var ids = rows.stream().map(m -> m.id).toList();
        return new Hot(cards, ids);
    }
}
```

这里用 `record` 定义两种返回对象，`Card` 表示一张电影卡片，`Hot` 表示整个热映列表响应。字段名决定这里的 JSON 名称。`eq` 是相等条件，多个条件默认同时满足。`limit` 只影响第一条流，`rows` 本身没有缩短。列名由代码固定，不接收浏览器传入的 SQL 片段。

## 2. 把请求交给业务层

**新建** `backend/src/main/java/lab/ticket/MovieController.java`

```java
package lab.ticket;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/ajax")
public class MovieController {
    private final MovieService service;
    public MovieController(MovieService service) { this.service = service; }

    @GetMapping("/movieOnInfoList")
    public MovieService.Hot hot() {
        return service.hot();
    }
}
```

和 [MovieController.java](../_references/Maoyan-Movie-System/backend/provider/src/main/java/com/maoyan/provider/controller/MovieController.java) 一样，类和方法各负责一段路径。把断点依次打在 `return service.hot()`、`movies.selectList` 和 `return new Hot`。看清 HTTP 交给 Controller，业务规则放在 Service，读表由 Mapper 完成。

## 3. 用程序核对结果

重启 A，在 C 执行。Node 自带 `fetch`，这里把它当作快速检查 JSON 的工具。

```bash
node --input-type=module <<'JS'
const r = await fetch('http://127.0.0.1:8091/ajax/movieOnInfoList')
const {movieList, movieIds} = await r.json()
console.log(r.status, movieList.length, movieIds.length)
console.log(movieList[8], movieIds[10])
JS
```

预期为 `200 10 25`，第 9 个对象包含《最后的守护》，第 11 个 ID 为 11。检查完整响应时，确认没有暴露 `deleted` 字段。

**常见卡点**　如果看到 27 个 ID，先看两个 `eq`。如果只剩 10 个 ID，看看是不是把已经截取的 `cards` 当成了第二个数组的数据源。

**练习**　在 H2 控制台执行 `UPDATE movie SET deleted=1 WHERE id>6;`，再发同一请求，两个长度应都变成 6。重启后端复原。

<details>
<summary>做完再看 · 自测提示</summary>

如果长度变成 6 和 25，先检查是否把两个数组从不同来源取出，或一份结果仍在缓存里。学习版从同一份 `rows` 生成两个数组，改数据后重发请求，两者会一起变化。

</details>

---

下一章 · [用 React 画出首页的 8 张卡片](05-home.md)
