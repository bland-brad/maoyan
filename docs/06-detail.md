# 06 · 用电影编号打开详情页

[全书目录](README.md) · [上一章](05-home.md) · [下一章](07-shows.md)

**本章结果**　点击《逐光者》，地址变成 `/movie/1`。直接刷新这个地址也能显示简介。前提是首页的链接已经写好。

## 同一编号的三种样子

| 位置 | 示例 | 谁读取 |
|---|---|---|
| 页面路径 | `/movie/1` | Next.js 动态目录 `[id]` |
| 接口参数 | `/ajax/detailmovie?movieId=1` | Spring 的 `@RequestParam` |
| 表中主键 | `movie.id = 1` | MyBatis-Plus 的 `selectById` |

读 [app/movie-detail/page.tsx](../_references/Maoyan-Movie-System/frontend/src/app/movie-detail/page.tsx)，从 `searchParams.get('movieId')` 找到 `res.detailMovie`。再看 [MovieDetailBiz.java](../_references/Maoyan-Movie-System/backend/biz/src/main/java/com/maoyan/biz/movie/MovieDetailBiz.java) 和 [MovieService.java](../_references/Maoyan-Movie-System/backend/service/src/main/java/com/maoyan/service/MovieService.java) 的 `getMovieDetail`。原版通过查询参数打开详情页，并把结果包在 `detailMovie` 中。学习版将页面编号放在路径里，保留接口的查询参数和包装字段。

## 1. 给单条查询写清失败条件

**新建** `backend/src/main/java/lab/ticket/DetailController.java`

```java
package lab.ticket;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@RestController
public class DetailController {
    private final MovieMapper mapper;
    public DetailController(MovieMapper mapper) { this.mapper = mapper; }

    public record Detail(long id, String nm, String intro) {}
    public record Result(Detail detailMovie) {}

    @GetMapping("/ajax/detailmovie")
    public Result detail(@RequestParam("movieId") long movieId) {
        Movie m = mapper.selectById(movieId);
        if (m == null || m.deleted == 1) {
            throw new ResponseStatusException(NOT_FOUND, "电影不存在");
        }
        return new Result(new Detail(m.id, m.nm, m.intro));
    }
}
```

这里只查一行，先直接用 Mapper。和原版空详情的约定不同，学习版对不存在或已删除的电影返回 404。没有限制热映状态，所以 26 号待上映影片也能打开。这是“可查详情”和“属于热映列表”的区别。

重启 A，在 C 比较四个请求。第一个返回 `detailMovie.nm` 为“逐光者”，后面三个状态依次为 200、404、400。最后一个请求连 Java 方法都进不去，因为 `abc` 无法转成 `long`。

```bash
for id in 1 26 27 abc; do
  curl -sS -w '\nHTTP %{http_code}\n' "http://127.0.0.1:8091/ajax/detailmovie?movieId=$id"
done
```

## 2. 把路径交给页面

在编辑器里建立带方括号的目录，或执行 `mkdir -p 'frontend/app/movie/[id]'`。zsh 中方括号要加引号。先给排片留一个单独的组件，下一章只需要替换它。

**新建** `frontend/app/movie/[id]/Shows.tsx`

```tsx
export default function Shows({ movieId }: { movieId: number }) {
  return <p>即将查询电影 {movieId} 的场次</p>
}
```

**新建** `frontend/app/movie/[id]/page.tsx`

```tsx
'use client'
import { useParams } from 'next/navigation'
import { useEffect, useState } from 'react'
import { api } from '../../http'
import Shows from './Shows'

type Movie = {id: number, nm: string, intro: string}

export default function DetailPage() {
  const {id} = useParams<{id: string}>()
  const [movie, setMovie] = useState<Movie | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    setMovie(null)
    setError('')
    api<{detailMovie: Movie}>('/ajax/detailmovie?movieId=' + encodeURIComponent(id))
      .then(r => { if (active) setMovie(r.detailMovie) })
      .catch(e => { if (active) setError(e.message) })
    return () => { active = false }
  }, [id])
  if (error) return <p role="alert">{error}</p>
  if (!movie) return <p>读取详情中…</p>
  return <>
    <h1>{movie.nm}</h1>
    <p>{movie.intro}</p>
    <Shows key={movie.id} movieId={movie.id} />
  </>
}
```

在 Java 里可以把 `Shows` 想成接收一个编号的函数。这里 `movieId={movie.id}` 把父组件的电影编号传给子组件。下一章会用这个编号查询场次。

依赖数组 `[id]` 表示编号变化后重新查询。清理函数把旧请求标为失效，避免迟到的结果覆盖新页面。`key` 在电影切换时重建排片组件，旧电影的日期也就不会残留。

**验证与排错**　B 保持运行。点击首页第一张卡片，刷新 [详情页](http://127.0.0.1:3100/movie/1)，应看到放映员的简介和“即将查询电影 1 的场次”。若响应有内容却一直加载，检查是 `r.detailMovie` 还是误写了 `r.data`。

**练习**　打开 `/movie/27`。把页面中的 404 改成“影片已下架”，同时保留其他错误的状态码。

<details>
<summary>做完再看 · 自测提示</summary>

把错误回调里的 `setError(e.message)` 换成 `setError(e.message.includes('请求失败 404 ') ? '影片已下架' : e.message)` 即可完成本题。更稳妥的接口封装可把状态码作为错误对象的独立字段。这里不存在和已删除都是 404，单靠状态码无法准确区分两者。

</details>

---

下一章 · [按日期选影院和场次](07-shows.md)
